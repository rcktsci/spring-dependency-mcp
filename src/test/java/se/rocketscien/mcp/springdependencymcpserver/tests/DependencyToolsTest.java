package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import se.rocketscien.mcp.springdependencymcpserver.BaseApplicationTest;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.tools.ResponseLimiter;

class DependencyToolsTest extends BaseApplicationTest {

    @Autowired
    private ResponseLimiter limiter;

    @Test
    void introspectsATypeFromTheSourcesJar() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget"));

        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("kind").asText()).isEqualTo("class");
        assertThat(answer.path("declaration").asText()).contains("class Widget");
        assertThat(answer.path("javadoc").asText()).contains("A widget used by the tests");
        assertThat(names(answer.path("methods"))).contains("render", "print");
        assertThat(names(answer.path("innerClasses"))).containsExactly("Helper", "Mode");
        assertThat(names(answer.path("methods"))).doesNotContain("twice");
    }

    @Test
    void introspectsANestedTypeOnlyWhenAsked() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget.Helper"));

        assertThat(answer.path("className").asText()).isEqualTo("demo.Widget$Helper");
        assertThat(names(answer.path("methods"))).containsExactly("twice");
    }

    @Test
    void introspectsARecord() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Point"));

        assertThat(answer.path("kind").asText()).isEqualTo("record");
        assertThat(answer.path("declaration").asText()).startsWith("public record Point(int x, int y)");
    }

    @Test
    void fallsBackToBytecodeAndSaysSo() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget"));

        assertThat(answer.path("origin").asText()).isEqualTo("bytecode");
        assertThat(answer.path("warnings").toString()).contains("No sources jar");
        assertThat(answer.path("javadoc").isNull() || answer.path("javadoc").isMissingNode()).isTrue();
    }

    @Test
    void introspectMethodReturnsEveryOverloadWithItsSource() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "method", "render"));

        assertThat(answer.path("origin").asText()).isEqualTo("sources");
        assertThat(answer.path("matches")).hasSize(2);
        assertThat(answer.path("matches").path(0).path("source").asText())
                .contains("return prefix + name.repeat(uses);");
        assertThat(answer.path("matches").path(0).path("javadoc").asText()).contains("Renders the widget");
    }

    @Test
    void introspectMethodReturnsRawBytecodeOnRequest() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "print", "bytecode", true));

        String bytecode = answer.path("matches").path(0).path("bytecode").asText().replaceAll("[ \\t]+", " ");
        assertThat(bytecode).contains("invokevirtual java/io/PrintStream.println:(Ljava/lang/String;)V");
        assertThat(bytecode).contains("ireturn");
    }

    @Test
    void introspectMethodNarrowsOverloadsBySignature() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "render(java.lang.String)"));

        assertThat(answer.path("matches")).hasSize(1);
    }

    @Test
    void introspectMethodMatchesGenericParameterTypes() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "lookup(java.util.Map<java.lang.String, java.lang.Integer>)"));

        assertThat(answer.path("matches")).hasSize(1);
        assertThat(answer.path("matches").path(0).path("source").asText()).contains("mapping.get(name)");
    }

    @Test
    void introspectMethodWithoutSourcesStillListsOverloads() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget",
                                          "method", "render", "bytecode", true));

        assertThat(answer.path("origin").asText()).isEqualTo("bytecode");
        assertThat(answer.path("matches")).hasSize(2);
        assertThat(answer.path("matches").path(0).path("bytecode").asText()).isNotEmpty();
    }

    @Test
    void unknownMethodListsWhatExists() {
        JsonNode answer = callTool("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "method", "nope"));

        assertThat(answer.path("matches")).isEmpty();
        assertThat(answer.path("warnings").toString()).contains("Available methods").contains("render");
    }

    @Test
    void invalidCoordinateIsAStructuredError() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "not-a-coordinate", "fqdn", "demo.Widget"));

        assertThat(answer.path("error").asText()).contains("groupId:artifactId:version");
    }

    @Test
    void unknownClassIsAStructuredError() {
        JsonNode answer = callTool("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Nope"));

        assertThat(answer.path("error").asText()).contains("not found");
    }

    @Test
    @SneakyThrows
    void limiterKeepsLargeAnswersUnderTheLimit() {
        List<MemberInfo> methods = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            methods.add(new MemberInfo("m" + i, "void m" + i + "()", "()V", "public", "x".repeat(2000),
                                       List.of(), null));
        }
        TypeInfo huge = new TypeInfo("demo:widget:1.0.0", null, "demo.Widget", "demo.Widget", "sources", "class",
                                     "public class Widget", null, "doc", List.of(),
                                     List.of(), List.of(), methods, List.of(), List.of(), false);

        TypeInfo fitted = limiter.fit(huge);

        assertThat(fitted.truncated()).isTrue();
        assertThat(fitted.methods()).hasSizeLessThan(400);
        assertThat(objectMapper.writeValueAsString(fitted).length()).isLessThanOrEqualTo(262144);
    }

    private static List<String> names(JsonNode array) {
        List<String> result = new ArrayList<>();
        array.forEach(node -> result.add(node.path("name").asText()));
        return result;
    }
}
