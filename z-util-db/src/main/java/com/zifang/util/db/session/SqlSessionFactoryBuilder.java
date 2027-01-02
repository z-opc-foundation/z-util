package com.zifang.util.db.session;

import com.zifang.util.db.mapping.Configuration;

import java.io.InputStream;
import java.io.Reader;

/**
 * 会话工厂构建器（对标 MyBatis SqlSessionFactoryBuilder）。
 */
public class SqlSessionFactoryBuilder {

    public SqlSessionFactory build(Configuration configuration) {
        return new DefaultSqlSessionFactory(configuration);
    }

    public SqlSessionFactory build(InputStream mapperXml) {
        Configuration configuration = new Configuration();
        configuration.parseMapperXml(mapperXml);
        return new DefaultSqlSessionFactory(configuration);
    }

    public SqlSessionFactory build(Reader mapperXmlReader) {
        Configuration configuration = new Configuration();
        configuration.parseMapperXml(mapperXmlReader);
        return new DefaultSqlSessionFactory(configuration);
    }
}
