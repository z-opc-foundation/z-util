package com.zifang.util.core.lang.reflect;

import com.zifang.util.core.io.IOUtil;
import com.zifang.util.core.io.file.FilePathUtil;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ScannerUtil类。
 */
public class ScannerUtil {
    @Test
    /**
     * t方法。
     */
    public void t() {
        Set<Class<?>> set = PackageScanner.searchClasses("com.google");
        assertNotNull(set);
        assertTrue(set.stream().allMatch(c -> c.getName().startsWith("com.google.")),
                "扫描结果应全部属于 com.google 包");

        Set<Class<?>> set1 = PackageScanner.searchClasses("com.zifang.util.core.io");
        assertNotNull(set1);
        assertFalse(set1.isEmpty());
        assertTrue(set1.contains(IOUtil.class));
        assertTrue(set1.contains(FilePathUtil.class));
        assertTrue(set1.stream().allMatch(c -> c.getName().startsWith("com.zifang.util.core.io.")),
                "扫描结果应全部属于 com.zifang.util.core.io 包");
    }
}
