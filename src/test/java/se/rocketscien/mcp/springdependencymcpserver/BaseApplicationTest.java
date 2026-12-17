package se.rocketscien.mcp.springdependencymcpserver;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import lombok.SneakyThrows;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class BaseApplicationTest {

    @DynamicPropertySource
    static void dependencyProperties(DynamicPropertyRegistry registry) {
        registry.add("dependency.local-repository", () -> FixtureRepository.repository().toString());
        registry.add("dependency.cache-dir", () -> FixtureRepository.cache().toString());
        registry.add("dependency.repository-url", FixtureRepository::jdkSourcesBaseUrl);
        registry.add("jdk.sources-dir", () -> FixtureRepository.jdkSourcesDir().toString());
        registry.add("jdk.sources-base-url", FixtureRepository::jdkSourcesBaseUrl);
    }

    @LocalServerPort
    protected int localServerPort;

    @Autowired
    protected tools.jackson.databind.ObjectMapper objectMapper;

    protected final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    protected String mcpUrl() {
        return "http://localhost:" + localServerPort + "/mcp";
    }

    /** Calls {@code tools/list} and returns the array of tool definitions. */
    @SneakyThrows
    protected JsonNode listTools() {
        var body = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "tools/list",
                  "params": {}
                }
                """;
        var request = HttpRequest.newBuilder()
                .uri(URI.create(mcpUrl()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream, application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        var response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        String answer = response.body();
        if (answer.startsWith("id:")) {
            String dataLine = answer.lines().filter(line -> line.startsWith("data:")).findFirst().orElse("");
            answer = dataLine.length() > 5 ? dataLine.substring(5) : answer;
        }
        return objectMapper.readTree(answer).path("result").path("tools");
    }

    /** Calls an MCP tool over the streamable HTTP endpoint and returns the parsed JSON tool answer. */
    @SneakyThrows
    protected JsonNode callTool(String toolName, Map<String, Object> arguments) {
        return objectMapper.readTree(callToolText(toolName, arguments));
    }

    /** Calls an MCP tool over the streamable HTTP endpoint and returns its text content. */
    @SneakyThrows
    protected String callToolText(String toolName, Map<String, Object> arguments) {
        var body = """
                {
                  "jsonrpc": "2.0",
                  "id": 2,
                  "method": "tools/call",
                  "params": {
                    "name": "%s",
                    "arguments": %s
                  }
                }
                """.formatted(toolName, objectMapper.writeValueAsString(arguments));

        var request = HttpRequest.newBuilder()
                .uri(URI.create(mcpUrl()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream, application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        var response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        String answer = response.body();
        if (answer.startsWith("id:")) {
            String dataLine = answer.lines().filter(line -> line.startsWith("data:")).findFirst().orElse("");
            answer = dataLine.length() > 5 ? dataLine.substring(5) : answer;
        }
        JsonNode root = objectMapper.readTree(answer);
        JsonNode text = root.path("result").path("content").path(0).path("text");
        return text.isMissingNode() ? root.toString() : text.asText();
    }
}
