package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactCoordinate;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactResolver;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

class ArtifactResolverTest {

    private static final byte[] WIDGET_JAR = "widget-jar-content".getBytes(StandardCharsets.UTF_8);
    private static final byte[] BAD_JAR = "bad-checksum".getBytes(StandardCharsets.UTF_8);
    private static final byte[] BIG_JAR = new byte[4096];
    private static final byte[] MISSING_JAR = "never-served".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path localRepository;

    @TempDir
    Path cacheDir;

    private HttpServer server;
    private ArtifactResolver resolver;
    private final Map<String, byte[]> payloads = new HashMap<>();

    @BeforeEach
    void setUp() throws IOException {
        payloads.put("/demo/widget/1.0.0/widget-1.0.0.jar", WIDGET_JAR);
        payloads.put("/demo/bad/1.0.0/bad-1.0.0.jar", BAD_JAR);
        payloads.put("/demo/big/1.0.0/big-1.0.0.jar", BIG_JAR);

        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            boolean checksum = path.endsWith(".sha1");
            byte[] payload = payloads.get(checksum ? path.substring(0, path.length() - 5) : path);
            if (payload == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] body = checksum
                    ? (path.contains("/bad/") ? "0000000000000000000000000000000000000000" : sha1(payload))
                            .getBytes(StandardCharsets.US_ASCII)
                    : payload;
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream response = exchange.getResponseBody()) {
                response.write(body);
            }
        });
        server.start();
        resolver = new ArtifactResolver(properties("http://localhost:" + server.getAddress().getPort()));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void localRepositoryWinsOverTheNetwork() throws IOException {
        Path jar = localRepository.resolve("demo/widget/1.0.0/widget-1.0.0.jar");
        Files.createDirectories(jar.getParent());
        Files.write(jar, MISSING_JAR);

        assertThat(resolver.resolveJar(ArtifactCoordinate.parse("demo:widget:1.0.0"))).isEqualTo(jar);
    }

    @Test
    void downloadsIntoTheCacheAndVerifiesTheChecksum() {
        Path jar = resolver.resolveJar(ArtifactCoordinate.parse("demo:widget:1.0.0"));

        assertThat(jar).startsWith(cacheDir);
        assertThat(jar).hasContent(new String(WIDGET_JAR, StandardCharsets.UTF_8));
        assertThat(Files.exists(cacheDir.resolve("demo/widget/1.0.0/widget-1.0.0.jar.part"))).isFalse();
    }

    @Test
    void rejectsAChecksumMismatch() {
        assertThatThrownBy(() -> resolver.resolveJar(ArtifactCoordinate.parse("demo:bad:1.0.0")))
                .isInstanceOf(ArtifactException.class)
                .hasMessageContaining("Checksum mismatch");
        assertThat(cacheDir.resolve("demo/bad/1.0.0/bad-1.0.0.jar")).doesNotExist();
    }

    @Test
    void rejectsAnArtifactOverTheSizeLimit() {
        assertThatThrownBy(() -> resolver.resolveJar(ArtifactCoordinate.parse("demo:big:1.0.0")))
                .isInstanceOf(ArtifactException.class)
                .hasMessageContaining("too large");
        assertThat(cacheDir.resolve("demo/big/1.0.0/big-1.0.0.jar")).doesNotExist();
    }

    @Test
    void missingSourcesAreNotAnError() {
        assertThat(resolver.resolveSources(ArtifactCoordinate.parse("demo:widget:1.0.0"))).isNull();
    }

    @Test
    void missingBinaryIsAnError() {
        assertThatThrownBy(() -> resolver.resolveJar(ArtifactCoordinate.parse("demo:missing:1.0.0")))
                .isInstanceOf(ArtifactException.class)
                .hasMessageContaining("not found");
    }

    private DependencyProperties properties(String repositoryUrl) {
        return new DependencyProperties(
                localRepository.toString(),
                cacheDir.toString(),
                repositoryUrl,
                new DependencyProperties.Limits(
                        DataSize.ofKilobytes(2),
                        DataSize.ofKilobytes(2),
                        DataSize.ofMegabytes(1),
                        100_000,
                        10_000,
                        1_000,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5)));
    }

    private static String sha1(byte[] payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(payload));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
