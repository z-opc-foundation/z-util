package com.zifang.util.coder.it.mapper;

import com.zifang.util.coder.annotation.ZMapper;
import com.zifang.util.coder.it.model.AddressDTO;
import com.zifang.util.coder.it.model.AddressEntity;

/**
 * 嵌套转换接口测试夹具。
 */
@ZMapper
public interface AddressMapper {

    AddressDTO toDTO(AddressEntity entity);
}
