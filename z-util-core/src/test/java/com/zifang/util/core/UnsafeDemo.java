package com.zifang.util.core;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UnsafeDemo {

    private static long offset;
    private volatile int count = 0;

    private static Object theUnsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        return unsafeField.get(null);
    }

    @Test
    public void createInstanceByUnsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Object unsafe = theUnsafe();

        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        User user2 = (User) allocateInstance.invoke(unsafe, User.class);
        assertNotNull(user2);
        assertEquals(0, user2.getAge(), "allocateInstance 应跳过构造器，字段保持零值");
    }

    @Test
    public void modifyInstanceFieldByUnsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Object unsafe = theUnsafe();

        User user = new User();
        assertEquals(10, user.getAge());
        Field age = user.getClass().getDeclaredField("age");

        Method objectFieldOffset = unsafeClass.getMethod("objectFieldOffset", Field.class);
        long fieldOffset = (Long) objectFieldOffset.invoke(unsafe, age);

        Method putInt = unsafeClass.getMethod("putInt", Object.class, long.class, int.class);
        putInt.invoke(unsafe, user, fieldOffset, 20);

        assertEquals(20, user.getAge());
    }

    @Test
    public void cas() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Object unsafe = theUnsafe();

        Method objectFieldOffset = unsafeClass.getMethod("objectFieldOffset", Field.class);
        offset = (Long) objectFieldOffset.invoke(unsafe, UnsafeDemo.class.getDeclaredField("count"));
        assertTrue(offset > 0, "count 字段偏移量应大于 0");

        UnsafeDemo demo = new UnsafeDemo();
        demo.increment(unsafe);
        assertEquals(1, demo.count);
        demo.increment(unsafe);
        assertEquals(2, demo.count);
    }

    public void increment(Object unsafe) {
        try {
            Class<?> unsafeClass = unsafe.getClass();
            int before = count;
            java.lang.reflect.Method compareAndSwapInt = unsafeClass.getMethod("compareAndSwapInt", Object.class, long.class, int.class, int.class);
            while (!(Boolean) compareAndSwapInt.invoke(unsafe, this, offset, before, before + 1)) {
                before = count;
            }
        } catch (Exception e) {
            System.out.println("sun.misc.Unsafe not available: " + e.getMessage());
        }
    }

    public static class User {
        int age;

        public User() {
            this.age = 10;
        }

        public int getAge() {
            return age;
        }
    }
}
