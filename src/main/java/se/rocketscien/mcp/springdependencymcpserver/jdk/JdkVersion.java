package se.rocketscien.mcp.springdependencymcpserver.jdk;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;

/**
 * The JDK LTS releases an agent may inspect. Each version knows its single-character code in the
 * JDK's {@code lib/ct.sym} (8, 9, A=10 ... P=25) and where OpenJDK publishes its sources.
 */
public enum JdkVersion {

    JDK8(8, '8', "jdk8u", "master"),
    JDK11(11, 'B', "jdk", "jdk-11-ga"),
    JDK17(17, 'H', "jdk", "jdk-17-ga"),
    JDK21(21, 'L', "jdk", "jdk-21-ga"),
    JDK25(25, 'P', "jdk", "jdk-25-ga");

    private final int major;
    private final char releaseCode;
    private final String sourceRepo;
    private final String sourceRef;

    JdkVersion(int major, char releaseCode, String sourceRepo, String sourceRef) {
        this.major = major;
        this.releaseCode = releaseCode;
        this.sourceRepo = sourceRepo;
        this.sourceRef = sourceRef;
    }

    public int major() {
        return major;
    }

    public char releaseCode() {
        return releaseCode;
    }

    public boolean isCurrent() {
        return major == Runtime.version().feature();
    }

    public static JdkVersion of(int value) {
        for (JdkVersion version : values()) {
            if (version.major == value) {
                return version;
            }
        }
        throw new ArtifactException("Unsupported jdkVersion " + value + ": supported LTS versions are 8, 11, 17, 21, 25");
    }

    public static JdkVersion current() {
        for (JdkVersion version : values()) {
            if (version.isCurrent()) {
                return version;
            }
        }
        return JDK25;
    }

    /**
     * Repository-relative path of a JDK source file: the module layout for JDK 11+, the legacy
     * {@code jdk/src/share/classes} layout for JDK 8.
     *
     * @param module     module name from ct.sym, e.g. {@code java.base}
     * @param sourceFile package path ending in {@code .java}, e.g. {@code java/util/List.java}
     */
    public String sourcePath(String module, String sourceFile) {
        return this == JDK8 ? "jdk/src/share/classes/" + sourceFile : "src/" + module + "/share/classes/" + sourceFile;
    }

    public String sourceUrl(String baseUrl, String module, String sourceFile) {
        String base = baseUrl.replaceAll("/+$", "");
        return base + "/" + sourceRepo + "/" + sourceRef + "/" + sourcePath(module, sourceFile);
    }
}
