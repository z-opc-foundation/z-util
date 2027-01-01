package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.attribute.ExceptionsAttribute;
import com.zifang.util.bc.bytecode.model.attribute.LineNumberTable;
import com.zifang.util.bc.bytecode.model.attribute.LocalVariableTable;
import com.zifang.util.bc.bytecode.model.attribute.SignatureAttribute;
import com.zifang.util.bc.bytecode.model.constantpool.*;
import com.zifang.util.bc.bytecode.model.field.FieldInfo;
import com.zifang.util.bc.bytecode.model.instruction.Instruction;
import com.zifang.util.bc.bytecode.model.instruction.InstructionSequence;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.model.readtype.U1;
import com.zifang.util.bc.bytecode.model.readtype.U2;
import com.zifang.util.bc.bytecode.model.readtype.U4;

import java.util.*;
import java.util.Map.Entry;

/**
 * 源码生成器
 * <p>
 * 将 ClassFile 反编译为 Java 源代码。
 */
public class SrcCreator {

    private static final String INDENT = "\t\t";
    private static final java.util.regex.Pattern TYPE_DESCRIPTOR_PATTERN =
            java.util.regex.Pattern.compile("L([\\w/$]+);");

    /**
     * 根据 ClassFile 对象，生成 Java 源代码
     *
     * @param classFile ClassFile 对象
     * @return Java 源代码字符串
     */
    public static String createJavaFileSrc(ClassFile classFile) {
        StringBuilder sb = new StringBuilder();

        // 获取常量池
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();

        // 获取类名
        String thisClassQualified = classFile.getClassName();
        if (thisClassQualified == null || thisClassQualified.isEmpty()) {
            thisClassQualified = "UnknownClass";
        }
        int lastSlash = thisClassQualified.lastIndexOf("/");
        String thisClassSimple = thisClassQualified.substring(lastSlash + 1);

        // 包声明：默认包（内部名无 '/'）不输出 package
        if (lastSlash >= 0) {
            String packageName = thisClassQualified.substring(0, lastSlash).replace("/", ".");
            if (!packageName.isEmpty()) {
                sb.append("package ").append(packageName).append(";\n\n");
            }
        }

        // 收集导入
        Set<String> imports = collectImports(classFile);
        for (String imp : imports) {
            sb.append("import ").append(imp).append(";\n");
        }
        if (!imports.isEmpty()) {
            sb.append("\n");
        }

        // 类定义开始
        String accessFlag = AccessFlagConvertor.classAccessFlagConvertor(
                String.format("%04X", classFile.getAccessFlag().value));
        sb.append(accessFlag).append("class ").append(thisClassSimple).append("{\n\n");

        // 字段
        for (int i = 0; i < classFile.fieldInfo.getFieldCount(); i++) {
            FieldInfo fieldInfo = classFile.fieldInfo.getField(i);
            String fieldSrc = generateFieldSrc(fieldInfo, classFile);
            if (fieldSrc != null) {
                sb.append(fieldSrc);
            }
        }

        // 方法
        for (int i = 0; i < classFile.methodInfo.getMethodCount(); i++) {
            MethodInfo methodInfo = classFile.methodInfo.getMethod(i);
            String methodSrc = generateMethodSrc(methodInfo, classFile, thisClassSimple);
            if (methodSrc != null) {
                sb.append(methodSrc);
            }
        }

        sb.append("}\n");
        return sb.toString();
    }

    /**
     * 收集需要的导入
     */
    private static Set<String> collectImports(ClassFile classFile) {
        Set<String> imports = new TreeSet<>();
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();
        String className = classFile.getClassName();
        int lastSlash = className.lastIndexOf('/');
        String currentPackage = lastSlash < 0 ? "" : className.substring(0, lastSlash).replace('/', '.');

        for (int i = 0; i < classFile.fieldInfo.getFieldCount(); i++) {
            FieldInfo fieldInfo = classFile.fieldInfo.getField(i);
            collectDescriptorImports(getUtf8String(poolList, fieldInfo.getDescriptorIndex().value - 1),
                    currentPackage, imports);
        }
        for (int i = 0; i < classFile.methodInfo.getMethodCount(); i++) {
            MethodInfo methodInfo = classFile.methodInfo.getMethod(i);
            collectDescriptorImports(getUtf8String(poolList, methodInfo.getDescriptorIndex().value - 1),
                    currentPackage, imports);
        }
        return imports;
    }

    /**
     * 从 JVM 描述符中提取外部类型并登记导入。
     */
    private static void collectDescriptorImports(String descriptor, String currentPackage, Set<String> imports) {
        if (descriptor == null || descriptor.isEmpty()) {
            return;
        }
        java.util.regex.Matcher matcher = TYPE_DESCRIPTOR_PATTERN.matcher(descriptor);
        while (matcher.find()) {
            String internalName = matcher.group(1);
            if (internalName.indexOf('$') >= 0) {
                continue;
            }
            String qualified = internalName.replace('/', '.');
            if (qualified.startsWith("java.lang.")) {
                continue;
            }
            int dot = qualified.lastIndexOf('.');
            String pkg = dot < 0 ? "" : qualified.substring(0, dot);
            if (pkg.equals(currentPackage)) {
                continue;
            }
            imports.add(qualified);
        }
    }

    /**
     * 生成字段源代码
     */
    private static String generateFieldSrc(FieldInfo fieldInfo, ClassFile classFile) {
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();

        // 访问标志
        String accessFlag = AccessFlagConvertor.fieldAccessFlagConvertor(
                String.format("%04X", fieldInfo.getAccessFlags().value));

        // 字段名
        int nameIndex = fieldInfo.getNameIndex().value - 1;
        String fieldName = getUtf8String(poolList, nameIndex);

        // 描述符
        int descIndex = fieldInfo.getDescriptorIndex().value - 1;
        String descriptor = getUtf8String(poolList, descIndex);

        // 字段类型：如有 Signature 属性且含泛型，按 SignatureRenderer 渲染（descriptor 仅作简单名依据）
        SignatureAttribute signatureAttr = findAttribute(SignatureAttribute.class, fieldInfo.getAttributes());
        String fieldType;
        if (signatureAttr != null && signatureAttr.getSignatureText() != null) {
            fieldType = SignatureRenderer.renderFieldType(signatureAttr.getSignatureText(),
                    ParamsConvertor.paramsConvertorFieldType(descriptor));
        } else {
            fieldType = ParamsConvertor.paramsConvertorFieldType(descriptor);
        }

        return "\t" + accessFlag + fieldType + " " + fieldName + ";\n";
    }

    /**
     * 生成方法源代码
     */
    private static String generateMethodSrc(MethodInfo methodInfo, ClassFile classFile, String thisClassSimple) {
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();

        // 方法名
        int nameIndex = methodInfo.getNameIndex().value - 1;
        String methodName = getUtf8String(poolList, nameIndex);

        // 描述符
        int descIndex = methodInfo.getDescriptorIndex().value - 1;
        String descriptor = getUtf8String(poolList, descIndex);

        // 访问标志
        String accessFlag = AccessFlagConvertor.methodAccessFlagConvertor(
                String.format("%04X", methodInfo.getAccessFlags().value));

        // 构造方法处理
        boolean constructor = "<init>".equals(methodName);
        if (constructor) {
            methodName = thisClassSimple;
        }

        // 方法签名（抛异常）
        SignatureAttribute signatureAttr = findAttribute(SignatureAttribute.class, methodInfo.getAttributes());
        ExceptionsAttribute exceptionsAttr = findAttribute(ExceptionsAttribute.class, methodInfo.getAttributes());
        String methodSignature = jointMethodReturnNameParams(methodName, constructor, descriptor,
                signatureAttr == null ? null : signatureAttr.getSignatureText(),
                exceptionsAttr == null ? Collections.emptyList() : exceptionsAttr.getExceptionClassNames());

        // 异常在抛 1.6 以下独立写，现在合并在签名里
        String exceptions = "";

        // 判断是否是抽象或 native 方法
        short accessValue = methodInfo.getAccessFlags().value;
        boolean isAbstract = (accessValue & 0x0400) != 0;
        boolean isNative = (accessValue & 0x0100) != 0;
        boolean isStatic = (accessValue & 0x0008) != 0;

        // 静态初始化方法
        if ("<clinit>".equals(methodName)) {
            return generateStaticInitializer(methodInfo, classFile, thisClassSimple);
        }

        if (isAbstract || isNative) {
            return "\t" + accessFlag + methodSignature + exceptions + ";\n\n";
        }

        // 获取 Code 属性
        Code codeAttr = findCodeAttribute(methodInfo);

        StringBuilder methodBody = new StringBuilder();
        methodBody.append("\t").append(accessFlag).append(methodSignature)
                .append(exceptions).append("{\n");

        if (codeAttr != null) {
            // 收集局部变量表
            Map<Integer, String> localVars = new LinkedHashMap<>();
            if (!isStatic) {
                localVars.put(0, "this");
            }
            collectLocalVariables(codeAttr, classFile, localVars);

            // 生成方法体；有异常表时按 PC 区间切出 try/catch 各段
            List<SourceLine> lines = decompileSourceLines(codeAttr, classFile, thisClassSimple, localVars);
            String body = wrapWithTryCatch(codeAttr, lines, localVars);

            methodBody.append(body);
        }

        methodBody.append("\t}\n\n");
        return methodBody.toString();
    }

    /**
     * 生成静态初始化块
     */
    private static String generateStaticInitializer(MethodInfo methodInfo, ClassFile classFile, String thisClassSimple) {
        Code codeAttr = findCodeAttribute(methodInfo);
        if (codeAttr == null) {
            return "";
        }

        Map<Integer, String> localVars = new LinkedHashMap<>();
        String body = decompileMethodBody(codeAttr, classFile, thisClassSimple, localVars);

        // 清理 return; 语句
        body = body.replace("\t\treturn;\n", "");
        // body 现在是 "\t\ti = 0;\n" 格式
        if (body.trim().isEmpty()) {
            return "";  // 空初始化块不生成
        }

        // 将 body 的缩进从 \t\t 改为 \t（static 块内一层缩进）
        body = body.replace("\t\t", "\t");

        StringBuilder sb = new StringBuilder();
        sb.append("\tstatic {\n");
        sb.append(body);
        sb.append("\t}\n\n");
        return sb.toString();
    }

    /**
     * 生成方法体
     */
    private static String decompileMethodBody(Code codeAttr, ClassFile classFile,
                                              String thisClassName, Map<Integer, String> localVars) {
        List<SourceLine> lines = decompileSourceLines(codeAttr, classFile, thisClassName, localVars);
        return renderLines(lines);
    }

    /**
     * 按行号生成方法体语句，并保留每条语句覆盖的 PC 区间，供 try/catch 切段使用。
     */
    private static List<SourceLine> decompileSourceLines(Code codeAttr, ClassFile classFile,
                                                         String thisClassName, Map<Integer, String> localVars) {
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();
        List<DecompilerInstruction> instructions = decodeInstructions(codeAttr.getCode(), poolList);

        // 设置行号
        Map<Integer, Integer> pcToLine = new HashMap<>();
        if (codeAttr.getAttributes() != null) {
            for (AbstractAttribute attr : codeAttr.getAttributes()) {
                if (attr instanceof LineNumberTable) {
                    LineNumberTable lnt = (LineNumberTable) attr;
                    for (LineNumberTable.LineNumberInfo lni : lnt.getLineNumberTable()) {
                        pcToLine.put((int) lni.getStartPc().value, (int) lni.getLineNumber().value);
                    }
                }
            }
        }

        // 按 PC 顺序设置行号，没有行号的指令继承前一条指令的行号
        int lastLine = 0;
        for (DecompilerInstruction inst : instructions) {
            Integer line = pcToLine.get(inst.pc);
            if (line != null && line > 0) {
                lastLine = line;
            }
            inst.lineNumber = lastLine;
        }

        // 按行号分组
        Map<Integer, List<DecompilerInstruction>> instructionsByLine = new LinkedHashMap<>();
        for (DecompilerInstruction inst : instructions) {
            int line = inst.lineNumber > 0 ? inst.lineNumber : 0;
            instructionsByLine.computeIfAbsent(line, k -> new ArrayList<>()).add(inst);
        }

        List<SourceLine> lines = new ArrayList<>();
        for (Entry<Integer, List<DecompilerInstruction>> entry : instructionsByLine.entrySet()) {
            List<DecompilerInstruction> lineInstrs = entry.getValue();
            if (lineInstrs.isEmpty()) continue;

            String javaStmt = generateJavaStatement(lineInstrs, poolList, thisClassName, localVars);
            if (javaStmt != null && !javaStmt.isEmpty()) {
                int startPc = Integer.MAX_VALUE;
                int endPc = -1;
                for (DecompilerInstruction inst : lineInstrs) {
                    startPc = Math.min(startPc, inst.pc);
                    endPc = Math.max(endPc, inst.pc);
                }
                lines.add(new SourceLine(startPc, endPc, javaStmt));
            }
        }
        return lines;
    }

    private static String renderLines(List<SourceLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (SourceLine line : lines) {
            sb.append(INDENT).append(line.text).append("\n");
        }
        if (sb.length() == 0) {
            sb.append(INDENT).append("// (empty method)\n");
        }
        return sb.toString();
    }

    /**
     * 从字节码指令生成一行 Java 语句
     */
    private static String generateJavaStatement(List<DecompilerInstruction> instructions,
                                                List<AbstractConstantPool> poolList,
                                                String thisClassName,
                                                Map<Integer, String> localVars) {
        if (instructions.isEmpty()) {
            return "";
        }

        // 分离 return 指令和其他指令
        List<DecompilerInstruction> nonReturnInstrs = new ArrayList<>();
        boolean hasReturn = false;
        String returnOpcode = null;
        for (DecompilerInstruction inst : instructions) {
            if ("return".equals(inst.opcode) || inst.opcode.endsWith("return")) {
                hasReturn = true;
                returnOpcode = inst.opcode;
            } else {
                nonReturnInstrs.add(inst);
            }
        }

        StringBuilder result = new StringBuilder();

        // 先处理非 return 指令
        if (!nonReturnInstrs.isEmpty()) {
            // 第一步：过滤掉 invokespecial <init>（构造方法调用）
            List<DecompilerInstruction> filtered = new ArrayList<>();
            for (DecompilerInstruction inst : nonReturnInstrs) {
                if ("invokespecial".equals(inst.opcode) && inst.operand != null) {
                    // 检查是否是 <init> 方法
                    String methodName = resolveMethodName((Integer) inst.operand, poolList);
                    if ("<init>".equals(methodName)) {
                        continue; // 跳过构造方法调用
                    }
                }
                filtered.add(inst);
            }
            nonReturnInstrs = filtered;

            // 检查静态字段赋值: iconst_1 putstatic #13
            String staticFieldAssign = matchStaticFieldAssignment(nonReturnInstrs, poolList, localVars);
            if (staticFieldAssign != null) {
                result.append(staticFieldAssign);
            } else {
                // 检查实例字段赋值: aload_0 iconst_1 putfield X
                String fieldAssign = matchFieldAssignment(nonReturnInstrs, poolList, localVars);
                if (fieldAssign != null) {
                    result.append(fieldAssign);
                } else {
                    // 检查局部变量赋值: iconst_1 istore_1
                    String varAssign = matchVariableAssignment(nonReturnInstrs, poolList, localVars);
                    if (varAssign != null) {
                        result.append(varAssign);
                    } else {
                        // 检查方法调用
                        String methodCall = matchMethodCall(nonReturnInstrs, poolList, localVars);
                        if (methodCall != null) {
                            result.append(methodCall);
                        } else {
                            // 默认：生成注释
                            StringBuilder sb = new StringBuilder();
                            for (DecompilerInstruction inst : nonReturnInstrs) {
                                // 跳过无操作数的 aload_0
                                if ("aload_0".equals(inst.opcode) && inst.operand == null) {
                                    continue;
                                }
                                if (sb.length() > 0) sb.append(" ");
                                sb.append(inst.opcode);
                                if (inst.operand != null) {
                                    sb.append(" ").append(inst.operand);
                                }
                            }
                            if (sb.length() > 0) {
                                result.append("// ").append(sb.toString());
                            }
                        }
                    }
                }
            }
        }

        // 如果有 return，追加 return 语句
        if (hasReturn) {
            if (result.length() > 0) {
                result.append("\n").append(INDENT);
            }
            if (returnOpcode != null && !"return".equals(returnOpcode)) {
                String returnValue = inferValue(nonReturnInstrs, poolList, localVars);
                if (returnValue != null) {
                    result.append("return ").append(returnValue).append(";");
                } else {
                    result.append("return;");
                }
            } else {
                result.append("return;");
            }
        }

        return result.toString();
    }

    /**
     * 匹配静态字段赋值模式: <value> putstatic #<index>
     */
    private static String matchStaticFieldAssignment(List<DecompilerInstruction> instructions,
                                                     List<AbstractConstantPool> poolList,
                                                     Map<Integer, String> localVars) {
        if (instructions.isEmpty()) return null;

        for (int i = 0; i < instructions.size(); i++) {
            DecompilerInstruction inst = instructions.get(i);
            if ("putstatic".equals(inst.opcode) && inst.operand != null) {
                // 获取字段名
                String fieldName = resolveFieldName((Integer) inst.operand, poolList);
                if (fieldName == null) {
                    fieldName = "field" + inst.operand;
                }

                // 获取赋的值（指令序列中 putstatic 之前的部分）
                String value = inferValue(instructions.subList(0, i), poolList, localVars);
                if (value == null) {
                    value = "0";
                }

                return fieldName + " = " + value + ";";
            }
        }
        return null;
    }

    /**
     * 匹配实例字段赋值模式: aload_0 <value> putfield <field_index>
     */
    private static String matchFieldAssignment(List<DecompilerInstruction> instructions,
                                               List<AbstractConstantPool> poolList,
                                               Map<Integer, String> localVars) {
        if (instructions.size() < 3) return null;

        for (int i = 0; i < instructions.size(); i++) {
            DecompilerInstruction inst = instructions.get(i);
            if ("putfield".equals(inst.opcode) && inst.operand != null) {
                if (i < 2) continue;

                // 获取字段名
                String fieldName = resolveFieldName((Integer) inst.operand, poolList);
                if (fieldName == null) {
                    fieldName = "field" + inst.operand;
                }

                // 获取赋的值
                String value = inferValue(instructions.subList(0, i), poolList, localVars);
                if (value == null) {
                    value = "/* value */";
                }

                return "this." + fieldName + " = " + value + ";";
            }
        }
        return null;
    }

    /**
     * 匹配局部变量赋值模式: <const> istore_<n> 或 <const> istore <n>
     */
    private static String matchVariableAssignment(List<DecompilerInstruction> instructions,
                                                  List<AbstractConstantPool> poolList,
                                                  Map<Integer, String> localVars) {
        if (instructions.isEmpty()) return null;

        for (int i = 0; i < instructions.size(); i++) {
            DecompilerInstruction inst = instructions.get(i);
            if (inst.opcode.startsWith("istore")) {
                Integer varIndex = null;
                if (inst.opcode.equals("istore")) {
                    varIndex = (Integer) inst.operand;
                } else {
                    varIndex = Integer.parseInt(inst.opcode.substring("istore_".length()));
                }

                if (varIndex != null) {
                    String varName = localVars.getOrDefault(varIndex, "var" + varIndex);
                    String value = inferValue(instructions.subList(0, i), poolList, localVars);
                    if (value == null) {
                        value = "0";
                    }
                    return varName + " = " + value + ";";
                }
            }
        }
        return null;
    }

    /**
     * 匹配方法调用模式：按栈机顺序还原接收者与实参，覆盖 invokeinterface。
     */
    private static String matchMethodCall(List<DecompilerInstruction> instructions,
                                          List<AbstractConstantPool> poolList,
                                          Map<Integer, String> localVars) {
        List<String> stack = new ArrayList<>();
        String lastCall = null;
        for (DecompilerInstruction inst : instructions) {
            if (inst.opcode == null) {
                continue;
            }
            switch (inst.opcode) {
                case "iconst_m1": stack.add("-1"); break;
                case "iconst_0": stack.add("0"); break;
                case "iconst_1": stack.add("1"); break;
                case "iconst_2": stack.add("2"); break;
                case "iconst_3": stack.add("3"); break;
                case "iconst_4": stack.add("4"); break;
                case "iconst_5": stack.add("5"); break;
                case "bipush":
                case "sipush":
                    if (inst.operand != null) {
                        stack.add(String.valueOf(inst.operand));
                    }
                    break;
                case "lconst_0": stack.add("0L"); break;
                case "lconst_1": stack.add("1L"); break;
                case "fconst_0": stack.add("0.0f"); break;
                case "fconst_1": stack.add("1.0f"); break;
                case "fconst_2": stack.add("2.0f"); break;
                case "dconst_0": stack.add("0.0"); break;
                case "dconst_1": stack.add("1.0"); break;
                case "ldc":
                case "ldc_w":
                case "ldc2_w":
                    if (inst.operand != null) {
                        String constant = resolveConstantValue((Integer) inst.operand, poolList);
                        if (constant != null) {
                            stack.add(constant);
                        }
                    }
                    break;
                case "aload":
                case "aload_0":
                case "aload_1":
                case "aload_2":
                case "aload_3": {
                    int slot = "aload".equals(inst.opcode)
                            ? (inst.operand instanceof Integer ? (Integer) inst.operand : 0)
                            : Integer.parseInt(inst.opcode.substring("aload_".length()));
                    String name = localVarsGet(localVars, slot);
                    if (slot == 0 && name == null) {
                        name = "this";
                    }
                    stack.add(name != null ? name : "var" + slot);
                    break;
                }
                case "getstatic": {
                    if (inst.operand != null) {
                        int index = (Integer) inst.operand;
                        String fieldName = resolveFieldName(index, poolList);
                        String ownerSimple = resolveFieldOwnerSimple(index, poolList);
                        if (fieldName != null) {
                            stack.add((ownerSimple == null ? "" : ownerSimple + ".") + fieldName);
                        }
                    }
                    break;
                }
                case "getfield": {
                    if (inst.operand != null) {
                        String fieldName = resolveFieldName((Integer) inst.operand, poolList);
                        String receiver = popOrUnknown(stack);
                        if (fieldName != null) {
                            stack.add(receiver + "." + fieldName);
                        }
                    }
                    break;
                }
                case "dup":
                    if (!stack.isEmpty()) {
                        stack.add(stack.get(stack.size() - 1));
                    }
                    break;
                case "dup2":
                    if (!stack.isEmpty()) {
                        String top = stack.get(stack.size() - 1);
                        stack.add(top);
                        stack.add(top);
                    }
                    break;
                case "pop":
                case "pop2":
                case "astore":
                case "astore_0":
                case "astore_1":
                case "astore_2":
                case "astore_3":
                case "istore":
                case "istore_0":
                case "istore_1":
                case "istore_2":
                case "istore_3":
                case "lstore":
                case "lstore_0":
                case "lstore_1":
                case "lstore_2":
                case "lstore_3":
                case "fstore":
                case "fstore_0":
                case "fstore_1":
                case "fstore_2":
                case "fstore_3":
                case "dstore":
                case "dstore_0":
                case "dstore_1":
                case "dstore_2":
                case "dstore_3":
                    if (!stack.isEmpty()) {
                        stack.remove(stack.size() - 1);
                    }
                    break;
                case "invokevirtual":
                case "invokespecial":
                case "invokestatic":
                case "invokeinterface":
                case "invokedynamic": {
                    if (inst.operand == null) {
                        break;
                    }
                    int index = constantPoolIndexOf(inst);
                    if (index <= 0) {
                        break;
                    }
                    MethodRefText ref = resolveMethodRef(index, poolList);
                    if (ref == null || ref.name == null) {
                        break;
                    }
                    String methodName = ref.name;
                    int argCount = descriptorParamCount(ref.descriptor);
                    List<String> args = new ArrayList<>();
                    for (int i = 0; i < argCount; i++) {
                        args.add(0, popOrUnknown(stack));
                    }
                    boolean staticCall = "invokestatic".equals(inst.opcode)
                            || "invokedynamic".equals(inst.opcode);
                    String receiver = null;
                    if (!staticCall) {
                        receiver = popOrUnknown(stack);
                    }
                    if ("<init>".equals(methodName) || "<clinit>".equals(methodName)) {
                        break;
                    }
                    StringBuilder call = new StringBuilder();
                    if (staticCall) {
                        if (ref.owner != null) {
                            call.append(ref.owner).append('.');
                        }
                    } else {
                        call.append(receiver).append('.');
                    }
                    call.append(methodName).append('(');
                    for (int i = 0; i < args.size(); i++) {
                        if (i > 0) {
                            call.append(", ");
                        }
                        call.append(args.get(i));
                    }
                    call.append(')');
                    String callText = call.toString();
                    lastCall = callText;
                    if (!descriptorReturnsVoid(ref.descriptor)) {
                        stack.add(callText);
                    }
                    break;
                }
                default:
                    break;
            }
        }
        return lastCall == null ? null : lastCall + ";";
    }

    /**
     * invokeinterface / invokedynamic 的操作数合并了 4 字节（u2 常量池下标 + 计数/保留字节），
     * 常量池下标只取前两字节；其它指令的操作数本身就是下标。
     */
    private static int constantPoolIndexOf(DecompilerInstruction inst) {
        if (!(inst.operand instanceof Integer)) {
            return -1;
        }
        int raw = (Integer) inst.operand;
        if ("invokeinterface".equals(inst.opcode) || "invokedynamic".equals(inst.opcode)) {
            return raw > 0xFFFF ? raw >>> 16 : raw;
        }
        return raw;
    }

    private static String popOrUnknown(List<String> stack) {
        return stack.isEmpty() ? "this" : stack.remove(stack.size() - 1);
    }

    private static final class MethodRefText {
        final String owner;
        final String name;
        final String descriptor;

        MethodRefText(String owner, String name, String descriptor) {
            this.owner = owner;
            this.name = name;
            this.descriptor = descriptor;
        }
    }

    private static MethodRefText resolveMethodRef(int constantPoolIndex, List<AbstractConstantPool> poolList) {
        if (poolList == null || constantPoolIndex <= 0 || constantPoolIndex > poolList.size()) {
            return null;
        }
        AbstractConstantPool pool = poolList.get(constantPoolIndex - 1);
        int classIndex;
        int natIndex;
        if (pool instanceof MethodRefInfo) {
            classIndex = ((MethodRefInfo) pool).getClassIndex().value;
            natIndex = ((MethodRefInfo) pool).getDescriptorIndex().value;
        } else if (pool instanceof ConstantInterfaceMethodRefInfo) {
            classIndex = ((ConstantInterfaceMethodRefInfo) pool).getClassIndex().value;
            natIndex = ((ConstantInterfaceMethodRefInfo) pool).getDescriptorIndex().value;
        } else {
            return null;
        }
        String owner = null;
        if (classIndex > 0 && classIndex <= poolList.size()) {
            AbstractConstantPool classPool = poolList.get(classIndex - 1);
            if (classPool instanceof ClassInfo) {
                int nameIdx = ((ClassInfo) classPool).getNameIndex().value - 1;
                if (nameIdx >= 0 && nameIdx < poolList.size() && poolList.get(nameIdx) instanceof Utf8Info) {
                    String internal = ((Utf8Info) poolList.get(nameIdx)).getValue();
                    owner = internal.substring(internal.lastIndexOf('/') + 1);
                }
            }
        }
        String name = null;
        String descriptor = null;
        if (natIndex > 0 && natIndex <= poolList.size()) {
            AbstractConstantPool natPool = poolList.get(natIndex - 1);
            if (natPool instanceof ConstantNameAndTypeInfo) {
                ConstantNameAndTypeInfo nat = (ConstantNameAndTypeInfo) natPool;
                int nameIdx = nat.getNameIndex().value - 1;
                int descIdx = nat.getDescriptorIndex().value - 1;
                if (nameIdx >= 0 && nameIdx < poolList.size() && poolList.get(nameIdx) instanceof Utf8Info) {
                    name = ((Utf8Info) poolList.get(nameIdx)).getValue();
                }
                if (descIdx >= 0 && descIdx < poolList.size() && poolList.get(descIdx) instanceof Utf8Info) {
                    descriptor = ((Utf8Info) poolList.get(descIdx)).getValue();
                }
            }
        }
        return new MethodRefText(owner, name, descriptor);
    }

    private static int descriptorParamCount(String descriptor) {
        if (descriptor == null) {
            return 0;
        }
        int open = descriptor.indexOf('(');
        int close = descriptor.indexOf(')');
        if (open < 0 || close < open) {
            return 0;
        }
        String params = descriptor.substring(open + 1, close);
        int count = 0;
        int i = 0;
        while (i < params.length()) {
            char c = params.charAt(i);
            if (c == 'L') {
                int semi = params.indexOf(';', i);
                i = semi < 0 ? params.length() : semi + 1;
            } else if (c == '[') {
                while (i < params.length() && params.charAt(i) == '[') {
                    i++;
                }
                if (i < params.length() && params.charAt(i) == 'L') {
                    int semi = params.indexOf(';', i);
                    i = semi < 0 ? params.length() : semi + 1;
                } else if (i < params.length()) {
                    i++;
                }
            } else {
                i++;
            }
            count++;
        }
        return count;
    }

    private static boolean descriptorReturnsVoid(String descriptor) {
        if (descriptor == null) {
            return true;
        }
        int close = descriptor.indexOf(')');
        return close < 0 || close + 1 >= descriptor.length() || descriptor.charAt(close + 1) == 'V';
    }

    private static String resolveFieldOwnerSimple(int constantPoolIndex, List<AbstractConstantPool> poolList) {
        if (poolList == null || constantPoolIndex <= 0 || constantPoolIndex > poolList.size()) {
            return null;
        }
        AbstractConstantPool pool = poolList.get(constantPoolIndex - 1);
        if (!(pool instanceof FieldRefInfo)) {
            return null;
        }
        int classIndex = ((FieldRefInfo) pool).getClassIndex().value;
        if (classIndex <= 0 || classIndex > poolList.size()) {
            return null;
        }
        AbstractConstantPool classPool = poolList.get(classIndex - 1);
        if (!(classPool instanceof ClassInfo)) {
            return null;
        }
        int nameIdx = ((ClassInfo) classPool).getNameIndex().value - 1;
        if (nameIdx < 0 || nameIdx >= poolList.size() || !(poolList.get(nameIdx) instanceof Utf8Info)) {
            return null;
        }
        String internal = ((Utf8Info) poolList.get(nameIdx)).getValue();
        return internal.substring(internal.lastIndexOf('/') + 1);
    }

    /**
     * 从指令序列推断值
     */
    private static String inferValue(List<DecompilerInstruction> instructions,
                                     List<AbstractConstantPool> poolList,
                                     Map<Integer, String> localVars) {
        if (instructions.isEmpty()) return null;

        List<String> stack = new ArrayList<>();
        for (DecompilerInstruction inst : instructions) {
            switch (inst.opcode) {
                // int 常量
                case "iconst_m1":
                    stack.add("-1");
                    break;
                case "iconst_0":
                    stack.add("0");
                    break;
                case "iconst_1":
                    stack.add("1");
                    break;
                case "iconst_2":
                    stack.add("2");
                    break;
                case "iconst_3":
                    stack.add("3");
                    break;
                case "iconst_4":
                    stack.add("4");
                    break;
                case "iconst_5":
                    stack.add("5");
                    break;
                case "bipush":
                case "sipush":
                    if (inst.operand != null) {
                        stack.add(String.valueOf(inst.operand));
                    }
                    break;
                // long 常量
                case "lconst_0":
                    stack.add("0L");
                    break;
                case "lconst_1":
                    stack.add("1L");
                    break;
                // float 常量
                case "fconst_0":
                    stack.add("0.0f");
                    break;
                case "fconst_1":
                    stack.add("1.0f");
                    break;
                case "fconst_2":
                    stack.add("2.0f");
                    break;
                // double 常量
                case "dconst_0":
                    stack.add("0.0");
                    break;
                case "dconst_1":
                    stack.add("1.0");
                    break;
                // 加载常量 (ldc) - 从常量池加载
                case "ldc":
                case "ldc_w":
                case "ldc2_w":
                    if (poolList != null && inst.operand != null) {
                        String constVal = resolveConstantValue((Integer) inst.operand, poolList);
                        if (constVal != null) {
                            stack.add(constVal);
                        }
                    }
                    break;
                // this 引用
                case "aload_0":
                    String slotZero = localVarsGet(localVars, 0);
                    if ("this".equals(slotZero)
                            || (slotZero == null && isThisReference(instructions))) {
                        stack.add("this");
                    } else if (slotZero != null) {
                        stack.add(slotZero);
                    } else {
                        stack.add("/* this */");
                    }
                    break;
                case "aload":
                case "aload_1":
                case "aload_2":
                case "aload_3":
                    int slot = inst.opcode.equals("aload")
                            ? (inst.operand instanceof Integer ? (Integer) inst.operand : -1)
                            : Integer.parseInt(inst.opcode.substring("aload_".length()));
                    String localName = localVarsGet(localVars, slot);
                    stack.add(localName != null ? localName : "/* local var */");
                    break;
                default:
                    if (!inst.opcode.startsWith("istore") && !inst.opcode.startsWith("astore")
                            && !inst.opcode.startsWith("putstatic") && !inst.opcode.startsWith("putfield")) {
                        // stack.add("/* " + inst.opcode + " */");
                    }
                    break;
            }
        }

        if (!stack.isEmpty()) {
            return stack.get(stack.size() - 1);
        }
        return null;
    }

    /**
     * 判断是否是 this 引用
     */
    private static boolean isThisReference(List<DecompilerInstruction> instructions) {
        for (DecompilerInstruction inst : instructions) {
            if ("aload_0".equals(inst.opcode)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取局部变量名
     */
    private static String localVarsGet(Map<Integer, String> localVars, int slot) {
        if (localVars == null) {
            return null;
        }
        return localVars.get(slot);
    }

    /**
     * 解析常量池中的常量值
     */
    private static String resolveConstantValue(int constantPoolIndex, List<AbstractConstantPool> poolList) {
        if (constantPoolIndex <= 0 || constantPoolIndex > poolList.size()) {
            return null;
        }
        AbstractConstantPool pool = poolList.get(constantPoolIndex - 1);
        if (pool instanceof ConstantIntegerInfo) {
            return String.valueOf(((ConstantIntegerInfo) pool).getBytes().getValue());
        } else if (pool instanceof ConstantLongInfo) {
            return ((ConstantLongInfo) pool).getBytes().getValue() + "L";
        } else if (pool instanceof ConstantFloatInfo) {
            return ((ConstantFloatInfo) pool).getBytes().getValue() + "f";
        } else if (pool instanceof ConstantDoubleInfo) {
            return String.valueOf(((ConstantDoubleInfo) pool).getBytes().getValue());
        } else if (pool instanceof ConstantStringInfo) {
            int stringIndex = ((ConstantStringInfo) pool).getStringIndex().value - 1;
            if (stringIndex >= 0 && stringIndex < poolList.size()) {
                AbstractConstantPool utf8Pool = poolList.get(stringIndex);
                if (utf8Pool instanceof Utf8Info) {
                    return "\"" + escapeJavaString(((Utf8Info) utf8Pool).getValue()) + "\"";
                }
            }
        }
        return null;
    }

    private static String escapeJavaString(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20 || c == 0x7f) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /**
     * 解析字段名
     */
    private static String resolveFieldName(int constantPoolIndex, List<AbstractConstantPool> poolList) {
        if (constantPoolIndex <= 0 || constantPoolIndex > poolList.size()) {
            return null;
        }
        AbstractConstantPool pool = poolList.get(constantPoolIndex - 1);
        if (!(pool instanceof FieldRefInfo)) {
            return null;
        }
        FieldRefInfo fieldRef = (FieldRefInfo) pool;
        int nameAndTypeIndex = fieldRef.getDescriptorIndex().value - 1;
        if (nameAndTypeIndex < 0 || nameAndTypeIndex >= poolList.size()) {
            return null;
        }
        AbstractConstantPool ntPool = poolList.get(nameAndTypeIndex);
        if (!(ntPool instanceof ConstantNameAndTypeInfo)) {
            return null;
        }
        int nameIndex = ((ConstantNameAndTypeInfo) ntPool).getNameIndex().value - 1;
        if (nameIndex < 0 || nameIndex >= poolList.size()) {
            return null;
        }
        AbstractConstantPool namePool = poolList.get(nameIndex);
        if (!(namePool instanceof Utf8Info)) {
            return null;
        }
        return ((Utf8Info) namePool).getValue();
    }

    /**
     * 解析方法名
     */
    private static String resolveMethodName(int constantPoolIndex, List<AbstractConstantPool> poolList) {
        MethodRefText ref = resolveMethodRef(constantPoolIndex, poolList);
        return ref == null ? null : ref.name;
    }

    /**
     * 解码字节码指令
     * <p>
     * 交给 {@link InstructionSequence} 统一按 opcode 展开操作数：条件跳转 / iinc /
     * invokedynamic 按规范长度推进，tableswitch / lookupswitch 按 4 字节对齐与表项数展开，
     * wide 按被修饰操作码区分长度，避免把操作数字节误当成下一条指令。
     */
    static List<DecompilerInstruction> decodeInstructions(List<U1> codeBytes,
                                                          List<AbstractConstantPool> poolList) {
        List<DecompilerInstruction> instructions = new ArrayList<>();
        if (codeBytes == null || codeBytes.isEmpty()) {
            return instructions;
        }
        byte[] raw = new byte[codeBytes.size()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = codeBytes.get(i).value;
        }

        InstructionSequence sequence = new InstructionSequence(raw);
        for (Instruction insn : sequence.instructions()) {
            String hexCode = String.format("%02x", insn.getOpcode());
            String opcodeName = CodeConvertor.codeConvertor(hexCode);
            if (opcodeName == null) {
                opcodeName = "unknown_" + hexCode;
            }

            DecompilerInstruction inst = new DecompilerInstruction();
            inst.pc = insn.getPc();
            inst.opcode = opcodeName;
            inst.lineNumber = 0;

            // 处理操作数：仅取操作数区间，switch 的对齐填充不并入操作数
            int operandBytes = insn.getOperandSize();
            if (operandBytes > 0) {
                StringBuilder operand = new StringBuilder();
                for (int j = 0; j < operandBytes; j++) {
                    operand.append(String.format("%02x", insn.operandByte(j)));
                }
                try {
                    inst.operand = Integer.parseInt(operand.toString(), 16);
                } catch (NumberFormatException e) {
                    inst.operand = operand.toString();
                }
            }

            instructions.add(inst);
        }

        return instructions;
    }

    /**
     * 收集局部变量信息
     */
    private static void collectLocalVariables(Code codeAttr, ClassFile classFile,
                                              Map<Integer, String> localVars) {
        if (codeAttr.getAttributes() == null) {
            return;
        }

        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();

        for (AbstractAttribute attr : codeAttr.getAttributes()) {
            if (!(attr instanceof LocalVariableTable)) {
                continue;
            }

            LocalVariableTable lvt = (LocalVariableTable) attr;
            for (LocalVariableTable.LocalVariableInfo lvi : lvt.getLocalVariableTable()) {
                int slotIndex = lvi.getIndex().value;
                int nameIdx = lvi.getNameIndex().value - 1;
                String name = getUtf8String(poolList, nameIdx);
                if (name != null && !name.isEmpty()) {
                    localVars.put(slotIndex, name);
                }
            }
        }
    }

    /**
     * 获取常量池中的 UTF8 字符串
     */
    private static String getUtf8String(List<AbstractConstantPool> poolList, int index) {
        if (index < 0 || index >= poolList.size()) {
            return "";
        }
        AbstractConstantPool pool = poolList.get(index);
        if (pool instanceof Utf8Info) {
            return ((Utf8Info) pool).getValue();
        }
        return "";
    }

    /**
     * 查找 Code 属性
     */
    private static Code findCodeAttribute(MethodInfo methodInfo) {
        if (methodInfo.getAttributes() == null) {
            return null;
        }
        for (AbstractAttribute attr : methodInfo.getAttributes()) {
            if (attr instanceof Code) {
                return (Code) attr;
            }
        }
        return null;
    }

    /**
     * 拼接方法返回类型、方法名和参数（带 Signature/Exceptions）。
     * <p>
     * signature 形如 {@code (paramsDescriptors)returnDescriptor}，每个分段可选含泛型。
     * exceptionNames 来自 ExceptionsAttribute，外部形式（点分）已就绪。
     * 构造方法不输出返回类型。
     */
    private static String jointMethodReturnNameParams(String methodName, boolean constructor,
                                                       String descriptor, String signature,
                                                       List<String> exceptionNames) {
        int parenOpen = descriptor.indexOf('(');
        int parenClose = descriptor.indexOf(')');
        if (parenOpen == -1 || parenClose == -1) {
            return (constructor ? "" : "void ") + methodName + "()";
        }

        String descriptorParams = descriptor.substring(parenOpen + 1, parenClose);
        String returnDesc = descriptor.substring(parenClose + 1);
        String sigParams = "";
        String sigReturn = null;
        if (signature != null) {
            int sp = signature.indexOf('(');
            int sq = signature.indexOf(')');
            if (sp >= 0 && sq > sp) {
                sigParams = signature.substring(sp + 1, sq);
                sigReturn = signature.substring(sq + 1);
            }
        }

        String convertedReturn = constructor ? null
                : (sigReturn == null
                ? ParamsConvertor.paramsConvertorFieldType(returnDesc)
                : SignatureRenderer.renderReturnType(returnDesc, sigReturn));

        List<String> descParts = splitDescriptors(descriptorParams);
        List<String> sigParts = splitDescriptors(sigParams);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < descParts.size(); i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String descPart = descParts.get(i);
            String sigForOne = i < sigParts.size() ? sigParts.get(i) : null;
            sb.append(sigForOne == null
                    ? ParamsConvertor.paramsConvertorFieldType(descPart)
                    : SignatureRenderer.renderReturnType(descPart, sigForOne));
        }

        StringBuilder signatureLine = new StringBuilder();
        if (!constructor) {
            signatureLine.append(convertedReturn).append(' ');
        }
        signatureLine.append(methodName).append('(').append(sb).append(')');
        if (!exceptionNames.isEmpty()) {
            signatureLine.append(" throws ").append(String.join(", ", exceptionNames));
        }
        return signatureLine.toString();
    }

    /**
     * 按 JVM 字段描述符切分参数，基本类型与数组也单独成项；
     * 签名参数可能带泛型（L...&lt;...&gt;;），尖括号内的分号不当成切分点。
     */
    private static List<String> splitDescriptors(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) {
            return out;
        }
        int i = 0;
        while (i < s.length()) {
            int start = i;
            while (i < s.length() && s.charAt(i) == '[') {
                i++;
            }
            if (i >= s.length()) {
                out.add(s.substring(start));
                break;
            }
            if (s.charAt(i) == 'L') {
                int depth = 0;
                i++;
                while (i < s.length()) {
                    char c = s.charAt(i);
                    if (c == '<') {
                        depth++;
                    } else if (c == '>') {
                        depth--;
                    } else if (c == ';' && depth == 0) {
                        i++;
                        break;
                    }
                    i++;
                }
                out.add(s.substring(start, Math.min(i, s.length())));
            } else if (s.charAt(i) == 'T') {
                // 类型变量签名 TT;，分号不能当成下一个参数的边界
                int semi = s.indexOf(';', i + 1);
                i = semi < 0 ? s.length() : semi + 1;
                out.add(s.substring(start, i));
            } else {
                i++;
                out.add(s.substring(start, i));
            }
        }
        return out;
    }

    private static <T extends AbstractAttribute> T findAttribute(Class<T> type, List<AbstractAttribute> attrs) {
        if (attrs == null) {
            return null;
        }
        for (AbstractAttribute a : attrs) {
            if (type.isInstance(a)) {
                return type.cast(a);
            }
        }
        return null;
    }

    /**
     * 按 exception_table 的 PC 区间把方法体切成 prefix / try / catch / suffix。
     * <p>
     * 每个 handler 区间从 handler_pc 到下一个 handler_pc（或方法尾），
     * catch 体内的语句直接由对应区间字节码生成；无法解析 catch_type 时退回未包装方法体。
     */
    private static String wrapWithTryCatch(Code codeAttr, List<SourceLine> lines,
                                           Map<Integer, String> localVars) {
        if (codeAttr == null || codeAttr.getExceptionTable().isEmpty()) {
            return renderLines(lines);
        }
        int codeLength = codeAttr.getCodeLength() == null ? 0 : codeAttr.getCodeLength().value;
        int regionStart = Integer.MAX_VALUE;
        int regionEnd = -1;
        for (Code.ExceptionInfo ei : codeAttr.getExceptionTable()) {
            int start = ei.getStartPc().value & 0xFFFF;
            int end = ei.getEndPc().value & 0xFFFF;
            if (start < regionStart) {
                regionStart = start;
            }
            if (end > regionEnd) {
                regionEnd = end;
            }
        }
        if (regionStart == Integer.MAX_VALUE || regionEnd <= regionStart) {
            return renderLines(lines);
        }

        LinkedHashMap<String, Integer> catchTypes = new LinkedHashMap<>();
        List<Integer> handlerPcs = new ArrayList<>();
        for (Code.ExceptionInfo ei : codeAttr.getExceptionTable()) {
            int catchIdx = ei.getCatchPc().value & 0xFFFF;
            String type;
            if (catchIdx == 0) {
                type = "java.lang.Throwable";
            } else {
                int i = catchIdx - 1;
                if (i < 0 || i >= codeAttr.getPoolList().size()) {
                    return renderLines(lines);
                }
                AbstractConstantPool p = codeAttr.getPoolList().get(i);
                if (!(p instanceof ClassInfo)) {
                    return renderLines(lines);
                }
                int ni = ((ClassInfo) p).getNameIndex().value - 1;
                if (ni < 0 || ni >= codeAttr.getPoolList().size()) {
                    return renderLines(lines);
                }
                AbstractConstantPool utf = codeAttr.getPoolList().get(ni);
                if (!(utf instanceof Utf8Info)) {
                    return renderLines(lines);
                }
                type = ((Utf8Info) utf).getValue().replace('/', '.');
            }
            int handlerPc = ei.getHandlerPc().value & 0xFFFF;
            catchTypes.putIfAbsent(type, handlerPc);
            if (!handlerPcs.contains(handlerPc)) {
                handlerPcs.add(handlerPc);
            }
        }
        Collections.sort(handlerPcs);

        // handler 区间互不重叠，终点取下一个 handler 起点（最后一个到方法尾）
        Map<Integer, Integer> handlerEnds = new HashMap<>();
        for (int i = 0; i < handlerPcs.size(); i++) {
            int start = handlerPcs.get(i);
            int end = i + 1 < handlerPcs.size() ? handlerPcs.get(i + 1) : codeLength;
            handlerEnds.put(start, end);
        }

        List<SourceLine> prefix = new ArrayList<>();
        List<SourceLine> tryLines = new ArrayList<>();
        List<SourceLine> suffix = new ArrayList<>();
        for (SourceLine line : lines) {
            if (inAnyHandler(line, handlerEnds)) {
                continue;
            }
            if (line.startPc < regionStart) {
                prefix.add(line);
            } else if (line.startPc < regionEnd) {
                tryLines.add(line);
            } else {
                suffix.add(line);
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(renderLines(prefix));
        if (tryLines.isEmpty()) {
            // 保护区没有可生成语句时仍保留结构，避免吞掉 catch 信息
            sb.append(INDENT).append("// (try 区间为空)\n");
        }
        sb.append("\t\ttry {\n");
        sb.append(renderLines(tryLines).replace(INDENT + "// (empty method)\n", ""));
        for (Map.Entry<String, Integer> entry : catchTypes.entrySet()) {
            sb.append("\t\t} catch (").append(entry.getKey()).append(" e) {\n");
            int hp = entry.getValue();
            List<SourceLine> handlerLines = new ArrayList<>();
            int hEnd = handlerEnds.getOrDefault(hp, codeLength);
            for (SourceLine line : lines) {
                if (line.startPc >= hp && line.startPc < hEnd) {
                    handlerLines.add(line);
                }
            }
            if (!handlerLines.isEmpty()) {
                sb.append(renderLines(handlerLines));
            }
        }
        sb.append("\t\t}\n");
        if (!suffix.isEmpty()) {
            sb.append(renderLines(suffix));
        }
        return sb.toString();
    }

    private static boolean inAnyHandler(SourceLine line, Map<Integer, Integer> handlerEnds) {
        for (Map.Entry<Integer, Integer> e : handlerEnds.entrySet()) {
            if (line.startPc >= e.getKey() && line.startPc < e.getValue()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 方法体源码行及其覆盖的 PC 区间
     */
    private static class SourceLine {
        final int startPc;
        final int endPc;
        final String text;

        SourceLine(int startPc, int endPc, String text) {
            this.startPc = startPc;
            this.endPc = endPc;
            this.text = text;
        }
    }

    /**
     * 指令内部类
     */
    static class DecompilerInstruction {
        int pc;
        String opcode;
        Object operand;
        int lineNumber;
    }
}
