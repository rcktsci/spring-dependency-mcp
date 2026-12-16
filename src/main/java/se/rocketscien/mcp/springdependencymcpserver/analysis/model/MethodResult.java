package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The answer of {@code introspect_method}: every overload of one method name.
 *
 * @param coordinate the requested Maven coordinate, absent for a JDK request
 * @param jdkVersion the requested JDK LTS version, absent for an artifact request
 * @param fqdn       the requested class name
 * @param className  the binary name actually found
 * @param method     the requested method name (or name with parameter types)
 * @param origin     {@code sources}, {@code signatures}, {@code bytecode} or a combination
 * @param matches    one entry per overload
 * @param warnings   anything the caller should not trust blindly
 * @param truncated  true when the response was shortened to fit the size limit
 */
public record MethodResult(
        @JsonInclude(JsonInclude.Include.NON_NULL) String coordinate,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer jdkVersion,
        String fqdn,
        String className,
        String method,
        String origin,
        List<MethodMatch> matches,
        List<String> warnings,
        boolean truncated
) {
}
