package se.rocketscien.mcp.springdependencymcpserver.config;

import java.util.Arrays;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import se.rocketscien.mcp.springdependencymcpserver.jdk.JdkVersion;

/**
 * Two corrections on top of Spring AI's generated tool callbacks:
 * <ul>
 *   <li>adds the numeric JSON Schema {@code enum} of supported JDK LTS versions to the
 *       {@code jdkVersion} property (Spring AI leaves an {@code Integer} without an enum);</li>
 *   <li>returns plain text results as-is instead of JSON-quoting strings, so Java source answers
 *       reach the agent as source text.</li>
 * </ul>
 */
public final class ToolCallbackSchemaEnhancer implements ToolCallbackProvider {

    private final ToolCallbackProvider delegate;
    private final ObjectMapper objectMapper;

    public ToolCallbackSchemaEnhancer(ToolCallbackProvider delegate, ObjectMapper objectMapper) {
        this.delegate = delegate;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolCallback[] getToolCallbacks() {
        return Arrays.stream(delegate.getToolCallbacks())
                .map(callback -> (ToolCallback) new EnhancedToolCallback(
                        callback, enhance(callback.getToolDefinition()), objectMapper))
                .toArray(ToolCallback[]::new);
    }

    private ToolDefinition enhance(ToolDefinition definition) {
        try {
            JsonNode schema = objectMapper.readTree(definition.inputSchema());
            JsonNode properties = schema.get("properties");
            if (!(properties instanceof ObjectNode objectProperties)
                    || !(objectProperties.get("jdkVersion") instanceof ObjectNode jdkVersion)) {
                return definition;
            }
            ArrayNode values = jdkVersion.putArray("enum");
            for (JdkVersion version : JdkVersion.values()) {
                values.add(version.major());
            }
            return ToolDefinition.builder()
                    .name(definition.name())
                    .description(definition.description())
                    .inputSchema(objectMapper.writeValueAsString(schema))
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot enhance the input schema of tool " + definition.name(), e);
        }
    }

    private record EnhancedToolCallback(ToolCallback delegate, ToolDefinition definition, ObjectMapper objectMapper)
            implements ToolCallback {

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String toolInput) {
            return plainText(delegate.call(toolInput));
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            return plainText(delegate.call(toolInput, toolContext));
        }

        /** Spring AI JSON-encodes String results; decode them back to the raw text. */
        private String plainText(String result) {
            if (result == null || result.length() < 2 || !result.startsWith("\"") || !result.endsWith("\"")) {
                return result;
            }
            try {
                return objectMapper.readTree(result).asText();
            } catch (Exception e) {
                return result;
            }
        }
    }
}
