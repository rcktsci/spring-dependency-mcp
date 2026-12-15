package se.rocketscien.mcp.springdependencymcpserver.artifact;

import java.util.regex.Pattern;

/**
 * A single Maven coordinate {@code groupId:artifactId:version}. Every part is restricted to a
 * conservative character set, so a coordinate can never escape the repository directory.
 */
public record ArtifactCoordinate(String groupId, String artifactId, String version) {

    private static final Pattern PART = Pattern.compile("[A-Za-z0-9._-]+");

    public static ArtifactCoordinate parse(String coordinate) {
        if (coordinate == null || coordinate.isBlank()) {
            throw new ArtifactException("coordinate is required: groupId:artifactId:version");
        }
        String[] parts = coordinate.trim().split(":", -1);
        if (parts.length != 3) {
            throw new ArtifactException("Invalid coordinate '" + coordinate
                    + "': expected groupId:artifactId:version");
        }
        for (String part : parts) {
            if (!PART.matcher(part).matches() || part.equals(".") || part.equals("..")) {
                throw new ArtifactException("Invalid coordinate '" + coordinate + "': '"
                        + part + "' must match " + PART.pattern() + " and must not be '.' or '..'");
            }
        }
        return new ArtifactCoordinate(parts[0], parts[1], parts[2]);
    }

    public String jarFileName() {
        return artifactId + "-" + version + ".jar";
    }

    public String sourcesJarFileName() {
        return artifactId + "-" + version + "-sources.jar";
    }

    /** Repository-relative path of a file of this artifact, using forward slashes. */
    public String relativePath(String fileName) {
        return groupId.replace('.', '/') + "/" + artifactId + "/" + version + "/" + fileName;
    }

    @Override
    public String toString() {
        return groupId + ":" + artifactId + ":" + version;
    }
}
