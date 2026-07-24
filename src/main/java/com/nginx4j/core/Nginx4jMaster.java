package com.nginx4j.core;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
public class Nginx4jMaster {
    private int port;
    private List<LocationConfig> locations;
    private List<Worker> workers = new ArrayList<>();
    private ServerSocketChannel serverSocket;
    private volatile boolean isRunning = false;
    public Nginx4jMaster(int port, List<LocationConfig> locations) {
        this.port = port;
        this.locations = locations;
    }
    public void start() throws IOException {
        int cpuCores = Runtime.getRuntime().availableProcessors();
        System.out.println("[nginx4j] Master starting. Spawning " + cpuCores + " Workers...");

        for (int i = 0; i < cpuCores; i++) {
            Worker worker = new Worker(locations);
            workers.add(worker);
            new Thread(worker, "nginx4j-Worker-" + i).start();
        }
        serverSocket = ServerSocketChannel.open();
        serverSocket.bind(new InetSocketAddress(port));
        serverSocket.configureBlocking(true);
        System.out.println("[nginx4j] Boss thread listening on port " + port + "...");
        isRunning = true;
        int roundRobinIndex = 0;
        while (isRunning) {
            try {
                SocketChannel client = serverSocket.accept();
                Worker targetWorker = workers.get(roundRobinIndex);
                targetWorker.acceptNewConnection(client);
                roundRobinIndex = (roundRobinIndex + 1) % cpuCores;
            } catch (IOException e) {
                if (isRunning) e.printStackTrace();
            }
        }
    }

    public void stop() {
        System.out.println("[nginx4j] Shutting down master...");
        isRunning = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {}
        for (Worker worker : workers) worker.stop();
    }
}