package se.rocketscien.mcp.springdependencymcpserver.jdk;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Reads the API of every JDK LTS release from the running JDK's {@code lib/ct.sym}: entries are
 * stored as {@code <release-codes>/<module>/<path>.sig}, where each character of the first segment
 * is a release holding the class (8, 9, A=10 ... P=25). Signatures need no network; real bytecode
 * exists only for the running JDK and is read from the {@code jrt:/} filesystem.
 */
@Service
public class JdkCatalog {

    private final Path javaHome;
    private final DependencyProperties properties;
    private volatile Map<JdkVersion, Map<String, Entry>> index;

    public JdkCatalog(DependencyProperties properties) {
        this.javaHome = Path.of(System.getProperty("java.home"));
        this.properties = properties;
    }

    /** One API signature file of a JDK release. */
    public record Entry(String module, String binaryName, String path, String sigEntryName) {
    }

    public Optional<Entry> find(JdkVersion version, String fqdn) {
        Map<String, Entry> classes = index().get(version);
        for (String candidate : TypeNames.candidates(fqdn)) {
            Entry entry = classes.get(candidate);
            if (entry != null) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /** The class-file API signature from ct.sym (no method bodies, no javadoc). */
    public byte[] signatureBytes(Entry entry) {
        try (ZipFile zip = new ZipFile(ctSym().toFile())) {
            ZipEntry zipEntry = zip.getEntry(entry.sigEntryName());
            if (zipEntry == null) {
                throw new ArtifactException("JDK signature entry disappeared: " + entry.sigEntryName());
            }
            long limit = properties.limits().maxEntrySize().toBytes();
            try (InputStream in = zip.getInputStream(zipEntry)) {
                byte[] bytes = in.readNBytes((int) Math.min(limit + 1, Integer.MAX_VALUE));
                if (bytes.length > limit) {
                    throw new ArtifactException("JDK signature entry is too large: " + entry.sigEntryName());
                }
                return bytes;
            }
        } catch (IOException e) {
            throw new ArtifactException("Cannot read JDK signatures " + ctSym() + ": " + e.getMessage(), e);
        }
    }

    /** The real class file of the running JDK, when the entry belongs to it. */
    public Optional<byte[]> runtimeClassBytes(Entry entry) {
        try {
            FileSystem jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
            Path classFile = jrt.getPath("modules", entry.module(), entry.path() + ".class");
            if (!Files.isRegularFile(classFile)) {
                return Optional.empty();
            }
            return Optional.of(Files.readAllBytes(classFile));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The running JDK's own source archive, which has the module-prefixed layout. */
    public Optional<Path> currentSourceZip() {
        Path zip = javaHome.resolve("lib").resolve("src.zip");
        return Files.isRegularFile(zip) ? Optional.of(zip) : Optional.empty();
    }

    private Path ctSym() {
        return javaHome.resolve("lib").resolve("ct.sym");
    }

    private Map<JdkVersion, Map<String, Entry>> index() {
        Map<JdkVersion, Map<String, Entry>> loaded = index;
        if (loaded != null) {
            return loaded;
        }
        synchronized (this) {
            if (index == null) {
                index = loadIndex();
            }
            return index;
        }
    }

    private Map<JdkVersion, Map<String, Entry>> loadIndex() {
        Map<JdkVersion, Map<String, Entry>> result = new EnumMap<>(JdkVersion.class);
        for (JdkVersion version : JdkVersion.values()) {
            result.put(version, new java.util.HashMap<>());
        }
        try (ZipFile zip = new ZipFile(ctSym().toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry zipEntry = entries.nextElement();
                String name = zipEntry.getName();
                if (zipEntry.isDirectory() || !name.endsWith(".sig") || !name.contains("/")) {
                    continue;
                }
                String[] parts = name.split("/", 3);
                if (parts.length < 3) {
                    continue;
                }
                String releases = parts[0];
                String module = parts[1];
                String classPath = parts[2].substring(0, parts[2].length() - ".sig".length());
                if (classPath.equals("module-info") || classPath.equals("package-info")) {
                    continue;
                }
                String binaryName = classPath.replace('/', '.');
                for (JdkVersion version : JdkVersion.values()) {
                    if (releases.indexOf(version.releaseCode()) >= 0) {
                        result.get(version).putIfAbsent(binaryName, new Entry(module, binaryName, classPath, name));
                    }
                }
            }
        } catch (IOException e) {
            throw new ArtifactException("Cannot read JDK signatures " + ctSym() + ": " + e.getMessage(), e);
        }
        return result;
    }
}
