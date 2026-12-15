package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

import java.util.List;

/**
 * One field, constructor or method.
 *
 * @param name          member name
 * @param signature     readable signature, e.g. {@code int size()} or {@code Widget(java.lang.String)}
 * @param descriptor    JVM descriptor when known from bytecode, otherwise null
 * @param modifiers     source or bytecode modifiers
 * @param javadoc       only from sources
 * @param exceptions    declared checked exceptions
 * @param constantValue compile-time constant for fields, when present
 */
public record MemberInfo(
        String name,
        String signature,
        String descriptor,
        String modifiers,
        String javadoc,
        List<String> exceptions,
        String constantValue
) {
}
