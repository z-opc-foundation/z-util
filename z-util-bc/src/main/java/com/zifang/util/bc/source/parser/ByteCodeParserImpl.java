package com.zifang.util.bc.source.parser;

import com.zifang.util.bc.bytecode.decompile.flow.MethodFlowDecompiler;
import com.zifang.util.bc.bytecode.decompile.flow.Stmt;
import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.ConstantPoolHelper;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.attribute.ConstantValue;
import com.zifang.util.bc.bytecode.model.attribute.LocalVariableTable;
import com.zifang.util.bc.bytecode.model.attribute.RecordAttribute;
import com.zifang.util.bc.bytecode.model.attribute.SignatureAttribute;
import com.zifang.util.bc.bytecode.model.constantpool.AbstractConstantPool;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantDoubleInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantFloatInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantIntegerInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantLongInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantStringInfo;
import com.zifang.util.bc.bytecode.model.constantpool.Utf8Info;
import com.zifang.util.bc.bytecode.model.field.FieldInfo;
import com.zifang.util.bc.bytecode.model.instruction.Instruction;
import com.zifang.util.bc.bytecode.model.instruction.InstructionSequence;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import com.zifang.util.bc.bytecode.writer.ClassWriter;
import com.zifang.util.bc.source.define.ByteCodeParser;
import com.zifang.util.bc.source.generator.info.ClassInfo;
import com.zifang.util.bc.source.generator.info.MethodParameterPair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 ClassFile 模型的字节码解析实现：把 class 文件模型转换为字节码/源码共用的 ClassInfo。
 */
public class ByteCodeParserImpl implements ByteCodeParser {

    private static final Logger log = LoggerFactory.getLogger(ByteCodeParserImpl.class);

    /**
     * ByteCodeParserImpl方法。
     */
    public ByteCodeParserImpl() {
    }

    /**
     * parse方法。
     *
     * @param bytecode class 文件字节
     * @return ClassInfo类型返回值
     */
    public ClassInfo parse(byte[] bytecode) {
        if (bytecode == null || bytecode.length == 0) {
            throw new IllegalArgumentException("bytecode 不能为空");
        }
        log.debug("解析字节码，长度={}", bytecode.length);
        ClassFile classFile = ByteCodeResolver.parseFromStream(new ByteArrayInputStream(bytecode));
        return toClassInfo(classFile);
    }

    /**
     * parse方法。
     *
     * @param clazz 已加载的类
     * @return ClassInfo类型返回值
     */
    public ClassInfo parse(Class<?> clazz) {
        if (clazz == null) {
            throw new IllegalArgumentException("clazz 不能为 null");
        }
        log.debug("解析类: {}", clazz.getName());
        return toClassInfo(ByteCodeResolver.parseFromClass(clazz));
    }

    private ClassInfo toClassInfo(ClassFile classFile) {
        ConstantPoolHelper helper = new ConstantPoolHelper(classFile.getPoolInfo().getPoolList());
        String internalName = classFile.getClassName();
        if (internalName == null) {
            throw new IllegalArgumentException("字节码缺少 this_class");
        }
        int access = classFile.getAccessFlag() == null ? 0 : classFile.getAccessFlag().value;

        ClassInfo info = new ClassInfo();
        boolean interfaceType = (access & 0x0200) != 0;
        boolean annotationType = (access & 0x2000) != 0;
        info.setInterfaceType(interfaceType);
        info.setAnnotationType(annotationType);
        info.setRecordType(findAttribute(RecordAttribute.class, classFile.getAttributes()) != null);
        info.setModifiers(access & ~0x0020); // ACC_SUPER 不是 Java 源码修饰符
        int slash = internalName.lastIndexOf('/');
        info.setPackageName(slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.'));
        info.setSimpleClassName(slash < 0 ? internalName : internalName.substring(slash + 1));

        String superInternal = classFile.getSuperClassName();
        if (superInternal != null && !interfaceType && !annotationType) {
            info.setSuperClass(typeShell(superInternal));
        }
        List<ClassInfo> interfaces = new ArrayList<>();
        for (String iface : classFile.getInterfaceNames()) {
            interfaces.add(typeShell(iface));
        }
        info.setInterfaces(interfaces);

        List<com.zifang.util.bc.source.generator.info.FieldInfo> fields = new ArrayList<>();
        for (FieldInfo f : classFile.getFields()) {
            fields.add(toFieldInfo(f, classFile, helper));
        }
        info.setFields(fields);

        List<com.zifang.util.bc.source.generator.info.MethodInfo> methods = new ArrayList<>();
        for (MethodInfo m : classFile.getMethods()) {
            methods.add(toMethodInfo(m, classFile, helper, internalName));
        }
        info.setMethods(methods);
        info.setImports(collectImports(classFile, internalName));
        return info;
    }

    private static List<String> collectImports(ClassFile classFile, String selfInternalName) {
        List<AbstractConstantPool> pool = classFile.getPoolInfo() == null
                ? null : classFile.getPoolInfo().getPoolList();
        if (pool == null) {
            return new ArrayList<>();
        }
        int slash = selfInternalName.lastIndexOf('/');
        String selfPackage = slash < 0 ? "" : selfInternalName.substring(0, slash);
        java.util.TreeSet<String> imports = new java.util.TreeSet<>();
        for (AbstractConstantPool entry : pool) {
            if (!(entry instanceof com.zifang.util.bc.bytecode.model.constantpool.ClassInfo)) {
                continue;
            }
            com.zifang.util.bc.bytecode.model.constantpool.ClassInfo ci =
                    (com.zifang.util.bc.bytecode.model.constantpool.ClassInfo) entry;
            int nameIdx = ci.getNameIndex() == null ? 0 : ci.getNameIndex().intValue();
            String internal = nameIdx <= 0 || nameIdx > pool.size() ? null
                    : (pool.get(nameIdx - 1) instanceof Utf8Info
                    ? ((Utf8Info) pool.get(nameIdx - 1)).getValue() : null);
            if (internal == null || internal.isEmpty() || internal.startsWith("[")) {
                continue;
            }
            if (internal.equals(selfInternalName)) {
                continue;
            }
            int s = internal.lastIndexOf('/');
            String pkgInternal = s < 0 ? "" : internal.substring(0, s);
            if (pkgInternal.equals("java/lang")) {
                continue;
            }
            String dotted = internal.replace('/', '.').replace('$', '.');
            if (!dotted.contains(".")) {
                continue;
            }
            int lastDot = dotted.lastIndexOf('.');
            if (lastDot > 0 && !Character.isUpperCase(dotted.charAt(lastDot + 1))) {
                continue;
            }
            imports.add(dotted);
        }
        return new ArrayList<>(imports);
    }

    private static ClassInfo typeShell(String internalName) {
        ClassInfo shell = new ClassInfo();
        int slash = internalName.lastIndexOf('/');
        shell.setPackageName(slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.'));
        shell.setSimpleClassName(slash < 0 ? internalName : internalName.substring(slash + 1));
        return shell;
    }

    private static com.zifang.util.bc.source.generator.info.FieldInfo toFieldInfo(
            FieldInfo field, ClassFile classFile, ConstantPoolHelper helper) {
        String descriptor = field.getDescriptor();
        String type = descriptorToSourceType(descriptor);
        SignatureAttribute signature = findAttribute(SignatureAttribute.class, field.getAttributes());
        if (signature != null && signature.getSignatureText() != null) {
            try {
                type = com.zifang.util.bc.bytecode.decompile.core.SignatureRenderer.renderFieldType(
                        signature.getSignatureText(), type);
            } catch (RuntimeException e) {
                log.debug("字段 {} 的泛型签名无法解析，保留 descriptor 类型", field.getName(), e);
            }
        }
        com.zifang.util.bc.source.generator.info.FieldInfo out =
                new com.zifang.util.bc.source.generator.info.FieldInfo(type, field.getName());
        out.setModifiers(new int[]{field.getAccessFlags().value});
        out.setInitializer(resolveConstantValue(field, classFile, helper));
        return out;
    }

    private static String resolveConstantValue(FieldInfo field, ClassFile classFile,
                                               ConstantPoolHelper helper) {
        ConstantValue cv = findAttribute(ConstantValue.class, field.getAttributes());
        if (cv == null || cv.getConstantValueIndex() == null) {
            return "null";
        }
        int idx = cv.getConstantValueIndex().value - 1;
        List<AbstractConstantPool> pool = classFile.getPoolInfo().getPoolList();
        if (idx < 0 || idx >= pool.size()) {
            return "null";
        }
        AbstractConstantPool p = pool.get(idx);
        if (p instanceof ConstantIntegerInfo) {
            return String.valueOf(((ConstantIntegerInfo) p).getBytes().getValue());
        }
        if (p instanceof ConstantLongInfo) {
            return ((ConstantLongInfo) p).getBytes().getValue() + "L";
        }
        if (p instanceof ConstantFloatInfo) {
            return ((ConstantFloatInfo) p).getBytes().getValue() + "f";
        }
        if (p instanceof ConstantDoubleInfo) {
            return String.valueOf(((ConstantDoubleInfo) p).getBytes().getValue());
        }
        if (p instanceof ConstantStringInfo) {
            return quote(helper.stringLiteral(idx + 1));
        }
        return "null";
    }

    private static com.zifang.util.bc.source.generator.info.MethodInfo toMethodInfo(
            MethodInfo method, ClassFile classFile, ConstantPoolHelper helper, String thisInternalName) {
        com.zifang.util.bc.source.generator.info.MethodInfo out =
                new com.zifang.util.bc.source.generator.info.MethodInfo();
        out.setMethodName(method.getName());
        out.setModifier((int) method.getAccessFlags().value);

        String descriptor = method.getDescriptor();
        int parenClose = descriptor.indexOf(')');
        String paramsDesc = descriptor.substring(descriptor.indexOf('(') + 1,
                parenClose < 0 ? descriptor.length() : parenClose);
        String returnDesc = parenClose < 0 ? "V" : descriptor.substring(parenClose + 1);
        out.setReturnType(descriptorToSourceType(returnDesc));

        Code code = findAttribute(Code.class, method.getAttributes());
        Map<Integer, String> localNames = localVariableNames(code, helper);
        boolean isStatic = (method.getAccessFlags().value & 0x0008) != 0;
        int slot = isStatic ? 0 : 1;
        List<MethodParameterPair> params = new ArrayList<>();
        int pos = 0;
        while (pos < paramsDesc.length()) {
            int start = pos;
            while (pos < paramsDesc.length() && paramsDesc.charAt(pos) == '[') {
                pos++;
            }
            if (pos < paramsDesc.length() && paramsDesc.charAt(pos) == 'L') {
                int semi = paramsDesc.indexOf(';', pos);
                pos = semi < 0 ? paramsDesc.length() : semi + 1;
            } else {
                pos++;
            }
            String oneDesc = paramsDesc.substring(start, pos);
            MethodParameterPair pair = new MethodParameterPair();
            pair.setParamType(descriptorToSourceType(oneDesc));
            pair.setParamName(localNames.getOrDefault(slot, "arg" + slot));
            params.add(pair);
            slot += (oneDesc.equals("J") || oneDesc.equals("D")) ? 2 : 1;
        }
        out.setMethodParameterPairs(params);

        List<String> statements = new ArrayList<>();
        if (code != null) {
            statements.addAll(decompileStatements(code, classFile, isStatic ? null : thisInternalName));
        }
        out.setStatements(statements);
        return out;
    }

    private static Map<Integer, String> localVariableNames(Code code, ConstantPoolHelper helper) {
        Map<Integer, String> names = new LinkedHashMap<>();
        if (code == null) {
            return names;
        }
        for (LocalVariableTable lvt : findAllAttributes(LocalVariableTable.class, code.getAttributes())) {
            for (LocalVariableTable.LocalVariableInfo info : lvt.getLocalVariableTable()) {
                String name = helper.utf8(info.getNameIndex().intValue());
                if (name != null && !name.isEmpty()) {
                    names.putIfAbsent(info.getIndex().intValue(), name);
                }
            }
        }
        return names;
    }

    private static List<String> decompileStatements(Code code, ClassFile classFile, String thisInternalName) {
        List<String> statements = new ArrayList<>();
        try {
            Stmt.Block block = MethodFlowDecompiler.structure(code, thisInternalName);
            StringBuilder sb = new StringBuilder();
            block.render(sb, 0);
            for (String line : sb.toString().split("\\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    statements.add(trimmed);
                }
            }
        } catch (RuntimeException e) {
            log.warn("控制流结构化失败，退回逐指令注释: {}", thisInternalName, e);
        }
        if (statements.isEmpty()) {
            for (Instruction insn : new InstructionSequence(ClassWriter.codeBytes(code)).instructions()) {
                statements.add("// " + insn.getMnemonic());
            }
        }
        return statements;
    }

    private static String descriptorToSourceType(String descriptor) {
        if (descriptor == null || descriptor.isEmpty()) {
            return "void";
        }
        int dims = 0;
        int i = 0;
        while (i < descriptor.length() && descriptor.charAt(i) == '[') {
            dims++;
            i++;
        }
        String base;
        if (i >= descriptor.length()) {
            base = "Object";
        } else {
            switch (descriptor.charAt(i)) {
                case 'V': base = "void"; break;
                case 'Z': base = "boolean"; break;
                case 'B': base = "byte"; break;
                case 'C': base = "char"; break;
                case 'S': base = "short"; break;
                case 'I': base = "int"; break;
                case 'J': base = "long"; break;
                case 'F': base = "float"; break;
                case 'D': base = "double"; break;
                case 'L': {
                    int semi = descriptor.indexOf(';', i);
                    String internal = descriptor.substring(i + 1, semi < 0 ? descriptor.length() : semi);
                    int slash = internal.lastIndexOf('/');
                    base = (slash < 0 ? internal : internal.substring(slash + 1)).replace('$', '.');
                    break;
                }
                default:
                    base = "Object";
            }
        }
        StringBuilder out = new StringBuilder(base);
        for (int d = 0; d < dims; d++) {
            out.append("[]");
        }
        return out.toString();
    }

    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    private static <T extends AbstractAttribute> T findAttribute(Class<T> type, List<AbstractAttribute> attrs) {
        if (attrs == null) {
            return null;
        }
        for (AbstractAttribute attr : attrs) {
            if (type.isInstance(attr)) {
                return type.cast(attr);
            }
        }
        return null;
    }

    private static <T extends AbstractAttribute> List<T> findAllAttributes(Class<T> type, List<AbstractAttribute> attrs) {
        List<T> result = new ArrayList<>();
        if (attrs == null) {
            return result;
        }
        for (AbstractAttribute attr : attrs) {
            if (type.isInstance(attr)) {
                result.add(type.cast(attr));
            }
        }
        return result;
    }
}
