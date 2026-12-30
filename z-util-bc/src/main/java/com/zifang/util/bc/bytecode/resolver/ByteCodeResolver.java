package com.zifang.util.bc.bytecode.resolver;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.constantpool.*;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.AttributeFactory;
import com.zifang.util.bc.bytecode.model.constantpool.AbstractConstantPool;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantPoolInfo;
import com.zifang.util.bc.bytecode.model.inter.InterfaceIndex;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import com.zifang.util.bc.bytecode.model.field.FieldTable;
import com.zifang.util.bc.bytecode.model.inter.InterfaceIndex;
import com.zifang.util.bc.bytecode.model.method.MethodTable;
import com.zifang.util.bc.bytecode.model.readtype.U1;
import com.zifang.util.bc.bytecode.model.readtype.U2;
import com.zifang.util.bc.bytecode.model.readtype.U4;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Java字节码解析器
 * <p>
 * 用于解析.class文件，提取其中的类信息、常量池、字段、方法、属性等结构化数据。
 * 基于JVM规范实现，支持解析Java 8及以上版本的字节码文件。
 *
 * <h3>使用示例：</h3>
 * <pre>{@code
 * // 从文件解析
 * ClassFile classFile = ByteCodeResolver.parseFromFile("MyClass.class");
 *
 * // 从输入流解析
 * InputStream is = ...;
 * ClassFile classFile = ByteCodeResolver.parseFromStream(is);
 *
 * // 获取解析结果
 * System.out.println("类名: " + classFile.getClassName());
 * System.out.println("方法数: " + classFile.getMethods().size());
 * }</pre>
 *
 * @author zifang
 */
public class ByteCodeResolver {

    private final InputStream inputStream;
    private final ClassFile classFile;

    /**
     * ByteCodeResolver方法。
     * * @param inputStream InputStream类型参数
     */
    public ByteCodeResolver(InputStream inputStream) {
        this.inputStream = inputStream;
        this.classFile = new ClassFile();
    }

    /**
     * 从文件路径解析字节码
     *
     * @param filePath .class文件路径
     * @return 解析后的ClassFile对象
     */
    public static ClassFile parseFromFile(String filePath) {
        try (InputStream is = Files.newInputStream(Paths.get(filePath))) {
            return new ByteCodeResolver(is).parse();
        } catch (Exception e) {
            throw new RuntimeException("解析字节码文件失败: " + filePath, e);
        }
    }

    /**
     * 从输入流解析字节码
     *
     * @param inputStream 包含字节码的输入流
     * @return 解析后的ClassFile对象
     */
    public static ClassFile parseFromStream(InputStream inputStream) {
        return new ByteCodeResolver(inputStream).parse();
    }

    /**
     * 从 JVM 已加载的 Class 直接解析其字节码
     * <p>
     * 通过类自身的 ClassLoader 按相对资源路径读取 .class（bootstrap 类经 jrt 可见）。
     *
     * @param clazz 已加载的类
     * @return 解析后的ClassFile对象
     */
    public static ClassFile parseFromClass(Class<?> clazz) {
        if (clazz == null) {
            throw new RuntimeException("clazz 不能为 null");
        }
        if (clazz.isPrimitive() || clazz.isArray()) {
            // 基本类型与数组没有独立 class 文件，生成同构的最小 ClassFile 模型，
            // 让上层按统一模型读取类名/父类，而不是把调用方挡在异常上
            String internalName = clazz.getName().replace('.', '/');
            return syntheticClassFile(internalName, 0x0001 | 0x0010 | 0x0400);
        }
        String resource = clazz.getName().replace('.', '/') + ".class";
        InputStream is = clazz.getResourceAsStream("/" + resource);
        if (is == null) {
            ClassLoader loader = clazz.getClassLoader();
            is = loader == null
                    ? ClassLoader.getSystemResourceAsStream(resource)
                    : loader.getResourceAsStream(resource);
        }
        if (is == null) {
            is = clazz.getResourceAsStream(clazz.getSimpleName() + ".class");
        }
        if (is == null) {
            throw new RuntimeException("类字节码资源未找到: " + clazz.getName() + " -> " + resource);
        }
        try (InputStream in = is) {
            return new ByteCodeResolver(in).parse();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("解析类字节码失败: " + clazz.getName(), e);
        }
    }

    /**
     * 为无 class 文件的基本类型/数组构造最小模型（仅类名、父类与常量池）。
     */
    private static ClassFile syntheticClassFile(String internalName, int accessFlags) {
        ConstantPoolBuilder poolBuilder = new ConstantPoolBuilder();
        int thisIndex = poolBuilder.clazz(internalName);
        int superIndex = poolBuilder.clazz("java/lang/Object");
        List<AbstractConstantPool> pool = poolBuilder.build();

        ClassFile classFile = new ClassFile();
        classFile.magic = new U4(0xCAFEBABE);
        classFile.minorVersion = new U2(0);
        classFile.majorVersion = new U2(52);
        classFile.constantPoolSize = new U2(poolBuilder.constantPoolCount());
        classFile.poolInfo = new ConstantPoolInfo((short) poolBuilder.constantPoolCount());
        classFile.poolInfo.setPoolList(pool);
        classFile.accessFlag = new U2(accessFlags);
        classFile.classIndex = new U2(thisIndex);
        classFile.superClassIndex = new U2(superIndex);
        classFile.interfaceIndex = new InterfaceIndex();
        classFile.fieldInfo = new FieldTable(new java.io.ByteArrayInputStream(new byte[0]), pool, 0);
        classFile.methodInfo = new MethodTable(new java.io.ByteArrayInputStream(new byte[0]), pool, 0);
        return classFile;
    }

    /**
     * 主方法，用于命令行测试
     */
    public static void main(String[] args) {
        if (args.length == 0) {
            System.out.println("用法: java ByteCodeResolver <class文件路径>");
            System.out.println("示例: java ByteCodeResolver /path/to/MyClass.class");
            return;
        }

        String filePath = args[0];
        try {
            ClassFile classFile = parseFromFile(filePath);

            System.out.println("========== 字节码解析结果 ==========");
            System.out.println("魔数: " + String.format("0x%08X", classFile.magic.value));
            System.out.println("版本: " + classFile.majorVersion.value + "." + classFile.minorVersion.value);
            System.out.println("常量池大小: " + classFile.constantPoolSize.value);

            // 打印常量池内容
            System.out.println("\n--- 常量池内容 ---");
            for (int i = 0; i < classFile.poolInfo.getPoolList().size(); i++) {
                AbstractConstantPool pool = classFile.poolInfo.getPoolList().get(i);
                System.out.println("[" + (i + 1) + "] " + pool.getClass().getSimpleName() + ": " + pool);
            }

            System.out.println("\n解析完成: " + filePath);
        } catch (Exception e) {
            System.err.println("解析失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 执行解析
     *
     * @return 解析后的ClassFile对象
     */
    public ClassFile parse() {
        try {
            // 1. 解析魔数 magic
            parseMagic();

            // 2. 解析版本号 minor/major version
            parseVersion();

            // 3. 解析常量池 constant pool
            parseConstantPool();

            // 4. 解析访问标志 access flags
            parseAccessFlags();

            // 5. 解析类索引 this class
            parseThisClass();

            // 6. 解析父类索引 super class
            parseSuperClass();

            // 7. 解析接口表 interfaces
            parseInterfaces();

            // 8. 解析字段表 fields
            parseFields();

            // 9. 解析方法表 methods
            parseMethods();

            // 10. 解析类级属性表（InnerClasses / NestHost / NestMembers /
            //     RuntimeVisibleAnnotations / BootstrapMethods / Signature 等）
            parseClassAttributes();

            return classFile;
        } catch (Exception e) {
            throw new RuntimeException("字节码解析失败", e);
        }
    }

    /**
     * 解析魔数 (4字节)
     * 固定为 0xCAFEBABE
     */
    private void parseMagic() {
        classFile.magic = U4.read(inputStream);
        // 验证魔数
        if (classFile.magic.value != 0xCAFEBABE) {
            throw new RuntimeException("无效的字节码文件，魔数应为 0xCAFEBABE");
        }
    }

    /**
     * 解析版本号 (各2字节)
     * minor_version: 次版本号
     * major_version: 主版本号 (52=Java8, 55=Java11, 61=Java17)
     */
    private void parseVersion() {
        classFile.minorVersion = U2.read(inputStream);
        classFile.majorVersion = U2.read(inputStream);
    }

    /**
     * 解析常量池
     * constant_pool_count (2字节): 常量池计数
     * constant_pool[1..count-1]: 常量池内容
     */
    private void parseConstantPool() throws Exception {
        U2 poolCount = U2.read(inputStream);
        classFile.constantPoolSize = poolCount;

        List<AbstractConstantPool> poolList = new ArrayList<>();
        // 循环读取常量池项，注意LONG和DOUBLE类型会占用两个索引
        for (int i = 1; i < poolCount.value; i++) {
            U1 tag = U1.read(inputStream);
            AbstractConstantPool constantPool = createConstantPool(tag.value);
            constantPool.read(inputStream);
            poolList.add(constantPool);
            // LONG和DOUBLE类型占用常量池中两个位置
            if (tag.value == AbstractConstantPool.CONSTANT_LONG_INFO
                    || tag.value == AbstractConstantPool.CONSTANT_DOUBLE_INFO) {
                i++;
                // 占位保持"列表下标 == 常量池索引-1"不变式，否则后续所有按索引取池的
                // 读取（类名/字段名/方法名/属性名）在 long/double 之后整体漂移
                poolList.add(null);
            }
        }

        classFile.poolInfo = new ConstantPoolInfo((short) poolCount.value);
        classFile.poolInfo.setPoolList(poolList);
    }

    /**
     * 根据tag创建对应的常量池项
     */
    private AbstractConstantPool createConstantPool(byte tag) {
        switch (tag) {
            case AbstractConstantPool.CONSTANT_UTF8_INFO:
                return new Utf8Info(tag);
            case AbstractConstantPool.CONSTANT_INTEGER_INFO:
                return new ConstantIntegerInfo(tag);
            case AbstractConstantPool.CONSTANT_FLOAT_INFO:
                return new ConstantFloatInfo(tag);
            case AbstractConstantPool.CONSTANT_LONG_INFO:
                return new ConstantLongInfo(tag);
            case AbstractConstantPool.CONSTANT_DOUBLE_INFO:
                return new ConstantDoubleInfo(tag);
            case AbstractConstantPool.CONSTANT_CLASS_INFO:
                return new ClassInfo(tag);
            case AbstractConstantPool.CONSTANT_STRING_INFO:
                return new ConstantStringInfo(tag);
            case AbstractConstantPool.CONSTANT_FIELDREF_INFO:
                return new FieldRefInfo(tag);
            case AbstractConstantPool.CONSTANT_METHODREF_INFO:
                return new MethodRefInfo(tag);
            case AbstractConstantPool.CONSTANT_INTERFACEMETHODREF_INFO:
                return new ConstantInterfaceMethodRefInfo(tag);
            case AbstractConstantPool.CONSTANT_NAMEANDTYPE_INFO:
                return new ConstantNameAndTypeInfo(tag);
            case AbstractConstantPool.CONSTANT_METHODHANDLE_INFO:
                return new ConstantMethodHandleInfo(tag);
            case AbstractConstantPool.CONSTANT_METHODTYPE_INFO:
                return new ConstantMethodTypeInfo(tag);
            case AbstractConstantPool.CONSTANT_INVOKEDYNAMIC_INFO:
                return new ConstantInvokeDynamicInfo(tag);
            case AbstractConstantPool.CONSTANT_DYNAMIC_INFO:
                return new ConstantDynamicInfo(tag);
            case AbstractConstantPool.CONSTANT_MODULE_INFO:
                return new ConstantModuleInfo(tag);
            case AbstractConstantPool.CONSTANT_PACKAGE_INFO:
                return new ConstantPackageInfo(tag);
            default:
                throw new RuntimeException("未知的常量池类型: " + tag);
        }
    }

    /**
     * 解析访问标志 (2字节)
     * 包括: ACC_PUBLIC, ACC_FINAL, ACC_SUPER, ACC_INTERFACE, ACC_ABSTRACT 等
     */
    private void parseAccessFlags() {
        classFile.accessFlag = U2.read(inputStream);
    }

    /**
     * 解析类索引 (2字节)
     * 指向常量池中的CONSTANT_Class_info
     */
    private void parseThisClass() {
        classFile.classIndex = U2.read(inputStream);
    }

    /**
     * 解析父类索引 (2字节)
     * 指向常量池中的CONSTANT_Class_info
     * Object类的父类索引为0
     */
    private void parseSuperClass() {
        classFile.superClassIndex = U2.read(inputStream);
    }

    /**
     * 解析接口表
     * interfaces_count (2字节): 接口数量
     * interfaces[count]: 每个接口的常量池索引
     */
    private void parseInterfaces() {
        U2 interfacesCount = U2.read(inputStream);
        InterfaceIndex interfaceIndex = new InterfaceIndex();
        for (int i = 0; i < interfacesCount.value; i++) {
            interfaceIndex.addIndex(U2.read(inputStream));
        }
        classFile.interfaceIndex = interfaceIndex;
    }

    /**
     * 解析类级属性表（spec §4.1）：方法表之后是 attributes_count + attributes[]，
     * 由 {@link AttributeFactory} 按 name 路由到具体属性模型（不认识的会按
     * attribute_length 安全跳过）。
     */
    private void parseClassAttributes() {
        U2 attributesCount = U2.read(inputStream);
        List<AbstractConstantPool> poolList = classFile.poolInfo.getPoolList();
        for (int i = 0; i < attributesCount.value; i++) {
            AbstractAttribute attr = AttributeFactory.getAttributeTable(inputStream, poolList);
            classFile.addAttribute(attr);
        }
    }

    /**
     * 解析字段表
     * fields_count (2字节): 字段数量
     * fields[count]: 每个字段的结构
     */
    private void parseFields() {
        // 先读取字段数量
        U2 fieldsCount = U2.read(inputStream);
        // 字段表解析器会读取各个字段
        classFile.fieldInfo = new FieldTable(inputStream, classFile.poolInfo.getPoolList(), fieldsCount.value);
    }

    /**
     * 解析方法表
     * methods_count (2字节): 方法数量
     * methods[count]: 每个方法的结构
     */
    private void parseMethods() {
        // 先读取方法数量
        U2 methodsCount = U2.read(inputStream);
        // 方法表解析器会读取各个方法
        MethodTable methodInfo = new MethodTable(inputStream, classFile.poolInfo.getPoolList(), methodsCount.value);
        classFile.setMethodInfo(methodInfo);
    }

    /**
     * 获取解析后的ClassFile对象
     *
     * @return ClassFile对象
     */
    public ClassFile getClassFile() {
        return classFile;
    }
}
