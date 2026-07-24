package com.nginx4j.core;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
public class Worker implements Runnable {
    private static final long IDLE_TIMEOUT_MILLIS = 30_000; // Slowloris guard
    private static final long SELECT_TIMEOUT_MILLIS = 5_000; // wake periodically to check idle connections
    private final Selector selector;
    private final HttpClient httpClient;
    private final List<LocationConfig> locations;
    private volatile boolean isRunning = true;
    private final ConcurrentLinkedQueue<SocketChannel> connectionQueue = new ConcurrentLinkedQueue<>();
    // Backend responses land here from the async HttpClient callback thread;
    // only the Worker's own selector thread ever writes to a client channel.
    private final ConcurrentLinkedQueue<PendingWrite> pendingWrites = new ConcurrentLinkedQueue<>();
    private record PendingWrite(SelectionKey key, byte[] responseBytes, boolean keepAlive) {}
    public Worker(List<LocationConfig> locations) throws IOException {
        this.selector = Selector.open();
        this.httpClient = HttpClient.newHttpClient();
        this.locations = locations;
    }
    public void acceptNewConnection(SocketChannel client) {
        connectionQueue.add(client);
        selector.wakeup();
    }
    public void stop() {
        isRunning = false;
        selector.wakeup();
    }
    @Override
    public void run() {
        while (isRunning) {
            try {
                selector.select(SELECT_TIMEOUT_MILLIS);
                SocketChannel newClient;
                while ((newClient = connectionQueue.poll()) != null) {
                    newClient.configureBlocking(false);
                    newClient.register(selector, SelectionKey.OP_READ, new ConnectionState());
                }
                drainPendingWrites();
                closeIdleConnections();
                Set<SelectionKey> selectedKeys = selector.selectedKeys();
                Iterator<SelectionKey> iter = selectedKeys.iterator();
                while (iter.hasNext()) {
                    SelectionKey key = iter.next();
                    iter.remove();
                    if (!key.isValid()) continue;
                    if (key.isReadable()) {
                        handleRead(key);
                    }
                }
            } catch (IOException e) {
                if (isRunning) e.printStackTrace();
            }
        }
    }
    /** Runs on the selector thread only — safe to write/close/cancel here. */
    private void drainPendingWrites() {
        PendingWrite pw;
        while ((pw = pendingWrites.poll()) != null) {
            SocketChannel client = (SocketChannel) pw.key().channel();
            try {
                client.write(ByteBuffer.wrap(pw.responseBytes()));
                if (pw.keepAlive() && pw.key().isValid()) {
                    ((ConnectionState) pw.key().attachment()).resetForNextRequest();
                    pw.key().interestOps(SelectionKey.OP_READ);
                } else {
                    client.close();
                    pw.key().cancel();
                }
            } catch (IOException e) {
                try { client.close(); } catch (IOException ignored) {}
                pw.key().cancel();
            }
        }
    }
    private void closeIdleConnections() {
        long now = System.currentTimeMillis();
        for (SelectionKey key : selector.keys()) {
            Object attachment = key.attachment();
            if (attachment instanceof ConnectionState state) {
                if (now - state.getLastActivityMillis() > IDLE_TIMEOUT_MILLIS) {
                    try { key.channel().close(); } catch (IOException ignored) {}
                    key.cancel();
                }
            }
        }
    }
    private void handleRead(SelectionKey key) {
        SocketChannel client = (SocketChannel) key.channel();
        ConnectionState state = (ConnectionState) key.attachment();
        try {
            int bytesRead = client.read(state.getBuffer());
            if (bytesRead == -1) {
                client.close();
                key.cancel();
                return;
            }
            state.touch();
            if (state.isHeaderComplete()) return;
            state.getBuffer().flip();
            // Headers are ASCII/Latin-1 — decode properly instead of a raw byte->char cast,
            // which sign-extends bytes above 0x7F into the wrong characters.
            state.getRawDataAccumulator().append(StandardCharsets.ISO_8859_1.decode(state.getBuffer()));
            state.getBuffer().clear();
            String accumulatedData = state.getRawDataAccumulator().toString();
            int headerEnd = accumulatedData.indexOf("\r\n\r\n");
            if (headerEnd != -1) {
                state.setHeaderComplete(true);
                HttpRequest request = parseRequest(accumulatedData.substring(0, headerEnd));
                routeAndRespond(key, request);
            }
        } catch (IOException e) {
            try { client.close(); } catch (IOException ignored) {}
            key.cancel();
        }
    }
    private HttpRequest parseRequest(String rawHeaderBlock) {
        HttpRequest req = new HttpRequest();
        req.setRawHeaders(rawHeaderBlock);
        String[] lines = rawHeaderBlock.split("\r\n");
        String[] requestLine = lines[0].split(" ");
        if (requestLine.length >= 2) {
            req.setMethod(requestLine[0]);
            req.setUri(requestLine[1]);
        }
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                String name = lines[i].substring(0, colon).trim();
                String value = lines[i].substring(colon + 1).trim();
                req.putHeader(name, value);
            }
        }
        return req;
    }
    private void routeAndRespond(SelectionKey key, HttpRequest request) throws IOException {
        SocketChannel client = (SocketChannel) key.channel();
        String uri = request.getUri();
        boolean keepAlive = request.isKeepAlive();

        for (LocationConfig loc : locations) {
            if (uri.startsWith(loc.getPath())) {
                if (loc.getProxyPass() != null) {
                    proxyToBackend(key, loc, request, keepAlive);
                    return;
                } else if (loc.getRoot() != null) {
                    serveStaticFile(key, loc, keepAlive);
                    return;
                }
            }
        }
        writeAndMaybeClose(key, buildResponse(404, "Not Found", "text/plain", "404 Not Found", keepAlive), keepAlive);
    }
    private void proxyToBackend(SelectionKey key, LocationConfig loc, HttpRequest request, boolean keepAlive) {
        // Un-registering read interest while we wait for the backend keeps this connection
        // out of the selected-keys set without blocking the selector thread itself.
        key.interestOps(0);
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create(loc.getProxyPass() + request.getUri()));
        // Body forwarding for POST/PUT is a known follow-up; methods are forwarded correctly
        // but with an empty body for now.
        switch (request.getMethod() == null ? "GET" : request.getMethod().toUpperCase()) {
            case "POST" -> builder.POST(java.net.http.HttpRequest.BodyPublishers.noBody());
            case "PUT" -> builder.PUT(java.net.http.HttpRequest.BodyPublishers.noBody());
            case "DELETE" -> builder.DELETE();
            default -> builder.GET();
        }
        httpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString())
                .thenAccept(backendResponse -> {
                    byte[] response = buildResponse(200, "OK", "application/json", backendResponse.body(), keepAlive);
                    pendingWrites.add(new PendingWrite(key, response, keepAlive));
                    selector.wakeup();
                })
                .exceptionally(ex -> {
                    byte[] response = buildResponse(502, "Bad Gateway", "text/plain", "502 Bad Gateway", false);
                    pendingWrites.add(new PendingWrite(key, response, false));
                    selector.wakeup();
                    return null;
                });
    }
    private void serveStaticFile(SelectionKey key, LocationConfig loc, boolean keepAlive) throws IOException {
        SocketChannel client = (SocketChannel) key.channel();
        try (FileChannel fileChannel = FileChannel.open(Paths.get(loc.getRoot(), "index.html"), StandardOpenOption.READ)) {
            long fileSize = fileChannel.size();
            String headers = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: " + fileSize
                    + "\r\nConnection: " + (keepAlive ? "keep-alive" : "close") + "\r\n\r\n";
            client.write(ByteBuffer.wrap(headers.getBytes(StandardCharsets.ISO_8859_1)));
            fileChannel.transferTo(0, fileSize, client);
        }
        writeAndMaybeClose(key, null, keepAlive); // headers/body already written directly above
    }
    private byte[] buildResponse(int status, String statusText, String contentType, String body, boolean keepAlive) {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " " + statusText + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bodyBytes.length + "\r\n"
                + "Connection: " + (keepAlive ? "keep-alive" : "close") + "\r\n\r\n";
        byte[] headBytes = head.getBytes(StandardCharsets.ISO_8859_1);
        byte[] full = new byte[headBytes.length + bodyBytes.length];
        System.arraycopy(headBytes, 0, full, 0, headBytes.length);
        System.arraycopy(bodyBytes, 0, full, headBytes.length, bodyBytes.length);
        return full;
    }
    private void writeAndMaybeClose(SelectionKey key, byte[] response, boolean keepAlive) throws IOException {
        SocketChannel client = (SocketChannel) key.channel();
        if (response != null) {
            client.write(ByteBuffer.wrap(response));
        }
        if (keepAlive) {
            ((ConnectionState) key.attachment()).resetForNextRequest();
            key.interestOps(SelectionKey.OP_READ);
        } else {
            client.close();
            key.cancel();
        }
    }
}