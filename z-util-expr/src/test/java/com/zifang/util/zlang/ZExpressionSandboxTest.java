package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ZExpression 反射沙箱回归：禁止 getClass / class 属性与 Class / ClassLoader / Runtime 等危险类型上的
 * 任意反射访问，堵住 {@code x.getClass().getClassLoader().loadClass(...)}、
 * {@code x.getClass().forName(...)} 等任意类加载/执行逃逸链；正常业务 bean 属性与方法调用保持可用。
 */
public class ZExpressionSandboxTest {

    private final ZEvaluator evaluator = new ZEvaluator();

    // ==================== 逃逸链必须被拒 ====================

    @Test
    public void getClassMethodCallIsRejected() {
        evaluator.setVariable("x", new UserBean("alice"));
        ZLangException ex = assertThrows(ZLangException.class, () -> evaluator.eval("#x.getClass()"));
        assertTrue(rootMessage(ex).contains("getClass"), "拒绝信息应指出被禁成员: " + rootMessage(ex));
    }

    @Test
    public void classPropertyIsRejected() {
        UserBean bean = new UserBean("alice");
        assertThrows(ZLangException.class, () -> evaluator.eval("class", bean));
        assertThrows(ZLangException.class, () -> evaluator.eval("#x.class", mapOf("x", bean)));
    }

    @Test
    public void classLoaderEscapeChainIsRejected() {
        evaluator.setVariable("x", new UserBean("alice"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#x.getClass().getClassLoader()"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#x.getClass().getClassLoader().loadClass('java.lang.Runtime')"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#x.getClass().forName('java.lang.Runtime')"));
    }

    @Test
    public void dangerousReceiverTypesAreRejected() throws Exception {
        // java.lang.Class 作为 receiver：即使方法名本身无害（getName）也整体拒绝
        evaluator.setVariable("c", String.class);
        assertThrows(ZLangException.class, () -> evaluator.eval("#c.getName()"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#c.forName('java.lang.Runtime')"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#c.classLoader"));

        // ClassLoader 作为 receiver
        evaluator.setVariable("cl", String.class.getClassLoader());
        assertThrows(ZLangException.class, () -> evaluator.eval("#cl.loadClass('java.lang.Runtime')"));

        // Runtime 作为 receiver
        evaluator.setVariable("rt", Runtime.getRuntime());
        assertThrows(ZLangException.class, () -> evaluator.eval("#rt.availableProcessors()"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#rt.exec('echo hi')"));

        // ProcessBuilder 作为 receiver
        evaluator.setVariable("pb", new ProcessBuilder(Arrays.asList("echo", "hi")));
        assertThrows(ZLangException.class, () -> evaluator.eval("#pb.command()"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#pb.start()"));

        // Method / Field / Constructor 作为 receiver
        Method m = String.class.getMethod("startsWith", String.class);
        Field f = Integer.class.getField("MAX_VALUE");
        Constructor<UserBean> ctor = UserBean.class.getConstructor(String.class);
        evaluator.setVariable("m", m);
        evaluator.setVariable("f", f);
        evaluator.setVariable("ctor", ctor);
        assertThrows(ZLangException.class, () -> evaluator.eval("#m.invoke('abc', 'a')"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#m.name"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#f.get(null)"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#ctor.newInstance('bob')"));
    }

    @Test
    public void staticMethodsAreNotInvocableThroughReceiver() {
        evaluator.setVariable("x", new UserBean("alice"));
        assertThrows(ZLangException.class, () -> evaluator.eval("#x.staticHelper()"));
    }

    @Test
    public void directZExpressionRejectsWithZLangExceptionMessage() {
        ZExpression expr = ZExpression.compile("#x.getClass()");
        ZExpression.Context ctx = new ZExpression.Context();
        ctx.set("x", new UserBean("alice"));
        ZLangException ex = assertThrows(ZLangException.class, () -> expr.evaluate(ctx));
        assertTrue(ex.getMessage().contains("getClass"), "消息应包含被禁成员名: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("ZLang sandbox"), "消息应指明沙箱拒绝: " + ex.getMessage());
    }

    // ==================== 正常业务访问保持可用 ====================

    @Test
    public void normalBeanPropertyAndMethodCallsStillWork() {
        UserBean child = new UserBean("bob");
        UserBean outer = new UserBean("alice");
        outer.setChild(child);

        assertEquals("alice", evaluator.eval("name", outer));
        assertEquals("bob", evaluator.eval("#x.child.name", mapOf("x", outer)));
        assertEquals("hi bob", evaluator.eval("#x.greet('bob')", mapOf("x", outer)));
        assertEquals(5, ((Number) evaluator.eval("#x.add(2, 3)", mapOf("x", outer))).intValue());
        assertEquals("bob", evaluator.eval("#x.child.getName()", mapOf("x", outer)));
        assertEquals("ALICE", evaluator.eval("#x.name.toUpperCase()", mapOf("x", outer)));
    }

    @Test
    public void mapAndListAccessStillWorks() {
        Map<String, Object> row = new HashMap<>();
        row.put("class", "vip");
        row.put("name", "alice");
        List<Integer> nums = Arrays.asList(1, 2, 3);
        assertEquals("vip", evaluator.eval("#row['class']", mapOf("row", row)));
        assertEquals("alice", evaluator.eval("#row.name", mapOf("row", row)));
        assertEquals(3, ((Number) evaluator.eval("#nums.size()", mapOf("nums", nums))).intValue());
    }

    @Test
    public void hostAccessDisabledBlocksBeanReflectionAndRootProperties() {
        ZEvaluator restricted = new ZEvaluator(false);
        restricted.setVariable("x", new UserBean("alice"));
        assertThrows(ZLangException.class, () -> restricted.eval("#x.name", mapOf("x", new UserBean("alice"))));
        assertThrows(ZLangException.class, () -> restricted.eval("#x.greet('bob')", mapOf("x", new UserBean("alice"))));
        assertThrows(ZLangException.class, () -> restricted.eval("name", new UserBean("alice")));
        // 纯数据访问（Map/List/数值运算）不受限
        Map<String, Object> row = new HashMap<>();
        row.put("name", "alice");
        assertEquals("alice", restricted.eval("#row.name", mapOf("row", row)));
        assertEquals(5, ((Number) restricted.eval("2 + 3")).intValue());
    }

    @Test
    public void clearVariablesAlsoClearsContextAndCheckedGetterExceptionsSurface() {
        ZEvaluator ev = new ZEvaluator();
        ev.setVariable("x", 1);
        assertEquals(1, ((Number) ev.eval("#x")).intValue());
        ev.clearVariables();
        assertNull(ev.eval("#x"));

        ev.setVariable("bad", new ThrowingBean());
        ZLangException ex = assertThrows(ZLangException.class, () -> ev.eval("#bad.value"));
        assertTrue(rootMessage(ex).contains("getter boom"), rootMessage(ex));
    }

    public static class ThrowingBean {
        public String getValue() throws Exception {
            throw new Exception("getter boom");
        }
    }

    private static Map<String, Object> mapOf(String k, Object v) {
        Map<String, Object> m = new HashMap<>();
        m.put(k, v);
        return m;
    }

    private static String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() == null ? "" : cur.getMessage();
    }

    // ==================== 测试 bean ====================

    public static class UserBean {
        private String name;
        private UserBean child;

        public UserBean() {
        }

        public UserBean(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public UserBean getChild() {
            return child;
        }

        public void setChild(UserBean child) {
            this.child = child;
        }

        public String greet(String who) {
            return "hi " + who;
        }

        public int add(int a, int b) {
            return a + b;
        }

        public static String staticHelper() {
            return "should-not-be-callable";
        }
    }
}
