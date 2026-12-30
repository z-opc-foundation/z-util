package com.zifang.util.core.pattern.ioc.scanfixture;

import com.zifang.util.core.pattern.ioc.Component;
import com.zifang.util.core.pattern.ioc.Inject;

@Component
public class OrderService {
    private final Greeter greeter;

    @Inject
    public OrderService(Greeter greeter) {
        this.greeter = greeter;
    }

    public String order() {
        return greeter.greet() + "-order";
    }
}
