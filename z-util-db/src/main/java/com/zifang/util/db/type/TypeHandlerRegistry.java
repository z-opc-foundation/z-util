package com.zifang.util.db.type;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 类型处理器注册表。
 */
public class TypeHandlerRegistry {

    private final Map<Class<?>, TypeHandler<?>> handlers = new ConcurrentHashMap<>();

    public TypeHandlerRegistry() {
        registerDefaults();
    }

    private void registerDefaults() {
        register(String.class, new TypeHandler<String>() {
            public void setParameter(PreparedStatement ps, int i, String v, Integer jt) throws SQLException { ps.setString(i, v); }
            public String getResult(ResultSet rs, String c) throws SQLException { return rs.getString(c); }
            public String getResult(ResultSet rs, int i) throws SQLException { return rs.getString(i); }
        });
        register(Integer.class, new TypeHandler<Integer>() {
            public void setParameter(PreparedStatement ps, int i, Integer v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.INTEGER : jt); else ps.setInt(i, v);
            }
            public Integer getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).intValue(); }
            public Integer getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).intValue(); }
        });
        register(int.class, handlers.get(Integer.class));
        register(Long.class, new TypeHandler<Long>() {
            public void setParameter(PreparedStatement ps, int i, Long v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.BIGINT : jt); else ps.setLong(i, v);
            }
            public Long getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).longValue(); }
            public Long getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).longValue(); }
        });
        register(long.class, handlers.get(Long.class));
        register(Boolean.class, new TypeHandler<Boolean>() {
            public void setParameter(PreparedStatement ps, int i, Boolean v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.BOOLEAN : jt); else ps.setBoolean(i, v);
            }
            public Boolean getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : toBool(o); }
            public Boolean getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : toBool(o); }
        });
        register(boolean.class, handlers.get(Boolean.class));
        register(Double.class, new TypeHandler<Double>() {
            public void setParameter(PreparedStatement ps, int i, Double v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.DOUBLE : jt); else ps.setDouble(i, v);
            }
            public Double getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).doubleValue(); }
            public Double getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).doubleValue(); }
        });
        register(double.class, handlers.get(Double.class));
        register(Float.class, new TypeHandler<Float>() {
            public void setParameter(PreparedStatement ps, int i, Float v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.FLOAT : jt); else ps.setFloat(i, v);
            }
            public Float getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).floatValue(); }
            public Float getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).floatValue(); }
        });
        register(float.class, handlers.get(Float.class));
        register(Short.class, new TypeHandler<Short>() {
            public void setParameter(PreparedStatement ps, int i, Short v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.SMALLINT : jt); else ps.setShort(i, v);
            }
            public Short getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).shortValue(); }
            public Short getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).shortValue(); }
        });
        register(short.class, handlers.get(Short.class));
        register(Byte.class, new TypeHandler<Byte>() {
            public void setParameter(PreparedStatement ps, int i, Byte v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.TINYINT : jt); else ps.setByte(i, v);
            }
            public Byte getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : ((Number) o).byteValue(); }
            public Byte getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : ((Number) o).byteValue(); }
        });
        register(byte.class, handlers.get(Byte.class));
        register(BigDecimal.class, new TypeHandler<BigDecimal>() {
            public void setParameter(PreparedStatement ps, int i, BigDecimal v, Integer jt) throws SQLException { ps.setBigDecimal(i, v); }
            public BigDecimal getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : o instanceof BigDecimal ? (BigDecimal) o : new BigDecimal(o.toString()); }
            public BigDecimal getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : o instanceof BigDecimal ? (BigDecimal) o : new BigDecimal(o.toString()); }
        });
        register(BigInteger.class, new TypeHandler<BigInteger>() {
            public void setParameter(PreparedStatement ps, int i, BigInteger v, Integer jt) throws SQLException { ps.setObject(i, v); }
            public BigInteger getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return o == null ? null : o instanceof BigInteger ? (BigInteger) o : new BigInteger(o.toString()); }
            public BigInteger getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return o == null ? null : o instanceof BigInteger ? (BigInteger) o : new BigInteger(o.toString()); }
        });
        register(java.sql.Date.class, new TypeHandler<java.sql.Date>() {
            public void setParameter(PreparedStatement ps, int i, java.sql.Date v, Integer jt) throws SQLException { ps.setDate(i, v); }
            public java.sql.Date getResult(ResultSet rs, String c) throws SQLException { return rs.getDate(c); }
            public java.sql.Date getResult(ResultSet rs, int i) throws SQLException { return rs.getDate(i); }
        });
        register(java.sql.Time.class, new TypeHandler<java.sql.Time>() {
            public void setParameter(PreparedStatement ps, int i, java.sql.Time v, Integer jt) throws SQLException { ps.setTime(i, v); }
            public java.sql.Time getResult(ResultSet rs, String c) throws SQLException { return rs.getTime(c); }
            public java.sql.Time getResult(ResultSet rs, int i) throws SQLException { return rs.getTime(i); }
        });
        register(Timestamp.class, new TypeHandler<Timestamp>() {
            public void setParameter(PreparedStatement ps, int i, Timestamp v, Integer jt) throws SQLException { ps.setTimestamp(i, v); }
            public Timestamp getResult(ResultSet rs, String c) throws SQLException { return rs.getTimestamp(c); }
            public Timestamp getResult(ResultSet rs, int i) throws SQLException { return rs.getTimestamp(i); }
        });
        register(Date.class, new TypeHandler<Date>() {
            public void setParameter(PreparedStatement ps, int i, Date v, Integer jt) throws SQLException { ps.setTimestamp(i, v == null ? null : new Timestamp(v.getTime())); }
            public Date getResult(ResultSet rs, String c) throws SQLException { Timestamp t = rs.getTimestamp(c); return t == null ? null : new Date(t.getTime()); }
            public Date getResult(ResultSet rs, int i) throws SQLException { Timestamp t = rs.getTimestamp(i); return t == null ? null : new Date(t.getTime()); }
        });
        register(LocalDateTime.class, new TypeHandler<LocalDateTime>() {
            public void setParameter(PreparedStatement ps, int i, LocalDateTime v, Integer jt) throws SQLException { ps.setObject(i, v); }
            public LocalDateTime getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return toLocalDateTime(o); }
            public LocalDateTime getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return toLocalDateTime(o); }
        });
        register(LocalDate.class, new TypeHandler<LocalDate>() {
            public void setParameter(PreparedStatement ps, int i, LocalDate v, Integer jt) throws SQLException { ps.setObject(i, v); }
            public LocalDate getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return toLocalDate(o); }
            public LocalDate getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return toLocalDate(o); }
        });
        register(LocalTime.class, new TypeHandler<LocalTime>() {
            public void setParameter(PreparedStatement ps, int i, LocalTime v, Integer jt) throws SQLException { ps.setObject(i, v); }
            public LocalTime getResult(ResultSet rs, String c) throws SQLException { Object o = rs.getObject(c); return toLocalTime(o); }
            public LocalTime getResult(ResultSet rs, int i) throws SQLException { Object o = rs.getObject(i); return toLocalTime(o); }
        });
        register(byte[].class, new TypeHandler<byte[]>() {
            public void setParameter(PreparedStatement ps, int i, byte[] v, Integer jt) throws SQLException { ps.setBytes(i, v); }
            public byte[] getResult(ResultSet rs, String c) throws SQLException { return rs.getBytes(c); }
            public byte[] getResult(ResultSet rs, int i) throws SQLException { return rs.getBytes(i); }
        });
        register(Object.class, new TypeHandler<Object>() {
            public void setParameter(PreparedStatement ps, int i, Object v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.NULL : jt);
                else ps.setObject(i, v);
            }
            public Object getResult(ResultSet rs, String c) throws SQLException { return rs.getObject(c); }
            public Object getResult(ResultSet rs, int i) throws SQLException { return rs.getObject(i); }
        });
    }

    private static Boolean toBool(Object o) {
        return o instanceof Boolean ? (Boolean) o : Boolean.parseBoolean(String.valueOf(o));
    }

    private static LocalDateTime toLocalDateTime(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDateTime) return (LocalDateTime) o;
        if (o instanceof Timestamp) return ((Timestamp) o).toLocalDateTime();
        if (o instanceof Date) return new Timestamp(((Date) o).getTime()).toLocalDateTime();
        return rsParseDateTime(o.toString());
    }

    private static LocalDateTime rsParseDateTime(String s) {
        s = s.trim().replace(' ', 'T');
        return LocalDateTime.parse(s);
    }

    private static LocalDate toLocalDate(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate) return (LocalDate) o;
        if (o instanceof java.sql.Date) return ((java.sql.Date) o).toLocalDate();
        if (o instanceof Timestamp) return ((Timestamp) o).toLocalDateTime().toLocalDate();
        return LocalDate.parse(o.toString().substring(0, 10));
    }

    private static LocalTime toLocalTime(Object o) {
        if (o == null) return null;
        if (o instanceof LocalTime) return (LocalTime) o;
        if (o instanceof java.sql.Time) return ((java.sql.Time) o).toLocalTime();
        return LocalTime.parse(o.toString());
    }

    public void register(Class<?> type, TypeHandler<?> handler) {
        if (type == null || handler == null) return;
        handlers.put(type, handler);
    }

    public void registerEnum(Class<?> enumType) {
        register(enumType, new TypeHandler<Enum>() {
            public void setParameter(PreparedStatement ps, int i, Enum v, Integer jt) throws SQLException {
                if (v == null) ps.setNull(i, jt == null ? Types.VARCHAR : jt); else ps.setString(i, v.name());
            }
            public Enum getResult(ResultSet rs, String c) throws SQLException {
                String v = rs.getString(c);
                return v == null ? null : Enum.valueOf((Class<Enum>) enumType, v);
            }
            public Enum getResult(ResultSet rs, int i) throws SQLException {
                String v = rs.getString(i);
                return v == null ? null : Enum.valueOf((Class<Enum>) enumType, v);
            }
        });
    }

    @SuppressWarnings("unchecked")
    public <T> TypeHandler<T> getTypeHandler(Class<T> type) {
        if (type == null) return (TypeHandler<T>) handlers.get(Object.class);
        TypeHandler<?> h = handlers.get(type);
        if (h == null && type.isEnum()) {
            registerEnum(type);
            h = handlers.get(type);
        }
        if (h == null) h = handlers.get(Object.class);
        return (TypeHandler<T>) h;
    }

    public Object read(Object value, Class<?> targetType) {
        if (value == null) return null;
        if (targetType == null || targetType == Object.class || targetType.isInstance(value)) return value;
        if (targetType == String.class) return String.valueOf(value);
        if (value instanceof Number) {
            Number n = (Number) value;
            if (targetType == Long.class || targetType == long.class) return n.longValue();
            if (targetType == Integer.class || targetType == int.class) return n.intValue();
            if (targetType == Short.class || targetType == short.class) return n.shortValue();
            if (targetType == Byte.class || targetType == byte.class) return n.byteValue();
            if (targetType == Double.class || targetType == double.class) return n.doubleValue();
            if (targetType == Float.class || targetType == float.class) return n.floatValue();
            if (targetType == BigDecimal.class) return new BigDecimal(n.toString());
            if (targetType == BigInteger.class) return new BigInteger(n.toString());
        }
        if (targetType == boolean.class || targetType == Boolean.class) {
            if (value instanceof Boolean) return value;
            if (value instanceof Number) return ((Number) value).intValue() != 0;
            return Boolean.parseBoolean(String.valueOf(value));
        }
        if (targetType.isEnum()) return Enum.valueOf((Class<Enum>) targetType, String.valueOf(value));
        return value;
    }

    /** 按 jdbcType 别名解析 {@code java.sql.Types} 常量。 */
    public static Integer jdbcType(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        String up = name.trim().toUpperCase();
        if ("INTEGER".equals(up)) return Types.INTEGER;
        switch (up) {
            case "BIGINT": return Types.BIGINT;
            case "SMALLINT": return Types.SMALLINT;
            case "TINYINT": return Types.TINYINT;
            case "VARCHAR": return Types.VARCHAR;
            case "CHAR": return Types.CHAR;
            case "LONGVARCHAR": return Types.LONGVARCHAR;
            case "CLOB": return Types.CLOB;
            case "BLOB": return Types.BLOB;
            case "DECIMAL": return Types.DECIMAL;
            case "NUMERIC": return Types.NUMERIC;
            case "DATE": return Types.DATE;
            case "TIME": return Types.TIME;
            case "TIMESTAMP": return Types.TIMESTAMP;
            case "BOOLEAN": return Types.BOOLEAN;
            case "DOUBLE": return Types.DOUBLE;
            case "FLOAT": return Types.FLOAT;
            case "REAL": return Types.REAL;
            case "BINARY": return Types.BINARY;
            case "VARBINARY": return Types.VARBINARY;
            case "NULL": return Types.NULL;
            default: return null;
        }
    }
}
