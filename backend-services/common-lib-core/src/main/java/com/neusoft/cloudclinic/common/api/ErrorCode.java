package com.neusoft.cloudclinic.common.api;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, "未登录或登录已过期"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "账号或密码错误"),
    CAPTCHA_INVALID(HttpStatus.BAD_REQUEST, "验证码错误或已失效"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "令牌已过期"),
    TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "令牌已撤销"),
    PERMISSION_VERSION_EXPIRED(HttpStatus.UNAUTHORIZED, "权限版本已过期"),
    ROLE_SWITCH_REQUIRED(HttpStatus.UNAUTHORIZED, "需要切换角色"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "无权访问"),
    SERVICE_AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, "服务认证缺失"),
    SERVICE_SCOPE_DENIED(HttpStatus.FORBIDDEN, "服务权限不足"),
    SERVICE_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "服务令牌已过期"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "参数校验失败"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "资源不存在"),
    STATE_CONFLICT(HttpStatus.CONFLICT, "当前状态不允许该操作"),
    IDEMPOTENCY_REPLAY(HttpStatus.CONFLICT, "幂等重放"),
    DOWNSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "下游服务不可用"),
    AI_DEGRADED(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务降级"),
    EVENT_PENDING(HttpStatus.ACCEPTED, "事件处理中"),
    CAPABILITY_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "该能力尚未进入当前实施阶段"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "系统内部错误");

    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(HttpStatus httpStatus, String message) {
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public String code() {
        return name();
    }

    public String message() {
        return message;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }
}
