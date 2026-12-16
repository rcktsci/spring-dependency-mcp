package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.lang.classfile.ClassModel;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MethodMatch;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;

/** Method-name and overload matching shared by the artifact and JDK introspectors. */
public final class MethodSignatures {

    private MethodSignatures() {
    }

    /** {@code of(java.lang.String)} or {@code of} to the bare method name. */
    public static String methodName(String method) {
        if (method == null || method.isBlank()) {
            throw new ArtifactException("method is required: a method name like 'of', or 'of(java.lang.String)'");
        }
        String trimmed = method.trim();
        int parenthesis = trimmed.indexOf('(');
        return parenthesis >= 0 ? trimmed.substring(0, parenthesis).trim() : trimmed;
    }

    /** Parameter types of a signature form; commas inside generics do not split parameters. */
    public static List<String> parameterTypes(String method) {
        int open = method.indexOf('(');
        int close = method.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return List.of();
        }
        String inside = method.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return List.of();
        }
        List<String> types = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inside.length(); i++) {
            char character = inside.charAt(i);
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth--;
            } else if (character == ',' && depth == 0) {
                types.add(inside.substring(start, i).trim());
                start = i + 1;
            }
        }
        types.add(inside.substring(start).trim());
        return types.stream().filter(type -> !type.isEmpty()).toList();
    }

    /** Attaches disassembly to source matches by parameter count; leftover bytecode overloads are appended. */
    public static void pairBytecode(List<MethodMatch> matches, List<BytecodeAnalyzer.BytecodeMethod> bytecodeMethods) {
        boolean[] used = new boolean[bytecodeMethods.size()];
        for (int i = 0; i < matches.size(); i++) {
            MethodMatch match = matches.get(i);
            int parameterCount = parameterCount(match.signature());
            for (int j = 0; j < bytecodeMethods.size(); j++) {
                if (used[j] || parameterCount(bytecodeMethods.get(j).member().descriptor()) != parameterCount) {
                    continue;
                }
                BytecodeAnalyzer.BytecodeMethod bytecodeMethod = bytecodeMethods.get(j);
                used[j] = true;
                matches.set(i, new MethodMatch(match.signature(),
                                               bytecodeMethod.member().descriptor(),
                                               match.modifiers(),
                                               match.javadoc(),
                                               match.exceptions(),
                                               match.source(),
                                               bytecodeMethod.bytecode()));
                break;
            }
        }
        for (int j = 0; j < bytecodeMethods.size(); j++) {
            if (!used[j]) {
                BytecodeAnalyzer.BytecodeMethod bytecodeMethod = bytecodeMethods.get(j);
                matches.add(new MethodMatch(
                        bytecodeMethod.member().signature(),
                        bytecodeMethod.member().descriptor(),
                        bytecodeMethod.member().modifiers(),
                        null,
                        bytecodeMethod.member().exceptions(),
                        null,
                        bytecodeMethod.bytecode()));
            }
        }
    }

    public static int parameterCount(String descriptorOrSignature) {
        if (descriptorOrSignature == null) {
            return 0;
        }
        if (descriptorOrSignature.startsWith("(")) {
            String inside = descriptorOrSignature.substring(1, descriptorOrSignature.indexOf(')'));
            int count = 0;
            int position = 0;
            while (position < inside.length()) {
                char kind = inside.charAt(position);
                if (kind == 'L') {
                    position = inside.indexOf(';', position) + 1;
                } else if (kind == '[') {
                    position++;
                    while (position < inside.length() && inside.charAt(position) == '[') {
                        position++;
                    }
                    if (inside.charAt(position) == 'L') {
                        position = inside.indexOf(';', position) + 1;
                    } else {
                        position++;
                    }
                } else {
                    position++;
                }
                count++;
            }
            return count;
        }
        int open = descriptorOrSignature.indexOf('(');
        int close = descriptorOrSignature.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return 0;
        }
        String inside = descriptorOrSignature.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return 0;
        }
        int count = 1;
        int depth = 0;
        for (char character : inside.toCharArray()) {
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth--;
            } else if (character == ',' && depth == 0) {
                count++;
            }
        }
        return count;
    }

    public static boolean matchesParameters(String descriptor, List<String> wanted) {
        if (wanted.isEmpty() || descriptor == null) {
            return wanted.isEmpty();
        }
        List<String> actual = BytecodeAnalyzer.parameterTypes(descriptor);
        if (actual.size() != wanted.size()) {
            return false;
        }
        for (int i = 0; i < actual.size(); i++) {
            if (!Texts.simpleTypeName(actual.get(i)).equals(Texts.simpleTypeName(wanted.get(i)))) {
                return false;
            }
        }
        return true;
    }

    public static String availableMethodNames(ClassModel model) {
        return model.methods().stream()
                .map(method -> method.methodName().stringValue())
                .filter(name -> !name.equals("<clinit>"))
                .map(name -> name.equals("<init>") ? "constructor" : name)
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));
    }
}
