package com.zifang.util.db.test0;

import com.zifang.util.db.context.DatasourceFactory;
import com.zifang.util.db.pool.ZPoolConfig;
import com.zifang.util.db.pool.ZPoolDataSource;

import javax.sql.DataSource;

/**
 * MysqlDatasourceFactory类。
 */
public class MysqlDatasourceFactory implements DatasourceFactory {

    private ZPoolDataSource dataSource = null;

    @Override
    /**
     * getDatasource方法。
     * @return DataSource类型返回值
     */
    public DataSource getDatasource() {

        try {
            if (dataSource == null) {
                ZPoolConfig cfg = new ZPoolConfig();
                //设置连接参数
                cfg.setJdbcUrl("jdbc:mysql://47.104.173.209:3308/micro?useSSL=false&autoReconnect=true");
                cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
                cfg.setUsername("micro");
                cfg.setPassword("123456");
                cfg.setMinimumIdle(10);
                cfg.setMaximumPoolSize(50);
                //连接泄漏监测
                cfg.setLeakDetectionThreshold(30_000L);
                //配置获取连接等待超时的时间
                cfg.setConnectionTimeout(20_000L);
                //配置间隔多久才进行一次检测，检测需要关闭的空闲连接，单位是毫秒
                cfg.setHousekeepingPeriodMs(20_000L);
                //防止过期
                cfg.setConnectionTestQuery("select 1 from dual");
                cfg.setKeepaliveTime(30_000L);
                dataSource = new ZPoolDataSource(cfg);
            } else {
                return dataSource;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return dataSource;
    }
}
