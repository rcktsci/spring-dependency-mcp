package se.rocketscien.mcp.springdependencymcpserver.config;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import lombok.RequiredArgsConstructor;
import se.rocketscien.mcp.springdependencymcpserver.tools.DependencyTools;
import tools.jackson.databind.ObjectMapper;

@Configuration
@RequiredArgsConstructor
public class McpServerConfig {

    private final DependencyTools dependencyTools;
    private final ObjectMapper objectMapper;

    @Bean
    public ToolCallbackProvider dependencyToolCallbackProvider() {
        MethodToolCallbackProvider provider = MethodToolCallbackProvider.builder()
                .toolObjects(dependencyTools)
                .build();
        return new ToolCallbackSchemaEnhancer(provider, objectMapper);
    }
}
