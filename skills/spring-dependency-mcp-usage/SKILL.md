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

### Looking at a class

```
introspect(coordinate="com.fasterxml.jackson.core:jackson-databind:2.20.0",
           fqdn="com.fasterxml.jackson.databind.ObjectMapper")
```

Returns the declaration, javadoc, imports, fields, constructors, methods (signatures only) and the
names of nested types.

- Nested types are only listed. To see one, call `introspect` again with its FQDN:
  `a.b.Outer$Inner` (or `a.b.Outer.Inner` - both are accepted).
- When the artifact has no sources jar, `origin` is `bytecode`: javadoc and imports are absent and
  generic details may be approximate. Read the `warnings`.

### Looking at a JDK class

```
introspect(jdkVersion=17, fqdn="java.util.List")
```

- `origin: sources` means the JDK source of that release was used (javadoc and imports present).
- `origin: signatures` means only the release's API signatures were available: no javadoc, no
  method bodies; the signature is still exact for that JDK version.
- The answer carries `jdkVersion` instead of `coordinate`.

### Looking at a method

```
introspect_method(coordinate="com.fasterxml.jackson.core:jackson-databind:2.20.0",
                  fqdn="com.fasterxml.jackson.databind.ObjectMapper",
                  method="writeValue",
                  bytecode=true)
```

- Every overload is returned. Narrow them with parameter types: `method="render(java.lang.String)"`.
- With a sources jar, each match carries the full source body in `source`.
- `bytecode=true` adds the JVM instructions in `bytecode`: offsets, resolved references and the
  exception table. Use it when the source is missing or when you need what the compiler actually
  emitted. For a JDK type bytecode is available only for the running JDK (25).
- Kotlin classes are marked by a warning: their bytecode metadata and bodies are approximations.

### Rules

- Ask for the class you need; do not try to enumerate whole jars.
- `introspect` first, then `introspect_method` - you learn the exact names from the first answer.
- An answer with `error` is the answer to your request: fix the coordinate or the FQDN instead of
  retrying it unchanged.
- `truncated: true` means the answer was cut to the size limit: request less (one nested type, one
  method) instead of repeating the same call.
