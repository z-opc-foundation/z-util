package com.zifang.util.coder.mapper.it.mapper;

import com.zifang.util.coder.annotation.ZMapper;
import com.zifang.util.coder.mapper.it.model.CamelDTO;
import com.zifang.util.coder.mapper.it.model.SnakeEntity;

/** 验证 ZMapperConfig 命名策略生效的转换接口。 */
@ZMapper
public interface SnakeMapper {
    CamelDTO toDTO(SnakeEntity entity);
}
