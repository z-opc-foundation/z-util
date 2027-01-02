package com.zifang.util.coder.mapper.it.mapper;

import com.zifang.util.coder.annotation.ZMapperConfig;

/** 同包转换命名策略测试夹具：下划线转驼峰 + 忽略大小写。 */
@ZMapperConfig(namingStrategy = ZMapperConfig.NamingStrategy.UNDERSCORE_TO_CAMEL_CASE, caseInsensitive = true)
public final class MapperTestConfig {
    private MapperTestConfig() {
    }
}
