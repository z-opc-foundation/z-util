package com.zifang.util.db.mapping;

import java.util.ArrayList;
import java.util.List;

/**
 * 结果映射（对标 MyBatis ResultMap）。
 */
public class ResultMap {

    private String id;
    private Class<?> type;
    private boolean autoMapping = true;
    private final List<ResultMapping> mappings = new ArrayList<>();

    public ResultMap(String id, Class<?> type) {
        this.id = id;
        this.type = type;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Class<?> getType() { return type; }
    public void setType(Class<?> type) { this.type = type; }
    public boolean isAutoMapping() { return autoMapping; }
    public void setAutoMapping(boolean autoMapping) { this.autoMapping = autoMapping; }
    public List<ResultMapping> getMappings() { return mappings; }
    public ResultMap addMapping(ResultMapping mapping) { mappings.add(mapping); return this; }

    public List<ResultMapping> getIdMappings() {
        List<ResultMapping> ids = new ArrayList<>();
        for (ResultMapping m : mappings) if (m.isId()) ids.add(m);
        return ids;
    }
}
