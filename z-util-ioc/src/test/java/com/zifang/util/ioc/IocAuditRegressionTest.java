package com.zifang.util.ioc;

import com.zifang.util.aop.Advise;
import com.zifang.util.ioc.aop.AopModule;
import com.zifang.util.ioc.aop.ClassMatcher;
import com.zifang.util.ioc.annotation.Bean;
import com.zifang.util.ioc.annotation.Configuration;
import com.zifang.util.ioc.binder.AbstractModule;
import com.zifang.util.ioc.context.ClassPathApplicationContext;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * IoC 审计项回归测试：生命周期（AOP/父类）、protected 构造、父类字段注入、@Bean 命名与同类型多方法。
 */
class IocAuditRegressionTest {

    // ---------- AOP 代理后生命周期 + 父类方法 ----------

    public interface Greeter {
        String greet();
    }

    public static class LifecycleBase implements Greeter {
        static final AtomicInteger POST = new AtomicInteger();
        static final AtomicInteger PRE = new AtomicInteger();

        @PostConstruct
        void init() {
            POST.incrementAndGet();
        }

        @PreDestroy
        void destroy() {
            PRE.incrementAndGet();
        }

        @Override
        public String greet() {
            return "ok";
        }
    }

    public static class LifecycleBean extends LifecycleBase {
    }

    public static class LogAdvise implements Advise<Greeter> {
        @Override
        public Object around(Greeter target, Method method, Object[] args, Advise.Chain chain) throws Throwable {
            return chain.proceed();
        }
    }

    @Test
    void lifecycleCallbacksRunOnWrappedBeanIncludingSuperclassMethods() {
        LifecycleBase.POST.set(0);
        LifecycleBase.PRE.set(0);
        Injector injector = Injector.createInjector(
                new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(Greeter.class).to(LifecycleBean.class);
                    }
                },
                new AopModule().bindInterceptor(ClassMatcher.subclassOf(LifecycleBean.class), LogAdvise.class));
        Greeter greeter = injector.getInstance(Greeter.class);
        assertEquals("ok", greeter.greet());
        assertEquals(1, LifecycleBase.POST.get(), "@PostConstruct 应作用在真实 Bean 上且支持父类");
        assertTrue(injector instanceof com.zifang.util.ioc.core.DefaultInjector);
        ((com.zifang.util.ioc.core.DefaultInjector) injector).close();
        assertEquals(1, LifecycleBase.PRE.get(), "@PreDestroy 应作用在真实 Bean 上且支持父类");
    }

    // ---------- protected 构造 + 父类 @Inject 字段 ----------

    public static class Dependency {
    }

    public static class BaseWithField {
        @Inject
        Dependency dependency;
    }

    public static class ProtectedCtorBean extends BaseWithField {
        protected ProtectedCtorBean() {
        }
    }

    @Test
    void protectedConstructorAndSuperclassFieldInjectionWork() {
        Injector injector = Injector.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(Dependency.class);
                bind(ProtectedCtorBean.class);
            }
        });
        ProtectedCtorBean bean = injector.getInstance(ProtectedCtorBean.class);
        assertNotNull(bean);
        assertNotNull(bean.dependency, "父类声明的 @Inject 字段必须被注入");
    }

    // ---------- @Bean 命名 / 多方法同返回类型 ----------

    public static class Product {
        final String name;

        Product(String name) {
            this.name = name;
        }
    }

    @Configuration
    public static class MultiProductConfig {
        @Bean
        public Product alpha() {
            return new Product("alpha");
        }

        @Bean("betaBean")
        public Product beta() {
            return new Product("beta");
        }
    }

    @Test
    void beanMethodsCanBeResolvedByNameAndDuplicateReturnTypesDoNotCollide() {
        ClassPathApplicationContext ctx = new ClassPathApplicationContext("no.such.pkg.audit");
        ctx.registerBeanClass(MultiProductConfig.class);
        ctx.init();
        try {
            Product alpha = ctx.getBean("alpha");
            Product beta = ctx.getBean("betaBean");
            assertNotNull(alpha);
            assertNotNull(beta);
            assertEquals("alpha", alpha.name);
            assertEquals("beta", beta.name);
            assertSame(alpha, ctx.getBean("alpha"));
            assertSame(beta, ctx.getBean("betaBean"));
            assertTrue(ctx.containsBean("alpha"));
            assertTrue(ctx.containsBean("betaBean"));
        } finally {
            ctx.close();
        }
    }
}
