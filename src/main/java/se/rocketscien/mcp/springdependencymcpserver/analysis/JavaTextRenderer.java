package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.util.ArrayList;
import java.util.List;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.InnerTypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodMatch;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodResult;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;

/** Renders the answers of both tools as Java source text or raw bytecode text instead of JSON. */
public final class JavaTextRenderer {

    private JavaTextRenderer() {
    }

    /** Adds warnings as leading comment lines to rendered Java source. */
    public static String withWarnings(String source, List<String> warnings) {
        if (warnings.isEmpty()) {
            return source;
        }
        StringBuilder out = new StringBuilder();
        for (String warning : warnings) {
            out.append("// warning: ").append(warning).append('\n');
        }
        out.append(source);
        return out.toString();
    }

    /**
     * A Java-like stub built from class-file metadata, for artifacts without sources: package,
     * declaration, fields, constructors, methods without bodies and shortened nested types.
     */
    public static String renderBytecodeType(TypeInfo info, String origin, List<String> warnings) {
        StringBuilder out = new StringBuilder();
        out.append("// origin: ").append(origin).append(", javadoc/annotations omitted\n");
        for (String warning : warnings) {
            out.append("// warning: ").append(warning).append('\n');
        }
        out.append('\n');
        String packageName = TypeNames.packageName(info.className());
        if (!packageName.isEmpty()) {
            out.append("package ").append(packageName).append(";\n\n");
        }
        out.append(info.declaration()).append(" {\n");
        for (MemberInfo field : info.fields()) {
            out.append("    ").append(field.signature());
            if (field.constantValue() != null) {
                out.append(" = ").append(field.constantValue());
            }
            out.append(";\n");
        }
        for (MemberInfo constructor : info.constructors()) {
            out.append("    ").append(constructor.signature());
            appendThrows(out, constructor.exceptions());
            out.append(";\n");
        }
        for (MemberInfo method : info.methods()) {
            out.append("    ").append(method.signature());
            appendThrows(out, method.exceptions());
            out.append(";\n");
        }
        for (InnerTypeInfo inner : info.innerClasses()) {
            out.append("    ").append(keyword(inner.kind())).append(' ').append(inner.name())
                    .append(" { /* ").append(inner.fqdn()).append(" - call introspect */ }\n");
        }
        out.append("}\n");
        return out.toString();
    }

    /**
     * Renders matching overloads: source blocks for source matches, stub signatures for metadata-only
     * matches, and a bytecode section (descriptor + JVM instructions) when requested and available.
     */
    public static String renderMethods(MethodResult result, boolean bytecodeRequested) {
        StringBuilder out = new StringBuilder();
        boolean anySource = result.matches().stream().anyMatch(match -> match.source() != null);
        boolean anyMetadataOnly = result.matches().stream().anyMatch(match -> match.source() == null);
        if (!anySource && anyMetadataOnly) {
            out.append("// origin: ").append(result.origin()).append(", javadoc/annotations omitted\n");
        }
        for (String warning : result.warnings()) {
            out.append("// warning: ").append(warning).append('\n');
        }
        if (out.length() > 0) {
            out.append('\n');
        }
        if (result.matches().isEmpty()) {
            if (result.warnings().isEmpty()) {
                out.append("// warning: no matching methods\n");
            }
            return out.toString().stripTrailing() + "\n";
        }

        List<String> blocks = new ArrayList<>();
        for (MethodMatch match : result.matches()) {
            StringBuilder block = new StringBuilder();
            if (match.source() != null) {
                block.append(match.source().strip()).append('\n');
            } else if (!bytecodeRequested || match.bytecode() == null) {
                block.append(match.signature());
                appendThrows(block, match.exceptions());
                block.append(";\n");
            }
            if (bytecodeRequested && match.bytecode() != null) {
                if (block.length() > 0) {
                    block.append('\n');
                }
                block.append("// bytecode: ").append(match.signature()).append('\n');
                if (match.descriptor() != null) {
                    block.append("// descriptor: ").append(match.descriptor()).append('\n');
                }
                block.append(match.bytecode().stripTrailing()).append('\n');
            }
            blocks.add(block.toString().stripTrailing());
        }
        out.append(String.join("\n\n", blocks)).append('\n');
        return out.toString();
    }

    private static void appendThrows(StringBuilder out, List<String> exceptions) {
        if (exceptions != null && !exceptions.isEmpty()) {
            out.append(" throws ").append(String.join(", ", exceptions));
        }
    }

    private static String keyword(String kind) {
        return switch (kind) {
            case "interface" -> "interface";
            case "enum" -> "enum";
            case "record" -> "record";
            case "annotation" -> "@interface";
            default -> "class";
        };
    }
}
