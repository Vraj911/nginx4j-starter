package com.nginx4j.spring;
import com.nginx4j.core.Nginx4jMaster;
import org.springframework.context.SmartLifecycle;
// No @Component here on purpose: it's registered explicitly via @Import in
// Nginx4jAutoConfiguration. If this class were also @Component-scanned by a
// consumer app whose base package happens to overlap com.nginx4j.spring,
// Spring would see two competing bean definitions for the same class.
public class Nginx4jLifecycle implements SmartLifecycle {
    private final Nginx4jProperties properties;
    private Nginx4jMaster master;
    private volatile boolean isRunning = false;
    public Nginx4jLifecycle(Nginx4jProperties properties) {
        this.properties = properties;
    }
    @Override
    public void start() {
        System.out.println("[Spring Lifecycle] Starting nginx4j engine...");
        master = new Nginx4jMaster(properties.getPort(), properties.getLocations());
        new Thread(() -> {
            try {
                master.start();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, "nginx4j-Master").start();
        isRunning = true;
    }
    @Override
    public void stop() {
        System.out.println("[Spring Lifecycle] Stopping nginx4j engine...");
        if (master != null) master.stop();
        isRunning = false;
    }
    @Override
    public boolean isRunning() { return isRunning; }
}