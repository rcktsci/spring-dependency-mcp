package se.rocketscien.mcp.springdependencymcpserver.config;

import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import lombok.RequiredArgsConstructor;
import se.rocketscien.mcp.springdependencymcpserver.tools.DependencyTools;

@Configuration
@RequiredArgsConstructor
public class McpServerConfig {

    private final DependencyTools dependencyTools;

    @Bean
    public MethodToolCallbackProvider dependencyToolCallbackProvider() {
        return MethodToolCallbackProvider.builder()
                .toolObjects(dependencyTools)
                .build();
    }
}
