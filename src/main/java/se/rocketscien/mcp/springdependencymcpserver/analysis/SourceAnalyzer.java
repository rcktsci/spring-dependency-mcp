package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.Position;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.AnnotationMemberDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.comments.JavadocComment;
import com.github.javaparser.ast.nodeTypes.NodeWithJavadoc;
import com.github.javaparser.ast.type.ReferenceType;
import com.github.javaparser.ast.type.TypeParameter;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.InnerTypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.artifact.TypeNames;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/**
 * Reads a sources jar: JavaParser turns one .java file into the declaration, javadoc, members and
 * the names of nested types. Bodies are only returned when a method is asked for explicitly.
 */
@Service
public class SourceAnalyzer {

    private final JavaParser javaParser = new JavaParser();

    public Optional<TypeInfo> describe(String coordinate, String requestedFqdn, String binaryName,
                                       String source, DependencyProperties.Limits limits) {
        Optional<TypeDeclaration<?>> found = typeOf(binaryName, source);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        TypeDeclaration<?> type = found.get();
        String kind = kindOf(type);
        return Optional.of(new TypeInfo(
                coordinate,
                null,
                requestedFqdn,
                binaryName,
                "sources",
                kind,
                declaration(type, kind),
                null,
                javadoc(type, limits),
                imports(source),
                fields(type, limits),
                constructors(type, source, limits),
                methods(type, limits),
                innerTypes(type, binaryName),
                new ArrayList<>(),
                false));
    }

    /** All overloads of one method name, with their exact source text. */
    public List<SourceMethod> methods(String binaryName, String source, String methodName,
                                      List<String> parameterTypes, DependencyProperties.Limits limits) {
        Optional<TypeDeclaration<?>> found = typeOf(binaryName, source);
        if (found.isEmpty()) {
            return List.of();
        }
        List<SourceMethod> result = new ArrayList<>();
        for (MethodDeclaration method : found.get().getMethods()) {
            if (!method.getNameAsString().equals(methodName)
                    || !matchesParameters(method.getParameters(), parameterTypes)) {
                continue;
            }
            MemberInfo member = new MemberInfo(
                    method.getNameAsString(),
                    methodSignature(method),
                    null,
                    modifiers(method.getModifiers()),
                    javadoc(method, limits),
                    method.getThrownExceptions().stream().map(Node::toString).toList(),
                    null);
            result.add(new SourceMethod(member,
                    Texts.truncate(slice(source, method.getRange()), limits.maxSourceChars()),
                    method.getParameters().size()));
        }
        for (ConstructorDeclaration constructor : found.get().getConstructors()) {
            if (!constructor.getNameAsString().equals(methodName)
                    || !matchesParameters(constructor.getParameters(), parameterTypes)) {
                continue;
            }
            MemberInfo member = new MemberInfo(
                    constructor.getNameAsString(),
                    constructorSignature(constructor),
                    null,
                    modifiers(constructor.getModifiers()),
                    javadoc(constructor, limits),
                    constructor.getThrownExceptions().stream().map(Node::toString).toList(),
                    null);
            result.add(new SourceMethod(member,
                    Texts.truncate(slice(source, constructor.getRange()), limits.maxSourceChars()),
                    constructor.getParameters().size()));
        }
        return result;
    }

    /** One source method: its member info, the exact source text and the parameter count. */
    public record SourceMethod(MemberInfo member, String source, int parameterCount) {
    }

    private Optional<TypeDeclaration<?>> typeOf(String binaryName, String source) {
        ParseResult<CompilationUnit> parsed = javaParser.parse(source);
        if (parsed.getResult().isEmpty()) {
            return Optional.empty();
        }
        List<TypeDeclaration<?>> types = parsed.getResult().get().getTypes();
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

    private static String kindOf(TypeDeclaration<?> type) {
        return switch (type) {
            case ClassOrInterfaceDeclaration declaration -> declaration.isInterface() ? "interface" : "class";
            case EnumDeclaration ignored -> "enum";
            case RecordDeclaration ignored -> "record";
            case AnnotationDeclaration ignored -> "annotation";
            default -> "class";
        };
    }

    private static String declaration(TypeDeclaration<?> type, String kind) {
        StringBuilder out = new StringBuilder();
        String modifiers = modifiers(type.getModifiers());
        if (!modifiers.isEmpty()) {
            out.append(modifiers).append(' ');
        }
        out.append(kind).append(' ').append(type.getNameAsString());
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            appendTypeParameters(out, declaration.getTypeParameters());
            if (!declaration.getExtendedTypes().isEmpty()) {
                out.append(" extends ").append(join(declaration.getExtendedTypes()));
            }
            if (!declaration.getImplementedTypes().isEmpty()) {
                out.append(" implements ").append(join(declaration.getImplementedTypes()));
            }
        } else if (type instanceof RecordDeclaration record) {
            appendTypeParameters(out, record.getTypeParameters());
            out.append('(');
            for (int i = 0; i < record.getParameters().size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                Parameter parameter = record.getParameters().get(i);
                out.append(parameter.getType()).append(' ').append(parameter.getNameAsString());
            }
            out.append(')');
            if (!record.getImplementedTypes().isEmpty()) {
                out.append(" implements ").append(join(record.getImplementedTypes()));
            }
        } else if (type instanceof EnumDeclaration declaration && !declaration.getImplementedTypes().isEmpty()) {
            out.append(" implements ").append(join(declaration.getImplementedTypes()));
        }
        return out.toString();
    }

    private static void appendTypeParameters(StringBuilder out, NodeList<TypeParameter> parameters) {
        if (!parameters.isEmpty()) {
            out.append('<').append(join(parameters)).append('>');
        }
    }

    private static String join(NodeList<? extends Node> nodes) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(nodes.get(i));
        }
        return out.toString();
    }

    private static List<String> imports(String source) {
        ParseResult<CompilationUnit> parsed = new JavaParser().parse(source);
        if (parsed.getResult().isEmpty()) {
            return List.of();
        }
        return parsed.getResult().get().getImports().stream()
                .map(importDeclaration -> (importDeclaration.isStatic() ? "static " : "")
                        + importDeclaration.getNameAsString())
                .toList();
    }

    private static List<MemberInfo> fields(TypeDeclaration<?> type, DependencyProperties.Limits limits) {
        List<MemberInfo> result = new ArrayList<>();
        for (FieldDeclaration field : type.getFields()) {
            String modifiers = modifiers(field.getModifiers());
            String javadoc = javadoc(field, limits);
            for (VariableDeclarator variable : field.getVariables()) {
                String constant = variable.getInitializer()
                        .filter(com.github.javaparser.ast.expr.Expression::isLiteralExpr)
                        .map(Node::toString)
                        .orElse(null);
                result.add(new MemberInfo(
                        variable.getNameAsString(),
                        modifiers + " " + variable.getType() + " " + variable.getNameAsString()
                                + variable.getInitializer().map(initializer -> " = " + initializer).orElse(""),
                        null,
                        modifiers,
                        javadoc,
                        List.of(),
                        constant));
            }
        }
        if (type instanceof EnumDeclaration enumDeclaration) {
            for (EnumConstantDeclaration entry : enumDeclaration.getEntries()) {
                result.add(new MemberInfo(
                        entry.getNameAsString(),
                        "enum constant " + entry.getNameAsString(),
                        null,
                        "enum constant",
                        javadoc(entry, limits),
                        List.of(),
                        null));
            }
        }
        if (type instanceof RecordDeclaration record) {
            for (Parameter component : record.getParameters()) {
                result.add(new MemberInfo(
                        component.getNameAsString(),
                        "record component " + component.getType() + " " + component.getNameAsString(),
                        null,
                        "record component",
                        null,
                        List.of(),
                        null));
            }
        }
        return result;
    }

    private static List<MemberInfo> constructors(TypeDeclaration<?> type, String source,
                                                 DependencyProperties.Limits limits) {
        List<MemberInfo> result = new ArrayList<>();
        for (ConstructorDeclaration constructor : type.getConstructors()) {
            result.add(new MemberInfo(
                    constructor.getNameAsString(),
                    constructorSignature(constructor),
                    null,
                    modifiers(constructor.getModifiers()),
                    javadoc(constructor, limits),
                    constructor.getThrownExceptions().stream().map(Node::toString).toList(),
                    null));
        }
        return result;
    }

    private static List<MemberInfo> methods(TypeDeclaration<?> type, DependencyProperties.Limits limits) {
        List<MemberInfo> result = new ArrayList<>();
        for (MethodDeclaration method : type.getMethods()) {
            result.add(new MemberInfo(
                    method.getNameAsString(),
                    methodSignature(method),
                    null,
                    modifiers(method.getModifiers()),
                    javadoc(method, limits),
                    method.getThrownExceptions().stream().map(Node::toString).toList(),
                    null));
        }
        if (type instanceof AnnotationDeclaration annotation) {
            for (BodyDeclaration<?> member : annotation.getMembers()) {
                if (member instanceof AnnotationMemberDeclaration annotationMember) {
                    result.add(new MemberInfo(
                            annotationMember.getNameAsString(),
                            annotationMember.getType() + " " + annotationMember.getNameAsString() + "()"
                                    + annotationMember.getDefaultValue().map(value -> " default " + value).orElse(""),
                            null,
                            "abstract",
                            javadoc(annotationMember, limits),
                            List.of(),
                            null));
                }
            }
        }
        return result;
    }

    private static List<InnerTypeInfo> innerTypes(TypeDeclaration<?> type, String binaryName) {
        List<InnerTypeInfo> result = new ArrayList<>();
        for (BodyDeclaration<?> member : type.getMembers()) {
            if (member instanceof TypeDeclaration<?> nested) {
                result.add(new InnerTypeInfo(
                        nested.getNameAsString(),
                        kindOf(nested),
                        binaryName + "$" + nested.getNameAsString()));
            }
        }
        return result;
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

    private static void appendThrows(StringBuilder out, NodeList<ReferenceType> exceptions) {
        if (!exceptions.isEmpty()) {
            out.append(" throws ").append(join(exceptions));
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

    private static String javadoc(NodeWithJavadoc<?> node, DependencyProperties.Limits limits) {
        return node.getJavadocComment()
                .map(JavadocComment::getContent)
                .map(String::strip)
                .map(content -> Texts.truncate(content, limits.maxJavadocChars()))
                .orElse(null);
    }

    private static boolean matchesParameters(NodeList<Parameter> parameters, List<String> wanted) {
        if (wanted.isEmpty()) {
            return true;
        }
        if (parameters.size() != wanted.size()) {
            return false;
        }
        for (int i = 0; i < wanted.size(); i++) {
            String actual = Texts.simpleTypeName(parameters.get(i).getType().asString());
            String expected = Texts.simpleTypeName(wanted.get(i));
            if (!actual.equals(expected)) {
                return false;
            }
        }
        return true;
    }

    /** The exact original text of a node, not a pretty-printed approximation. */
    static String slice(String source, Optional<Range> range) {
        if (range.isEmpty()) {
            return null;
        }
        Range value = range.get();
        int start = offset(source, value.begin);
        int end = offset(source, value.end);
        return source.substring(Math.min(start, source.length()), Math.min(Math.max(end, start), source.length()));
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
