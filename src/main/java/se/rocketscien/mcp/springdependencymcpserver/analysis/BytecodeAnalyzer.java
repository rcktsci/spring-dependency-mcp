package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.lang.classfile.AccessFlags;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.model.InnerTypeInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.MemberInfo;
import se.rocketscien.mcp.springdependencymcpserver.analysis.model.TypeInfo;

/**
 * Reads a class file through the JDK Class-File API: declaration, members, descriptors, generic
 * signatures and the names of nested types. No bodies.
 */
@Service
public class BytecodeAnalyzer {

    private static final ClassFile CLASS_FILE = ClassFile.of();

    private static final List<AccessFlag> MODIFIER_ORDER = List.of(
            AccessFlag.PUBLIC, AccessFlag.PROTECTED, AccessFlag.PRIVATE,
            AccessFlag.ABSTRACT, AccessFlag.STATIC, AccessFlag.FINAL,
            AccessFlag.TRANSIENT, AccessFlag.VOLATILE, AccessFlag.SYNCHRONIZED,
            AccessFlag.NATIVE, AccessFlag.STRICT, AccessFlag.VARARGS,
            AccessFlag.BRIDGE, AccessFlag.SYNTHETIC);

    public TypeInfo describe(String coordinate, String requestedFqdn, byte[] classBytes) {
        ClassModel model = CLASS_FILE.parse(classBytes);
        String className = model.thisClass().asInternalName().replace('/', '.');
        String kind = kindOf(model.flags(), model);

        List<String> warnings = new ArrayList<>();
        if (isKotlin(model)) {
            warnings.add("Kotlin class: bytecode metadata is an approximation; generic signatures may be incomplete");
        }

        List<MemberInfo> fields = new ArrayList<>();
        for (FieldModel field : model.fields()) {
            fields.add(field(field));
        }
        List<MemberInfo> constructors = new ArrayList<>();
        List<MemberInfo> methods = new ArrayList<>();
        String simpleName = simpleName(className);
        for (MethodModel method : model.methods()) {
            String name = method.methodName().stringValue();
            if (name.equals("<clinit>")) {
                continue;
            }
            if (name.equals("<init>")) {
                constructors.add(method(method, simpleName));
            } else {
                methods.add(method(method, null));
            }
        }

        return new TypeInfo(
                coordinate,
                null,
                requestedFqdn,
                className,
                "bytecode",
                kind,
                declaration(model, kind),
                genericSignature(model),
                null,
                List.of(),
                fields,
                constructors,
                methods,
                innerTypes(model),
                warnings,
                false);
    }

    /** All bytecode overloads of one method name (or one descriptor when given). */
    public List<BytecodeMethod> methods(ClassModel model, String methodName, String simpleClassName) {
        List<BytecodeMethod> result = new ArrayList<>();
        for (MethodModel method : model.methods()) {
            String name = method.methodName().stringValue();
            String matchName = name.equals("<init>") ? simpleClassName : name;
            if (!matchName.equals(methodName)) {
                continue;
            }
            result.add(new BytecodeMethod(method(method, name.equals("<init>") ? simpleClassName : null),
                                          BytecodeDisassembler.disassemble(method)));
        }
        return result;
    }

    public ClassModel parse(byte[] classBytes) {
        return CLASS_FILE.parse(classBytes);
    }

    /** One bytecode method: its member info and its disassembly (null when abstract or native). */
    public record BytecodeMethod(MemberInfo member, String bytecode) {
    }

    private static MemberInfo field(FieldModel field) {
        String name = field.fieldName().stringValue();
        String descriptor = field.fieldType().stringValue();
        String modifiers = modifiers(field.flags(), field.findAttribute(Attributes.deprecated()).isPresent());
        String constant = field.findAttribute(Attributes.constantValue())
                .map(value -> formatConstant(value.constant().constantValue()))
                .orElse(null);
        return new MemberInfo(
                name,
                modifiers + (modifiers.isEmpty() ? "" : " ") + descriptorToType(descriptor) + " " + name,
                descriptor,
                modifiers,
                null,
                List.of(),
                constant);
    }

    private static MemberInfo method(MethodModel method, String constructorName) {
        String name = method.methodName().stringValue();
        String descriptor = method.methodType().stringValue();
        String modifiers = modifiers(method.flags(), method.findAttribute(Attributes.deprecated()).isPresent());
        List<String> exceptions = method.findAttribute(Attributes.exceptions())
                .map(attribute -> attribute.exceptions().stream()
                        .map(exception -> exception.asInternalName().replace('/', '.'))
                        .toList())
                .orElse(List.of());
        String displayName = constructorName != null ? constructorName : name;
        String signature = constructorName != null
                ? modifiers + (modifiers.isEmpty() ? "" : " ") + constructorName + "("
                        + String.join(", ", BytecodeAnalyzer.parameterTypes(descriptor)) + ")"
                : modifiers + (modifiers.isEmpty() ? "" : " ") + methodSignature(displayName, descriptor);
        return new MemberInfo(
                displayName,
                signature,
                descriptor,
                modifiers,
                null,
                exceptions,
                null);
    }

    private static String kindOf(AccessFlags flags, ClassModel model) {
        if (flags.has(AccessFlag.ANNOTATION)) {
            return "annotation";
        }
        if (flags.has(AccessFlag.INTERFACE)) {
            return "interface";
        }
        if (flags.has(AccessFlag.ENUM)) {
            return "enum";
        }
        if (model.findAttribute(Attributes.record()).isPresent()) {
            return "record";
        }
        return "class";
    }

    private static String kindOf(java.util.Set<AccessFlag> flags) {
        if (flags.contains(AccessFlag.ANNOTATION)) {
            return "annotation";
        }
        if (flags.contains(AccessFlag.INTERFACE)) {
            return "interface";
        }
        if (flags.contains(AccessFlag.ENUM)) {
            return "enum";
        }
        return "class";
    }

    private static String declaration(ClassModel model, String kind) {
        StringBuilder out = new StringBuilder();
        String modifiers = modifiers(model.flags(), model.findAttribute(Attributes.deprecated()).isPresent(),
                                     kind.equals("record") ? new AccessFlag[]{AccessFlag.FINAL} : new AccessFlag[0]);
        if (!modifiers.isEmpty()) {
            out.append(modifiers).append(' ');
        }
        out.append(kind).append(' ').append(simpleName(model.thisClass().asInternalName().replace('/', '.')));
        if (kind.equals("record")) {
            model.findAttribute(Attributes.record()).ifPresent(record -> {
                out.append('(');
                List<RecordComponentInfo> components = record.components();
                for (int i = 0; i < components.size(); i++) {
                    if (i > 0) {
                        out.append(", ");
                    }
                    out.append(descriptorToType(components.get(i).descriptor().stringValue()))
                            .append(' ').append(components.get(i).name().stringValue());
                }
                out.append(')');
            });
        }
        boolean interfaceLike = kind.equals("interface") || kind.equals("annotation");
        model.superclass()
                .map(superclass -> superclass.asInternalName().replace('/', '.'))
                .filter(name -> !name.equals("java.lang.Object")
                        && !name.equals("java.lang.Enum")
                        && !name.equals("java.lang.Record"))
                .ifPresent(name -> out.append(" extends ").append(name));
        if (!model.interfaces().isEmpty()) {
            out.append(interfaceLike ? " extends " : " implements ");
            out.append(model.interfaces().stream()
                               .map(type -> type.asInternalName().replace('/', '.'))
                               .collect(Collectors.joining(", ")));
        }
        return out.toString();
    }

    private static String genericSignature(ClassModel model) {
        return model.findAttribute(Attributes.signature())
                .map(attribute -> attribute.signature().stringValue())
                .orElse(null);
    }

    private static List<InnerTypeInfo> innerTypes(ClassModel model) {
        List<InnerTypeInfo> result = new ArrayList<>();
        String className = model.thisClass().asInternalName();
        model.findAttribute(Attributes.innerClasses()).ifPresent(attribute -> {
            for (InnerClassInfo info : attribute.classes()) {
                if (info.outerClass().isEmpty()
                        || !info.outerClass().get().asInternalName().equals(className)) {
                    continue;
                }
                String binaryName = info.innerClass().asInternalName().replace('/', '.');
                String simpleName = info.innerName()
                        .map(name -> name.stringValue())
                        .orElseGet(() -> binaryName.substring(binaryName.lastIndexOf('$') + 1));
                result.add(new InnerTypeInfo(simpleName, kindOf(info.flags()), binaryName));
            }
        });
        return result;
    }

    private static boolean isKotlin(ClassModel model) {
        return model.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(attribute -> attribute.annotations().stream()
                        .anyMatch(annotation -> annotation.className().stringValue().equals("Lkotlin/Metadata;")))
                .orElse(false);
    }

    private static String modifiers(AccessFlags flags, boolean deprecated, AccessFlag... suppressed) {
        List<AccessFlag> suppressedFlags = List.of(suppressed);
        StringBuilder out = new StringBuilder();
        for (AccessFlag flag : MODIFIER_ORDER) {
            if (flags.has(flag) && !suppressedFlags.contains(flag)) {
                if (!out.isEmpty()) {
                    out.append(' ');
                }
                out.append(keyword(flag));
            }
        }
        if (deprecated) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append("deprecated");
        }
        return out.toString();
    }

    private static String keyword(AccessFlag flag) {
        return switch (flag) {
            case STRICT -> "strictfp";
            default -> flag.name().toLowerCase(Locale.ROOT);
        };
    }

    private static String simpleName(String className) {
        int dot = className.lastIndexOf('.');
        return dot >= 0 ? className.substring(dot + 1) : className;
    }

    private static String formatConstant(Object value) {
        return value instanceof String text ? '"' + text + '"' : String.valueOf(value);
    }

    /** {@code [Ljava/lang/String;} to {@code java.lang.String[]}. */
    public static String descriptorToType(String descriptor) {
        int[] position = {0};
        String type = type(descriptor, position);
        if (position[0] != descriptor.length()) {
            return descriptor;
        }
        return type;
    }

    private static String type(String descriptor, int[] position) {
        char kind = descriptor.charAt(position[0]++);
        return switch (kind) {
            case 'B' -> "byte";
            case 'C' -> "char";
            case 'D' -> "double";
            case 'F' -> "float";
            case 'I' -> "int";
            case 'J' -> "long";
            case 'S' -> "short";
            case 'Z' -> "boolean";
            case 'V' -> "void";
            case 'L' -> {
                int end = descriptor.indexOf(';', position[0]);
                String name = descriptor.substring(position[0], end).replace('/', '.');
                position[0] = end + 1;
                yield name;
            }
            case '[' -> type(descriptor, position) + "[]";
            default -> throw new IllegalArgumentException("Bad descriptor: " + descriptor);
        };
    }

    /** {@code (ILjava/lang/String;)V} with name {@code foo} to {@code void foo(int, java.lang.String)}. */
    public static String methodSignature(String name, String descriptor) {
        int close = descriptor.indexOf(')');
        if (!descriptor.startsWith("(") || close < 0) {
            return name + descriptor;
        }
        String parameters = descriptor.substring(1, close);
        String returnType = descriptor.substring(close + 1);
        List<String> types = new ArrayList<>();
        int[] position = {0};
        while (position[0] < parameters.length()) {
            types.add(type(parameters, position));
        }
        return descriptorToType(returnType) + " " + name + "(" + String.join(", ", types) + ")";
    }

    /** The readable parameter types of a method descriptor. */
    public static List<String> parameterTypes(String descriptor) {
        int close = descriptor.indexOf(')');
        if (!descriptor.startsWith("(") || close < 0) {
            return List.of();
        }
        String parameters = descriptor.substring(1, close);
        List<String> types = new ArrayList<>();
        int[] position = {0};
        while (position[0] < parameters.length()) {
            types.add(type(parameters, position));
        }
        return types;
    }
}
