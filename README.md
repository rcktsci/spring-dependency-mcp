# Spring Dependency MCP

MCP server for inspecting Java/Kotlin libraries by Maven coordinate and JDK LTS APIs by version -
the API and the implementation - without adding the dependency to a project and without indexing
whole jars.

## Features

- Resolve `groupId:artifactId:version` from the mounted local Maven repository first, then download
  exactly one artifact (plus its sources jar) from Maven Central
- Bounded downloads (size limit, timeouts, sha1 verification, disk cache) and bounded reads
  (per-entry and total uncompressed limits) - no POMs, no transitive dependencies, no zip bombs
- Sources jar preferred: `introspect` returns the type's Java source text - package, imports,
  javadoc, annotations, modifiers, fields, constructors, methods and nested types. By default method
  bodies are cut to `;` and nested types are shortened to `{ /* fqdn - call introspect */ }`;
  optional `includeMethodBodies` keeps bodies and `expandNestedTypes` expands nested types, both
  `true` on a top-level type return the `.java` file verbatim. `introspect_method` returns the exact
  source bodies of matching overloads
- Bytecode fallback through the JDK Class-File API: a Java-like stub labeled
  `// origin: bytecode, javadoc/annotations omitted` when sources are missing
- Raw JVM disassembly (opcodes, offsets, resolved references, exception table) plus descriptor on request
- JDK LTS introspection (`jdkVersion` 8, 11, 17, 21 or 25) instead of a Maven coordinate: the same
  Java source text from the image's bundled source archive or running JDK `src.zip`; API-signature
  stubs labeled `// origin: signatures, javadoc/annotations omitted` when no source is available;
  raw bytecode only for the JDK the server runs on
- Nested types are not expanded by default: shortened to `{ /* fqdn - call introspect */ }` -
  introspecting them is another call or `expandNestedTypes=true`
- Deterministic plain-text answers with a response size limit (no JSON wrapper for success)
- Transport: stateless Streamable HTTP
- No database, no auth, no UI: read-only introspection, its only state is the artifact cache

## Tools

| Tool                | Purpose                                                                                  |
|---------------------|------------------------------------------------------------------------------------------|
| `introspect`        | Java source of one type: package, imports, javadoc, annotations, members, shortened nested types |
| `introspect_method` | Java source of every overload of one method; `bytecode=true` adds raw JVM instructions and descriptor |

### `introspect`

Inspects one type of a Java/Kotlin library by Maven coordinate or one type of a JDK LTS API by
`jdkVersion`, without adding anything to a project. Returns the type's Java source text: package,
imports, javadoc, annotations, modifiers, fields, constructors, methods and nested types. Method
and constructor bodies are omitted (cut to `;`); nested types are shortened to
`{ /* fqdn - call introspect */ }` - call `introspect` again with the nested FQDN when you need
their source, or pass `includeMethodBodies=true` / `expandNestedTypes=true` to get bodies and
nested types in one call. Without sources a Java-like stub built from bytecode is returned, labeled as such.

| Parameter             | Type    | Required | Description                                                                                                        |
|-----------------------|---------|----------|--------------------------------------------------------------------------------------------------------------------|
| `coordinate`          | string  | no       | Maven coordinate: `groupId:artifactId:version`. Pass exactly one of `coordinate` or `jdkVersion`                    |
| `jdkVersion`          | integer (enum) | no | JDK LTS version, JSON Schema enum `8`, `11`, `17`, `21`, `25`. Pass exactly one of `coordinate` or `jdkVersion`  |
| `fqdn`                | string  | yes      | Fully qualified class name, e.g. `com.fasterxml.jackson.databind.ObjectMapper`. Nested classes: `a.b.Outer.Inner` or `a.b.Outer$Inner` |
| `includeMethodBodies` | boolean | no       | Keep method and constructor bodies instead of cutting them to `;` (default `false`)                                 |
| `expandNestedTypes`   | boolean | no       | Expand nested types recursively into full source instead of shortening them (default `false`)                       |

With both flags `true` on a top-level class the `.java` source is returned verbatim (no parsing).
Without sources both flags add a `// warning:` that bodies/nested types are unavailable.

### `introspect_method`

Inspects every overload of one method of a type - a library type by Maven coordinate or a JDK LTS
type by `jdkVersion`: returns the Java source of each matching method (javadoc, annotations,
signature and full body) when sources are available. The method may be a plain name (`render`) or
name plus parameter types (`render(java.lang.String)`) to narrow the overloads. Without sources a
stub signature is returned; `bytecode=true` appends the raw JVM instructions and the method
descriptor (for a JDK type only for the running JDK, 25).

| Parameter    | Type    | Required | Description                                                                        |
|--------------|---------|----------|------------------------------------------------------------------------------------|
| `coordinate` | string  | no       | Maven coordinate: `groupId:artifactId:version`. Pass exactly one of `coordinate` or `jdkVersion` |
| `jdkVersion` | integer (enum) | no       | JDK LTS version, JSON Schema enum `8`, `11`, `17`, `21`, `25`. Pass exactly one of `coordinate` or `jdkVersion` |
| `fqdn`       | string  | yes      | Fully qualified class name, e.g. `a.b.Outer` or `a.b.Outer$Inner`                  |
| `method`     | string  | yes      | Method name, optionally with parameter types: `render` or `render(java.lang.String)` |
| `bytecode`   | boolean | no       | Also return the disassembled JVM instructions of the method body (default `false`)  |

`introspect` omits method bodies; `introspect_method` returns them. Pass `bytecode=true` to also get
the disassembled JVM instructions and the descriptor.

### Answer format

Successful answers are plain text, not JSON:

- `introspect` returns Java source with method bodies cut to `;` and nested types shortened to
  `{ /* fqdn - call introspect */ }` (unless `includeMethodBodies` / `expandNestedTypes` are set):
  ```java
  public class Widget<T extends Comparable<T>> {
      /** Renders the widget. */
      public String render(String prefix);
      /** A nested helper. */
      public static final class Helper { /* demo.Widget$Helper - call introspect */ }
  }
  ```
- `introspect_method` returns the Java source of every matching overload, separated by blank lines;
  with `bytecode=true` each overload is followed by a `// bytecode:` block with `// descriptor:` and
  the JVM instructions.
- When sources are missing, a Java-like stub is returned with a first line
  `// origin: bytecode, javadoc/annotations omitted` (artifacts) or
  `// origin: signatures, javadoc/annotations omitted` (JDK without source). `// warning:` comment
  lines explain limitations (binary/sources mismatch, Kotlin metadata, JDK bytecode only for the
  running JDK).
- Validation and resolution errors are JSON: `{"error": "..."}`.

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
| `jdk.sources-base-url`                | `https://raw.githubusercontent.com/openjdk` | Base URL for a single OpenJDK source file   |
| `jdk.sources-dir`                     | (empty)                              | Directory with preloaded `<version>.zip` JDK source archives (`/jdk-sources` in the image) |

Environment variables: `DEPENDENCY_LOCAL_REPOSITORY`, `DEPENDENCY_CACHE_DIR`,
`DEPENDENCY_REPOSITORY_URL`, `SERVER_PORT`, `JDK_SOURCES_BASE_URL`, `JDK_SOURCES_DIR`.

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
docker pull ghcr.io/rcktsci/spring-dependency-mcp:2026-12-17
```

Compose mounts `${M2_REPOSITORY:-./m2}` read-only (your `.m2/repository`, or an empty folder) and a
named volume for the download cache.

The image bundles the JDK source archives of all five LTS releases in `/jdk-sources` (repacked from
the pinned Adoptium Temurin source bundles at image build time), so JDK introspection works without
network access. When running from a jar outside the image, a JDK source missing locally is downloaded
one file at a time from the OpenJDK repository and cached.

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

`./mvnw test` - unit tests (source rendering, bytecode golden test against `javap`, resolver limits),
and end-to-end `tools/call` tests over the MCP endpoint. Test jars are compiled at test time with
the JDK tool providers: no network and no containers are needed.
