package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

import java.util.List;

/**
 * The answer of {@code introspect_method}: every overload of one method name.
 *
 * @param coordinate the requested Maven coordinate
 * @param fqdn       the requested class name
 * @param className  the binary name actually found
 * @param method     the requested method name (or name with parameter types)
 * @param origin     {@code sources}, {@code bytecode} or {@code mixed}
 * @param matches    one entry per overload
 * @param warnings   anything the caller should not trust blindly
 * @param truncated  true when the response was shortened to fit the size limit
 */
public record MethodResult(
        String coordinate,
        String fqdn,
        String className,
        String method,
        String origin,
        List<MethodMatch> matches,
        List<String> warnings,
        boolean truncated
) {
}
