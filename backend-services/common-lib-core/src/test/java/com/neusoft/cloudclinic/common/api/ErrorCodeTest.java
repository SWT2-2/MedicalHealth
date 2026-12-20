package com.neusoft.cloudclinic.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ErrorCodeTest {

    @Test
    @DisplayName("code() 返回枚举名称字符串")
    void codeReturnsEnumName() {
        assertThat(ErrorCode.AUTH_REQUIRED.code()).isEqualTo("AUTH_REQUIRED");
        assertThat(ErrorCode.INTERNAL_ERROR.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(ErrorCode.VALIDATION_FAILED.code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    @DisplayName("message() 返回描述消息")
    void messageReturnsDescription() {
        assertThat(ErrorCode.AUTH_REQUIRED.message()).isEqualTo("未登录或登录已过期");
        assertThat(ErrorCode.INVALID_CREDENTIALS.message()).isEqualTo("账号或密码错误");
        assertThat(ErrorCode.CAPTCHA_INVALID.message()).isEqualTo("验证码错误或已失效");
        assertThat(ErrorCode.TOKEN_EXPIRED.message()).isEqualTo("令牌已过期");
        assertThat(ErrorCode.FORBIDDEN.message()).isEqualTo("无权访问");
        assertThat(ErrorCode.NOT_FOUND.message()).isEqualTo("资源不存在");
        assertThat(ErrorCode.STATE_CONFLICT.message()).isEqualTo("当前状态不允许该操作");
        assertThat(ErrorCode.IDEMPOTENCY_REPLAY.message()).isEqualTo("幂等重放");
        assertThat(ErrorCode.DOWNSTREAM_UNAVAILABLE.message()).isEqualTo("下游服务不可用");
        assertThat(ErrorCode.AI_DEGRADED.message()).isEqualTo("AI 服务降级");
        assertThat(ErrorCode.EVENT_PENDING.message()).isEqualTo("事件处理中");
        assertThat(ErrorCode.CAPABILITY_NOT_READY.message()).isEqualTo("该能力尚未进入当前实施阶段");
        assertThat(ErrorCode.INTERNAL_ERROR.message()).isEqualTo("系统内部错误");
        assertThat(ErrorCode.VALIDATION_FAILED.message()).isEqualTo("参数校验失败");
        assertThat(ErrorCode.METHOD_NOT_ALLOWED.message()).isEqualTo("请求方法不支持");
    }

    @Test
    @DisplayName("httpStatus() 返回正确的 HTTP 状态码")
    void httpStatusReturnsCorrectValue() {
        assertThat(ErrorCode.AUTH_REQUIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.INVALID_CREDENTIALS.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.CAPTCHA_INVALID.httpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ErrorCode.TOKEN_EXPIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.TOKEN_REVOKED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.PERMISSION_VERSION_EXPIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.ROLE_SWITCH_REQUIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.SERVICE_AUTH_REQUIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.SERVICE_TOKEN_EXPIRED.httpStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ErrorCode.FORBIDDEN.httpStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ErrorCode.SERVICE_SCOPE_DENIED.httpStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ErrorCode.VALIDATION_FAILED.httpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ErrorCode.METHOD_NOT_ALLOWED.httpStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(ErrorCode.NOT_FOUND.httpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(ErrorCode.STATE_CONFLICT.httpStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ErrorCode.IDEMPOTENCY_REPLAY.httpStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ErrorCode.DOWNSTREAM_UNAVAILABLE.httpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(ErrorCode.AI_DEGRADED.httpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(ErrorCode.CAPABILITY_NOT_READY.httpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(ErrorCode.EVENT_PENDING.httpStatus()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(ErrorCode.INTERNAL_ERROR.httpStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("枚举包含全部 21 个常量")
    void allConstantsPresent() {
        assertThat(ErrorCode.values()).hasSize(21);
    }
}

