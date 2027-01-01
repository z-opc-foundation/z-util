package com.zifang.util.core.lang;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class EventBusTest {

    @Test
    public void testRegisterAndPost() {
        EventBus bus = new EventBus();
        MyListener l = new MyListener();
        bus.register(l);
        bus.post(new OrderEvent("O-1"));
        bus.post(new OrderEvent("O-2"));
        assertEquals(2, l.received.get());
        assertEquals("O-2", l.lastOrderId);
    }

    @Test
    public void testLambdaSubscribe() {
        EventBus bus = new EventBus();
        AtomicInteger n = new AtomicInteger();
        bus.subscribe(OrderEvent.class, e -> n.incrementAndGet());
        bus.post(new OrderEvent("X"));
        bus.post(new OrderEvent("Y"));
        assertEquals(2, n.get());
    }

    @Test
    public void testUnregister() {
        EventBus bus = new EventBus();
        MyListener l = new MyListener();
        bus.register(l);
        bus.post(new OrderEvent("1"));
        bus.unregister(l);
        bus.post(new OrderEvent("2"));
        assertEquals(1, l.received.get());
    }

    @Test
    public void testNullPostIgnored() {
        EventBus bus = new EventBus();
        // 不应抛异常
        bus.post(null);
    }

    static class OrderEvent {
        final String orderId;

        OrderEvent(String id) {
            this.orderId = id;
        }
    }

    static class MyListener {
        final AtomicInteger received = new AtomicInteger();
        String lastOrderId;

        @EventBus.Subscribe
        public void onOrder(OrderEvent e) {
            received.incrementAndGet();
            lastOrderId = e.orderId;
        }
    }

    @Test
    public void testHierarchyDispatchAndExceptionIsolation() {
        EventBus bus = new EventBus();
        List<String> calls = new ArrayList<>();
        bus.subscribe(BaseEvent.class, e -> calls.add("base:" + e.name));
        bus.subscribe(ChildEvent.class, e -> {
            calls.add("child");
            throw new IllegalStateException("listener boom");
        });
        bus.post(new ChildEvent());
        assertEquals(2, calls.size());
        assertTrue(calls.contains("base:child"));
        assertTrue(calls.contains("child"));
    }

    @Test
    public void testPrivateSubscribeMethodIsRegistered() {
        EventBus bus = new EventBus();
        privateListener l = new privateListener();
        bus.register(l);
        bus.post(new OrderEvent("P"));
        assertEquals(1, l.count);
    }

    static class BaseEvent {
        final String name = "child";
    }

    static class ChildEvent extends BaseEvent {
    }

    static class privateListener {
        int count;

        @EventBus.Subscribe
        private void on(OrderEvent e) {
            count++;
        }
    }
}