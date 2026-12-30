package com.zifang.util.core.pattern.ioc;

import com.zifang.util.core.pattern.ioc.scanfixture.Greeter;
import com.zifang.util.core.pattern.ioc.scanfixture.GreetingService;
import com.zifang.util.core.pattern.ioc.scanfixture.NotABean;
import com.zifang.util.core.pattern.ioc.scanfixture.OrderService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PatternIocScanTest {

    private static final String FIXTURE_PACKAGE =
            "com.zifang.util.core.pattern.ioc.scanfixture";

    @Test
    void annotationContextScansComponentsAndInjectsConstructorDependencies() {
        AnnotationContext ctx = new AnnotationContext();
        ctx.scan(FIXTURE_PACKAGE);

        GreetingService greeting = ctx.getBean(GreetingService.class);
        OrderService order = ctx.getBean(OrderService.class);
        assertNotNull(greeting);
        assertNotNull(order);
        assertEquals("hello-order", order.order());
        assertNull(ctx.getBean(Greeter.class));
        assertNull(ctx.getBean(NotABean.class));
        assertEquals(1, ctx.getBeansOfType(Greeter.class).size());

        ctx.scan(FIXTURE_PACKAGE);
        assertSame(greeting, ctx.getBean(GreetingService.class));
        assertSame(order, ctx.getBean(OrderService.class));
    }

    @Test
    void applicationContextScansComponentsAndInjectsConstructorDependencies() {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.scan(FIXTURE_PACKAGE);

        GreetingService greeting = ctx.getBean(GreetingService.class);
        OrderService order = ctx.getBean(OrderService.class);
        assertNotNull(greeting);
        assertNotNull(order);
        assertEquals("hello-order", order.order());
        assertSame(greeting, ctx.getBean(GreetingService.class));
        assertNull(ctx.getBean(NotABean.class));
    }

    @Test
    void blankOrUnknownPackageIsNoOp() {
        AnnotationContext ctx = new AnnotationContext();
        ctx.scan("  ");
        ctx.scan("no.such.package.exists");
        assertNull(ctx.getBean(Object.class));
    }
}
