package com.zifang.util.distributes.bizno;

/**
 * 序号来源。
 * <p>
 * 抽象出来是因为「跨重启不重号」这件事各家的手段根本不同：z-biz 用 DB 水位 + CAS，
 * z-wf 用进程内计数器 + JVM 启动 tag。这里只要一个「按 scope 取下一个序号」的契约，
 * 落库兜底由调用方实现 —— 工具层给骨架，不替调用方决定持久化方式。
 * <p>
 * 线程安全：由实现保证。
 */
public interface SequenceProvider {

    /**
     * 取 scope 下的下一个序号（从 1 开始递增）。
     *
     * @param scope 作用域（一般是「前缀 + 日期」，实现据此分段）
     */
    long next(String scope);
}
