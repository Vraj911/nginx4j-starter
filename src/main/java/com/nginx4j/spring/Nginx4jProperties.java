package com.nginx4j.spring;
import com.nginx4j.core.LocationConfig;
import org.springframework.boot.context.properties.ConfigurationProperties;
import java.util.List;
@ConfigurationProperties(prefix = "nginx4j")
public class Nginx4jProperties {
    private int port = 8080;
    private List<LocationConfig> locations;
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }
    public List<LocationConfig> getLocations() { return locations; }
    public void setLocations(List<LocationConfig> locations) { this.locations = locations; }
}



