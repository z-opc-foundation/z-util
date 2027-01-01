package com.zifang.util.core.lang;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 进程内事件总线（对标 Guava EventBus / Spring ApplicationEvent）。
 * <p>
 * 用法：
 * <pre>{@code
 *   EventBus bus = new EventBus();
 *   bus.register(new MyListener());
 *   bus.post(new OrderCreatedEvent(orderId));
 * }</pre>
 * <p>
 * 监听者方法需加 {@link Subscribe} 注解。
 *
 * @author zifang
 */
public class EventBus {

    private static final Logger log = LoggerFactory.getLogger(EventBus.class);

    private final Map<Class<?>, CopyOnWriteArrayList<Subscriber>> subscribers = new ConcurrentHashMap<>();

    private static Method invokeConsumer(Class<?> eventType) {
        try {
            return Consumer.class.getMethod("accept", Object.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 注册一个监听者（其带 {@link Subscribe} 的单参数方法会被订阅，包含非 public 方法）。
     */
    public void register(Object listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        Map<String, Method> methods = new LinkedHashMap<>();
        for (Class<?> c = listener.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.isBridge() || m.isSynthetic()) {
                    continue;
                }
                if (m.isAnnotationPresent(Subscribe.class) && m.getParameterCount() == 1) {
                    String key = m.getName() + "#" + m.getParameterTypes()[0].getName();
                    methods.putIfAbsent(key, m);
                }
            }
        }
        for (Method m : methods.values()) {
            Class<?> eventType = m.getParameterTypes()[0];
            if (!m.canAccess(listener) && !m.trySetAccessible()) {
                throw new IllegalArgumentException("Cannot access @Subscribe method: " + m);
            }
            subscribers.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                    .add(new Subscriber(listener, m));
        }
    }

    /**
     * 注销监听者。
     */
    public void unregister(Object listener) {
        if (listener == null) return;
        for (CopyOnWriteArrayList<Subscriber> list : subscribers.values()) {
            list.removeIf(s -> s.target == listener);
        }
    }

    /**
     * 发布事件。事件会分发给参数类型为事件本身或其父类/接口的订阅者；
     * 单个监听器抛出的异常会被记录日志并隔离，不影响其余监听器。
     */
    public void post(Object event) {
        if (event == null) return;
        Class<?> eventClass = event.getClass();
        // 收集所有匹配的订阅者（保持注册顺序）
        Set<Subscriber> matched = new LinkedHashSet<>();
        Map<Class<?>, CopyOnWriteArrayList<Subscriber>> snapshot = new HashMap<>(subscribers);
        for (Map.Entry<Class<?>, CopyOnWriteArrayList<Subscriber>> entry : snapshot.entrySet()) {
            if (entry.getKey().isAssignableFrom(eventClass)) {
                matched.addAll(entry.getValue());
            }
        }
        for (Subscriber s : matched) {
            try {
                s.method.invoke(s.target, event);
            } catch (InvocationTargetException e) {
                log.error("EventBus listener failed for {} on event {}", s.method, eventClass.getName(), e.getCause());
            } catch (ReflectiveOperationException | RuntimeException e) {
                log.error("EventBus invocation failed for {} on event {}", s.method, eventClass.getName(), e);
            }
        }
    }

    /**
     * 简化版的 lambda 订阅。
     * <p>
     * 用法：{@code bus.subscribe(MyEvent.class, e -> doSomething(e));}
     */
    public <E> void subscribe(Class<E> eventType, Consumer<E> handler) {
        if (handler == null) {
            throw new IllegalArgumentException("handler must not be null");
        }
        subscribers.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add(new Subscriber(handler, invokeConsumer(eventType)));
    }

    /**
     * 标注订阅方法。
     */
    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
    @java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)
    public @interface Subscribe {
    }

    private static final class Subscriber {
        final Object target;
        final Method method;

        Subscriber(Object t, Method m) {
            this.target = t;
            this.method = m;
        }
    }
}