package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodMatch;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodResult;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactCoordinate;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactJar;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactResolver;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Answers the two questions of the MCP server by combining artifact resolution with the source and
 * bytecode analyzers. Sources win when they exist and are returned as Java source text; bytecode is
 * the labeled fallback.
 */
@Service
public class DependencyIntrospector {

    private final ArtifactResolver resolver;
    private final SourceAnalyzer sourceAnalyzer;
    private final BytecodeAnalyzer bytecodeAnalyzer;
    private final DependencyProperties properties;

    public DependencyIntrospector(ArtifactResolver resolver, SourceAnalyzer sourceAnalyzer,
                                  BytecodeAnalyzer bytecodeAnalyzer, DependencyProperties properties) {
        this.resolver = resolver;
        this.sourceAnalyzer = sourceAnalyzer;
        this.bytecodeAnalyzer = bytecodeAnalyzer;
        this.properties = properties;
    }

    public String introspect(ArtifactCoordinate coordinate, String fqdn) {
        return introspect(coordinate, fqdn, false, false);
    }

    public String introspect(ArtifactCoordinate coordinate, String fqdn,
                             boolean includeMethodBodies, boolean expandNestedTypes) {
        Path binaryJar = resolver.resolveJar(coordinate);
        Path sourcesJar = resolver.resolveSources(coordinate);
        try (ArtifactJar binary = ArtifactJar.open(binaryJar, properties.limits());
             ArtifactJar sources = sourcesJar == null ? null : ArtifactJar.open(sourcesJar, properties.limits())) {

            String binaryName = findBinaryName(binary, fqdn);
            List<String> warnings = new ArrayList<>();

            if (sources != null) {
                String sourceEntry = TypeNames.sourceEntryName(binaryName);
                String source = sources.readText(sourceEntry);
                if (source == null) {
                    warnings.add("The sources jar has no " + sourceEntry
                            + " - binary and sources versions may differ; showing bytecode");
                } else {
                    Optional<String> rendered = sourceAnalyzer.renderType(
                            source, binaryName, includeMethodBodies, expandNestedTypes);
                    if (rendered.isPresent()) {
                        return JavaTextRenderer.withWarnings(rendered.get(), warnings);
                    }
                    warnings.add("Cannot parse " + sourceEntry + "; showing bytecode");
                }
            } else {
                warnings.add("No sources jar is published; showing bytecode metadata (no javadoc)");
            }

            if (includeMethodBodies) {
                warnings.add("Method bodies are unavailable without sources");
            }
            if (expandNestedTypes) {
                warnings.add("Nested types cannot be expanded without sources");
            }
            byte[] classBytes = binary.readBytes(TypeNames.classEntryName(binaryName));
            if (classBytes == null) {
                throw new ArtifactException("Class '" + fqdn + "' is in the sources jar but not in the binary jar of "
                        + coordinate + " - versions differ");
            }
            TypeInfo info = bytecodeAnalyzer.describe(coordinate.toString(), fqdn, classBytes);
            return JavaTextRenderer.renderBytecodeType(info, "bytecode", warnings);
        } catch (IOException e) {
            throw new ArtifactException("Cannot read artifact " + coordinate + ": " + e.getMessage(), e);
        }
    }

    public String introspectMethod(ArtifactCoordinate coordinate, String fqdn, String method, boolean bytecode) {
        return JavaTextRenderer.renderMethods(methodResult(coordinate, fqdn, method, bytecode), bytecode);
    }

    private MethodResult methodResult(ArtifactCoordinate coordinate, String fqdn, String method, boolean bytecode) {
        String methodName = MethodSignatures.methodName(method);
        List<String> parameterTypes = MethodSignatures.parameterTypes(method);

        Path binaryJar = resolver.resolveJar(coordinate);
        Path sourcesJar = resolver.resolveSources(coordinate);
        try (ArtifactJar binary = ArtifactJar.open(binaryJar, properties.limits());
             ArtifactJar sources = sourcesJar == null ? null : ArtifactJar.open(sourcesJar, properties.limits())) {

            String binaryName = findBinaryName(binary, fqdn);
            String simpleClassName = TypeNames.nestedChain(binaryName).getLast();
            List<String> warnings = new ArrayList<>();
            List<MethodMatch> matches = new ArrayList<>();

            if (sources != null) {
                String source = sources.readText(TypeNames.sourceEntryName(binaryName));
                if (source != null) {
                    for (SourceAnalyzer.SourceMethod sourceMethod : sourceAnalyzer.methods(
                            binaryName, source, methodName, parameterTypes, properties.limits())) {
                        matches.add(new MethodMatch(
                                sourceMethod.member().signature(),
                                null,
                                sourceMethod.member().modifiers(),
                                null,
                                sourceMethod.member().exceptions(),
                                sourceMethod.source(),
                                null));
                    }
                }
            }

            boolean needBytecode = bytecode || matches.isEmpty();
            if (needBytecode) {
                byte[] classBytes = binary.readBytes(TypeNames.classEntryName(binaryName));
                if (classBytes == null) {
                    throw new ArtifactException("Class '" + fqdn + "' is not in the binary jar of " + coordinate);
                }
                var model = bytecodeAnalyzer.parse(classBytes);
                List<BytecodeAnalyzer.BytecodeMethod> bytecodeMethods = bytecodeAnalyzer.methods(
                                model, methodName, simpleClassName).stream()
                        .filter(candidate -> MethodSignatures.matchesParameters(candidate.member().descriptor(), parameterTypes))
                        .map(candidate -> new BytecodeAnalyzer.BytecodeMethod(candidate.member(),
                                Texts.truncate(candidate.bytecode(), properties.limits().maxSourceChars())))
                        .toList();

                if (matches.isEmpty()) {
                    for (BytecodeAnalyzer.BytecodeMethod bytecodeMethod : bytecodeMethods) {
                        matches.add(new MethodMatch(
                                bytecodeMethod.member().signature(),
                                bytecodeMethod.member().descriptor(),
                                bytecodeMethod.member().modifiers(),
                                null,
                                bytecodeMethod.member().exceptions(),
                                null,
                                bytecode ? bytecodeMethod.bytecode() : null));
                    }
                    if (matches.isEmpty()) {
                        warnings.add("No method named '" + methodName + "' in " + binaryName
                                + ". Available methods: " + MethodSignatures.availableMethodNames(model));
                    }
                } else if (bytecode) {
                    MethodSignatures.pairBytecode(matches, bytecodeMethods);
                    warnings.add("Bytecode overloads were paired with source overloads by parameter count");
                }
            }

            String origin = matches.stream()
                    .map(match -> match.source() != null ? "sources" : "bytecode")
                    .distinct()
                    .collect(Collectors.joining("+"));
            return new MethodResult(
                    coordinate.toString(),
                    null,
                    fqdn,
                    binaryName,
                    method,
                    origin.isEmpty() ? "none" : origin,
                    matches,
                    warnings,
                    false);
        } catch (IOException e) {
            throw new ArtifactException("Cannot read artifact " + coordinate + ": " + e.getMessage(), e);
        }
    }

    private static String findBinaryName(ArtifactJar binary, String fqdn) {
        for (String candidate : TypeNames.candidates(fqdn)) {
            if (binary.contains(TypeNames.classEntryName(candidate))) {
                return candidate;
            }
        }
        throw new ArtifactException("Class '" + fqdn + "' not found in the artifact. Check the coordinate and the "
                + "fully qualified name - nested classes are addressed as Outer$Inner or Outer.Inner.");
    }
}
