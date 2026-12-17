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
    void introspectsTheRunningJdkAsJavaSource() {
        String text = callToolText("introspect", Map.of("jdkVersion", 25, "fqdn", "java.util.List"));

        assertThat(text).startsWith("package java.util;");
        assertThat(text).contains("/**");
        assertThat(text).contains("public interface List<E> extends SequencedCollection<E> {");
        assertThat(text).contains("int size();");
        assertThat(text).contains("default void sort(Comparator<? super E> c);");
        assertThat(text).doesNotContain("return (List<E>)", "return new ImmutableCollections", "return ImmutableCollections");
    }

    @Test
    void prefersPreloadedJdkSourceArchives() {
        String text = callToolText("introspect", Map.of("jdkVersion", 21, "fqdn", "java.util.List"));

        assertThat(text).startsWith("package java.util;");
        assertThat(text).contains("/** Preloaded JDK 21 List fixture. */");
        assertThat(text).contains("public interface List<E> {");
        assertThat(text).contains("int size();");
    }

    @Test
    void downloadsOneSourceFileForANonRunningJdk() {
        String text = callToolText("introspect", Map.of("jdkVersion", 11, "fqdn", "java.util.List"));

        assertThat(text).startsWith("package java.util;");
        assertThat(text).contains("/** Downloaded JDK 11 List fixture. */");
        assertThat(text).contains("int size();");
    }

    @Test
    void fallsBackToJdkApiSignatureStubsWhenNoSourceIsAvailable() {
        String text = callToolText("introspect", Map.of("jdkVersion", 8, "fqdn", "java.util.List"));

        assertThat(text).startsWith("// origin: signatures, javadoc/annotations omitted");
        assertThat(text).contains("// warning: Showing JDK 8 API signatures");
        assertThat(text).contains("package java.util;");
        assertThat(text).contains("interface List");
        assertThat(text).contains("int size();");
        assertThat(text).doesNotContain(" of(");
    }

    @Test
    void knowsWhichClassesBelongToWhichJdkVersion() {
        String present = callToolText("introspect", Map.of("jdkVersion", 17, "fqdn", "java.lang.Record"));
        assertThat(present).startsWith("// origin: signatures, javadoc/annotations omitted");
        assertThat(present).contains("class Record");

        JsonNode absent = callTool("introspect", Map.of("jdkVersion", 11, "fqdn", "java.lang.Record"));
        assertThat(absent.path("error").asText()).contains("not part of the JDK 11 API");
    }

    @Test
    void introspectMethodReturnsSourceAndBytecodeForTheRunningJdk() {
        String text = callToolText("introspect_method", Map.of(
                "jdkVersion", 25, "fqdn", "java.util.List", "method", "of", "bytecode", true));

        assertThat(text).contains("static <E> List<E> of(");
        assertThat(text).contains("// bytecode:");
        assertThat(text).contains("// descriptor:");
        assertThat(text.split("// bytecode:", -1).length - 1).isGreaterThan(5);
    }

    @Test
    void matchesGenericParametersByErasureInSourceMethods() {
        String text = callToolText("introspect_method", Map.of(
                "jdkVersion", 25, "fqdn", "java.util.List", "method", "of(java.lang.Object)"));

        assertThat(text).contains("static <E> List<E> of(E e1)");
        assertThat(text).doesNotContain("// origin: signatures");
    }

    @Test
    void introspectMethodForAnotherJdkHasNoBytecode() {
        String text = callToolText("introspect_method", Map.of(
                "jdkVersion", 8, "fqdn", "java.util.List", "method", "size", "bytecode", true));

        assertThat(text).startsWith("// origin: signatures, javadoc/annotations omitted");
        assertThat(text).contains("// warning: Bytecode is only available for the running JDK");
        assertThat(text).contains("int size();");
        assertThat(text).doesNotContain("// bytecode:");
    }

    @Test
    void exposesJdkVersionAsNumericEnumInEveryToolSchema() {
        JsonNode tools = listTools();

        assertThat(tools.size()).isEqualTo(2);
        for (JsonNode tool : tools) {
            JsonNode jdkVersion = tool.path("inputSchema").path("properties").path("jdkVersion");
            assertThat(jdkVersion.path("type").asText()).as(tool.path("name").asText()).isEqualTo("integer");
            List<Integer> values = new ArrayList<>();
            jdkVersion.path("enum").forEach(value -> values.add(value.asInt()));
            assertThat(values).as(tool.path("name").asText()).containsExactly(8, 11, 17, 21, 25);
        }
    }

    @Test
    void includeMethodBodiesAndExpandNestedTypesReturnFullSourceInOneCall() {
        String full = callToolText("introspect", Map.of(
                "jdkVersion", 25, "fqdn", "java.util.List",
                "includeMethodBodies", true, "expandNestedTypes", true));
        assertThat(full).contains("return (List<E>) ImmutableCollections.EMPTY_LIST;");
        assertThat(full).contains("static <E> List<E> of(E e1) {");
        assertThat(full).doesNotContain("- call introspect");

        String fixture = callToolText("introspect", Map.of(
                "jdkVersion", 11, "fqdn", "java.util.List",
                "includeMethodBodies", true, "expandNestedTypes", true));
        assertThat(fixture).isEqualTo(se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository.JDK_LIST_11_SOURCE);
    }

    @Test
    void metadataFallbackWarnsWhenBodiesOrNestedTypesAreRequested() {
        String text = callToolText("introspect", Map.of(
                "jdkVersion", 8, "fqdn", "java.util.List",
                "includeMethodBodies", true, "expandNestedTypes", true));

        assertThat(text).startsWith("// origin: signatures, javadoc/annotations omitted");
        assertThat(text).contains("// warning: Method bodies are unavailable without sources");
        assertThat(text).contains("// warning: Nested types cannot be expanded without sources");
    }

    @Test
    void exposesIntrospectOptionsInTheToolSchema() {
        JsonNode introspect = null;
        for (JsonNode tool : listTools()) {
            if (tool.path("name").asText().equals("introspect")) {
                introspect = tool;
            }
        }
        JsonNode properties = introspect.path("inputSchema").path("properties");
        assertThat(properties.has("includeMethodBodies")).isTrue();
        assertThat(properties.has("expandNestedTypes")).isTrue();
        assertThat(properties.path("includeMethodBodies").path("type").asText()).isEqualTo("boolean");
        assertThat(properties.path("expandNestedTypes").path("type").asText()).isEqualTo("boolean");
    }

    @Test
    void requiresExactlyOneOfCoordinateAndJdkVersion() {
        JsonNode neither = callTool("introspect", Map.of("fqdn", "java.util.List"));
        assertThat(neither.path("error").asText()).contains("exactly one");

        JsonNode both = callTool("introspect", Map.of(
                "coordinate", "demo:widget:1.0.0", "jdkVersion", 25, "fqdn", "java.util.List"));
        assertThat(both.path("error").asText()).contains("exactly one");
    }
}
