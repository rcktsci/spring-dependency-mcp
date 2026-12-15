package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.spi.ToolProvider;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springdependencymcpserver.analysis.BytecodeAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository;

class BytecodeAnalyzerTest {

    private final BytecodeAnalyzer analyzer = new BytecodeAnalyzer();

    @Test
    void describesAClassFile() throws IOException {
        TypeInfo info = analyzer.describe("demo:widget:1.0.0", "demo.Widget",
                                          Files.readAllBytes(FixtureRepository.classes().resolve("demo/Widget.class")));

        assertThat(info.origin()).isEqualTo("bytecode");
        assertThat(info.kind()).isEqualTo("class");
        assertThat(info.className()).isEqualTo("demo.Widget");
        assertThat(info.declaration()).isEqualTo("public class Widget");
        assertThat(info.javadoc()).isNull();
        assertThat(info.imports()).isEmpty();
        assertThat(info.fields()).extracting(MemberInfo::name).containsExactlyInAnyOrder("name", "uses", "tags");
        assertThat(info.constructors()).hasSize(2);
        assertThat(info.methods()).extracting(MemberInfo::name)
                .contains("render", "print", "parse");
        assertThat(info.innerClasses()).extracting(inner -> inner.name())
                .containsExactlyInAnyOrder("Helper", "Mode");
        assertThat(info.innerClasses()).extracting(inner -> inner.fqdn())
                .containsExactlyInAnyOrder("demo.Widget$Helper", "demo.Widget$Mode");
        assertThat(info.methods()).extracting(MemberInfo::name).doesNotContain("twice");
    }

    @Test
    void describesARecord() throws IOException {
        TypeInfo info = analyzer.describe("demo:widget:1.0.0", "demo.Point",
                                          Files.readAllBytes(FixtureRepository.classes().resolve("demo/Point.class")));

        assertThat(info.kind()).isEqualTo("record");
        assertThat(info.declaration()).startsWith("public record Point(int x, int y)");
    }

    /** External check: every descriptor javap prints must be one we extracted too. */
    @Test
    void agreesWithJavapOnEveryDescriptor() throws IOException {
        TypeInfo info = analyzer.describe("demo:widget:1.0.0", "demo.Widget",
                                          Files.readAllBytes(FixtureRepository.classes().resolve("demo/Widget.class")));

        List<String> ours = new ArrayList<>();
        info.fields().forEach(member -> ours.add(member.descriptor()));
        info.constructors().forEach(member -> ours.add(member.descriptor()));
        info.methods().forEach(member -> ours.add(member.descriptor()));

        List<String> javap = javapDescriptors("demo.Widget");
        assertThat(ours).containsAll(javap);
    }

    private static List<String> javapDescriptors(String className) {
        ToolProvider javap = ToolProvider.findFirst("javap")
                .orElseThrow(() -> new IllegalStateException("javap is not available"));
        StringWriter out = new StringWriter();
        int exit = javap.run(new PrintWriter(out), new PrintWriter(new StringWriter()),
                             "-p", "-s", "-classpath", FixtureRepository.classes().toString(), className);
        assertThat(exit).isZero();
        return out.toString().lines()
                .map(String::trim)
                .filter(line -> line.startsWith("descriptor: "))
                .map(line -> line.substring("descriptor: ".length()))
                .toList();
    }
}
