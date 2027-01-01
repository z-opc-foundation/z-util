package com.zifang.util.codegen.it.mapper;

import com.zifang.util.codegen.annotation.ZMapper;
import com.zifang.util.codegen.it.model.CamelDTO;
import com.zifang.util.codegen.it.model.SnakeEntity;

/** 验证 ZMapperConfig 命名策略生效的转换接口。 */
@ZMapper
public interface SnakeMapper {
    CamelDTO toDTO(SnakeEntity entity);
}
