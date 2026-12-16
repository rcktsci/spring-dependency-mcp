package se.rocketscien.mcp.springdependencymcpserver.jdk;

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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;
import se.rocketscien.mcp.springdependencymcpserver.config.JdkProperties;

/**
 * Finds the source file of one JDK class: the running JDK's {@code lib/src.zip} first, then a
 * single file from the OpenJDK repository, cached on disk. Only the requested class is fetched.
 */
@Service
public class JdkSourceRepository {

    private static final Logger log = LoggerFactory.getLogger(JdkSourceRepository.class);

    private final JdkCatalog catalog;
    private final JdkProperties jdkProperties;
    private final DependencyProperties properties;
    private final HttpClient httpClient;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public JdkSourceRepository(JdkCatalog catalog, JdkProperties jdkProperties, DependencyProperties properties) {
        this.catalog = catalog;
        this.jdkProperties = jdkProperties;
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.limits().connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * The source text of the entry's top-level file, or empty when no source is available. A
     * failed download is reported through {@code warnings} and never hides the API signatures.
     */
    public Optional<String> source(JdkVersion version, JdkCatalog.Entry entry, List<String> warnings) {
        String sourceFile = TypeNames.sourceEntryName(entry.binaryName());
        Optional<String> preloaded = preloadedSource(version, entry, sourceFile);
        if (preloaded.isPresent()) {
            return preloaded;
        }
        if (version.isCurrent()) {
            Optional<String> local = catalog.currentSourceZip()
                    .flatMap(srcZip -> readFromZip(srcZip, entry.module(), sourceFile));
            if (local.isPresent()) {
                return local;
            }
            warnings.add("JDK " + version.major() + " source archive is not installed; trying the OpenJDK repository");
        }
        try {
            return Optional.ofNullable(download(version, entry, sourceFile));
        } catch (ArtifactException e) {
            warnings.add("Cannot download JDK " + version.major() + " source for " + entry.binaryName() + ": "
                    + e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<String> preloadedSource(JdkVersion version, JdkCatalog.Entry entry, String sourceFile) {
        String dir = jdkProperties.sourcesDir();
        if (dir == null || dir.isBlank()) {
            return Optional.empty();
        }
        Path zipPath = Path.of(dir, version.major() + ".zip");
        if (!Files.isRegularFile(zipPath)) {
            return Optional.empty();
        }
        return readFromZip(zipPath, entry.module(), sourceFile);
    }

    private Optional<String> readFromZip(Path zipPath, String module, String sourceFile) {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            ZipEntry zipEntry = zip.getEntry(module + "/" + sourceFile);
            if (zipEntry == null) {
                zipEntry = zip.getEntry(sourceFile);
            }
            if (zipEntry == null) {
                return Optional.empty();
            }
            long limit = properties.limits().maxEntrySize().toBytes();
            try (InputStream in = zip.getInputStream(zipEntry)) {
                byte[] bytes = in.readNBytes((int) Math.min(limit + 1, Integer.MAX_VALUE));
                if (bytes.length > limit) {
                    throw new ArtifactException("JDK source file is too large: " + zipEntry.getName());
                }
                return Optional.of(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new ArtifactException("Cannot read JDK sources " + zipPath + ": " + e.getMessage(), e);
        }
    }

    private String download(JdkVersion version, JdkCatalog.Entry entry, String sourceFile) {
        Path cached = Path.of(properties.cacheDir(), "jdk", String.valueOf(version.major()), sourceFile);
        if (Files.isRegularFile(cached)) {
            return readCached(cached);
        }
        synchronized (locks.computeIfAbsent(cached.toString(), key -> new Object())) {
            if (Files.isRegularFile(cached)) {
                return readCached(cached);
            }
            URI uri = URI.create(version.sourceUrl(jdkProperties.sourcesBaseUrl(), entry.module(), sourceFile));
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(properties.limits().readTimeout())
                    .GET()
                    .build();
            HttpResponse<InputStream> response;
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException e) {
                throw new ArtifactException("cannot download " + uri + ": " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ArtifactException("interrupted while downloading " + uri, e);
            }
            try (InputStream body = response.body()) {
                int status = response.statusCode();
                if (status == 404) {
                    log.info("JDK {} source {} is not available (HTTP 404)", version.major(), uri);
                    return null;
                }
                if (status != 200) {
                    throw new ArtifactException("HTTP " + status + " for " + uri);
                }
                long maxSize = properties.limits().maxArtifactSize().toBytes();
                Files.createDirectories(cached.getParent());
                Path temp = Files.createTempFile(cached.getParent(), sourceFile.substring(sourceFile.lastIndexOf('/') + 1), ".part");
                try {
                    long total = 0;
                    byte[] buffer = new byte[8192];
                    try (OutputStream out = Files.newOutputStream(temp)) {
                        int read;
                        while ((read = body.read(buffer)) != -1) {
                            total += read;
                            if (total > maxSize) {
                                throw new ArtifactException("JDK source exceeds the size limit of " + maxSize + " bytes: " + uri);
                            }
                            out.write(buffer, 0, read);
                        }
                    }
                    Files.move(temp, cached, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    log.info("Downloaded JDK {} source {} to {}", version.major(), uri, cached);
                } finally {
                    Files.deleteIfExists(temp);
                }
                return readCached(cached);
            } catch (IOException e) {
                throw new ArtifactException("cannot store " + uri + ": " + e.getMessage(), e);
            }
        }
    }

    private static String readCached(Path cached) {
        try {
            return Files.readString(cached, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ArtifactException("Cannot read cached JDK source " + cached + ": " + e.getMessage(), e);
        }
    }
}
