package se.rocketscien.mcp.springdependencymcpserver.tools;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import se.rocketscien.mcp.springdependencymcpserver.analysis.DependencyIntrospector;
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
            description = "Returns the Java source of one type of a Java/Kotlin library by Maven coordinate, or of "
                    + "one type of a JDK LTS API by jdkVersion, without adding anything to a project: package, "
                    + "imports, javadoc, annotations, modifiers, fields, constructors, methods and nested types. "
                    + "By default method and constructor bodies are cut to ';' and nested types are shortened to "
                    + "{ /* fqdn - call introspect */ }; set includeMethodBodies=true and/or expandNestedTypes=true "
                    + "to get them in the same call."
    )
    public Object introspect(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) String coordinate,
            @ToolParam(description = "JDK LTS version: 8, 11, 17, 21 or 25. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) Integer jdkVersion,
            @ToolParam(description = "Fully qualified class name, e.g. a.b.Outer or a.b.Outer$Inner") String fqdn,
            @ToolParam(description = "Keep method and constructor bodies instead of cutting them to ';' (default false)",
                    required = false) Boolean includeMethodBodies,
            @ToolParam(description = "Expand nested types recursively into full source instead of shortening them to a "
                    + "comment (default false)", required = false) Boolean expandNestedTypes) {
        try {
            requireExactlyOne(coordinate, jdkVersion);
            boolean bodies = Boolean.TRUE.equals(includeMethodBodies);
            boolean nested = Boolean.TRUE.equals(expandNestedTypes);
            String text = jdkVersion != null
                    ? jdkIntrospector.introspect(JdkVersion.of(jdkVersion), fqdn, bodies, nested)
                    : introspector.introspect(ArtifactCoordinate.parse(coordinate), fqdn, bodies, nested);
            return limiter.fit(text);
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }

    @Tool(
            name = "introspect_method",
            description = "Returns the Java source of every overload of one method of a type - a library type by "
                    + "Maven coordinate or a JDK LTS type by jdkVersion: javadoc, annotations, signature and body "
                    + "when the source is available. Set bytecode=true to also get the raw JVM instructions and "
                    + "descriptor of the method body (running JDK only). The method may be a plain name (render) or "
                    + "name plus parameter types (render(java.lang.String)) to narrow the overloads."
    )
    public Object introspectMethod(
            @ToolParam(description = "Maven coordinate: groupId:artifactId:version. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) String coordinate,
            @ToolParam(description = "JDK LTS version: 8, 11, 17, 21 or 25. Pass exactly one of coordinate or "
                    + "jdkVersion", required = false) Integer jdkVersion,
            @ToolParam(description = "Fully qualified class name, e.g. a.b.Outer or a.b.Outer$Inner") String fqdn,
            @ToolParam(description = "Method name, optionally with parameter types: render or render(java.lang.String)") String method,
            @ToolParam(description = "Also return the raw JVM instructions and descriptor of the method body",
                    required = false) Boolean bytecode) {
        try {
            requireExactlyOne(coordinate, jdkVersion);
            String text = jdkVersion != null
                    ? jdkIntrospector.introspectMethod(
                            JdkVersion.of(jdkVersion), fqdn, method, Boolean.TRUE.equals(bytecode))
                    : introspector.introspectMethod(
                            ArtifactCoordinate.parse(coordinate), fqdn, method, Boolean.TRUE.equals(bytecode));
            return limiter.fit(text);
        } catch (ArtifactException e) {
            return Map.of("error", e.getMessage());
        }
    }

    private static void requireExactlyOne(String coordinate, Integer jdkVersion) {
        boolean hasCoordinate = coordinate != null && !coordinate.isBlank();
        if (hasCoordinate == (jdkVersion != null)) {
            throw new ArtifactException("Pass exactly one of coordinate (groupId:artifactId:version) or jdkVersion "
                    + "(8, 11, 17, 21, 25)");
        }
    }
}
