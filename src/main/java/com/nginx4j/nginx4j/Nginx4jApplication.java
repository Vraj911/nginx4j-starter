package com.nginx4j.nginx4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication(scanBasePackages = "com.nginx4j")
public class Nginx4jApplication {
    public static void main(String[] args) {
        SpringApplication.run(Nginx4jApplication.class, args);
    }
}