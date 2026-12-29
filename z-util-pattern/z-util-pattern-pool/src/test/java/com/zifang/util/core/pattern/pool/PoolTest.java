package com.zifang.util.core.pattern.pool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 对象池测试
 */

/**
 * PoolTest类。
 */
public class PoolTest {

    private ObjectPool<StringBuffer> pool;

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() {
        if (pool != null) {
            pool.close();
        }
    }

    @Test
    /**
     * testSimplePool方法。
     */
    public void testSimplePool() throws Exception {
        PooledObjectFactory<StringBuffer> factory = new PooledObjectFactory<StringBuffer>() {
            @Override
            /**
             * makeObject方法。
             * @return PooledObject<StringBuffer>类型返回值
             */
            public PooledObject<StringBuffer> makeObject() {
                return new PooledObject<>(new StringBuffer());
            }

            @Override
            /**
             * destroyObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void destroyObject(PooledObject<StringBuffer> p) {
            }

            @Override
            /**
             * validateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             * @return boolean类型返回值
             */
            public boolean validateObject(PooledObject<StringBuffer> p) {
                return p.getObject() != null;
            }

            @Override
            /**
             * activateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void activateObject(PooledObject<StringBuffer> p) {
                p.getObject().setLength(0);
            }

            @Override
            /**
             * passivateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void passivateObject(PooledObject<StringBuffer> p) {
            }
        };

        pool = new StackObjectPool<>(factory);

        StringBuffer sb1 = pool.borrowObject();
        sb1.append("hello");

        pool.returnObject(sb1);

        StringBuffer sb2 = pool.borrowObject();
        assertEquals(0, sb2.length()); // 应该被清空了

        pool.returnObject(sb2);
    }

    @Test
    /**
     * testPoolConfig方法。
     */
    public void testPoolConfig() throws Exception {
        PoolConfig config = PoolConfig.builder()
                .maxTotal(5)
                .maxIdle(3)
                .minIdle(1)
                .testOnBorrow(true)
                .testWhileIdle(true)
                .build();

        PooledObjectFactory<StringBuffer> factory = createFactory();

        pool = new StackObjectPool<>(factory, config);

        assertEquals(1, pool.getNumIdle()); // minIdle = 1
        assertEquals(0, pool.getNumActive());
    }

    @Test
    /**
     * testPoolBorrowReturn方法。
     */
    public void testPoolBorrowReturn() throws Exception {
        pool = new StackObjectPool<>(createFactory());

        StringBuffer sb1 = pool.borrowObject();
        assertNotNull(sb1);
        assertEquals(0, pool.getNumIdle());
        assertEquals(1, pool.getNumActive());

        pool.returnObject(sb1);
        assertEquals(1, pool.getNumIdle());
        assertEquals(0, pool.getNumActive());
    }

    @Test
    /**
     * testPoolExhausted方法。
     */
    public void testPoolExhausted() throws Exception {
        PoolConfig config = new PoolConfig();
        config.setMaxTotal(2);
        config.setBlockWhenExhausted(false);

        pool = new StackObjectPool<>(createFactory(), config, 2);

        StringBuffer sb1 = pool.borrowObject();
        StringBuffer sb2 = pool.borrowObject();

        try {
            pool.borrowObject();
            fail("Should throw NoSuchElementException");
        } catch (java.util.NoSuchElementException e) {
            // expected
        }

        pool.returnObject(sb1);
        pool.returnObject(sb2);
    }

    @Test
    /**
     * testPoolInvalidate方法。
     */
    public void testPoolInvalidate() throws Exception {
        pool = new StackObjectPool<>(createFactory());

        StringBuffer sb1 = pool.borrowObject();
        pool.invalidateObject(sb1);

        assertEquals(0, pool.getNumIdle());
        assertEquals(0, pool.getNumActive());
    }

    @Test
    /**
     * testPoolClear方法。
     */
    public void testPoolClear() throws Exception {
        PoolConfig config = new PoolConfig();
        config.setMinIdle(3);

        pool = new StackObjectPool<>(createFactory(), config, 5);

        // Wait for minIdle to be created
        Thread.sleep(100);

        assertEquals(0, pool.getNumActive());
        assertTrue(pool.getNumIdle() >= 0);

        pool.clear();
        assertEquals(0, pool.getNumIdle());
    }

    @Test
    /**
     * testPoolFactoryValidation方法。
     */
    public void testPoolFactoryValidation() throws Exception {
        AtomicInteger validateCount = new AtomicInteger(0);

        PooledObjectFactory<StringBuffer> factory = new PooledObjectFactory<StringBuffer>() {
            @Override
            /**
             * makeObject方法。
             * @return PooledObject<StringBuffer>类型返回值
             */
            public PooledObject<StringBuffer> makeObject() {
                return new PooledObject<>(new StringBuffer("test"));
            }

            @Override
            /**
             * destroyObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void destroyObject(PooledObject<StringBuffer> p) {
            }

            @Override
            /**
             * validateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             * @return boolean类型返回值
             */
            public boolean validateObject(PooledObject<StringBuffer> p) {
                validateCount.incrementAndGet();
                return p.getObject() != null && p.getObject().length() > 0;
            }

            @Override
            /**
             * activateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void activateObject(PooledObject<StringBuffer> p) {
            }

            @Override
            /**
             * passivateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void passivateObject(PooledObject<StringBuffer> p) {
            }
        };

        PoolConfig config = new PoolConfig();
        config.setTestOnBorrow(true);
        config.setMaxTotal(1);

        pool = new StackObjectPool<>(factory, config, 1);

        StringBuffer sb1 = pool.borrowObject();
        assertEquals(1, validateCount.get());

        pool.returnObject(sb1);

        StringBuffer sb2 = pool.borrowObject();
        assertEquals(2, validateCount.get());
        pool.returnObject(sb2);
    }

    @Test
    /**
     * testPooledObjectMetadata方法。
     */
    public void testPooledObjectMetadata() throws Exception {
        // 用具体类型而非字段上的 ObjectPool 接口 —— findPooledObject 只在实现类上
        StackObjectPool<StringBuffer> stackPool = new StackObjectPool<>(createFactory());
        pool = stackPool;

        StringBuffer sb1 = stackPool.borrowObject();
        // 直接问池本身要 PooledObject —— 该方法已从 private 放开为 public。
        // 此前这里靠一个同名 helper 占位，而那个 helper 直接 return null，
        // 于是本用例长期被 @Disabled 掩盖（"findPooledObject 是 stub"）。
        PooledObject<StringBuffer> p1 = stackPool.findPooledObject(sb1);

        assertNotNull(p1);
        assertTrue(p1.getBorrowCount() >= 1);
        assertTrue(p1.isIdle() || p1.getState() == PooledObjectState.ALLOCATED);

        stackPool.returnObject(sb1);
        assertTrue(p1.isIdle());
        assertTrue(p1.getIdleTime() >= 0);
    }

    @Test
    /**
     * testSoftReferencePool方法。
     */
    public void testSoftReferencePool() throws Exception {
        PooledObjectFactory<StringBuffer> factory = createFactory();
        pool = new SoftReferenceObjectPool<>(factory);

        StringBuffer sb1 = pool.borrowObject();
        sb1.append("test");

        pool.returnObject(sb1);

        StringBuffer sb2 = pool.borrowObject();
        assertEquals(0, sb2.length()); // passivated then activated

        pool.returnObject(sb2);
    }

    @Test
    /**
     * testKeyedObjectPool方法。
     */
    public void testKeyedObjectPool() throws Exception {
        PooledObjectFactory<StringBuffer> factory = createFactory();
        KeyedObjectPool<String, StringBuffer> keyedPool = new StackKeyedObjectPool<>(factory);

        StringBuffer sb1 = keyedPool.borrowObject("key1");
        sb1.append("hello");

        keyedPool.returnObject("key1", sb1);

        // 归还之后：sb1 回到 "key1" 的 idle 栈 ⇒ idle=1、active=0
        // ⚠️ 原先这两条断言被放在下一次 borrowObject **之后**，而那时 sb2 已经
        // 把对象借走了，idle 必然是 0、active 必然是 1 —— 于是报 expected 1 but was 0。
        // 断言时机错了，不是实现错：按语义，idle/active 只在归还后才 +1/-1。
        assertEquals(1, keyedPool.getNumIdle("key1"));
        assertEquals(0, keyedPool.getNumActive("key1"));

        StringBuffer sb2 = keyedPool.borrowObject("key1");
        assertEquals(0, sb2.length());

        // 借出之后：对象离开 idle 栈 ⇒ idle=0、active=1
        assertEquals(0, keyedPool.getNumIdle("key1"));
        assertEquals(1, keyedPool.getNumActive("key1"));

        keyedPool.close();
    }

    @Test
    /**
     * testPoolUtils方法。
     */
    public void testPoolUtils() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);

        ObjectPool<int[]> pool = PoolUtils.createSimplePool(
                () -> new int[100],
                arr -> counter.incrementAndGet()
        );

        int[] arr = pool.borrowObject();
        arr[0] = 42;
        pool.returnObject(arr);

        assertEquals(0, counter.get());

        pool.close();
        assertEquals(1, counter.get());
    }

    @Test
    /**
     * testPoolWithExecute方法。
     */
    public void testPoolWithExecute() throws Exception {
        ObjectPool<int[]> pool = PoolUtils.createSimplePool(
                () -> new int[10],
                arr -> {
                }
        );

        int result = PoolUtils.executeWithPool(pool, arr -> {
            arr[0] = 42;
            return arr[0];
        });

        assertEquals(42, result);

        pool.close();
    }

    // Helper methods

    private PooledObjectFactory<StringBuffer> createFactory() {
        return new PooledObjectFactory<StringBuffer>() {
            @Override
            /**
             * makeObject方法。
             * @return PooledObject<StringBuffer>类型返回值
             */
            public PooledObject<StringBuffer> makeObject() {
                return new PooledObject<>(new StringBuffer());
            }

            @Override
            /**
             * destroyObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void destroyObject(PooledObject<StringBuffer> p) {
            }

            @Override
            /**
             * validateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             * @return boolean类型返回值
             */
            public boolean validateObject(PooledObject<StringBuffer> p) {
                return true;
            }

            @Override
            /**
             * activateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void activateObject(PooledObject<StringBuffer> p) {
                p.getObject().setLength(0);
            }

            @Override
            /**
             * passivateObject方法。
             *      * @param p PooledObjectStringBuffer类型参数
             */
            public void passivateObject(PooledObject<StringBuffer> p) {
            }
        };
    }

    }
