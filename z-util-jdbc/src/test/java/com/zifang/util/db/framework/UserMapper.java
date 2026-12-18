package com.zifang.util.db.framework;

import com.zifang.util.db.define.Delete;
import com.zifang.util.db.define.Insert;
import com.zifang.util.db.define.Param;
import com.zifang.util.db.define.Result;
import com.zifang.util.db.define.Results;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.define.Update;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface UserMapper {

    @Insert(value = "INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})", returnGeneratedKeys = true)
    int insert(User user);

    @Insert("INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})")
    int insertWithParams(@Param("name") String name, @Param("age") Integer age, @Param("email") String email);

    @Select("SELECT id, name, age, email FROM t_user WHERE id = #{id}")
    User findById(long id);

    @Select("SELECT id, name, age, email FROM t_user WHERE name = #{name} AND age = #{age}")
    List<User> findByNameAndAge(@Param("name") String name, @Param("age") Integer age);

    @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
    List<User> findAll();

    @Select("SELECT id, name, age, email FROM t_user WHERE id = #{id}")
    Optional<User> findOptional(long id);

    @Select("SELECT name FROM t_user WHERE id = #{id}")
    String findName(long id);

    @Select("SELECT * FROM t_user WHERE id = #{id}")
    Map<String, Object> findMap(long id);

    @Select("SELECT COUNT(*) FROM t_user")
    long count();

    @Update("UPDATE t_user SET name = #{name}, age = #{age} WHERE id = #{id}")
    int update(@Param("id") long id, @Param("name") String name, @Param("age") Integer age);

    @Delete("DELETE FROM t_user WHERE id = #{id}")
    int deleteById(long id);

    @Select("SELECT id AS uid, name AS uname, age, email FROM t_user WHERE id = #{id}")
    @Results({
            @Result(property = "id", column = "uid", id = true),
            @Result(property = "name", column = "uname")
    })
    User findMapped(long id);

    @Select("SELECT id, name, age, email FROM t_user WHERE name = #{_parameter}")
    List<User> findBySingleSimple(String name);

    @Select("SELECT id, name, age, email FROM t_user WHERE age >= #{minAge} ORDER BY id")
    List<User> findByMinAge(@Param("minAge") int minAge);

    default long countTwice() {
        return count() * 2;
    }
}
