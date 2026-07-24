package com.nginx4j.core;
import java.nio.ByteBuffer;
public class ConnectionState {
    private ByteBuffer buffer;
    private StringBuilder rawDataAccumulator;
    private boolean headerComplete;
    private long lastActivityMillis;
    public ConnectionState() {
        this.buffer = ByteBuffer.allocate(1024);
        this.rawDataAccumulator = new StringBuilder();
        this.headerComplete = false;
        this.lastActivityMillis = System.currentTimeMillis();
    }
    public ByteBuffer getBuffer() { return buffer; }
    public StringBuilder getRawDataAccumulator() { return rawDataAccumulator; }
    public boolean isHeaderComplete() { return headerComplete; }
    public void setHeaderComplete(boolean headerComplete) { this.headerComplete = headerComplete; }
    public long getLastActivityMillis() { return lastActivityMillis; }
    public void touch() { this.lastActivityMillis = System.currentTimeMillis(); }
    /** Reset state so the same connection can be reused for the next keep-alive request. */
    public void resetForNextRequest() {
        this.buffer.clear();
        this.rawDataAccumulator.setLength(0);
        this.headerComplete = false;
        touch();
    }
}