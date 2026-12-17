package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import se.rocketscien.mcp.springdependencymcpserver.BaseApplicationTest;
import se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository;
import se.rocketscien.mcp.springdependencymcpserver.tools.ResponseLimiter;

class DependencyToolsTest extends BaseApplicationTest {

    @Autowired
    private ResponseLimiter limiter;

    @Test
    void introspectsATypeAsJavaSource() {
        String text = callToolText("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget"));

        assertThat(text).startsWith("package demo;");
        assertThat(text).contains("import java.util.List;", "import java.util.Map;");
        assertThat(text).contains("/**\n * A widget used by the tests.");
        assertThat(text).contains("public class Widget<T extends Comparable<T>> {");
        assertThat(text).contains("private final String name;");
        assertThat(text).contains("public Widget(String name);");
        assertThat(text).contains("public String render(String prefix);");
        assertThat(text).contains("Renders the widget.");
        assertThat(text).contains("public static final class Helper { /* demo.Widget$Helper - call introspect */ }");
        assertThat(text).contains("public enum Mode { /* demo.Widget$Mode - call introspect */ }");
        assertThat(text).doesNotContain("return prefix + name.repeat(uses);", "int twice(int value)");
    }

    @Test
    void introspectsANestedTypeOnlyWhenAsked() {
        String text = callToolText("introspect",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget.Helper"));

        assertThat(text).contains("/** A nested helper. */");
        assertThat(text).contains("public static final class Helper {");
        assertThat(text).contains("public int twice(int value);");
        assertThat(text).doesNotContain("value * 2");
    }

    @Test
    void introspectsARecord() {
        String text = callToolText("introspect", Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Point"));

        assertThat(text).contains("/** A point in a plane. */");
        assertThat(text).contains("public record Point(int x, int y) {");
        assertThat(text).contains("public Point plus(Point other);");
    }

    @Test
    void labelsBytecodeFallbackForAnArtifactWithoutSources() {
        String text = callToolText("introspect", Map.of("coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget"));

        assertThat(text).startsWith("// origin: bytecode, javadoc/annotations omitted");
        assertThat(text).contains("// warning: No sources jar is published");
        assertThat(text).contains("package demo;");
        assertThat(text).contains("public class Widget {");
        assertThat(text).contains("public java.lang.String render(java.lang.String);");
        assertThat(text).contains("class Helper { /* demo.Widget$Helper - call introspect */ }");
        assertThat(text).doesNotContain("/**");
    }

    @Test
    void introspectMethodReturnsSourceOfEveryOverload() {
        String text = callToolText("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "method", "render"));

        assertThat(text).contains("Renders the widget.");
        assertThat(text).contains("public String render(String prefix) {");
        assertThat(text).contains("return prefix + name.repeat(uses);");
        assertThat(text).contains("public String render() {");
        assertThat(text).contains("return render(\"\");");
    }

    @Test
    void introspectMethodAppendsRawBytecodeOnRequest() {
        String text = callToolText("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "print", "bytecode", true));

        assertThat(text).contains("public int print() {");
        assertThat(text).contains("System.out.println(rendered);");
        assertThat(text).contains("// bytecode: public int print()");
        assertThat(text).contains("// descriptor: ()I");
        assertThat(text).contains("invokevirtual");
        assertThat(text).contains("java/io/PrintStream.println:(Ljava/lang/String;)V");
    }

    @Test
    void introspectMethodNarrowsOverloadsBySignature() {
        String text = callToolText("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "render(java.lang.String)"));

        assertThat(text).contains("public String render(String prefix) {");
        assertThat(text).doesNotContain("public String render() {");
    }

    @Test
    void introspectMethodMatchesGenericParameterTypes() {
        String text = callToolText("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                                          "method", "lookup(java.util.Map<java.lang.String, java.lang.Integer>)"));

        assertThat(text).contains("public Integer lookup(Map<String, Integer> mapping) {");
        assertThat(text).contains("mapping.get(name)");
    }

    @Test
    void introspectMethodWithoutSourcesShowsStubsAndOptionallyBytecode() {
        String stubs = callToolText("introspect_method",
                                    Map.of("coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget",
                                           "method", "render"));

        assertThat(stubs).startsWith("// origin: bytecode, javadoc/annotations omitted");
        assertThat(stubs).contains("public java.lang.String render(java.lang.String);");
        assertThat(stubs).contains("public java.lang.String render();");
        assertThat(stubs).doesNotContain("return prefix");

        String withBytecode = callToolText("introspect_method",
                                           Map.of("coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget",
                                                  "method", "render", "bytecode", true));

        assertThat(withBytecode).contains("// bytecode: public java.lang.String render(java.lang.String)");
        assertThat(withBytecode).contains("// descriptor: (Ljava/lang/String;)Ljava/lang/String;");
        assertThat(withBytecode).contains("invokevirtual");
    }

    @Test
    void unknownMethodListsWhatExists() {
        String text = callToolText("introspect_method",
                                   Map.of("coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "method", "nope"));

        assertThat(text).contains("// warning: No method named 'nope'");
        assertThat(text).contains("Available methods:");
        assertThat(text).contains("render");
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
    void limiterKeepsLargeAnswersUnderTheLimit() {
        String fitted = limiter.fit("x".repeat(300_000));

        assertThat(fitted).contains("[truncated");
        assertThat(fitted.length()).isLessThan(300_000);
    }

    @Test
    void introspectCanIncludeMethodBodiesInTheSameCall() {
        String text = callToolText("introspect", Map.of(
                "coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "includeMethodBodies", true));

        assertThat(text).contains("this.name = name;");
        assertThat(text).contains("return prefix + name.repeat(uses);");
        assertThat(text).contains("public static final class Helper { /* demo.Widget$Helper - call introspect */ }");
        assertThat(text).doesNotContain("int twice(int value)");
    }

    @Test
    void introspectCanExpandNestedTypesInTheSameCall() {
        String text = callToolText("introspect", Map.of(
                "coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget", "expandNestedTypes", true));

        assertThat(text).contains("public int twice(int value);");
        assertThat(text).doesNotContain("value * 2");
        assertThat(text).contains("public enum Mode {");
        assertThat(text).contains("ON,");
        assertThat(text).doesNotContain("return prefix + name.repeat(uses);");
    }

    @Test
    void introspectWithBothFlagsReturnsFullSource() {
        String text = callToolText("introspect", Map.of(
                "coordinate", "demo:widget:1.0.0", "fqdn", "demo.Widget",
                "includeMethodBodies", true, "expandNestedTypes", true));

        assertThat(text).isEqualTo(FixtureRepository.WIDGET_SOURCE);
        assertThat(text).contains("return prefix + name.repeat(uses);");
        assertThat(text).contains("return value * 2;");
        assertThat(text).contains("enum Mode {");
        assertThat(text).doesNotContain("- call introspect");
    }

    @Test
    void bytecodeFallbackWarnsWhenBodiesAreRequested() {
        String text = callToolText("introspect", Map.of(
                "coordinate", "demo:binary-only:1.0.0", "fqdn", "demo.Widget", "includeMethodBodies", true));

        assertThat(text).startsWith("// origin: bytecode, javadoc/annotations omitted");
        assertThat(text).contains("// warning: Method bodies are unavailable without sources");
    }
}
