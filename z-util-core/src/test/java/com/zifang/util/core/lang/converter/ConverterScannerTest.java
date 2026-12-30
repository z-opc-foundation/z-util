package com.zifang.util.core.lang.converter;

import org.junit.jupiter.api.Test;

import com.zifang.util.core.lang.converter.fixture.YearMonthConverter;

import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;


/**
 * 注解 + 扫描驱动注册。
 *
 * 扫描器的去重记录是进程级的：每个用例先用 scan() 确保 fixture 已注册再断言各自关注的行为，
 * 不依赖方法执行先后顺序。
 */
class ConverterScannerTest {

    private static final String FIXTURE_PACKAGE =
            "com.zifang.util.core.lang.converter.fixture";

    @Test
    void 扫描注册类级与方法级转换器() {
        ConverterScanner.scan(FIXTURE_PACKAGE);
        assertEquals(YearMonth.of(2024, 1), Converters.to("2024-01", YearMonth.class));
        assertEquals(Duration.ofMinutes(90), Converters.to("90m", Duration.class));
        assertEquals(Duration.ofHours(2), Converters.to("2h", Duration.class));
        List<ConverterEntry<?, ?>> chain = Converters.registry().chain(String.class, YearMonth.class);
        assertTrue(chain.stream().anyMatch(e -> e.getConverterType().endsWith("." + YearMonthConverter.class.getSimpleName())));
    }

    @Test
    void 重复扫描幂等() {
        ConverterScanner.scan(FIXTURE_PACKAGE);
        assertEquals(0, ConverterScanner.scan(FIXTURE_PACKAGE));

        // 幂等不是"注册项只剩一份"的另一种表现：精确匹配仍只有注解声明的那一条在最前
        List<ConverterEntry<?, ?>> chain = Converters.registry().chain(String.class, YearMonth.class);
        assertEquals(YearMonthConverter.class.getSimpleName(), chain.get(0).getConverterType()
                .substring(chain.get(0).getConverterType().lastIndexOf('.') + 1));
    }

    @Test
    void 未知简写走完整链路后失败() {
        ConverterScanner.scan(FIXTURE_PACKAGE);
        ConvertException e = assertThrows(ConvertException.class, () -> Converters.to("3d", Duration.class));
        assertTrue(e.getAttempts().size() >= 1);
    }

    @Test
    void 扫描出的转换器归属于声明的scope() {
        ConverterScanner.scan(FIXTURE_PACKAGE);
        ConverterScope fixture = Converters.scopes().stream()
                .filter(s -> "fixture".equals(s.getName()))
                .findFirst().orElse(null);
        assertTrue(fixture != null, "fixture scope 应已创建");
        assertTrue(Converters.describe().contains("fixture"));
    }

    @Test
    void 扫描计数只统计本次新注册() {
        assertEquals(1, ConverterScanner.registerClass(IsolatedConverter.class));
        assertEquals(0, ConverterScanner.registerClass(IsolatedConverter.class));
    }

    private static final class IsolatedSource {
    }

    private static final class IsolatedTarget {
    }

    @Convert(scope = "scanner-isolated", from = IsolatedSource.class, to = IsolatedTarget.class)
    static final class IsolatedConverter implements Converter<IsolatedSource, IsolatedTarget> {
        @Override
        public IsolatedTarget convert(IsolatedSource value, ConvertContext context) {
            return new IsolatedTarget();
        }
    }
}
