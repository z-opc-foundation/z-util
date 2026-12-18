package com.zifang.util.db.session;

/**
 * SqlSession 工厂（对标 MyBatis SqlSessionFactory）。
 */
public interface SqlSessionFactory {

    SqlSession openSession();

    SqlSession openSession(boolean autoCommit);

    SqlSession openSession(ConnectionAccessor connectionAccessor);

    com.zifang.util.db.mapping.Configuration getConfiguration();
}
