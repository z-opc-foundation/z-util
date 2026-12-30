package com.zifang.util.core.pattern.ioc.scanfixture;

import com.zifang.util.core.pattern.ioc.Component;

@Component
public class GreetingService implements Greeter {
    @Override
    public String greet() {
        return "hello";
    }
}
