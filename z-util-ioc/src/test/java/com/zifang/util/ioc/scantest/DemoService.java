package com.zifang.util.ioc.scantest;

import com.zifang.util.ioc.annotation.Component;

@Component
public class DemoService {
    public String greet() {
        return "hello";
    }
}
