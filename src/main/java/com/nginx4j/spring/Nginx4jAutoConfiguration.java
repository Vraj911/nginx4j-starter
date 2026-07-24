package com.nginx4j.spring;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
@Configuration
@EnableConfigurationProperties(Nginx4jProperties.class)
@Import(Nginx4jLifecycle.class)
public class Nginx4jAutoConfiguration {
}