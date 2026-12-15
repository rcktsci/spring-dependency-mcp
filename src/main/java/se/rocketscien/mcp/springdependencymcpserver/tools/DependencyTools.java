package se.rocketscien.mcp.springdependencymcpserver.tools;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import se.rocketscien.mcp.springdependencymcpserver.analysis.DependencyIntrospector;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactCoordinate;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;

/** The MCP tool surface: two read-only questions about one artifact. */
@Service
@RequiredArgsConstructor
public class DependencyTools {

    private final DependencyIntrospector introspector;
    private final ResponseLimiter limiter;

    @Tool(
            name = "introspect",
            description = "Inspects one type of a Java/Kotlin library by Maven coordinate, without adding it to a "
                    + "project. Returns the declaration, javadoc, imports, fields, constructors, methods and the "
                    + "names of nested types. Nested types are only listed, not introspected - call introspect again "
                    + "with the nested FQDN when you need their details. Method bodies are omitted. Uses the sources "
                    + "jar when available and falls back to class-file metadata otherwise. The artifact is resolved "
                    + "from the mounted local Maven repository first, then downloaded from Maven Central - one "
                    + "artifact at a time, no transitive dependencies."
    )
    public Object introspect(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version") String coordinate,
            @ToolParam(description = "Fully qualified class name, e.g. com.fasterxml.jackson.databind.ObjectMapper. "
                    + "Nested classes: a.b.Outer.Inner or a.b.Outer$Inner") String fqdn) {
        try {
            return limiter.fit(introspector.introspect(ArtifactCoordinate.parse(coordinate), fqdn));
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }

    @Tool(
            name = "introspect_method",
            description = "Inspects every overload of one method of a type: readable signature, JVM descriptor, "
                    + "modifiers, javadoc and the full source body when a sources jar is available. Set bytecode=true "
                    + "to also get the raw JVM instructions of the method body (opcodes, offsets, resolved symbolic "
                    + "references, exception table). The method may be a plain name (render) or name plus parameter "
                    + "types (render(java.lang.String)) to narrow the overloads. Without a sources jar the JVM "
                    + "metadata is returned and Kotlin/bytecode-only bodies are approximations."
    )
    public Object introspectMethod(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version") String coordinate,
            @ToolParam(description = "Fully qualified class name, e.g. a.b.Outer or a.b.Outer$Inner") String fqdn,
            @ToolParam(description = "Method name, optionally with parameter types: render or render(java.lang.String)") String method,
            @ToolParam(description = "Also return the disassembled JVM instructions of the method body",
                    required = false) Boolean bytecode) {
        try {
            return limiter.fit(introspector.introspectMethod(
                    ArtifactCoordinate.parse(coordinate), fqdn, method, Boolean.TRUE.equals(bytecode)));
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }
}
