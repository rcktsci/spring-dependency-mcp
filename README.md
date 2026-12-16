# Spring Dependency MCP

MCP server for inspecting Java/Kotlin libraries by Maven coordinate - the API and the implementation -
without adding the dependency to a project and without indexing whole jars.

## Features

- Resolve `groupId:artifactId:version` from the mounted local Maven repository first, then download
  exactly one artifact (plus its sources jar) from Maven Central
- Bounded downloads (size limit, timeouts, sha1 verification, disk cache) and bounded reads
  (per-entry and total uncompressed limits) - no POMs, no transitive dependencies, no zip bombs
- Sources jar preferred: declaration, javadoc, imports, fields, constructors, methods, exact source bodies
- Bytecode fallback through the JDK Class-File API with a clear label when sources are missing
- Raw JVM disassembly (opcodes, offsets, resolved references, exception table) on request
- Nested types are listed, never introspected recursively - one call answers one question
- Deterministic structured JSON with a response size limit
- Transport: stateless Streamable HTTP
- No database, no auth, no UI: read-only introspection, its only state is the artifact cache

## Tools

| Tool                | Purpose                                                                                  |
|---------------------|------------------------------------------------------------------------------------------|
| `introspect`        | One type: declaration, javadoc, imports, fields, constructors, methods, nested type names |
| `introspect_method` | Every overload of one method: signature, descriptor, javadoc, source body, optional bytecode |

### `introspect`

Inspects one type of a Java/Kotlin library by Maven coordinate, without adding it to a project.
Returns the declaration, javadoc, imports, fields, constructors, methods and the names of nested
types. Nested types are only listed, not introspected - call `introspect` again with the nested FQDN
when you need their details. Method bodies are omitted. Uses the sources jar when available and
falls back to class-file metadata otherwise.

| Parameter    | Type   | Required | Description                                                                                                        |
|--------------|--------|----------|--------------------------------------------------------------------------------------------------------------------|
| `coordinate` | string | yes      | Maven coordinate: `groupId:artifactId:version`                                                                     |
| `fqdn`       | string | yes      | Fully qualified class name, e.g. `com.fasterxml.jackson.databind.ObjectMapper`. Nested classes: `a.b.Outer.Inner` or `a.b.Outer$Inner` |

### `introspect_method`

Inspects every overload of one method of a type: readable signature, JVM descriptor, modifiers,
javadoc and the full source body when a sources jar is available. The method may be a plain name
(`render`) or name plus parameter types (`render(java.lang.String)`) to narrow the overloads.
Without a sources jar the JVM metadata is returned and Kotlin/bytecode-only bodies are
approximations.

| Parameter    | Type    | Required | Description                                                                        |
|--------------|---------|----------|------------------------------------------------------------------------------------|
| `coordinate` | string  | yes      | Maven coordinate: `groupId:artifactId:version`                                     |
| `fqdn`       | string  | yes      | Fully qualified class name, e.g. `a.b.Outer` or `a.b.Outer$Inner`                  |
| `method`     | string  | yes      | Method name, optionally with parameter types: `render` or `render(java.lang.String)` |
| `bytecode`   | boolean | no       | Also return the disassembled JVM instructions of the method body (default `false`)  |

`introspect` omits method bodies. `introspect_method` returns them when a sources jar has them; pass
`bytecode=true` to also get the disassembled JVM instructions.

## Configuration

| Property                             | Default                              | Meaning                                              |
|--------------------------------------|--------------------------------------|------------------------------------------------------|
| `dependency.local-repository`        | `~/.m2/repository`                   | Maven repository to read (read-only)                  |
| `dependency.cache-dir`               | `~/.cache/spring-dependency-mcp`      | Where downloaded artifacts are cached                |
| `dependency.repository-url`          | `https://repo1.maven.org/maven2`      | Remote repository for missing artifacts              |
| `dependency.limits.max-artifact-size` | `64MB`                              | Maximum size of one downloaded file                  |
| `dependency.limits.max-entry-size`    | `8MB`                                | Maximum size of one jar entry                        |
| `dependency.limits.max-total-uncompressed` | `256MB`                        | Maximum total uncompressed bytes per request         |
| `dependency.limits.max-response-chars` | `262144`                           | Tool answer size limit before truncation             |
| `dependency.limits.max-source-chars`  | `65536`                              | Source or bytecode body limit                        |
| `dependency.limits.max-javadoc-chars` | `4096`                               | Javadoc field limit                                  |
| `dependency.limits.connect-timeout`   | `10s`                                | HTTP connect timeout                                 |
| `dependency.limits.read-timeout`      | `60s`                                | HTTP read timeout                                    |

Environment variables: `DEPENDENCY_LOCAL_REPOSITORY`, `DEPENDENCY_CACHE_DIR`,
`DEPENDENCY_REPOSITORY_URL`, `SERVER_PORT`.

## Running

```sh
./mvnw spring-boot:run
```

The MCP endpoint is `http://localhost:8080/mcp`.

## Running with Docker Compose

See [docker-compose.yml](docker-compose.yml). Run with `docker compose up -d`.

The image is published from `main` on every push as
`ghcr.io/rcktsci/spring-dependency-mcp:<date>`, e.g. pull the latest release with:

```sh
docker pull ghcr.io/rcktsci/spring-dependency-mcp:2026-12-16
```

Compose mounts `${M2_REPOSITORY:-./m2}` read-only (your `.m2/repository`, or an empty folder) and a
named volume for the download cache.

## MCP protocol

The server speaks the stateless streamable HTTP transport and supports the MCP protocol revision
`2026-07-28` (via the MCP Java SDK bundled with Spring AI 2.1.0).

## Connecting to OpenCode

```json
{
    "mcp": {
        "dependency": {
            "type": "remote",
            "url": "http://<hostname>:8080/mcp",
            "enabled": true
        }
    }
}
```

## Testing

`./mvnw test` - unit tests, a bytecode golden test against `javap`, and end-to-end `tools/call`
tests over the MCP endpoint. Test jars are compiled at test time with the JDK tool providers: no
network and no containers are needed.
