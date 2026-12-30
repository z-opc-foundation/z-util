package com.zifang.util.db.framework;

import com.zifang.util.db.define.MapKey;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mapper 常见集合/Map/数组/Optional/Iterator/Stream 返回类型覆盖。
 */
public class MapperReturnGapTest {

    public interface TypedMapper {
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        List<User> list();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Collection<User> collection();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Iterable<User> iterable();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Set<User> set();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        HashSet<User> hashSet();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        LinkedHashSet<User> linkedHashSet();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        SortedSet<User> sortedSet();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        NavigableSet<User> navigableSet();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        TreeSet<User> treeSet();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Queue<User> queue();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Deque<User> deque();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        LinkedList<User> linkedList();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        ArrayList<User> arrayList();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        User[] array();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Map<Long, User> map();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        HashMap<Long, User> hashMap();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        LinkedHashMap<Long, User> linkedHashMap();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        SortedMap<Long, User> sortedMap();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        TreeMap<Long, User> treeMap();

        @Select("SELECT id, name, age, email FROM t_user WHERE id = #{id}")
        Optional<User> optional(long id);

        @Select("SELECT age FROM t_user WHERE id = #{id}")
        OptionalInt optionalInt(long id);

        @Select("SELECT id FROM t_user WHERE id = #{id}")
        OptionalLong optionalLong(long id);

        @Select("SELECT age FROM t_user WHERE id = #{id}")
        OptionalDouble optionalDouble(long id);

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Iterator<User> iterator();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Stream<User> stream();
    }

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_mapper_return_gap");
        FrameworkTestSupport.exec(ds,
                "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1",
                "INSERT INTO t_user(id, name, age, email) VALUES(1, 'alice', 20, 'a@example.com')",
                "INSERT INTO t_user(id, name, age, email) VALUES(2, 'bob', 30, 'b@example.com')",
                "INSERT INTO t_user(id, name, age, email) VALUES(3, 'carol', 40, 'c@example.com')");
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        cfg.addMapper(TypedMapper.class);
        factory = new SqlSessionFactoryBuilder().build(cfg);
    }

    @Test
    public void collectionAndArrayReturnTypes() {
        try (SqlSession session = factory.openSession(true)) {
            TypedMapper mapper = session.getMapper(TypedMapper.class);

            assertEquals(3, mapper.list().size());
            assertTrue(mapper.collection() instanceof List);
            assertEquals(3, mapper.collection().size());
            int iterableCount = 0;
            for (User ignored : mapper.iterable()) {
                iterableCount++;
            }
            assertEquals(3, iterableCount);
            assertEquals(3, mapper.set().size());
            assertTrue(mapper.set() instanceof LinkedHashSet);
            assertEquals(3, mapper.hashSet().size());
            assertEquals(3, mapper.linkedHashSet().size());
            assertEquals(3, mapper.sortedSet().size());
            assertEquals(3, mapper.navigableSet().size());
            assertEquals(3, mapper.treeSet().size());
            assertTrue(mapper.queue() instanceof LinkedList);
            assertEquals(3, mapper.queue().size());
            assertTrue(mapper.deque() instanceof LinkedList);
            assertEquals(3, mapper.deque().size());
            assertTrue(mapper.linkedList() instanceof LinkedList);
            assertEquals("alice", mapper.linkedList().getFirst().getName());
            assertTrue(mapper.arrayList() instanceof ArrayList);
            assertEquals(3, mapper.arrayList().size());
            assertEquals(3, mapper.array().length);
            assertEquals("carol", mapper.array()[2].getName());

            // Iterator / Stream 所有元素均可消费
            List<String> iterNames = new ArrayList<>();
            Iterator<User> it = mapper.iterator();
            while (it.hasNext()) {
                iterNames.add(it.next().getName());
            }
            assertEquals(Arrays.asList("alice", "bob", "carol"), iterNames);
            List<String> streamNames = mapper.stream().map(User::getName).collect(Collectors.toList());
            assertEquals(Arrays.asList("alice", "bob", "carol"), streamNames);
        }
    }

    @Test
    public void mapOptionalAndScalarReturnTypes() {
        try (SqlSession session = factory.openSession(true)) {
            TypedMapper mapper = session.getMapper(TypedMapper.class);

            assertEquals(3, mapper.map().size());
            assertTrue(mapper.map().containsKey(2L));
            assertEquals("bob", mapper.map().get(2L).getName());
            assertTrue(mapper.hashMap() instanceof HashMap);
            assertEquals(3, mapper.hashMap().size());
            assertTrue(mapper.linkedHashMap() instanceof LinkedHashMap);
            assertEquals(3, mapper.linkedHashMap().size());
            assertTrue(mapper.sortedMap() instanceof TreeMap);
            assertEquals(3, mapper.sortedMap().size());
            assertEquals(Long.valueOf(1L), mapper.sortedMap().firstKey());
            assertTrue(mapper.treeMap() instanceof TreeMap);
            assertEquals(3, mapper.treeMap().size());

            Optional<User> optional = mapper.optional(2L);
            assertTrue(optional.isPresent());
            assertEquals("bob", optional.get().getName());
            assertFalse(mapper.optional(999L).isPresent());

            OptionalInt optionalInt = mapper.optionalInt(2L);
            assertTrue(optionalInt.isPresent());
            assertEquals(30, optionalInt.getAsInt());
            assertFalse(mapper.optionalInt(999L).isPresent());

            OptionalLong optionalLong = mapper.optionalLong(3L);
            assertTrue(optionalLong.isPresent());
            assertEquals(3L, optionalLong.getAsLong());
            assertFalse(mapper.optionalLong(999L).isPresent());

            OptionalDouble optionalDouble = mapper.optionalDouble(1L);
            assertTrue(optionalDouble.isPresent());
            assertEquals(20.0, optionalDouble.getAsDouble(), 0.0);
            assertFalse(mapper.optionalDouble(999L).isPresent());
        }
    }
}
