package com.zifang.util.xml.binding;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XmlConvertersDateTest {

    private static Date utc(String instant) {
        return Date.from(Instant.parse(instant));
    }

    @Test
    void parsesIsoAndOffsetFormats() {
        assertEquals(utc("2024-01-02T03:04:05Z"),
                XmlConverters.convert("2024-01-02T03:04:05Z", Date.class));
        assertEquals(utc("2024-01-01T19:04:05Z"),
                XmlConverters.convert("2024-01-02T03:04:05+08:00", Date.class));
        assertEquals(utc("2024-01-02T03:04:05Z"),
                XmlConverters.convert("2024-01-02T03:04:05.000Z", Date.class));
        assertEquals(utc("2024-01-02T03:04:05Z"),
                XmlConverters.convert("2024-01-02T03:04:05", Date.class));
    }

    @Test
    void parsesCommonDateTimeAndDateFormatsAsUtc() {
        Date expectedDt = Date.from(LocalDateTime.of(2024, 1, 2, 3, 4, 5)
                .toInstant(ZoneOffset.UTC));
        assertEquals(expectedDt, XmlConverters.convert("2024-01-02 03:04:05", Date.class));
        assertEquals(expectedDt, XmlConverters.convert("2024/01/02 03:04:05", Date.class));
        assertEquals(expectedDt, XmlConverters.convert("20240102030405", Date.class));

        Date expectedDate = Date.from(LocalDate.of(2024, 1, 2)
                .atStartOfDay().toInstant(ZoneOffset.UTC));
        assertEquals(expectedDate, XmlConverters.convert("2024-01-02", Date.class));
        assertEquals(expectedDate, XmlConverters.convert("2024/01/02", Date.class));
        assertEquals(expectedDate, XmlConverters.convert("2024.01.02", Date.class));
        assertEquals(expectedDate, XmlConverters.convert("20240102", Date.class));
    }

    @Test
    void emptyReturnsNullAndInvalidFailsLoudly() {
        assertNull(XmlConverters.convert("", Date.class));
        assertNull(XmlConverters.convert(null, Date.class));
        XmlBindingException e = assertThrows(XmlBindingException.class,
                () -> XmlConverters.convert("not-a-date", Date.class));
        assertTrue(e.getMessage().contains("Date"), e.getMessage());
        assertTrue(e.getMessage().contains("not-a-date"), e.getMessage());
    }
}
