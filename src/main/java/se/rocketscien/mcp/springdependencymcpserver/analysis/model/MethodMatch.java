package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

import java.util.List;

/**
 * One overload of a method.
 *
 * @param signature  readable signature
 * @param descriptor JVM descriptor when known from bytecode, otherwise null
 * @param modifiers  source or bytecode modifiers
 * @param javadoc    only from sources
 * @param exceptions declared checked exceptions
 * @param source     the method source (signature and body), when a sources jar has it
 * @param bytecode   disassembled JVM instructions, when requested and available
 */
public record MethodMatch(
        String signature,
        String descriptor,
        String modifiers,
        String javadoc,
        List<String> exceptions,
        String source,
        String bytecode
) {
}
