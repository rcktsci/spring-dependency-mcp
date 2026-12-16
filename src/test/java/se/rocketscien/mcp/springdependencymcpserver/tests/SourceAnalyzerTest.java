package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import se.rocketscien.mcp.springdependencymcpserver.analysis.SourceAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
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
    void describesATypeFromSource() {
        TypeInfo info = analyzer.describe("demo:widget:1.0.0", "demo.Widget", "demo.Widget",
                                          FixtureRepository.WIDGET_SOURCE, limits).orElseThrow();

        assertThat(info.origin()).isEqualTo("sources");
        assertThat(info.kind()).isEqualTo("class");
        assertThat(info.declaration()).isEqualTo("public class Widget<T extends Comparable<T>>");
        assertThat(info.javadoc()).contains("A widget used by the tests");
        assertThat(info.imports()).containsExactly("java.util.List", "java.util.Map");
        assertThat(info.fields()).extracting(member -> member.name())
                .containsExactly("name", "uses", "tags");
        assertThat(info.constructors()).hasSize(2);
        assertThat(info.constructors().get(1).javadoc()).contains("Creates a named widget");
        assertThat(info.methods()).extracting(member -> member.signature())
                .contains("public String render(String prefix)", "public String render()");
        assertThat(info.innerClasses()).extracting(inner -> inner.name())
                .containsExactly("Helper", "Mode");
        assertThat(info.innerClasses()).extracting(inner -> inner.fqdn())
                .containsExactly("demo.Widget$Helper", "demo.Widget$Mode");
        assertThat(info.methods()).extracting(member -> member.name()).doesNotContain("twice");
    }

    @Test
    void describesANestedTypeOnlyWhenAsked() {
        TypeInfo info = analyzer.describe("demo:widget:1.0.0", "demo.Widget$Helper", "demo.Widget$Helper",
                                          FixtureRepository.WIDGET_SOURCE, limits).orElseThrow();

        assertThat(info.kind()).isEqualTo("class");
        assertThat(info.methods()).extracting(member -> member.name()).containsExactly("twice");
    }

    @Test
    void findsEveryOverloadWithItsSource() {
        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "render", List.of(), limits);

        assertThat(methods).hasSize(2);
        assertThat(methods.get(0).source()).contains("return prefix + name.repeat(uses);");
        assertThat(methods.get(0).member().javadoc()).contains("Renders the widget");
        assertThat(methods.get(1).source()).contains("return render(\"\");");
    }

    @Test
    void narrowsOverloadsByParameterTypes() {
        var methods = analyzer.methods("demo.Widget", FixtureRepository.WIDGET_SOURCE, "render",
                                       List.of("java.lang.String"), limits);

        assertThat(methods).hasSize(1);
        assertThat(methods.getFirst().member().signature()).contains("render(String prefix)");
    }

    @Test
    void unknownNestedTypeGivesNothing() {
        assertThat(analyzer.describe("demo:widget:1.0.0", "demo.Widget$Nope", "demo.Widget$Nope",
                                     FixtureRepository.WIDGET_SOURCE, limits)).isEmpty();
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
}
