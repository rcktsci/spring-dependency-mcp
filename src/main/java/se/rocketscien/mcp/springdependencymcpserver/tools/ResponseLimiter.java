package se.rocketscien.mcp.springdependencymcpserver.tools;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.InnerTypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodMatch;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodResult;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;
import tools.jackson.databind.ObjectMapper;

/**
 * Keeps every tool answer under the configured character limit by halving the largest lists until
 * the serialized result fits. Deterministic: the same input always produces the same cut.
 */
@Service
public class ResponseLimiter {

    private static final String TRUNCATION_WARNING =
            "The response was truncated to fit the size limit - ask for fewer things or introspect nested types separately";

    private final ObjectMapper objectMapper;
    private final int maxChars;

    public ResponseLimiter(ObjectMapper objectMapper, DependencyProperties properties) {
        this.objectMapper = objectMapper;
        this.maxChars = properties.limits().maxResponseChars();
    }

    public TypeInfo fit(TypeInfo info) {
        if (size(info) <= maxChars) {
            return info;
        }
        TypeInfo current = info;
        while (shrinkable(current)) {
            current = compact(current);
            if (size(current) <= maxChars) {
                return current;
            }
        }
        return minimal(current);
    }

    public MethodResult fit(MethodResult result) {
        if (size(result) <= maxChars) {
            return result;
        }
        List<MethodMatch> matches = result.matches();
        while (matches.size() > 1) {
            matches = halve(matches);
            MethodResult candidate = compact(result, matches);
            if (size(candidate) <= maxChars) {
                return candidate;
            }
        }
        if (!matches.isEmpty()) {
            MethodMatch only = matches.getFirst();
            return compact(result, List.of(new MethodMatch(only.signature(), only.descriptor(), only.modifiers(),
                                                          only.javadoc(), only.exceptions(), null, null)));
        }
        return compact(result, List.of());
    }

    private TypeInfo compact(TypeInfo info) {
        return new TypeInfo(
                info.coordinate(),
                info.jdkVersion(),
                info.fqdn(),
                info.className(),
                info.origin(),
                info.kind(),
                info.declaration(),
                info.genericSignature(),
                info.javadoc(),
                info.imports(),
                halve(info.fields()),
                halve(info.constructors()),
                halve(info.methods()),
                halve(info.innerClasses()),
                withTruncationWarning(info.warnings()),
                true);
    }

    private TypeInfo minimal(TypeInfo info) {
        return new TypeInfo(
                info.coordinate(),
                info.jdkVersion(),
                info.fqdn(),
                info.className(),
                info.origin(),
                info.kind(),
                info.declaration(),
                info.genericSignature(),
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                withTruncationWarning(info.warnings()),
                true);
    }

    private MethodResult compact(MethodResult result, List<MethodMatch> matches) {
        return new MethodResult(
                result.coordinate(),
                result.jdkVersion(),
                result.fqdn(),
                result.className(),
                result.method(),
                result.origin(),
                matches,
                withTruncationWarning(result.warnings()),
                true);
    }

    private static boolean shrinkable(TypeInfo info) {
        return info.fields().size() > 1
                || info.constructors().size() > 1
                || info.methods().size() > 1
                || info.innerClasses().size() > 1;
    }

    private static <T> List<T> halve(List<T> list) {
        if (list.size() <= 1) {
            return list;
        }
        return List.copyOf(list.subList(0, list.size() / 2));
    }

    private static List<String> withTruncationWarning(List<String> warnings) {
        if (warnings.contains(TRUNCATION_WARNING)) {
            return warnings;
        }
        List<String> all = new ArrayList<>(warnings);
        all.add(TRUNCATION_WARNING);
        return all;
    }

    private int size(Object value) {
        return objectMapper.writeValueAsString(value).length();
    }
}
