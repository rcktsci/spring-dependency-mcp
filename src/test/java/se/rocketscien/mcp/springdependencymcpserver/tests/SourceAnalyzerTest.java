package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import se.rocketscien.mcp.springdependencymcpserver.analysis.SourceAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;
import se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository;

class SourceAnalyzerTest {

    private final SourceAnalyzer analyzer = new SourceAnalyzer();
    private final DependencyProperties.Limits limits = new DependencyProperties.Limits(
            DataSize.ofMegabytes(8),
            DataSize.ofMegabytes(8),
            DataSize.ofMegabytes(64),
            100_000,
            10_000,
            1_000,
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));

    @Test
    void rendersClassSourceWithoutMethodBodiesAndWithShortenedNestedTypes() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget").orElseThrow();

        assertThat(text).startsWith("package demo;");
        assertThat(text).contains("import java.util.List;", "import java.util.Map;");
        assertThat(text).contains("/**\n * A widget used by the tests.");
        assertThat(text).contains("public class Widget<T extends Comparable<T>> {");
        assertThat(text).contains("private final String name;");
        assertThat(text).contains("protected int uses;");
        assertThat(text).contains("private final List<String> tags = List.of();");
        assertThat(text).contains("public Widget(String name);");
        assertThat(text).contains("public Widget(String name, int uses);");
        assertThat(text).contains("public String render(String prefix);");
        assertThat(text).contains("public String render();");
        assertThat(text).contains("public int count(List<String> values);");
        assertThat(text).contains("public Integer lookup(Map<String, Integer> mapping);");
        assertThat(text).contains("public static final class Helper { /* demo.Widget$Helper - call introspect */ }");
        assertThat(text).contains("public enum Mode { /* demo.Widget$Mode - call introspect */ }");
        assertThat(text).contains("Renders the widget.");
        assertThat(text).doesNotContain("this.name = name;", "name.repeat(uses)", "System.out.println",
                                        "Integer.parseInt", "values.size() + uses", "mapping.get(name)",
                                        "int twice(int value)");
    }

    @Test
    void rendersNestedTypeAsSourceWhenRequested() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget$Helper").orElseThrow();

        assertThat(text).contains("package demo;");
        assertThat(text).contains("/** A nested helper. */");
        assertThat(text).contains("public static final class Helper {");
        assertThat(text).contains("public int twice(int value);");
        assertThat(text).doesNotContain("value * 2");
    }

    @Test
    void rendersRecordSource() {
        String text = analyzer.renderType(FixtureRepository.POINT_SOURCE, "demo.Point").orElseThrow();

        assertThat(text).contains("package demo;");
        assertThat(text).contains("/** A point in a plane. */");
        assertThat(text).contains("public record Point(int x, int y) {");
        assertThat(text).contains("public Point plus(Point other);");
        assertThat(text).doesNotContain("x + other.x()");
    }

    @Test
    void keepsAnnotationsAndJavadocOnMembers() {
        String source = """
                package demo;

                /** Type doc. */
                @Deprecated
                public class Annotated {

                    /** Field doc. */
                    @Deprecated
                    private int value;

                    /** Method doc. */
                    @Override
                    @SuppressWarnings("unused")
                    public String toString() {
                        return "x";
                    }
                }
                """;

        String text = analyzer.renderType(source, "demo.Annotated").orElseThrow();

        assertThat(text).contains("/** Type doc. */\n@Deprecated\npublic class Annotated {");
        assertThat(text).contains("/** Field doc. */\n    @Deprecated\n    private int value;");
        assertThat(text).contains("/** Method doc. */\n    @Override\n    @SuppressWarnings(\"unused\")\n    public String toString();");
        assertThat(text).doesNotContain("return \"x\"");
    }

    @Test
    void returnsExactSourceOfEveryOverloadWithItsJavadoc() {
        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "render", List.of(), limits);

        assertThat(methods).hasSize(2);
        assertThat(methods.get(0).source()).contains("Renders the widget.", "@return the rendered text")
                .contains("return prefix + name.repeat(uses);");
        assertThat(methods.get(1).source()).contains("/** Renders without a prefix. */")
                .contains("return render(\"\");");
    }

    @Test
    void narrowsOverloadsByParameterTypes() {
        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "render",
                                       List.of("java.lang.String"), limits);

        assertThat(methods).hasSize(1);
        assertThat(methods.getFirst().source()).contains("render(String prefix)");
    }

    @Test
    void matchesGenericParameterTypes() {
        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "lookup",
                                       List.of("java.util.Map<java.lang.String, java.lang.Integer>"), limits);

        assertThat(methods).hasSize(1);
        assertThat(methods.getFirst().source()).contains("mapping.get(name)");
    }

    @Test
    void truncatesSourceBodiesAtTheConfiguredLimit() {
        DependencyProperties.Limits small = new DependencyProperties.Limits(
                DataSize.ofMegabytes(8), DataSize.ofMegabytes(8), DataSize.ofMegabytes(64),
                100_000, 30, 1_000, Duration.ofSeconds(5), Duration.ofSeconds(5));

        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "render", List.of(), small);

        assertThat(methods.get(0).source()).contains("[truncated");
        assertThat(methods.get(0).source().length()).isLessThan(100);
    }

    @Test
    void unknownNestedTypeGivesNothing() {
        assertThat(analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget$Nope")).isEmpty();
    }

    @Test
    void bothFlagsTrueForTopLevelTypeReturnTheFileVerbatim() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget", true, true).orElseThrow();

        assertThat(text).isEqualTo(FixtureRepository.WIDGET_SOURCE);
    }

    @Test
    void bothFlagsTrueForTopLevelTypeSkipParsing() {
        String unparsable = "package demo;\npublic class Broken { this is not java }\n";

        assertThat(analyzer.renderType(unparsable, "demo.Broken", true, true)).contains(unparsable);
    }

    @Test
    void includeMethodBodiesKeepsBodiesButShortensNestedTypes() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget", true, false).orElseThrow();

        assertThat(text).contains("this.name = name;");
        assertThat(text).contains("return prefix + name.repeat(uses);");
        assertThat(text).contains("public static final class Helper { /* demo.Widget$Helper - call introspect */ }");
        assertThat(text).doesNotContain("int twice(int value)");
    }

    @Test
    void expandNestedTypesExpandsNestedTypesButCutsBodies() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget", false, true).orElseThrow();

        assertThat(text).contains("public int twice(int value);");
        assertThat(text).doesNotContain("value * 2");
        assertThat(text).contains("public enum Mode {");
        assertThat(text).contains("ON,");
        assertThat(text).contains("public String render(String prefix);");
        assertThat(text).doesNotContain("return prefix + name.repeat(uses);");
    }

    @Test
    void nestedTargetWithBothFlagsIsExtractedNotReturnedAsWholeOuterFile() {
        String text = analyzer.renderType(FixtureRepository.WIDGET_SOURCE, "demo.Widget$Helper", true, true)
                .orElseThrow();

        assertThat(text).contains("package demo;");
        assertThat(text).contains("public int twice(int value) {");
        assertThat(text).contains("return value * 2;");
        assertThat(text).doesNotContain("class Widget");
    }
}
