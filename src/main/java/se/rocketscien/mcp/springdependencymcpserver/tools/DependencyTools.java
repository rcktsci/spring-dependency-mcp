package se.rocketscien.mcp.springdependencymcpserver.tools;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import se.rocketscien.mcp.springdependencymcpserver.analysis.DependencyIntrospector;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactCoordinate;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.jdk.JdkIntrospector;
import se.rocketscien.mcp.springdependencymcpserver.jdk.JdkVersion;

/** The MCP tool surface: two read-only questions about one artifact or one JDK LTS release. */
@Service
@RequiredArgsConstructor
public class DependencyTools {

    private final DependencyIntrospector introspector;
    private final JdkIntrospector jdkIntrospector;
    private final ResponseLimiter limiter;

    @Tool(
            name = "introspect",
            description = "Inspects one type of a Java/Kotlin library by Maven coordinate, or one type of a JDK LTS "
                    + "API by jdkVersion, without adding anything to a project. Returns the declaration, javadoc, "
                    + "imports, fields, constructors, methods and the names of nested types. Nested types are only "
                    + "listed, not introspected - call introspect again with the nested FQDN when you need their "
                    + "details. Method bodies are omitted; use introspect_method for them."
    )
    public Object introspect(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) String coordinate,
            @ToolParam(description = "JDK LTS version: 8, 11, 17, 21 or 25. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) Integer jdkVersion,
            @ToolParam(description = "Fully qualified class name, e.g. a.b.Outer or a.b.Outer$Inner") String fqdn) {
        try {
            return limiter.fit(resolveIntrospect(coordinate, jdkVersion, fqdn));
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }

    @Tool(
            name = "introspect_method",
            description = "Inspects every overload of one method of a type - a library type by Maven coordinate or a "
                    + "JDK LTS type by jdkVersion: readable signature, JVM descriptor, modifiers, javadoc and the "
                    + "source body when available. Set bytecode=true to also get the raw JVM instructions of the "
                    + "method body (running JDK only). The method may be a plain name (render) or name plus parameter "
                    + "types (render(java.lang.String)) to narrow the overloads."
    )
    public Object introspectMethod(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) String coordinate,
            @ToolParam(description = "JDK LTS version: 8, 11, 17, 21 or 25. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) Integer jdkVersion,
            @ToolParam(description = "Fully qualified class name, e.g. a.b.Outer or a.b.Outer$Inner") String fqdn,
            @ToolParam(description = "Method name, optionally with parameter types: render or render(java.lang.String)") String method,
            @ToolParam(description = "Also return the disassembled JVM instructions of the method body",
                    required = false) Boolean bytecode) {
        try {
            requireExactlyOne(coordinate, jdkVersion);
            if (jdkVersion != null) {
                return limiter.fit(jdkIntrospector.introspectMethod(
                        JdkVersion.of(jdkVersion), fqdn, method, Boolean.TRUE.equals(bytecode)));
            }
            return limiter.fit(introspector.introspectMethod(
                    ArtifactCoordinate.parse(coordinate), fqdn, method, Boolean.TRUE.equals(bytecode)));
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }

    private TypeInfo resolveIntrospect(String coordinate, Integer jdkVersion, String fqdn) {
        requireExactlyOne(coordinate, jdkVersion);
        if (jdkVersion != null) {
            return jdkIntrospector.introspect(JdkVersion.of(jdkVersion), fqdn);
        }
        return introspector.introspect(ArtifactCoordinate.parse(coordinate), fqdn);
    }

    private static void requireExactlyOne(String coordinate, Integer jdkVersion) {
        boolean hasCoordinate = coordinate != null && !coordinate.isBlank();
        if (hasCoordinate == (jdkVersion != null)) {
            throw new ArtifactException("Pass exactly one of coordinate (groupId:artifactId:version) or jdkVersion "
                    + "(8, 11, 17, 21, 25)");
        }
    }
}
