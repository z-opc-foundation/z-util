package com.zifang.util.monitor.thread;

/**
 * 线程监控器。
 * <p>
 * 提供线程池和线程的监控功能，包括状态采集、异常告警等。
 * 通过{@link MonitorManager}统一管理监控任务，
 * 使用{@link Monitorable}接口定义监控组件的行为。
 *
 * @author zifang
 * @see MonitorManager
 * @see Monitorable
 */
public class ThreadMonitor implements Monitorable {

    private final String componentName;

    public ThreadMonitor() {
        this("thread");
    }

    public ThreadMonitor(String componentName) {
        this.componentName = (componentName == null || componentName.isEmpty()) ? "thread" : componentName;
    }

    @Override
    public Status status() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();
        int active = group == null ? 0 : group.activeCount();
        int peak = group == null ? 0 : group.activeGroupCount();
        Status status = new Status();
        status.setLevel(StatusLevel.OK);
        status.setStatus("activeThreads=" + active + ", estimatedThreadGroups=" + peak);
        return status;
    }

    @Override
    public String componentName() {
        return componentName;
    }

    @Override
    public void alarm() {
        // 线程监控当前仅采集状态，告警由外部 AlarmService 策略决定
    }
}
