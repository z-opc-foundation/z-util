package com.zifang.util.bc.bytecode.decompile.flow;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 控制流结构化：夹具的 if/else、while、do-while、for、tableswitch、lookupswitch
 * 都要还原成对应的 Java 形状，而不是一堆 goto。
 */
public class MethodFlowDecompilerTest {

    private static Code codeOf(String methodName) {
        InputStream is = MethodFlowDecompilerTest.class
                .getResourceAsStream("/testclass/FlowFixture.class");
        assertNotNull( is, "夹具字节码资源未找到");
        ClassFile classFile = ByteCodeResolver.parseFromStream(is);
        assertNotNull( classFile, "夹具里应有方法 " + methodName);
        for (MethodInfo method : classFile.getMethods()) {
            if (methodName.equals(method.getName())) {
                Code code = MethodFlowDecompiler.findCode(method.getAttributes());
                assertNotNull( code, "方法 " + methodName + " 应有 Code 属性");
                return code;
            }
        }
        throw new AssertionError("夹具里没有方法 " + methodName);
    }

    private static String decompile(String methodName) {
        return MethodFlowDecompiler.decompileBody(codeOf(methodName), "testclass.FlowFixture");
    }

    @Test
    public void ifElseKeepsBothBranches() {
        String body = decompile("ifElse");
        assertTrue( body.contains("if ("), "顺序落下的块是 then 分支: " + body);
        assertTrue( body.contains("* 2"), "then 体应保留: " + body);
        assertTrue( body.contains("} else {"), "跳转目标不是汇合点时应成为 else: " + body);
    }

    @Test
    public void whileLoopBecomesWhile() {
        String body = decompile("whileLoop");
        assertTrue( body.contains("while ("), "头块带条件应是 while: " + body);
        assertTrue( body.contains("= i +"), "循环体应保留: " + body);
        assertTrue( !body.contains("goto"), "不该残留 goto: " + body);
    }

    @Test
    public void doWhileKeepsBodyBeforeCondition() {
        String body = decompile("doWhile");
        int bodyAt = body.indexOf("do {");
        int condAt = body.indexOf("} while (");
        assertTrue( bodyAt >= 0 && condAt > bodyAt, "尾块带条件应是 do-while: " + body);
    }

    @Test
    public void forLoopRecoversInitConditionUpdate() {
        String body = decompile("forLoop");
        assertTrue(
                body.contains("for (") && body.contains(";") && body.contains("+="), "跳前恰好一条声明且体末尾是对同一变量的更新时还原成 for: " + body);
    }

    @Test
    public void tableSwitchBecomesSwitch() {
        String body = decompile("tableSwitch");
        assertTrue( body.contains("switch ("), "tableswitch 应还原成 switch: " + body);
        assertTrue( body.contains("case 0:") && body.contains("case 2:"), "case 值应保留: " + body);
        assertTrue( body.contains("default:"), "default 分支应保留: " + body);
    }

    @Test
    public void lookupSwitchKeepsSparseKeys() {
        String body = decompile("lookupSwitch");
        assertTrue( body.contains("switch ("), "lookupswitch 应还原成 switch: " + body);
        assertTrue(
                body.contains("case 100:") && body.contains("case 1000:"), "稀疏键值应保留: " + body);
    }

    @Test
    public void fieldAndInvokeKeepOwner() {
        String body = decompile("fieldAndCall");
        assertTrue( body.contains("this.counter"), "字段访问应带 this: " + body);
        assertTrue( body.contains("String.valueOf("), "静态调用应带类名: " + body);
    }

    @Test
    public void everyMethodProducesNonEmptyBody() {
        for (String name : new String[]{"ifElse", "whileLoop", "doWhile", "forLoop",
                "tableSwitch", "lookupSwitch", "fieldAndCall"}) {
            assertTrue( !decompile(name).trim().isEmpty(), "方法 " + name + " 不该产出空方法体");
        }
    }

    @Test
    public void graphStartsAtEntryAndLinksBranches() {
        ControlFlowGraph cfg = MethodFlowDecompiler.graph(codeOf("tableSwitch"));
        assertNotNull( cfg, "应能建出控制流图");
        assertEquals( 0,  cfg.entry().getStartPc(), "入口块偏移应为 0");
        assertTrue( cfg.entry().getSuccessors().size() >= 2, "条件分支应有后继");
    }

    @Test
    public void backEdgeTargetsMarkLoopHeaders() {
        ControlFlowGraph cfg = MethodFlowDecompiler.graph(codeOf("whileLoop"));
        assertTrue(
                !cfg.getBackEdgeTargets().isEmpty(), "while 体末尾应有一条回边指回头块: " + cfg.getBackEdgeTargets());
    }
}
