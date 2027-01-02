package com.zifang.util.coder.mapper;

import com.zifang.util.coder.core.processor.AbstractCoderProcessor;
import com.zifang.util.coder.core.spi.CoderHandler;

import java.util.List;

/**
 * MapStruct 性质转换集的注解处理器入口。
 *
 * @author zifang
 */
public class ZMapperProcessor extends AbstractCoderProcessor {

    @Override
    protected List<CoderHandler> handlers() {
        return List.of(new MapperHandler(diagnostics()));
    }
}
