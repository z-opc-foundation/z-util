package com.zifang.util.db.framework;

import com.zifang.util.db.define.Param;

import java.util.List;
import java.util.Map;

public interface XmlUserMapper {

    User findById(long id);

    User findOne(@Param("id") Long id, @Param("name") String name);

    List<User> search(@Param("name") String name, @Param("minAge") Integer minAge, @Param("ids") List<Long> ids);

    List<User> findByMap(Map<String, Object> params);

    int updateSelective(User user);

    int insertSelectKey(User user);

    int count();

    List<User> findAll();

    List<User> findPaged(@Param("minAge") Integer minAge);

    Blog findBlog(long id);
}
