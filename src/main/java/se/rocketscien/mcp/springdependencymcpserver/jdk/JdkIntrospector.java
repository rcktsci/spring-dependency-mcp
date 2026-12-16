package se.rocketscien.mcp.springdependencymcpserver.jdk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.BytecodeAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.analysis.MethodSignatures;
import se.rocketscien.mcp.springdependencymcpserver.analysis.SourceAnalyzer;
import se.rocketscien.mcp.springdependencymcpserver.analysis.Texts;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodMatch;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodResult;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Answers both questions about a JDK LTS release: API signatures come from the local ct.sym, source
 * bodies and javadoc from the preloaded or downloaded source of exactly the requested version,
 * and real bytecode only for the JDK the server is running on.
 */
@Service
public class JdkIntrospector {

    private final JdkCatalog catalog;
    private final JdkSourceRepository sourceRepository;
    private final SourceAnalyzer sourceAnalyzer;
    private final BytecodeAnalyzer bytecodeAnalyzer;
    private final DependencyProperties properties;

    public JdkIntrospector(JdkCatalog catalog, JdkSourceRepository sourceRepository,
                           SourceAnalyzer sourceAnalyzer, BytecodeAnalyzer bytecodeAnalyzer,
                           DependencyProperties properties) {
        this.catalog = catalog;
        this.sourceRepository = sourceRepository;
        this.sourceAnalyzer = sourceAnalyzer;
        this.bytecodeAnalyzer = bytecodeAnalyzer;
        this.properties = properties;
    }

    public TypeInfo introspect(JdkVersion version, String fqdn) {
        JdkCatalog.Entry entry = requireEntry(version, fqdn);
        List<String> warnings = new ArrayList<>();

        Optional<String> source = sourceRepository.source(version, entry, warnings);
        if (source.isPresent()) {
            Optional<TypeInfo> fromSource = sourceAnalyzer.describe(
                    null, fqdn, entry.binaryName(), source.get(), properties.limits());
            if (fromSource.isPresent()) {
                return withJdk(fromSource.get(), version, warnings);
            }
            warnings.add("Cannot parse the source of " + entry.binaryName() + "; showing JDK API signatures");
        }

        TypeInfo signatures = bytecodeAnalyzer.describe(null, fqdn, catalog.signatureBytes(entry));
        warnings.add(signatureWarning(version));
        return withJdk(withOrigin(signatures, "signatures"), version, warnings);
    }

    public MethodResult introspectMethod(JdkVersion version, String fqdn, String method, boolean bytecode) {
        String methodName = MethodSignatures.methodName(method);
        List<String> parameterTypes = MethodSignatures.parameterTypes(method);
        JdkCatalog.Entry entry = requireEntry(version, fqdn);
        String simpleClassName = TypeNames.nestedChain(entry.binaryName()).getLast();
        boolean current = version.isCurrent();

        List<String> warnings = new ArrayList<>();
        List<MethodMatch> matches = new ArrayList<>();

        Optional<String> source = sourceRepository.source(version, entry, warnings);
        if (source.isPresent()) {
            for (SourceAnalyzer.SourceMethod sourceMethod : sourceAnalyzer.methods(
                    entry.binaryName(), source.get(), methodName, parameterTypes, properties.limits())) {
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

        if (bytecode && !current) {
            warnings.add("Bytecode is only available for the running JDK " + Runtime.version().feature()
                    + "; JDK " + version.major() + " is shown from source or API signatures");
        }

        if (matches.isEmpty()) {
            boolean withRuntimeBytecode = bytecode && current;
            byte[] classBytes = withRuntimeBytecode
                    ? catalog.runtimeClassBytes(entry).orElseGet(() -> catalog.signatureBytes(entry))
                    : catalog.signatureBytes(entry);
            var model = bytecodeAnalyzer.parse(classBytes);
            List<BytecodeAnalyzer.BytecodeMethod> bytecodeMethods = bytecodeAnalyzer.methods(
                            model, methodName, simpleClassName).stream()
                    .filter(candidate -> MethodSignatures.matchesParameters(candidate.member().descriptor(), parameterTypes))
                    .map(candidate -> new BytecodeAnalyzer.BytecodeMethod(candidate.member(),
                            Texts.truncate(candidate.bytecode(), properties.limits().maxSourceChars())))
                    .toList();
            for (BytecodeAnalyzer.BytecodeMethod bytecodeMethod : bytecodeMethods) {
                matches.add(new MethodMatch(
                        bytecodeMethod.member().signature(),
                        bytecodeMethod.member().descriptor(),
                        bytecodeMethod.member().modifiers(),
                        null,
                        bytecodeMethod.member().exceptions(),
                        null,
                        withRuntimeBytecode ? bytecodeMethod.bytecode() : null));
            }
            if (matches.isEmpty()) {
                warnings.add("No method named '" + methodName + "' in " + entry.binaryName()
                        + ". Available methods: " + MethodSignatures.availableMethodNames(model));
            } else if (!withRuntimeBytecode) {
                warnings.add(signatureWarning(version));
            }
        } else if (bytecode && current) {
            Optional<byte[]> classBytes = catalog.runtimeClassBytes(entry);
            if (classBytes.isEmpty()) {
                warnings.add("Bytecode is unavailable for " + entry.binaryName());
            } else {
                var model = bytecodeAnalyzer.parse(classBytes.get());
                List<BytecodeAnalyzer.BytecodeMethod> bytecodeMethods = bytecodeAnalyzer.methods(
                                model, methodName, simpleClassName).stream()
                        .filter(candidate -> MethodSignatures.matchesParameters(candidate.member().descriptor(), parameterTypes))
                        .map(candidate -> new BytecodeAnalyzer.BytecodeMethod(candidate.member(),
                                Texts.truncate(candidate.bytecode(), properties.limits().maxSourceChars())))
                        .toList();
                MethodSignatures.pairBytecode(matches, bytecodeMethods);
                warnings.add("Bytecode overloads were paired with source overloads by parameter count");
            }
        }

        String origin = matches.stream()
                .map(match -> match.source() != null ? "sources" : "signatures")
                .distinct()
                .collect(Collectors.joining("+"));
        return new MethodResult(
                null,
                version.major(),
                fqdn,
                entry.binaryName(),
                method,
                origin.isEmpty() ? "none" : origin,
                matches,
                warnings,
                false);
    }

    private JdkCatalog.Entry requireEntry(JdkVersion version, String fqdn) {
        return catalog.find(version, fqdn)
                .orElseThrow(() -> new ArtifactException("Class '" + fqdn + "' is not part of the JDK "
                        + version.major() + " API. Check the fully qualified name and the jdkVersion."));
    }

    private static String signatureWarning(JdkVersion version) {
        return "Showing JDK " + version.major() + " API signatures (no javadoc, no method bodies)";
    }

    private static TypeInfo withJdk(TypeInfo info, JdkVersion version, List<String> warnings) {
        List<String> all = new ArrayList<>(info.warnings());
        all.addAll(warnings);
        return new TypeInfo(
                null,
                version.major(),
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

    private static TypeInfo withOrigin(TypeInfo info, String origin) {
        return new TypeInfo(
                info.coordinate(),
                info.jdkVersion(),
                info.fqdn(),
                info.className(),
                origin,
                info.kind(),
                info.declaration(),
                info.genericSignature(),
                info.javadoc(),
                info.imports(),
                info.fields(),
                info.constructors(),
                info.methods(),
                info.innerClasses(),
                info.warnings(),
                info.truncated());
    }
}
