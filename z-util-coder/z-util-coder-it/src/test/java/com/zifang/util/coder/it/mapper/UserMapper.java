package com.zifang.util.coder.it.mapper;

import com.zifang.util.coder.annotation.ZMapper;
import com.zifang.util.coder.it.model.UserDTO;
import com.zifang.util.coder.it.model.UserEntity;

/**
 * 转换接口测试夹具。
 */
@ZMapper
public interface UserMapper {

    UserDTO toDTO(UserEntity entity);
}
