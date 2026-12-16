package se.rocketscien.mcp.springdependencymcpserver.analysis;

/** Small text helpers shared by the analyzers. */
public final class Texts {

    private Texts() {
    }

    /** Cuts text to at most {@code max} characters, marking the cut explicitly. */
    public static String truncate(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, Math.max(0, max)) + "… [truncated " + (text.length() - max) + " chars]";
    }

    /** {@code java.util.Map.Entry<K, V>} to {@code Entry}: the part a user types by hand. */
    public static String simpleTypeName(String type) {
        String withoutGenerics = type.replaceAll("<.*", "").trim().replace("...", "[]");
        int dot = withoutGenerics.lastIndexOf('.');
        return dot >= 0 ? withoutGenerics.substring(dot + 1) : withoutGenerics;
    }
}
