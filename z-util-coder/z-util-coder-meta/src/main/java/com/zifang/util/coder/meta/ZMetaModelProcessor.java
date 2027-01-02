package com.zifang.util.coder.meta;

import com.zifang.util.coder.core.processor.AbstractCoderProcessor;
import com.zifang.util.coder.core.spi.CoderHandler;

import java.util.List;

/**
 * 元模型处理器入口。
 *
 * @author zifang
 */
public class ZMetaModelProcessor extends AbstractCoderProcessor {

    @Override
    protected List<CoderHandler> handlers() {
        return List.of(new MetaModelHandler());
    }
}
