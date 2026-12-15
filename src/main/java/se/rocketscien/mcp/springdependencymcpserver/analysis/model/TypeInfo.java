package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

import java.util.List;

/**
 * One type, as an agent needs it: the declaration, documentation, members and the names of
 * nested types. Nested types are only listed - introspecting them is another call.
 *
 * @param coordinate      the requested Maven coordinate
 * @param fqdn            the name the caller asked for
 * @param className       the binary name actually found in the jar
 * @param origin          {@code sources} or {@code bytecode}
 * @param kind            class, record, interface, enum or annotation
 * @param declaration     modifiers, kind, name, extends/implements
 * @param genericSignature raw generic signature, when the artifact has one
 * @param javadoc         only from sources
 * @param imports         only from sources
 * @param fields          fields (and enum constants, record components)
 * @param constructors    constructors
 * @param methods         methods, without bodies
 * @param innerClasses    names and kinds only, never introspected recursively
 * @param warnings        anything the caller should not trust blindly
 * @param truncated       true when the response was shortened to fit the size limit
 */
public record TypeInfo(
        String coordinate,
        String fqdn,
        String className,
        String origin,
        String kind,
        String declaration,
        String genericSignature,
        String javadoc,
        List<String> imports,
        List<MemberInfo> fields,
        List<MemberInfo> constructors,
        List<MemberInfo> methods,
        List<InnerTypeInfo> innerClasses,
        List<String> warnings,
        boolean truncated
) {
}
