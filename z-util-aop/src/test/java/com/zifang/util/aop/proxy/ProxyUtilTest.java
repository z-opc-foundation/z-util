package com.zifang.util.aop.proxy;

import com.zifang.util.aop.aspects.Aspect;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;


/**
 * ProxyUtilTest类。
 */
public class ProxyUtilTest {

    @Test
    /**
     * proxy方法。
     */
    public void proxy() {
        A target = new A();
        CustomerAspect aspect = new CustomerAspect();
        A a = ProxyUtil.proxy(target, aspect);
        assertNotNull(a);
        assertNotSame(target, a);
        a.ex();
        assertEquals(1, A.exCount);
        assertEquals(1, aspect.beforeCount);
        assertSame(target, aspect.lastTarget);
    }
}

class A {
    static int exCount;

    /**
     * ex方法。
     */
    public void ex() {
        exCount++;
    }
}

class CustomerAspect implements Aspect {

    int beforeCount;
    Object lastTarget;

    @Override
    /**
     * before方法。
     *      * @param target Object类型参数
     * @param method Method类型参数
     * @param args Object[]类型参数
     * @return boolean类型返回值
     */
    public boolean before(Object target, Method method, Object[] args) {
        beforeCount++;
        lastTarget = target;
        return true;
    }

    @Override
    /**
     * after方法。
     *      * @param target Object类型参数
     * @param method Method类型参数
     * @param args Object[]类型参数
     * @param returnVal Object类型参数
     * @return boolean类型返回值
     */
    public boolean after(Object target, Method method, Object[] args, Object returnVal) {
        return false;
    }

    @Override
    /**
     * afterException方法。
     *      * @param target Object类型参数
     * @param method Method类型参数
     * @param args Object[]类型参数
     * @param e Throwable类型参数
     * @return boolean类型返回值
     */
    public boolean afterException(Object target, Method method, Object[] args, Throwable e) {
        return false;
    }
}
