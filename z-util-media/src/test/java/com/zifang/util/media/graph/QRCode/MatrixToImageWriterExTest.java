package com.zifang.util.media.graph.qrcode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * MatrixToImageWriterExTest类。
 */
public class MatrixToImageWriterExTest {

    @Test
    /**
     * testMatrixToImageWriterExExists方法。
     */
    public void testMatrixToImageWriterExExists() {
        MatrixToImageWriterEx writer = new MatrixToImageWriterEx();
        assertNotNull(writer);
    }
}
