package se.rocketscien.mcp.springdependencymcpserver.artifact;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * A jar opened for reading single entries under a hard uncompressed-size budget: an entry is never
 * read past its limit and the sum of everything read through one instance is capped too.
 */
public final class ArtifactJar implements Closeable {

    private final ZipFile zip;
    private final long maxEntryBytes;
    private final long maxTotalBytes;
    private long totalRead;

    private ArtifactJar(ZipFile zip, long maxEntryBytes, long maxTotalBytes) {
        this.zip = zip;
        this.maxEntryBytes = maxEntryBytes;
        this.maxTotalBytes = maxTotalBytes;
    }

    public static ArtifactJar open(Path path, DependencyProperties.Limits limits) throws IOException {
        return new ArtifactJar(new ZipFile(path.toFile()),
                               limits.maxEntrySize().toBytes(),
                               limits.maxTotalUncompressed().toBytes());
    }

    public boolean contains(String entryName) {
        return zip.getEntry(entryName) != null;
    }

    /** Reads a class file; null when the entry is absent. */
    public byte[] readBytes(String entryName) throws IOException {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return null;
        }
        long declared = entry.getSize();
        if (declared > maxEntryBytes) {
            throw new ArtifactException("Entry '" + entryName + "' is too large (" + declared
                    + " bytes, limit " + maxEntryBytes + ")");
        }
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] bytes = in.readNBytes((int) Math.min(maxEntryBytes + 1, Integer.MAX_VALUE));
            if (bytes.length > maxEntryBytes) {
                throw new ArtifactException("Entry '" + entryName + "' exceeds the entry limit of "
                        + maxEntryBytes + " bytes");
            }
            account(entryName, bytes.length);
            return bytes;
        }
    }

    /** Reads a text entry as UTF-8; null when the entry is absent. */
    public String readText(String entryName) throws IOException {
        byte[] bytes = readBytes(entryName);
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private void account(String entryName, long bytes) {
        totalRead += bytes;
        if (totalRead > maxTotalBytes) {
            throw new ArtifactException("Reading '" + entryName + "' exceeded the total uncompressed limit of "
                    + maxTotalBytes + " bytes");
        }
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}
