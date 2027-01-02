package com.zifang.util.db.sharding.algorithm;

import java.util.Properties;

/**
 * 标准分片算法基类：支持配置属性初始化与逻辑表绑定的前缀/后缀处理。
 */
public abstract class StandardShardingAlgorithm implements ShardingAlgorithm {

    protected Properties props;

    public void init(Properties props) {
        this.props = props == null ? new Properties() : props;
    }

    public Properties getProps() {
        return props;
    }

    protected String prop(String key, String defaultValue) {
        if (props == null) {
            return defaultValue;
        }
        String v = props.getProperty(key);
        return v == null ? defaultValue : v.trim();
    }
}
