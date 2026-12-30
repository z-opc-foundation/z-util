package com.zifang.util.monitor.thread.alarm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * AlarmServiceTest类。
 */
public class AlarmServiceTest {

    @Test
    /**
     * testLogAlarmServiceAlarm方法。
     */
    public void testLogAlarmServiceAlarm() {
        AlarmService alarmService = new LogAlarmService();
        assertNotNull(alarmService);
        // Should not throw exception
        assertDoesNotThrow(() -> {
            alarmService.alarm("test message");
            alarmService.alarm();
            alarmService.alarm("arg1", "arg2", "arg3");
        });
    }

    @Test
    /**
     * testLogAlarmServiceAlarmWithNull方法。
     */
    public void testLogAlarmServiceAlarmWithNull() {
        AlarmService alarmService = new LogAlarmService();
        // Should not throw exception
        assertDoesNotThrow(() -> alarmService.alarm((Object[]) null));
    }
}
