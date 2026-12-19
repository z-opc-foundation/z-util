package com.zifang.util.core.meta;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResultTest {

    @Test
    void successCarriesDataAndOkDefaults() {
        Result<String> ok = Result.success("payload");
        assertTrue(ok.isSuccess());
        assertEquals(200, ok.getCode());
        assertEquals("payload", ok.getData());
        assertNull(ok.getMessage());
    }

    @Test
    void legacyFailKeepsPrefixBehavior() {
        Result<Void> r = Result.fail("参数非法");
        assertFalse(r.isSuccess());
        assertEquals(BaseStatusCode.FAIL.getCode(), r.getCode());
        assertEquals("处理失败|参数非法", r.getMessage());
    }

    @Test
    void failWithCodeReturnsCleanMessage() {
        Result<Void> r = Result.fail(400, "月份格式应为 yyyy-MM [month]");
        assertFalse(r.isSuccess());
        assertEquals(400, r.getCode());
        assertEquals("月份格式应为 yyyy-MM [month]", r.getMessage());

        Result<Void> notFound = Result.fail(404, "not found");
        assertEquals(404, notFound.getCode());
        assertEquals("not found", notFound.getMessage());
    }

    @Test
    void failWithResultCodeReturnsCleanMessage() {
        Result<Void> r = Result.fail(ResultCode.PARAM_VALID_ERROR, "字段不能为空 [name]");
        assertFalse(r.isSuccess());
        assertEquals(ResultCode.PARAM_VALID_ERROR.getCode().intValue(), r.getCode());
        assertEquals("字段不能为空 [name]", r.getMessage());

        Result<Void> nf = Result.fail(ResultCode.NOT_FOUND, "资源不存在");
        assertEquals(404, nf.getCode());
        assertEquals("资源不存在", nf.getMessage());
    }

    @Test
    void failWithNullMessageStaysNull() {
        Result<Void> r = Result.fail(500, null);
        assertFalse(r.isSuccess());
        assertEquals(500, r.getCode());
        assertNull(r.getMessage());
    }
}
