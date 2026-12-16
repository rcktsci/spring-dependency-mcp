package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springdependencymcpserver.BaseApplicationTest;

class JdkToolsTest extends BaseApplicationTest {

    @Test
    void introspectsTheRunningJdkFromItsSourceArchive() {
        JsonNode answer = callTool("introspect", Map.of("jdkVersion", 25, "fqdn", "java.util.List"));

        assertThat(answer.path("jdkVersion").asInt()).isEqualTo(25);
        assertThat(answer.path("coordinate").isMissingNode()).isTrue();
        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("kind").asText()).isEqualTo("interface");
        assertThat(answer.path("declaration").asText()).contains("interface List");
        assertThat(answer.path("methods").toString()).contains("size");
        assertThat(names(answer.path("methods"))).contains("of");
    }

    @Test
    void prefersPreloadedJdkSourceArchives() {
        JsonNode answer = callTool("introspect", Map.of("jdkVersion", 21, "fqdn", "java.util.List"));

        assertThat(answer.path("jdkVersion").asInt()).isEqualTo(21);
        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("javadoc").asText()).contains("Preloaded JDK 21 List fixture");
        assertThat(names(answer.path("methods"))).containsExactly("size");
    }

    @Test
    void downloadsOneSourceFileForANonRunningJdk() {
        JsonNode answer = callTool("introspect", Map.of("jdkVersion", 11, "fqdn", "java.util.List"));

        assertThat(answer.path("jdkVersion").asInt()).isEqualTo(11);
        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("javadoc").asText()).contains("Downloaded JDK 11 List fixture");
    }

    @Test
    void fallsBackToJdkApiSignaturesWhenNoSourceIsAvailable() {
        JsonNode answer = callTool("introspect", Map.of("jdkVersion", 8, "fqdn", "java.util.List"));

        assertThat(answer.path("origin").asText()).isEqualTo("signatures");
        assertThat(answer.path("warnings").toString()).contains("JDK 8 API signatures");
        assertThat(answer.path("declaration").asText()).contains("interface List");
        assertThat(names(answer.path("methods"))).contains("size").doesNotContain("of");
    }

    @Test
    void knowsWhichClassesBelongToWhichJdkVersion() {
        JsonNode present = callTool("introspect", Map.of("jdkVersion", 17, "fqdn", "java.lang.Record"));
        assertThat(present.path("origin").asText()).isEqualTo("signatures");
        assertThat(present.path("declaration").asText()).contains("class Record");

        JsonNode absent = callTool("introspect", Map.of("jdkVersion", 11, "fqdn", "java.lang.Record"));
        assertThat(absent.path("error").asText()).contains("not part of the JDK 11 API");
    }

    @Test
    void introspectMethodReturnsSourceAndBytecodeForTheRunningJdk() {
        JsonNode answer = callTool("introspect_method", Map.of(
                "jdkVersion", 25, "fqdn", "java.util.List", "method", "of", "bytecode", true));

        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("matches").size()).isGreaterThan(5);
        JsonNode first = answer.path("matches").path(0);
        assertThat(first.path("source").asText()).isNotEmpty();
        assertThat(first.path("descriptor").asText()).startsWith("(");
        assertThat(first.path("bytecode").asText()).isNotEmpty();
    }

    @Test
    void introspectMethodForAnotherJdkHasNoBytecode() {
        JsonNode answer = callTool("introspect_method", Map.of(
                "jdkVersion", 8, "fqdn", "java.util.List", "method", "size", "bytecode", true));

        assertThat(answer.path("origin").asText()).isEqualTo("signatures");
        assertThat(answer.path("warnings").toString()).contains("Bytecode is only available for the running JDK");
        assertThat(answer.path("matches").size()).isEqualTo(1);
        assertThat(answer.path("matches").path(0).path("signature").asText()).contains("int size()");
    }

    @Test
    void requiresExactlyOneOfCoordinateAndJdkVersion() {
        JsonNode neither = callTool("introspect", Map.of("fqdn", "java.util.List"));
        assertThat(neither.path("error").asText()).contains("exactly one")
                .as("message: %s", neither.path("error").asText());

        JsonNode both = callTool("introspect", Map.of(
                "coordinate", "demo:widget:1.0.0", "jdkVersion", 25, "fqdn", "java.util.List"));
        assertThat(both.path("error").asText()).contains("exactly one");

        JsonNode unsupported = callTool("introspect", Map.of("jdkVersion", 9, "fqdn", "java.util.List"));
        assertThat(unsupported.path("error").asText()).contains("Unsupported jdkVersion 9");
    }

    private static List<String> names(JsonNode array) {
        List<String> result = new ArrayList<>();
        array.forEach(node -> result.add(node.path("name").asText()));
        return result;
    }
}
