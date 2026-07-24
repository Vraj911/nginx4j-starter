package com.nginx4j.core;
public class LocationConfig {
    private String path;
    private String proxyPass;
    private String root;
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getProxyPass() { return proxyPass; }
    public void setProxyPass(String proxyPass) { this.proxyPass = proxyPass; }
    public String getRoot() { return root; }
    public void setRoot(String root) { this.root = root; }
}