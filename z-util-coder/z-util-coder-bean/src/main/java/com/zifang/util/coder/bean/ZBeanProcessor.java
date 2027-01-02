package com.zifang.util.coder.bean;

import com.zifang.util.coder.core.processor.AbstractCoderProcessor;
import com.zifang.util.coder.core.spi.CoderHandler;

import java.util.List;

/**
 * Lombok 性质特性集的注解处理器入口。
 *
 * @author zifang
 */
public class ZBeanProcessor extends AbstractCoderProcessor {

    @Override
    protected List<CoderHandler> handlers() {
        return List.of(
                new AccessorHandler(),
                new ToStringHandler(),
                new EqualsHashCodeHandler(),
                new ConstructorHandler(),
                new BuilderHandler(),
                new LoggerHandler(),
                new DataHandler(),
                new ImmutableValueHandler());
    }
}
