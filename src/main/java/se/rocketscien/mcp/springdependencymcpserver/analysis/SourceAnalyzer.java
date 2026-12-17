package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.github.javaparser.JavaParser;
import com.github.javaparser.JavaToken;
import com.github.javaparser.ParseResult;
import com.github.javaparser.Position;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.type.ReferenceType;
import com.github.javaparser.ast.type.TypeParameter;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Turns a .java file into the text an agent asked for: the type itself as Java source with method
 * and constructor bodies cut to ';' and nested types shortened to a body comment, or the exact
 * source of matching methods. Text is edited by offsets into the original file, so javadoc,
 * annotations, modifiers and formatting stay exactly as written.
 */
@Service
public class SourceAnalyzer {

    private final JavaParser javaParser = new JavaParser();

    /**
     * The requested type as Java source: package and imports, then the type with every method and
     * constructor body replaced by ';' and every nested type replaced by
     * {@code { /* fqdn - call introspect *&#47; }}.
     */
    public Optional<String> renderType(String source, String binaryName) {
        return renderType(source, binaryName, false, false);
    }

    public Optional<String> renderType(String source, String binaryName,
                                       boolean includeMethodBodies, boolean expandNestedTypes) {
        if (includeMethodBodies && expandNestedTypes && TypeNames.nestedChain(binaryName).size() == 1) {
            return Optional.of(source);
        }
        ParseResult<CompilationUnit> parsed = javaParser.parse(source);
        if (parsed.getResult().isEmpty()) {
            return Optional.empty();
        }
        CompilationUnit unit = parsed.getResult().get();
        Optional<TypeDeclaration<?>> found = findType(unit, binaryName);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        TypeDeclaration<?> target = found.get();
        Range range = target.getRange().orElse(null);
        if (range == null) {
            return Optional.empty();
        }
        int targetStart = withPrecedingJavadocStart(source, offset(source, range.begin));
        int targetEnd = offset(source, range.end) + 1;
        List<Replacement> replacements = new ArrayList<>();
        collectReplacements(target, source, binaryName, replacements, includeMethodBodies, expandNestedTypes);
        String targetText = applyReplacements(
                source.substring(targetStart, targetEnd), replacements, targetStart);
        if (TypeNames.nestedChain(binaryName).size() > 1) {
            targetText = dedent(targetText.strip());
        }

        StringBuilder out = new StringBuilder();
        unit.getPackageDeclaration().ifPresent(pkg ->
                out.append(rangeText(source, pkg.getRange().orElseThrow())).append("\n\n"));
        NodeList<com.github.javaparser.ast.ImportDeclaration> imports = unit.getImports();
        if (!imports.isEmpty()) {
            for (com.github.javaparser.ast.ImportDeclaration importDeclaration : imports) {
                out.append(rangeText(source, importDeclaration.getRange().orElseThrow())).append('\n');
            }
            out.append('\n');
        }
        out.append(targetText.strip());
        return Optional.of(out.toString().stripTrailing() + "\n");
    }

    /** All overloads of one method name with their exact source text (javadoc included). */
    public List<SourceMethod> methods(String binaryName, String source, String methodName,
                                      List<String> parameterTypes, DependencyProperties.Limits limits) {
        ParseResult<CompilationUnit> parsed = javaParser.parse(source);
        if (parsed.getResult().isEmpty()) {
            return List.of();
        }
        Optional<TypeDeclaration<?>> found = findType(parsed.getResult().get(), binaryName);
        if (found.isEmpty()) {
            return List.of();
        }
        TypeDeclaration<?> type = found.get();
        List<SourceMethod> result = new ArrayList<>();
        for (MethodDeclaration method : type.getMethods()) {
            Map<String, String> typeVariables = typeVariables(type, method);
            if (!method.getNameAsString().equals(methodName)
                    || !matchesParameters(method.getParameters(), parameterTypes, typeVariables)) {
                continue;
            }
            MemberInfo member = new MemberInfo(
                    method.getNameAsString(),
                    methodSignature(method),
                    null,
                    modifiers(method.getModifiers()),
                    null,
                    method.getThrownExceptions().stream().map(Node::toString).toList(),
                    null);
            result.add(new SourceMethod(member,
                    Texts.truncate(sourceOfNode(source, method), limits.maxSourceChars()),
                    method.getParameters().size()));
        }
        for (ConstructorDeclaration constructor : type.getConstructors()) {
            Map<String, String> typeVariables = typeVariables(type, constructor);
            if (!constructor.getNameAsString().equals(methodName)
                    || !matchesParameters(constructor.getParameters(), parameterTypes, typeVariables)) {
                continue;
            }
            MemberInfo member = new MemberInfo(
                    constructor.getNameAsString(),
                    constructorSignature(constructor),
                    null,
                    modifiers(constructor.getModifiers()),
                    null,
                    constructor.getThrownExceptions().stream().map(Node::toString).toList(),
                    null);
            result.add(new SourceMethod(member,
                    Texts.truncate(sourceOfNode(source, constructor), limits.maxSourceChars()),
                    constructor.getParameters().size()));
        }
        return result;
    }

    /** One source method: its member info, the exact source text and the parameter count. */
    public record SourceMethod(MemberInfo member, String source, int parameterCount) {
    }

    private record Replacement(int start, int endExclusive, String text) {
    }

    private Optional<TypeDeclaration<?>> findType(CompilationUnit unit, String binaryName) {
        List<TypeDeclaration<?>> types = unit.getTypes();
        TypeDeclaration<?> current = null;
        for (String segment : TypeNames.nestedChain(binaryName)) {
            current = null;
            for (TypeDeclaration<?> type : types) {
                if (type.getNameAsString().equals(segment)) {
                    current = type;
                    break;
                }
            }
            if (current == null) {
                return Optional.empty();
            }
            types = memberTypes(current);
        }
        return Optional.ofNullable(current);
    }

    private static List<TypeDeclaration<?>> memberTypes(TypeDeclaration<?> type) {
        List<TypeDeclaration<?>> result = new ArrayList<>();
        for (BodyDeclaration<?> member : type.getMembers()) {
            if (member instanceof TypeDeclaration<?> nested) {
                result.add(nested);
            }
        }
        return result;
    }

    private static void collectReplacements(TypeDeclaration<?> type, String source, String binaryName,
                                            List<Replacement> replacements,
                                            boolean includeMethodBodies, boolean expandNestedTypes) {
        for (BodyDeclaration<?> member : type.getMembers()) {
            if (member instanceof MethodDeclaration method) {
                if (!includeMethodBodies) {
                    method.getBody().ifPresent(body ->
                            cutBlockToSemicolon(source, body.getRange().orElseThrow(), replacements));
                }
            } else if (member instanceof ConstructorDeclaration constructor) {
                if (!includeMethodBodies) {
                    cutBlockToSemicolon(source, constructor.getBody().getRange().orElseThrow(), replacements);
                }
            } else if (member instanceof CompactConstructorDeclaration compact) {
                if (!includeMethodBodies) {
                    cutBlockToSemicolon(source, compact.getBody().getRange().orElseThrow(), replacements);
                }
            } else if (member instanceof TypeDeclaration<?> nested) {
                if (expandNestedTypes) {
                    collectReplacements(nested, source, binaryName + "$" + nested.getNameAsString(),
                            replacements, includeMethodBodies, true);
                } else {
                    int[] braces = blockBraces(source, nested);
                    if (braces != null) {
                        String fqdn = binaryName + "$" + nested.getNameAsString();
                        replacements.add(new Replacement(braces[0], braces[1],
                                "{ /* " + fqdn + " - call introspect */ }"));
                    }
                }
            }
        }
        if (!(includeMethodBodies && expandNestedTypes) && type instanceof EnumDeclaration enumDeclaration) {
            for (EnumConstantDeclaration entry : enumDeclaration.getEntries()) {
                if (!entry.getClassBody().isEmpty()) {
                    int[] braces = blockBraces(source, entry);
                    if (braces != null) {
                        replacements.add(new Replacement(braces[0], braces[1], "{ /* enum constant body */ }"));
                    }
                }
            }
        }
    }

    /** Replaces the body block and the whitespace before it with ';'. */
    private static void cutBlockToSemicolon(String source, Range bodyRange, List<Replacement> replacements) {
        int start = offset(source, bodyRange.begin);
        while (start > 0 && Character.isWhitespace(source.charAt(start - 1))) {
            start--;
        }
        int end = offset(source, bodyRange.end) + 1;
        replacements.add(new Replacement(start, end, ";"));
    }

    /** The offsets [openBrace, closeBraceExclusive) of the last brace block of a node. */
    private static int[] blockBraces(String source, Node node) {
        var tokenRange = node.getTokenRange().orElse(null);
        if (tokenRange == null) {
            return null;
        }
        int depth = 0;
        int closeEnd = offset(source, tokenRange.getEnd().getRange().orElseThrow().end) + 1;
        for (JavaToken token = tokenRange.getEnd(); token != null; token = token.getPreviousToken().orElse(null)) {
            String text = token.getText();
            if (text.equals("}")) {
                depth++;
            } else if (text.equals("{")) {
                depth--;
                if (depth == 0) {
                    int open = offset(source, token.getRange().orElseThrow().begin);
                    return new int[]{open, closeEnd};
                }
            }
            if (token == tokenRange.getBegin()) {
                break;
            }
        }
        return null;
    }

    private static String applyReplacements(String segment, List<Replacement> replacements, int segmentStart) {
        List<Replacement> inside = replacements.stream()
                .filter(replacement -> replacement.start() >= segmentStart)
                .sorted(Comparator.comparingInt(Replacement::start))
                .toList();
        StringBuilder out = new StringBuilder();
        int cursor = 0;
        for (Replacement replacement : inside) {
            int start = replacement.start() - segmentStart;
            int end = Math.min(replacement.endExclusive() - segmentStart, segment.length());
            if (start < cursor || start > segment.length()) {
                continue;
            }
            out.append(segment, cursor, start).append(replacement.text());
            cursor = end;
        }
        out.append(segment, cursor, segment.length());
        return out.toString();
    }

    private static String sourceOfNode(String source, Node node) {
        Range range = node.getRange().orElseThrow();
        int start = withPrecedingJavadocStart(source, offset(source, range.begin));
        int end = offset(source, range.end) + 1;
        return source.substring(Math.min(start, source.length()), Math.min(end, source.length()));
    }

    /** Includes the javadoc comment right before a node, even when blank lines separate them. */
    private static int withPrecedingJavadocStart(String source, int nodeStart) {
        int cursor = nodeStart;
        while (cursor > 0 && Character.isWhitespace(source.charAt(cursor - 1))) {
            cursor--;
        }
        if (cursor >= 2 && source.charAt(cursor - 2) == '*' && source.charAt(cursor - 1) == '/') {
            int open = source.lastIndexOf("/**", cursor - 2);
            if (open >= 0) {
                String comment = source.substring(open, cursor);
                if (comment.indexOf("*/", 3) == comment.length() - 2) {
                    return open;
                }
            }
        }
        return nodeStart;
    }

    private static String rangeText(String source, Range range) {
        int start = offset(source, range.begin);
        int end = Math.min(offset(source, range.end) + 1, source.length());
        return source.substring(Math.min(start, end), end);
    }

    private static String dedent(String text) {
        String[] lines = text.split("\n", -1);
        int indent = Integer.MAX_VALUE;
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            int spaces = 0;
            while (spaces < line.length() && (line.charAt(spaces) == ' ' || line.charAt(spaces) == '\t')) {
                spaces++;
            }
            indent = Math.min(indent, spaces);
        }
        if (indent == Integer.MAX_VALUE || indent == 0) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i > 0) {
                out.append('\n');
            }
            out.append(line.length() >= indent ? line.substring(indent) : line.stripLeading());
        }
        return out.toString();
    }

    private static Map<String, String> typeVariables(TypeDeclaration<?> target, Node member) {
        Map<String, String> variables = new LinkedHashMap<>();
        Node current = target;
        while (current != null) {
            if (current instanceof ClassOrInterfaceDeclaration declaration) {
                for (TypeParameter parameter : declaration.getTypeParameters()) {
                    putTypeVariable(variables, parameter);
                }
            } else if (current instanceof RecordDeclaration record) {
                for (TypeParameter parameter : record.getTypeParameters()) {
                    putTypeVariable(variables, parameter);
                }
            }
            current = current.getParentNode().orElse(null);
        }
        if (member instanceof MethodDeclaration method) {
            for (TypeParameter parameter : method.getTypeParameters()) {
                putTypeVariable(variables, parameter);
            }
        } else if (member instanceof ConstructorDeclaration constructor) {
            for (TypeParameter parameter : constructor.getTypeParameters()) {
                putTypeVariable(variables, parameter);
            }
        }
        return variables;
    }

    private static void putTypeVariable(Map<String, String> variables, TypeParameter parameter) {
        String erasure = "Object";
        if (!parameter.getTypeBound().isEmpty()) {
            erasure = Texts.simpleTypeName(parameter.getTypeBound().getFirst().toString());
        }
        variables.put(parameter.getNameAsString(), erasure);
    }

    private static boolean matchesParameters(NodeList<Parameter> parameters, List<String> wanted,
                                             Map<String, String> typeVariables) {
        if (wanted.isEmpty()) {
            return true;
        }
        if (parameters.size() != wanted.size()) {
            return false;
        }
        for (int i = 0; i < wanted.size(); i++) {
            String actual = normalizeActual(parameters.get(i), typeVariables);
            String expected = Texts.simpleTypeName(wanted.get(i));
            if (!actual.equals(expected)) {
                return false;
            }
        }
        return true;
    }

    private static String normalizeActual(Parameter parameter, Map<String, String> typeVariables) {
        String raw = parameter.getType().asString();
        if (parameter.isVarArgs()) {
            raw = raw + "[]";
        }
        String simple = Texts.simpleTypeName(raw);
        boolean array = simple.endsWith("[]");
        String base = array ? simple.substring(0, simple.length() - 2) : simple;
        if (typeVariables.containsKey(base)) {
            base = typeVariables.get(base);
        }
        return array ? base + "[]" : base;
    }

    private static String methodSignature(MethodDeclaration method) {
        StringBuilder out = new StringBuilder();
        String modifiers = modifiers(method.getModifiers());
        if (!modifiers.isEmpty()) {
            out.append(modifiers).append(' ');
        }
        appendTypeParameters(out, method.getTypeParameters());
        if (!method.getTypeParameters().isEmpty()) {
            out.append(' ');
        }
        out.append(method.getType()).append(' ').append(method.getNameAsString()).append('(');
        out.append(parameters(method.getParameters()));
        out.append(')');
        appendThrows(out, method.getThrownExceptions());
        return out.toString();
    }

    private static String constructorSignature(ConstructorDeclaration constructor) {
        StringBuilder out = new StringBuilder();
        String modifiers = modifiers(constructor.getModifiers());
        if (!modifiers.isEmpty()) {
            out.append(modifiers).append(' ');
        }
        out.append(constructor.getNameAsString()).append('(').append(parameters(constructor.getParameters())).append(')');
        appendThrows(out, constructor.getThrownExceptions());
        return out.toString();
    }

    private static void appendTypeParameters(StringBuilder out, NodeList<TypeParameter> parameters) {
        if (!parameters.isEmpty()) {
            out.append('<');
            for (int i = 0; i < parameters.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(parameters.get(i));
            }
            out.append('>');
        }
    }

    private static void appendThrows(StringBuilder out, NodeList<ReferenceType> exceptions) {
        if (!exceptions.isEmpty()) {
            out.append(" throws ");
            for (int i = 0; i < exceptions.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(exceptions.get(i));
            }
        }
    }

    private static String parameters(NodeList<Parameter> parameters) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parameters.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            Parameter parameter = parameters.get(i);
            out.append(parameter.getType());
            out.append(parameter.isVarArgs() ? "..." : "");
            out.append(' ').append(parameter.getNameAsString());
        }
        return out.toString();
    }

    private static String modifiers(NodeList<com.github.javaparser.ast.Modifier> modifiers) {
        StringBuilder out = new StringBuilder();
        for (com.github.javaparser.ast.Modifier modifier : modifiers) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(modifier.getKeyword().asString());
        }
        return out.toString();
    }

    /** The exact original text of a node, not a pretty-printed approximation. */
    static String slice(String source, Optional<Range> range) {
        if (range.isEmpty()) {
            return null;
        }
        Range value = range.get();
        int start = offset(source, value.begin);
        int end = Math.min(offset(source, value.end) + 1, source.length());
        return source.substring(Math.min(start, end), end);
    }

    private static int offset(String source, Position position) {
        int line = 1;
        int index = 0;
        while (line < position.line && index < source.length()) {
            int newline = source.indexOf('\n', index);
            if (newline < 0) {
                return source.length();
            }
            index = newline + 1;
            line++;
        }
        return Math.min(index + position.column - 1, source.length());
    }
}
