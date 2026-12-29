package com.zifang.util.distributes.bizno;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 单号的正反两侧：同日内递增、跨日归零、序号超宽不截断、非法参数必须拒。
 */
public class BizNoGeneratorTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static Clock clockAt(String isoInstant) {
        return Clock.fixed(Instant.parse(isoInstant), ZONE);
    }

    @Test
    public void dateSegmentIncrementsWithinDay() {
        InMemorySequenceProvider provider = new InMemorySequenceProvider();
        DateSegmentBizNoGenerator gen = new DateSegmentBizNoGenerator(
                "C", "yyyyMMdd", 4, provider, clockAt("2026-12-05T02:00:00Z"), ZONE);

        assertEquals("C202612050001", gen.next());
        assertEquals("C202612050002", gen.next());
    }

    @Test
    public void dateSegmentRestartsOnNewDay() {
        InMemorySequenceProvider provider = new InMemorySequenceProvider();
        DateSegmentBizNoGenerator day1 = new DateSegmentBizNoGenerator(
                "C", "yyyyMMdd", 4, provider, clockAt("2026-12-05T02:00:00Z"), ZONE);
        DateSegmentBizNoGenerator day2 = new DateSegmentBizNoGenerator(
                "C", "yyyyMMdd", 4, provider, clockAt("2026-12-06T02:00:00Z"), ZONE);

        assertEquals("C202612050001", day1.next());
        assertEquals("C202612060001", day2.next());
    }

    @Test
    public void sequenceWiderThanPaddingIsNotTruncated() {
        InMemorySequenceProvider provider = new InMemorySequenceProvider();
        provider.raiseFloor("C20261205", 12344);
        DateSegmentBizNoGenerator gen = new DateSegmentBizNoGenerator(
                "C", "yyyyMMdd", 4, provider, clockAt("2026-12-05T02:00:00Z"), ZONE);

        assertEquals( "C2026120512345",  gen.next(), "补零宽度只保证下限，不得截断");
    }

    @Test
    public void emptyPrefixIsAllowed() {
        DateSegmentBizNoGenerator gen = new DateSegmentBizNoGenerator(
                null, "yyyyMMdd", 2, new InMemorySequenceProvider(), clockAt("2026-12-05T02:00:00Z"), ZONE);
        assertEquals("2026120501", gen.next());
    }

    @Test
    public void invalidParametersRejected() {
        try {
            new DateSegmentBizNoGenerator("C", "", 4, new InMemorySequenceProvider());
            fail("datePattern 不能为空");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new DateSegmentBizNoGenerator("C", "yyyyMMdd", 0, new InMemorySequenceProvider());
            fail("width 必须 >= 1");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new DateSegmentBizNoGenerator("C", "yyyyMMdd", 4, null);
            fail("provider 不能为 null");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
        try {
            new SnowflakeBizNoGenerator("ORD", null);
            fail("sequence 不能为 null");
        } catch (IllegalArgumentException expected) {
            // 期望
        }
    }

    @Test
    public void snowflakeBizNoIsUniqueAndBase62() {
        SnowflakeBizNoGenerator gen = new SnowflakeBizNoGenerator("ORD", 1, 1);
        String first = gen.next();
        String second = gen.next();

        assertTrue(first.startsWith("ORD"));
        assertNotEquals(first, second);
        assertTrue(
                first.substring(3).matches("[0-9A-Za-z]+"), "Base62 只含 0-9A-Za-z，实际 " + first);
    }

    @Test
    public void inMemoryProviderRaisesFloor() {
        InMemorySequenceProvider provider = new InMemorySequenceProvider();
        assertEquals(1L, provider.next("s"));
        provider.raiseFloor("s", 10);
        assertEquals(11L, provider.next("s"));
        provider.raiseFloor("s", 5);
        assertEquals( 12L,  provider.next("s"), "水位不得回退");
        assertEquals(12L, provider.current("s"));
        assertEquals(0L, provider.current("未取过"));
    }
}
