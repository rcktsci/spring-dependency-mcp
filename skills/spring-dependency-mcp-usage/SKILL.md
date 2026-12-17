---
name: spring-dependency-mcp-usage
description: |
    Using the Spring-Dependency-MCP server to inspect Java/Kotlin libraries by Maven coordinate or
    JDK LTS APIs by version (8, 11, 17, 21, 25).
    Activate when the user asks what a library or JDK class or method looks like, asks for its javadoc,
    signature or implementation, or asks how an API is implemented - and only if
    the following tools are available:
    - (.*)_introspect
    - (.*)_introspect_method
---

# Spring Dependency MCP Server

## Usage

Coordinates are `groupId:artifactId:version`, e.g. `com.fasterxml.jackson.core:jackson-databind:2.20.0`.
Artifacts come from the local Maven repository first and are downloaded from Maven Central otherwise.
A JDK LTS API is inspected the same way with `jdkVersion=8|11|17|21|25` instead of `coordinate`.
Pass exactly one of `coordinate` or `jdkVersion`.

Successful answers are Java source text (not JSON).

### Looking at a class

```
introspect(coordinate="com.fasterxml.jackson.core:jackson-databind:2.20.0",
           fqdn="com.fasterxml.jackson.databind.ObjectMapper")
```

Returns the type as Java source: `package`, imports, javadoc, annotations, modifiers, fields,
constructors, methods and nested types. Method and constructor bodies are cut to `;`.

- Nested types are shortened to `{ /* a.b.Outer$Inner - call introspect */ }`. To see one in a
  separate call use its FQDN (`a.b.Outer$Inner` or `a.b.Outer.Inner` - both are accepted), or pass
  `includeMethodBodies=true` (keep method/constructor bodies) and/or `expandNestedTypes=true`
  (expand nested types recursively) to get everything in one call; both `true` return the `.java`
  file verbatim.
- When the artifact has no sources jar, a Java-like stub from bytecode is returned; its first line
  is `// origin: bytecode, javadoc/annotations omitted`. Generic details may be approximate.
  Read the `// warning:` comments.

### Looking at a JDK class

```
introspect(jdkVersion=17, fqdn="java.util.List")
```

- Full source of that JDK release when its source archive is available (javadoc and imports present).
- Without source, a stub starting with `// origin: signatures, javadoc/annotations omitted` is
  returned: exact API signatures for that JDK version, but no javadoc and no method bodies.

### Looking at a method

```
introspect_method(coordinate="com.fasterxml.jackson.core:jackson-databind:2.20.0",
                  fqdn="com.fasterxml.jackson.databind.ObjectMapper",
                  method="writeValue",
                  bytecode=true)
```

- Every overload is returned as Java source (javadoc, annotations, signature and body), separated
  by blank lines. Narrow them with parameter types: `method="render(java.lang.String)"`.
- `bytecode=true` appends a `// bytecode:` block to each overload with the descriptor and the raw
  JVM instructions (offsets, resolved references, exception table). Use it when the source is
  missing or when you need what the compiler actually emitted. For a JDK type bytecode is available
  only for the running JDK (25).
- Kotlin classes are marked by a warning: their bytecode metadata and bodies are approximations.

### Rules

- Ask for the class you need; do not try to enumerate whole jars.
- `introspect` first, then `introspect_method` - you learn the exact names from the first answer.
- An answer with `error` (JSON) is the answer to your request: fix the coordinate or the FQDN
  instead of retrying it unchanged.
- A trailing `… [truncated N chars]` means the answer hit the size limit: request less (one nested
  type, one method) instead of repeating the same call.
