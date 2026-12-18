package com.zifang.util.db.framework;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 保持 MyBatis 原生注解与签名的 Mapper，验证无需改代码即可被本框架消费。
 */
public interface MyBatisCompatMapper {

    @Insert("INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Select("SELECT id, name, age, email FROM t_user WHERE id = #{id}")
    User findById(@Param("id") long id);

    @Select("SELECT COUNT(*) FROM t_user")
    int count();
}
