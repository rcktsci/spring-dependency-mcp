package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springdependencymcpserver.analysis.BytecodeAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.analysis.BytecodeDisassembler;
import se.rocketscien.mcp.springdependencymcpserver.testsupport.FixtureRepository;

class BytecodeDisassemblerTest {

    private final BytecodeAnalyzer analyzer = new BytecodeAnalyzer();

    @Test
    void disassemblesAMethodBodyWithResolvedReferences() throws IOException {
        String code = squash(disassemble("print"));

        assertThat(code).contains("invokevirtual demo/Widget.render:(Ljava/lang/String;)Ljava/lang/String;");
        assertThat(code).contains("invokevirtual java/io/PrintStream.println:(Ljava/lang/String;)V");
        assertThat(code).contains("ireturn");
        assertThat(code).contains("0:");
    }

    @Test
    void printsTheExceptionTable() throws IOException {
        String code = squash(disassemble("parse"));

        assertThat(code).contains("Exception table:");
        assertThat(code).contains("java.lang.NumberFormatException");
        assertThat(code).contains("invokestatic java/lang/Integer.parseInt:(Ljava/lang/String;)I");
    }

    private static String squash(String text) {
        return text.replaceAll("[ \\t]+", " ");
    }

    private String disassemble(String methodName) throws IOException {
        ClassModel model = analyzer.parse(
                Files.readAllBytes(FixtureRepository.classes().resolve("demo/Widget.class")));
        MethodModel method = model.methods().stream()
                .filter(candidate -> candidate.methodName().stringValue().equals(methodName))
                .findFirst()
                .orElseThrow();
        return BytecodeDisassembler.disassemble(method);
    }
}
