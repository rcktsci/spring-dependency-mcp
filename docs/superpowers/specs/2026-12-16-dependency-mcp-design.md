# spring-dependency-mcp - design

## Intent

An MCP server that lets an AI agent inspect any Java/Kotlin library by Maven coordinate
(`groupId:artifactId:version`) or from the local Maven `.m2` cache, and retrieve source or bytecode
for a fully qualified class or method - without adding the dependency to a project and without
downloading or indexing whole dependency trees.

Target deployment: Docker Compose with a volume that mounts either the developer's
`~/.m2/repository` (read-only) or an empty artifacts directory that the server fills by downloading
from Maven Central.

## Why

Agents routinely need to know exact library APIs (overloads, generic signatures, javadoc) and how a
method is implemented. The alternatives are adding the dependency to a scratch project or indexing a
whole jar - both are heavier and less safe than "resolve exactly one artifact, answer one question
about one class".

## Goals

- Two MCP tools: `introspect(coordinate, fqdn)` and `introspect_method(coordinate, fqdn, method, bytecode)`;
  the same tools inspect a JDK LTS release when `jdkVersion` (8, 11, 17, 21, 25) is passed instead
  of `coordinate`.
- Resolve exactly one artifact (plus its sources jar) from local `.m2` or Maven Central, with bounds.
- Prefer the sources jar; fall back to class/bytecode metadata, clearly labeled.
- Deterministic, structured output.
- Bounded downloads, decompression-abuse protection, bounded response size.
- No database, no auth, no UI. The only state is the on-disk artifact cache.
- Deployable with `docker compose up` against a mounted `.m2` or an empty folder.

## Non-goals

- POM parsing, transitive dependency resolution, dependency trees.
- Decompilation (no decompiler in the MVP; bytecode-only bodies are returned as raw disassembly).
- Kotlin metadata parsing: a `.kt` file is returned as text, labeled as an approximation.
- Indexing or searching whole jars.
- Maven settings.xml / mirrors / proxies: one configurable repository URL.
- Multi-user auth, web UI, persistence.

## Anti-goals (what would make it a failure)

- An unbounded download or a zip bomb.
- Output that differs between two identical calls.
- Output whose origin (source / bytecode / approximation) is ambiguous.
- Scanning a whole jar to answer about one class.

## Constraints

- Java 25, Maven, `spring-boot-starter-parent` 4.2.0, Spring AI BOM 2.1.0,
  `spring-ai-starter-mcp-server-webmvc`, stateless streamable HTTP transport - the same stack as the
  sibling `spring-*-gh` projects. All dependencies at their latest versions (JavaParser 3.29.0,
  Lombok 1.18.48, ...).
- groupId `se.rocketscien.mcp`, artifactId `spring-dependency-mcp`, version 1.0.0, package
  `se.rocketscien.mcp.springdependencymcpserver`.
- Maven wrapper (`mvnw`, `mvnw.cmd`, `.mvn/wrapper`) like the siblings.
- `Dockerfile` on `rcktsci/java-tooling:25` plus `docker-compose.yml`.
- Tools are Spring beans with `@Tool`/`@ToolParam`, registered through `MethodToolCallbackProvider`.

## Approaches (decided in conversation)

1. **Artifact resolution: own resolver over local `.m2` + Maven Central (chosen)** vs Maven Resolver
   (Aether). Aether brings real Maven semantics (settings.xml, mirrors) but pulls in half of Maven and
   is hard to bound; we need exactly one jar with size/time/checksum limits.
2. **Bytecode: JDK Class-File API (chosen)** vs ASM. The Class-File API is final in Java 25 (JEP 484),
   gives full signatures and the code model, and adds no dependency.
3. **Source parsing: JavaParser (chosen)** vs the javac tree API. Both work; JavaParser extracts
   members and javadoc with far less code.
4. **Infrastructure: no database (chosen)** vs PostgreSQL like the siblings. There is nothing to
   persist except downloaded artifacts, which live in a file cache.
5. **Transport: streamable HTTP via the webmvc starter (chosen)**, following the siblings; deployment
   in Docker Compose.

## Behavior

### Coordinates and resolution

- Coordinate format `groupId:artifactId:version`; every component validated against
  `[A-Za-z0-9._-]+` (no separators, no traversal).
- Files: `<artifact>-<version>.jar` and `<artifact>-<version>-sources.jar`.
- Resolution order: local repository (read-only) -> cache -> download from the repository URL.
- Defaults: local repository `~/.m2/repository`, cache `~/.cache/spring-dependency-mcp`, repository
  URL `https://repo1.maven.org/maven2`.
- Downloads: HTTPS, connect/read timeouts, maximum artifact size (default 64 MiB), sha1 verification
  when the repository publishes a checksum, write to a temp file then atomic move. A failed or
  oversized download leaves nothing behind.
- One artifact per call: the binary jar and, when needed, its sources jar. Never the POM or
  transitive dependencies.

### introspect(coordinate, fqdn)

Returns a structured JSON document for one type:

- `coordinate`, `fqdn`, `origin` (`sources` or `bytecode`), `kind`
  (class/record/interface/enum/annotation), `package`, `declaration` (modifiers, type parameters,
  extends/implements), `javadoc` and `imports` (sources only).
- `fields`, `constructors`, `methods`: each with name, full signature, modifiers, javadoc /
  descriptor, deprecated flag and declared exceptions.
- `innerClasses`: names and kinds only. Nested types are **not** introspected recursively - the
  agent calls `introspect` again with the nested FQDN when it needs them.
- Method bodies are omitted.
- `warnings`: e.g. sources jar present but the class missing there (bytecode shown), or truncation.
- Member order is deterministic (by name, then descriptor); no timestamps in the output.
- `fqdn` accepts both `a.b.Outer.Inner` and `a.b.Outer$Inner` (normalized to the binary name).

### introspect_method(coordinate, fqdn, method, bytecode=false)

- `method` is matched by simple name; every overload is returned. A signature form such as
  `foo(java.lang.String)` narrows the match by parameter types.
- With sources: the full source body of each matching method, with javadoc.
- Without sources: descriptor, exceptions, and - when `bytecode=true` - the disassembled JVM
  instructions of the method body (opcodes with resolved symbolic references, offsets, exception
  table, line numbers when present).
- `bytecode=true` always reads the binary jar, so raw bytecode is available even when the source
  body is shown.
- Not found: a structured error that lists the method names that do exist.

### JDK introspection (jdkVersion)

- Both tools accept `jdkVersion` (LTS only: 8, 11, 17, 21, 25) instead of `coordinate`; exactly one
  of the two is required.
- API signatures of every release come from the running JDK's `lib/ct.sym` - no network. Entries
  are stored as `<release-codes>/<module>/<path>.sig`, where each character of the first segment is
  a release holding the class (8, 9, A=10 ... P=25).
- Source and javadoc come from `<sourcesDir>/<version>.zip` (the Docker image copies `lib/src.zip`
  from `eclipse-temurin:8-jdk`, `11-jdk`, `17-jdk`, `21-jdk`, `25-jdk` stages into `/jdk-sources`),
  from the running JDK's own `lib/src.zip`, or - when running outside the image - from a single
  OpenJDK source file downloaded lazily and cached.
- Answer origin: `sources` when a source file was used, `signatures` when only ct.sym signatures
  were available (no javadoc, no bodies). A JDK answer carries `jdkVersion` instead of `coordinate`.
- Real bytecode (`bytecode=true`) is available only for the running JDK (25), read from `jrt:/`;
  other releases get a warning and source/signatures only.

### Safety and determinism

- Zip entries are read with a per-entry and a total uncompressed cap; nothing is ever extracted
  to disk.
- Responses are truncated at a configured character limit with an explicit marker.
- Bounded concurrency plus a per-coordinate lock so parallel calls do not download twice.
- Identical inputs produce identical output.

### Configuration (`application.yml`)

```yaml
dependency:
  local-repository: ${DEPENDENCY_LOCAL_REPOSITORY:${user.home}/.m2/repository}
  cache-dir: ${DEPENDENCY_CACHE_DIR:${user.home}/.cache/spring-dependency-mcp}
  repository-url: ${DEPENDENCY_REPOSITORY_URL:https://repo1.maven.org/maven2}
  limits:
    max-artifact-size: 64MB
    max-entry-size: 8MB
    max-total-uncompressed: 256MB
    max-response-chars: 262144
    connect-timeout: 10s
    read-timeout: 60s
```

### Deployment

`docker-compose.yml` runs the published image and mounts the Maven repository (read-only) and the
artifact cache:

```yaml
services:
  spring-dependency-mcp:
    image: ghcr.io/rcktsci/spring-dependency-mcp:2026-12-16
    ports: ["8080:8080"]
    volumes:
      - ${M2_REPOSITORY:-./m2}:/m2:ro
      - dependency-cache:/cache
    environment:
      DEPENDENCY_LOCAL_REPOSITORY: /m2
      DEPENDENCY_CACHE_DIR: /cache
```

If the mounted folder is empty, the server simply downloads into the cache.

### GitHub and CI

- The project lives in the public repository `rcktsci/spring-dependency-mcp`.
- CI follows the sibling MCP projects: on every push to `main` it runs
  `./mvnw clean verify` (build and all tests) and publishes the Docker image to GHCR with the date
  tag `ghcr.io/rcktsci/spring-dependency-mcp:<YYYY-MM-DD>`; the container package is public.
- The README names the image and an example tag, like the siblings.

### Testing

- Unit: coordinate validation, `.m2` path mapping, zip-bomb and size limits, response truncation,
  overload matching.
- Bytecode analyzer golden test against `javap -p -s` output for the same class - the external
  check, not hand-written expectations.
- Test jars are compiled at test time with the `javac`/`jar` tool providers - deterministic, no
  network.
- Download tests against a local `com.sun.net.httpserver.HttpServer`: size limit, sha1 mismatch,
  timeout.
- End-to-end: MCP `tools/call` over HTTP against the running app, like the siblings (no Testcontainers,
  no database).

### Project layout (mirroring the siblings)

```
spring-dependency-mcp/
  pom.xml, mvnw, mvnw.cmd, .mvn/wrapper
  Dockerfile, docker-compose.yml, README.md
  skills/spring-dependency-mcp-usage/SKILL.md
  src/main/java/se/rocketscien/mcp/springdependencymcpserver/...
  src/main/resources/application.yml
  src/test/java/...
```

## Definition of done

- `mvn test` is green.
- The server starts; `introspect` on a real `.m2` artifact returns signatures and javadoc;
  `introspect_method` returns a source body and, with `bytecode=true`, a disassembly.
- `docker compose up` works with a mounted `.m2` and with an empty folder.

## Left to the builder

- Exact JSON key names and the disassembly text format.
- Truncation strategy details (what gets cut first).
- Cache eviction (none in the MVP: the cache grows; it can be cleaned by hand).
