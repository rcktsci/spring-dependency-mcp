package se.rocketscien.mcp.springdependencymcpserver.artifact;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a fully qualified class name typed by an agent ({@code a.b.Outer.Inner},
 * {@code a.b.Outer$Inner}) into the names a jar actually uses.
 */
public final class TypeNames {

    private TypeNames() {
    }

    /**
     * Possible binary names, most likely first: the last segments may be nested classes, so
     * {@code a.b.Outer.Inner} can be {@code a.b.Outer$Inner} or {@code a.b$Outer$Inner}.
     */
    public static List<String> candidates(String fqdn) {
        String cleaned = fqdn == null ? "" : fqdn.trim().replace('/', '.');
        if (cleaned.isEmpty()) {
            throw new ArtifactException("fqdn is required: a fully qualified class name");
        }
        List<String> candidates = new ArrayList<>();
        if (cleaned.contains("$")) {
            candidates.add(cleaned);
        }
        String[] segments = cleaned.split("\\.");
        for (int nested = 0; nested < segments.length; nested++) {
            int packageCount = segments.length - nested - 1;
            StringBuilder candidate = new StringBuilder();
            for (int i = 0; i < packageCount; i++) {
                candidate.append(segments[i]).append('.');
            }
            for (int i = packageCount; i < segments.length; i++) {
                if (i > packageCount) {
                    candidate.append('$');
                }
                candidate.append(segments[i]);
            }
            String value = candidate.toString();
            if (!candidates.contains(value)) {
                candidates.add(value);
            }
        }
        return candidates;
    }

    /** {@code a.b.Outer$Inner} to {@code a.b}. */
    public static String packageName(String binaryName) {
        int dollar = binaryName.indexOf('$');
        String beforeNested = dollar >= 0 ? binaryName.substring(0, dollar) : binaryName;
        int dot = beforeNested.lastIndexOf('.');
        return dot >= 0 ? binaryName.substring(0, dot) : "";
    }

    /** {@code a.b.Outer$Inner$Deeper} to {@code [Outer, Inner, Deeper]}. */
    public static List<String> nestedChain(String binaryName) {
        String packageName = packageName(binaryName);
        String withoutPackage = packageName.isEmpty() ? binaryName : binaryName.substring(packageName.length() + 1);
        return List.of(withoutPackage.split("\\$"));
    }

    /** {@code a.b.Outer$Inner} to {@code a/b/Outer.java}: all nested types share one source file. */
    public static String sourceEntryName(String binaryName) {
        String packageName = packageName(binaryName);
        String topLevel = nestedChain(binaryName).getFirst() + ".java";
        return (packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/") + topLevel;
    }

    /** {@code a.b.Outer$Inner} to {@code a/b/Outer$Inner.class}. */
    public static String classEntryName(String binaryName) {
        return binaryName.replace('.', '/') + ".class";
    }
}
