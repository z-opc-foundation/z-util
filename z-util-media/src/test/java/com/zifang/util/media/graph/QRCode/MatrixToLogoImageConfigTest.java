package com.zifang.util.media.graph.qrcode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * MatrixToLogoImageConfigTest类。
 */
public class MatrixToLogoImageConfigTest {

    @Test
    /**
     * testMatrixToLogoImageConfigExists方法。
     */
    public void testMatrixToLogoImageConfigExists() {
        MatrixToLogoImageConfig config = new MatrixToLogoImageConfig();
        assertNotNull(config);
    }
}
