package com.zifang.util.bc;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * LogTest类。
 */
public class LogTest {
    private static final Logger log = LoggerFactory.getLogger(LogTest.class);

    @Test
    /**
     * aaa方法。
     */
    public void aaa() {
        assertNotNull(log);
        assertEquals(LogTest.class.getName(), log.getName());
        assertDoesNotThrow(() -> {
            log.info("INFOXXXXX");
            log.debug("debug XXXXX");
        });
    }
}
