package com.zifang.util.ioc;

import com.zifang.util.ioc.context.ClassPathApplicationContext;
import com.zifang.util.ioc.scantest.DemoProduct;
import com.zifang.util.ioc.scantest.DemoService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** 包扫描 + @Configuration/@Bean 方法绑定测试。 */
public class ClassPathScanAndBeanTest {

    @Test
    public void scansComponentsAndBindsBeanMethods() {
        ClassPathApplicationContext ctx = new ClassPathApplicationContext("com.zifang.util.ioc.scantest");
        ctx.init();
        try {
            DemoService service = ctx.getBean(DemoService.class);
            assertNotNull(service);
            assertEquals("hello", service.greet());
            assertSame(service, ctx.getBean(DemoService.class));

            DemoProduct product = ctx.getBean(DemoProduct.class);
            assertNotNull(product);
            assertEquals("hello-1", product.source);
            assertSame(product, ctx.getBean(DemoProduct.class), "@Bean 默认单例");
            assertSame(service, ctx.getBean(DemoService.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    public void pendingRegistrationStillWorksWithoutAnnotations() {
        ClassPathApplicationContext ctx = new ClassPathApplicationContext("com.zifang.util.ioc.scantest");
        ctx.registerBeanClass(OrderService.class);
        ctx.init();
        try {
            assertNotNull(ctx.getBean(OrderService.class));
            assertNotNull(ctx.getBean(DemoService.class));
        } finally {
            ctx.close();
        }
    }
}
