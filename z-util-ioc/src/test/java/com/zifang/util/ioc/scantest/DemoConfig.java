package com.zifang.util.ioc.scantest;

import com.zifang.util.ioc.annotation.Bean;
import com.zifang.util.ioc.annotation.Configuration;

@Configuration
public class DemoConfig {

    private int counter;

    @Bean
    public DemoProduct product(DemoService service) {
        return new DemoProduct(service.greet() + "-" + (++counter));
    }
}
