package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.io.IOException;
import java.lang.classfile.ClassModel;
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
 * bytecode analyzers. Sources win when they exist; bytecode is the labeled fallback.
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

    public TypeInfo introspect(ArtifactCoordinate coordinate, String fqdn) {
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
                    Optional<TypeInfo> fromSource = sourceAnalyzer.describe(
                            coordinate.toString(), fqdn, binaryName, source, properties.limits());
                    if (fromSource.isPresent()) {
                        return withWarnings(fromSource.get(), warnings);
                    }
                    warnings.add("Cannot parse " + sourceEntry + "; showing bytecode");
                }
            } else {
                warnings.add("No sources jar is published; showing bytecode metadata (no javadoc)");
            }

            byte[] classBytes = binary.readBytes(TypeNames.classEntryName(binaryName));
            if (classBytes == null) {
                throw new ArtifactException("Class '" + fqdn + "' is in the sources jar but not in the binary jar of "
                        + coordinate + " - versions differ");
            }
            return withWarnings(bytecodeAnalyzer.describe(coordinate.toString(), fqdn, classBytes), warnings);
        } catch (IOException e) {
            throw new ArtifactException("Cannot read artifact " + coordinate + ": " + e.getMessage(), e);
        }
    }

    public MethodResult introspectMethod(ArtifactCoordinate coordinate, String fqdn, String method,
                                         boolean bytecode) {
        String methodName = methodName(method);
        List<String> parameterTypes = parameterTypes(method);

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
                                sourceMethod.member().javadoc(),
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
                        .filter(candidate -> matchesParameters(candidate.member().descriptor(), parameterTypes))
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
                                + ". Available methods: " + availableMethodNames(model));
                    }
                } else if (bytecode) {
                    pairBytecode(matches, bytecodeMethods);
                    warnings.add("Bytecode overloads were paired with source overloads by parameter count");
                }
            }

            String origin = matches.stream()
                    .map(match -> match.source() != null ? "sources" : "bytecode")
                    .distinct()
                    .collect(Collectors.joining("+"));
            return new MethodResult(
                    coordinate.toString(),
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

    /** Attaches disassembly to source matches by parameter count; leftover bytecode overloads are appended. */
    private static void pairBytecode(List<MethodMatch> matches,
                                     List<BytecodeAnalyzer.BytecodeMethod> bytecodeMethods) {
        boolean[] used = new boolean[bytecodeMethods.size()];
        for (int i = 0; i < matches.size(); i++) {
            MethodMatch match = matches.get(i);
            int parameterCount = parameterCount(match.signature());
            for (int j = 0; j < bytecodeMethods.size(); j++) {
                if (used[j] || parameterCount(bytecodeMethods.get(j).member().descriptor()) != parameterCount) {
                    continue;
                }
                BytecodeAnalyzer.BytecodeMethod bytecodeMethod = bytecodeMethods.get(j);
                used[j] = true;
                matches.set(i, new MethodMatch(match.signature(),
                                               bytecodeMethod.member().descriptor(),
                                               match.modifiers(),
                                               match.javadoc(),
                                               match.exceptions(),
                                               match.source(),
                                               bytecodeMethod.bytecode()));
                break;
            }
        }
        for (int j = 0; j < bytecodeMethods.size(); j++) {
            if (!used[j]) {
                BytecodeAnalyzer.BytecodeMethod bytecodeMethod = bytecodeMethods.get(j);
                matches.add(new MethodMatch(
                        bytecodeMethod.member().signature(),
                        bytecodeMethod.member().descriptor(),
                        bytecodeMethod.member().modifiers(),
                        null,
                        bytecodeMethod.member().exceptions(),
                        null,
                        bytecodeMethod.bytecode()));
            }
        }
    }

    private static int parameterCount(String descriptorOrSignature) {
        if (descriptorOrSignature == null) {
            return 0;
        }
        if (descriptorOrSignature.startsWith("(")) {
            String inside = descriptorOrSignature.substring(1, descriptorOrSignature.indexOf(')'));
            int count = 0;
            int position = 0;
            while (position < inside.length()) {
                char kind = inside.charAt(position);
                if (kind == 'L') {
                    position = inside.indexOf(';', position) + 1;
                } else if (kind == '[') {
                    position++;
                    while (position < inside.length() && inside.charAt(position) == '[') {
                        position++;
                    }
                    if (inside.charAt(position) == 'L') {
                        position = inside.indexOf(';', position) + 1;
                    } else {
                        position++;
                    }
                } else {
                    position++;
                }
                count++;
            }
            return count;
        }
        int open = descriptorOrSignature.indexOf('(');
        int close = descriptorOrSignature.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return 0;
        }
        String inside = descriptorOrSignature.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return 0;
        }
        int count = 1;
        int depth = 0;
        for (char character : inside.toCharArray()) {
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth--;
            } else if (character == ',' && depth == 0) {
                count++;
            }
        }
        return count;
    }

    private static boolean matchesParameters(String descriptor, List<String> wanted) {
        if (wanted.isEmpty() || descriptor == null) {
            return wanted.isEmpty();
        }
        List<String> actual = BytecodeAnalyzer.parameterTypes(descriptor);
        if (actual.size() != wanted.size()) {
            return false;
        }
        for (int i = 0; i < actual.size(); i++) {
            if (!Texts.simpleTypeName(actual.get(i)).equals(Texts.simpleTypeName(wanted.get(i)))) {
                return false;
            }
        }
        return true;
    }

    private static String availableMethodNames(ClassModel model) {
        return model.methods().stream()
                .map(method -> method.methodName().stringValue())
                .filter(name -> !name.equals("<clinit>"))
                .map(name -> name.equals("<init>") ? "constructor" : name)
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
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

    private static TypeInfo withWarnings(TypeInfo info, List<String> warnings) {
        if (warnings.isEmpty()) {
            return info;
        }
        List<String> all = new ArrayList<>(info.warnings());
        all.addAll(warnings);
        return new TypeInfo(
                info.coordinate(),
                info.fqdn(),
                info.className(),
                info.origin(),
                info.kind(),
                info.declaration(),
                info.genericSignature(),
                info.javadoc(),
                info.imports(),
                info.fields(),
                info.constructors(),
                info.methods(),
                info.innerClasses(),
                all,
                info.truncated());
    }

    static String methodName(String method) {
        if (method == null || method.isBlank()) {
            throw new ArtifactException("method is required: a method name like 'of', or 'of(java.lang.String)'");
        }
        String trimmed = method.trim();
        int parenthesis = trimmed.indexOf('(');
        return parenthesis >= 0 ? trimmed.substring(0, parenthesis).trim() : trimmed;
    }

    static List<String> parameterTypes(String method) {
        int open = method.indexOf('(');
        int close = method.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return List.of();
        }
        String inside = method.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return List.of();
        }
        List<String> types = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inside.length(); i++) {
            char character = inside.charAt(i);
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth--;
            } else if (character == ',' && depth == 0) {
                types.add(inside.substring(start, i).trim());
                start = i + 1;
            }
        }
        types.add(inside.substring(start).trim());
        return types.stream().filter(type -> !type.isEmpty()).toList();
    }
}
