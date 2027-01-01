package com.zifang.util.core.meta;

import com.zifang.util.core.lang.exception.BaseException;
import com.zifang.util.core.meta.page.PageRequest;
import com.zifang.util.core.meta.page.PageResult;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreContractPrimitivesTest {

    enum BizError implements ErrorCode {
        INVALID_PARAM(600, "参数校验失败", 400),
        QUOTA_EXCEEDED(10001, "配额超限");

        private final int code;
        private final String message;
        private final int httpStatus;

        BizError(int code, String message, int httpStatus) {
            this.code = code;
            this.message = message;
            this.httpStatus = httpStatus;
        }

        BizError(int code, String message) {
            this.code = code;
            this.message = message;
            this.httpStatus = defaultHttpStatus(code);
        }

        private static int defaultHttpStatus(int code) {
            return new ErrorCode() {
                @Override
                public int getCode() {
                    return code;
                }

                @Override
                public String getMessage() {
                    return "";
                }
            }.getHttpStatus();
        }

        @Override
        public int getCode() {
            return code;
        }

        @Override
        public String getMessage() {
            return message;
        }

        @Override
        public int getHttpStatus() {
            return httpStatus;
        }
    }

    @Test
    void resultCodeIsPlainHttpNumbers() {
        assertEquals(200, ResultCode.SUCCESS.getCode());
        assertEquals(400, ResultCode.FAILURE.getCode());
        assertEquals(403, ResultCode.REQ_REJECT.getCode());
        assertEquals(404, ResultCode.NOT_FOUND.getCode());
        assertEquals(405, ResultCode.METHOD_NOT_SUPPORTED.getCode());
        assertEquals(415, ResultCode.MEDIA_TYPE_NOT_SUPPORTED.getCode());
        assertEquals(500, ResultCode.INTERNAL_SERVER_ERROR.getCode());
        assertEquals("Operation is Successful", ResultCode.SUCCESS.getMsg());
    }

    @Test
    void baseStatusCodeDeclaresHttpMapping() {
        assertEquals(200, BaseStatusCode.OK.getHttpStatus());
        assertEquals(401, BaseStatusCode.UN_LOGIN.getHttpStatus());
        assertEquals(429, BaseStatusCode.TOO_MANY_REQUESTS.getHttpStatus());
        assertEquals(400, BaseStatusCode.PARAM_VALID_EXCEPTION.getHttpStatus());
        assertEquals(400, BaseStatusCode.PARAM_BIND_EXCEPTION.getHttpStatus());
        assertEquals(400, BaseStatusCode.PARAM_PARSE_EXCEPTION.getHttpStatus());
        assertEquals(500, BaseStatusCode.UNKNOWN_ERROR.getHttpStatus());
        assertEquals(500, BaseStatusCode.FAIL.getHttpStatus());
    }

    @Test
    void errorCodeDefaultHttpDerivation() {
        assertEquals(400, BizError.INVALID_PARAM.getHttpStatus());
        assertEquals(500, BizError.QUOTA_EXCEEDED.getHttpStatus());

        ErrorCode custom400 = new ErrorCode() {
            @Override
            public int getCode() {
                return 422;
            }

            @Override
            public String getMessage() {
                return "unprocessable";
            }
        };
        assertEquals(422, custom400.getHttpStatus());
    }

    @Test
    void resultFailWithErrorCodeKeepsCleanMessage() {
        Result<Void> r = Result.fail(BaseStatusCode.PARAM_VALID_EXCEPTION, "字段不能为空");
        assertFalse(r.isSuccess());
        assertEquals(600, r.getCode());
        assertEquals("字段不能为空", r.getMessage());

        Result<Void> biz = Result.fail(BizError.QUOTA_EXCEEDED, "超出上限");
        assertEquals(10001, biz.getCode());
        assertEquals("超出上限", biz.getMessage());
    }

    @Test
    void baseExceptionExposesHttpStatus() {
        assertEquals(400, new BaseException(BaseStatusCode.PARAM_VALID_EXCEPTION).getHttpStatus());
        assertEquals(500, new BaseException(BaseStatusCode.FAIL).getHttpStatus());

        StatusCode plain = new StatusCode() {
            @Override
            public int getCode() {
                return 404;
            }

            @Override
            public String getMessage() {
                return "gone";
            }
        };
        assertEquals(404, new BaseException(plain).getHttpStatus());

        StatusCode biz = new StatusCode() {
            @Override
            public int getCode() {
                return 2001;
            }

            @Override
            public String getMessage() {
                return "biz";
            }
        };
        assertEquals(500, new BaseException(biz).getHttpStatus());
    }

    @Test
    void idempotencyKeyNormalizesAndHashesDeterministically() {
        IdempotencyKey k1 = IdempotencyKey.of("order.create", "  req-123  ");
        IdempotencyKey k2 = IdempotencyKey.of("order.create", "req-123");
        assertEquals(k1, k2);
        assertEquals(k1.getStorageKey(), k2.getStorageKey());
        assertEquals("order.create", k1.getScope());
        assertEquals("req-123", k1.getValue());
        assertTrue(k1.getStorageKey().startsWith("idem:order.create:"));
        assertEquals(5 + "order.create".length() + 1 + 64, k1.getStorageKey().length());
        assertEquals(k1.getStorageKey(), IdempotencyKey.storageKey("order.create", "req-123"));
        assertNotEquals(k1.getStorageKey(), IdempotencyKey.of("order.pay", "req-123").getStorageKey());
        assertNotEquals(k1.getStorageKey(), IdempotencyKey.of("order.create", "req-124").getStorageKey());
    }

    @Test
    void idempotencyKeyRejectsBadInputs() {
        assertTrue(IdempotencyKey.isValid("order.create", "abc_123"));
        assertFalse(IdempotencyKey.isValid("order.create", "abc 123"));
        assertFalse(IdempotencyKey.isValid("order.create", ""));
        assertFalse(IdempotencyKey.isValid("order.create", "   "));
        assertFalse(IdempotencyKey.isValid("bad scope", "abc"));
        assertFalse(IdempotencyKey.isValid("order.create", "x".repeat(IdempotencyKey.MAX_VALUE_LENGTH + 1)));
        assertFalse(IdempotencyKey.isValid("s".repeat(IdempotencyKey.MAX_SCOPE_LENGTH + 1), "abc"));
        assertNull(IdempotencyKey.storageKey("order.create", " "));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("order.create", " "));
        assertThrows(IllegalArgumentException.class, () -> IdempotencyKey.of("bad scope", "abc"));
    }

    @Test
    void generatedIdempotencyKeyIsValidAndUnique() {
        IdempotencyKey a = IdempotencyKey.generate("order.create");
        IdempotencyKey b = IdempotencyKey.generate("order.create");
        assertEquals(32, a.getValue().length());
        assertNotEquals(a, b);
        assertEquals(a.getStorageKey(), IdempotencyKey.storageKey(a.getScope(), a.getValue()));
    }

    @Test
    void pageResultHelpers() {
        PageResult<String> page = PageResult.of(Arrays.asList("a", "b"), 5, PageRequest.of(1L, 2L));
        assertEquals(1L, page.getPageNum());
        assertEquals(2L, page.getPageSize());
        assertEquals(5L, page.getTotal());
        assertEquals(3L, page.totalPages());
        assertTrue(page.hasNext());

        PageResult<Integer> lengths = page.map(String::length);
        assertEquals(Arrays.asList(1, 1), lengths.getRecords());
        assertEquals(5L, lengths.getTotal());

        PageResult<String> last = PageResult.of(List.of("e"), 5, PageRequest.of(3L, 2L));
        assertFalse(last.hasNext());
        assertNull(last.map(x -> x).getRecords().stream().findFirst().orElse(null) == null ? "x" : null);
        assertEquals(0L, new PageResult<>(List.of(), 5, 1, 0).totalPages());
        assertFalse(new PageResult<>(List.of(), 5, 1, 0).hasNext());
        assertNotNull(PageResult.empty(1, 10).getPageNum() >= 1 ? "ok" : null);
    }
}
