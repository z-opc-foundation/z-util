package com.zifang.util.db.framework;

import com.zifang.util.db.define.Insert;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import com.zifang.util.db.type.TypeHandlerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 类型处理器：默认读写转换、枚举自动注册、自定义 JDBC 类型、日期/小数/二进制往返。
 */
public class FrameworkTypeHandlerTest {

    public enum Status {
        ACTIVE, DISABLED
    }

    public static class Event {
        private Long id;
        private LocalDate eventDay;
        private LocalDateTime ts;
        private BigDecimal amount;
        private byte[] payload;
        private Boolean active;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public LocalDate getEventDay() { return eventDay; }
        public void setEventDay(LocalDate eventDay) { this.eventDay = eventDay; }
        public LocalDateTime getTs() { return ts; }
        public void setTs(LocalDateTime ts) { this.ts = ts; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public byte[] getPayload() { return payload; }
        public void setPayload(byte[] payload) { this.payload = payload; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
    }

    public interface EventMapper {
        @Insert(value = "INSERT INTO t_event(event_day, ts, amount, payload, active) VALUES(#{eventDay}, #{ts}, #{amount}, #{payload}, #{active})",
                returnGeneratedKeys = true)
        int insert(Event event);

        @Select("SELECT id, event_day, ts, amount, payload, active FROM t_event WHERE id = #{id}")
        Event findById(long id);
    }

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_type");
        FrameworkTestSupport.exec(ds,
                "DROP TABLE IF EXISTS t_event",
                "CREATE TABLE t_event(id BIGINT AUTO_INCREMENT PRIMARY KEY, event_day DATE, ts TIMESTAMP, " +
                        "amount DECIMAL(12,2), payload VARBINARY(64), active BOOLEAN)");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(EventMapper.class);
        factory = new SqlSessionFactoryBuilder().build(configuration);
    }

    @Test
    public void registryDefaultReadConversions() {
        TypeHandlerRegistry registry = new TypeHandlerRegistry();
        assertEquals(5L, registry.read(5, long.class));
        assertEquals(5, registry.read(5L, int.class));
        assertEquals((short) 5, registry.read(5, short.class));
        assertEquals((byte) 5, registry.read(5, byte.class));
        assertEquals(5.5d, (Double) registry.read(5.5f, double.class), 0.0001d);
        assertEquals(new BigDecimal("12"), registry.read(12, BigDecimal.class));
        assertEquals(new BigInteger("12"), registry.read(12, BigInteger.class));
        assertEquals("123", registry.read(123, String.class));
        assertEquals(Boolean.TRUE, registry.read("true", boolean.class));
        assertEquals(Boolean.FALSE, registry.read("false", Boolean.class));
        assertEquals(Status.ACTIVE, registry.read("ACTIVE", Status.class));
        assertNull(registry.read(null, String.class));
        assertNotNull(registry.getTypeHandler(String.class));
        assertNotNull(registry.getTypeHandler(Object.class));

        assertEquals(Integer.valueOf(Types.BIGINT), TypeHandlerRegistry.jdbcType("bigint"));
        assertEquals(Integer.valueOf(Types.INTEGER), TypeHandlerRegistry.jdbcType("integer"));
        assertEquals(Integer.valueOf(Types.VARBINARY), TypeHandlerRegistry.jdbcType("varbinary"));
        assertEquals(Integer.valueOf(Types.TIMESTAMP), TypeHandlerRegistry.jdbcType("timestamp"));
        assertNull(TypeHandlerRegistry.jdbcType(""));
        assertNull(TypeHandlerRegistry.jdbcType("UNKNOWN_TYPE"));
    }

    @Test
    public void dateDecimalBinaryRoundTrip() {
        Event event = new Event();
        event.setEventDay(LocalDate.of(2026, 12, 18));
        event.setTs(LocalDateTime.of(2026, 12, 18, 9, 30, 15));
        event.setAmount(new BigDecimal("123.45"));
        event.setPayload("hello".getBytes());
        event.setActive(Boolean.TRUE);
        try (SqlSession session = factory.openSession(true)) {
            EventMapper mapper = session.getMapper(EventMapper.class);
            assertEquals(1, mapper.insert(event));
            assertNotNull(event.getId());

            Event loaded = mapper.findById(event.getId());
            assertNotNull(loaded);
            assertEquals(event.getEventDay(), loaded.getEventDay());
            assertEquals(event.getTs(), loaded.getTs());
            assertEquals(0, new BigDecimal("123.45").compareTo(loaded.getAmount()));
            assertArrayEquals("hello".getBytes(), loaded.getPayload());
            assertEquals(Boolean.TRUE, loaded.getActive());
        }
    }

    @Test
    public void nullAndEnumHandling() {
        Event event = new Event();
        event.setEventDay(LocalDate.of(2026, 1, 1));
        event.setActive(Boolean.FALSE);
        try (SqlSession session = factory.openSession(true)) {
            EventMapper mapper = session.getMapper(EventMapper.class);
            assertEquals(1, mapper.insert(event));
            Event loaded = mapper.findById(event.getId());
            assertEquals(LocalDate.of(2026, 1, 1), loaded.getEventDay());
            assertNull(loaded.getTs());
            assertNull(loaded.getAmount());
            assertNull(loaded.getPayload());
            assertEquals(Boolean.FALSE, loaded.getActive());
        }
        TypeHandlerRegistry registry = new TypeHandlerRegistry();
        registry.registerEnum(Status.class);
        assertEquals(Status.DISABLED, registry.read("DISABLED", Status.class));
        assertTrue(Arrays.asList(Status.values()).contains(registry.read("ACTIVE", Status.class)));
    }
}
