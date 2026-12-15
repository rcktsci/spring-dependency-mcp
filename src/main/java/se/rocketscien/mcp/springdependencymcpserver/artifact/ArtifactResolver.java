package se.rocketscien.mcp.springdependencymcpserver.artifact;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Resolves one artifact file at a time: the mounted local Maven repository first, then the cache,
 * then a bounded HTTPS download. Never touches the POM or transitive dependencies.
 */
@Service
public class ArtifactResolver {

    private static final Logger log = LoggerFactory.getLogger(ArtifactResolver.class);

    private final DependencyProperties properties;
    private final HttpClient httpClient;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public ArtifactResolver(DependencyProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.limits().connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** The binary jar; throws when it is neither mounted nor downloadable. */
    public Path resolveJar(ArtifactCoordinate coordinate) {
        Path path = resolve(coordinate, coordinate.jarFileName());
        if (path == null) {
            throw new ArtifactException("Artifact not found: " + coordinate);
        }
        return path;
    }

    /** The sources jar; null when the artifact has no published sources. */
    public Path resolveSources(ArtifactCoordinate coordinate) {
        return resolve(coordinate, coordinate.sourcesJarFileName());
    }

    private Path resolve(ArtifactCoordinate coordinate, String fileName) {
        String relative = coordinate.relativePath(fileName);
        Path local = Path.of(properties.localRepository()).resolve(relative);
        if (Files.isRegularFile(local)) {
            return local;
        }
        Path cached = Path.of(properties.cacheDir()).resolve(relative);
        if (Files.isRegularFile(cached)) {
            return cached;
        }
        synchronized (locks.computeIfAbsent(cached.toString(), key -> new Object())) {
            if (Files.isRegularFile(cached)) {
                return cached;
            }
            try {
                download(coordinate, fileName, cached);
                return cached;
            } catch (ArtifactNotFoundException e) {
                log.info("{} is not available: {}", coordinate, e.getMessage());
                return null;
            }
        }
    }

    private void download(ArtifactCoordinate coordinate, String fileName, Path target) {
        URI uri = artifactUri(coordinate, fileName);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(properties.limits().readTimeout())
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new ArtifactException("Cannot download " + uri + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ArtifactException("Interrupted while downloading " + uri, e);
        }

        try (InputStream body = response.body()) {
            int status = response.statusCode();
            if (status == 404) {
                throw new ArtifactNotFoundException("HTTP 404 for " + uri);
            }
            if (status != 200) {
                throw new ArtifactException("Download failed with HTTP " + status + ": " + uri);
            }
            long maxSize = properties.limits().maxArtifactSize().toBytes();
            long contentLength = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (contentLength > maxSize) {
                throw new ArtifactException("Artifact is too large (" + contentLength + " bytes, limit "
                        + maxSize + "): " + uri);
            }
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), fileName, ".part");
            try {
                long copied = copyBounded(body, temp, maxSize, uri);
                verifyChecksum(uri, temp);
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                log.info("Downloaded {} ({} bytes) to {}", uri, copied, target);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new ArtifactException("Cannot store " + uri + ": " + e.getMessage(), e);
        }
    }

    private URI artifactUri(ArtifactCoordinate coordinate, String fileName) {
        String base = properties.repositoryUrl().replaceAll("/+$", "");
        return URI.create(base + "/" + coordinate.relativePath(fileName));
    }

    private static long copyBounded(InputStream in, Path target, long maxSize, URI uri) throws IOException {
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxSize) {
                    throw new ArtifactException("Artifact exceeds the size limit of " + maxSize
                            + " bytes: " + uri);
                }
                out.write(buffer, 0, read);
            }
            return total;
        }
    }

    /** Best effort: verifies the published .sha1 when there is one, never fails a good download. */
    private void verifyChecksum(URI artifactUri, Path file) {
        URI checksumUri = URI.create(artifactUri + ".sha1");
        try {
            HttpRequest request = HttpRequest.newBuilder(checksumUri)
                    .timeout(properties.limits().connectTimeout())
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    return;
                }
                byte[] published = body.readNBytes(512);
                String expected = new String(published, StandardCharsets.US_ASCII).trim()
                        .split("\\s+")[0].toLowerCase(Locale.ROOT);
                String actual = sha1(file);
                if (!expected.equals(actual)) {
                    throw new ArtifactException("Checksum mismatch for " + artifactUri
                            + ": repository says " + expected + ", downloaded file is " + actual);
                }
            }
        } catch (IOException e) {
            log.warn("Cannot verify checksum of {}: {}", artifactUri, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is not available", e);
        }
    }

    /** Internal: the repository answered 404, which for a sources jar is a normal outcome. */
    static final class ArtifactNotFoundException extends RuntimeException {

        ArtifactNotFoundException(String message) {
            super(message);
        }
    }
}
