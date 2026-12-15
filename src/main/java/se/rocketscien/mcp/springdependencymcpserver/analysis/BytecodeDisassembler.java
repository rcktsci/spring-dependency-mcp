package se.rocketscien.mcp.springdependencymcpserver.analysis;

import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LineNumber;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the JVM instructions of one method body with offsets, resolved branches and the
 * exception table - the raw bytecode an agent asked for, not source-like pseudocode.
 */
public final class BytecodeDisassembler {

    private BytecodeDisassembler() {
    }

    public static String disassemble(MethodModel method) {
        CodeModel code = method.code().orElse(null);
        if (code == null) {
            return null;
        }

        Map<Label, Integer> offsets = new IdentityHashMap<>();
        int bci = 0;
        for (CodeElement element : code) {
            if (element instanceof LabelTarget target) {
                offsets.put(target.label(), bci);
            } else if (element instanceof Instruction instruction) {
                bci += instruction.sizeInBytes();
            }
        }

        StringBuilder out = new StringBuilder();
        bci = 0;
        for (CodeElement element : code) {
            if (element instanceof Instruction instruction) {
                String operands = operands(instruction, offsets);
                String line = String.format(Locale.ROOT, "%5d: %-16s", bci, mnemonic(instruction));
                if (!operands.isEmpty()) {
                    line = line + " " + operands;
                }
                out.append(line.stripTrailing()).append('\n');
                bci += instruction.sizeInBytes();
            } else if (element instanceof LineNumber line) {
                out.append("       // line ").append(line.line()).append('\n');
            }
        }

        List<ExceptionCatch> handlers = code.exceptionHandlers();
        if (!handlers.isEmpty()) {
            out.append("Exception table:\n");
            out.append("   from    to  target type\n");
            for (ExceptionCatch handler : handlers) {
                out.append(String.format(Locale.ROOT, "%7d %5d %7d   %s%n",
                                             offsets.getOrDefault(handler.tryStart(), -1),
                                             offsets.getOrDefault(handler.tryEnd(), -1),
                                             offsets.getOrDefault(handler.handler(), -1),
                                             handler.catchType()
                                                     .map(type -> type.asInternalName().replace('/', '.'))
                                                     .orElse("any")));
            }
        }
        return out.toString();
    }

    private static String mnemonic(Instruction instruction) {
        return instruction.opcode().name().toLowerCase(Locale.ROOT);
    }

    private static String operands(Instruction instruction, Map<Label, Integer> offsets) {
        return switch (instruction) {
            case InvokeInstruction invoke -> invoke.owner().asInternalName() + "."
                    + invoke.name().stringValue() + ":" + invoke.type().stringValue();
            case FieldInstruction field -> field.owner().asInternalName() + "."
                    + field.name().stringValue() + ":" + field.type().stringValue();
            case InvokeDynamicInstruction indy -> indy.name().stringValue() + ":" + indy.type().stringValue();
            case BranchInstruction branch -> String.valueOf(offsets.get(branch.target()));
            case LoadInstruction load -> String.valueOf(load.slot());
            case StoreInstruction store -> String.valueOf(store.slot());
            case IncrementInstruction increment -> increment.slot() + ", " + increment.constant();
            case ConstantInstruction constant -> constantOperand(constant);
            case NewObjectInstruction newObject -> newObject.className().asInternalName();
            case NewReferenceArrayInstruction array -> array.componentType().asInternalName();
            case NewMultiArrayInstruction multi -> multi.arrayType().asInternalName() + " dims=" + multi.dimensions();
            case NewPrimitiveArrayInstruction primitive -> primitive.typeKind().toString().toLowerCase(Locale.ROOT);
            case TypeCheckInstruction check -> check.type().asInternalName();
            case ArrayLoadInstruction load -> load.typeKind().toString().toLowerCase(Locale.ROOT);
            case ArrayStoreInstruction store -> store.typeKind().toString().toLowerCase(Locale.ROOT);
            case TableSwitchInstruction table -> switchOperands(table.defaultTarget(), table.cases(), offsets);
            case LookupSwitchInstruction lookup -> switchOperands(lookup.defaultTarget(), lookup.cases(), offsets);
            default -> "";
        };
    }

    private static String constantOperand(ConstantInstruction constant) {
        return switch (constant) {
            case ConstantInstruction.ArgumentConstantInstruction argument -> String.valueOf(argument.constantValue());
            case ConstantInstruction.LoadConstantInstruction load -> formatConstant(load.constantValue());
            // Intrinsic constants (iconst_0, aconst_null, ...) carry their value in the mnemonic.
            default -> "";
        };
    }

    private static String formatConstant(ConstantDesc value) {
        return switch (value) {
            case null -> "null";
            case String text -> '"' + text + '"';
            case ClassDesc classDesc -> classDesc.displayName() + ".class";
            case MethodTypeDesc methodType -> methodType.descriptorString();
            default -> String.valueOf(value);
        };
    }

    private static String switchOperands(Label defaultTarget, List<SwitchCase> cases, Map<Label, Integer> offsets) {
        StringBuilder out = new StringBuilder("{");
        for (SwitchCase switchCase : cases) {
            out.append(switchCase.caseValue()).append(": ").append(offsets.get(switchCase.target())).append(", ");
        }
        out.append("default: ").append(offsets.get(defaultTarget)).append('}');
        return out.toString();
    }
}
