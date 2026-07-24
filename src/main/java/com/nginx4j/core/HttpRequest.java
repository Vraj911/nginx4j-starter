package com.nginx4j.core;
import java.util.HashMap;
import java.util.Map;
public class HttpRequest {
    private String method;
    private String uri;
    private String rawHeaders;
    private final Map<String, String> headers = new HashMap<>();
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getUri() { return uri; }
    public void setUri(String uri) { this.uri = uri; }
    public String getRawHeaders() { return rawHeaders; }
    public void setRawHeaders(String rawHeaders) { this.rawHeaders = rawHeaders; }
    public Map<String, String> getHeaders() { return headers; }
    public void putHeader(String name, String value) { headers.put(name.toLowerCase(), value); }
    public String getHeader(String name) { return headers.get(name.toLowerCase()); }
    /** HTTP/1.1 defaults to keep-alive unless the client explicitly asks to close. */
    public boolean isKeepAlive() {
        String connection = getHeader("connection");
        return connection == null || !connection.equalsIgnoreCase("close");
    }
}