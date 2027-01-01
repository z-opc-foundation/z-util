package com.zifang.util.media.graph.image;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;

import static org.junit.jupiter.api.Assertions.*;

public class CaptchaUtilAuditTest {

    @Test
    public void emptyCaptchaIsRejectedInsteadOfDivideByZero() {
        assertThrows(IllegalArgumentException.class, () -> CaptchaUtil.pngCaptcha("", 100, 50));
        assertThrows(IllegalArgumentException.class, () -> CaptchaUtil.gifCaptcha("", 100, 50, 100));
        assertThrows(IllegalArgumentException.class, () -> CaptchaUtil.gifCaptchaBase64("", 100, 50, 100));
    }

    @Test
    public void gifBase64PreservesMultipleFrames() throws IOException {
        String base64 = CaptchaUtil.gifCaptchaBase64("ABC", 100, 50, 100);
        assertNotNull(base64);
        byte[] bytes = Base64.getDecoder().decode(base64.substring(base64.indexOf(',') + 1));
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            assertTrue(readers.hasNext());
            ImageReader reader = readers.next();
            reader.setInput(iis);
            assertTrue(reader.getNumImages(true) > 1,
                    "GIF 应保留多帧，实际帧数=" + reader.getNumImages(true));
            reader.dispose();
        }
    }
}
