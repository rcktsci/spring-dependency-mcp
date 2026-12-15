package se.rocketscien.mcp.springdependencymcpserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SpringDependencyMcpApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpringDependencyMcpApplication.class, args);
    }
}
