package com.neusoft.cloudclinic.common.exception;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.ErrorDetail;
import com.neusoft.cloudclinic.common.api.Result;
import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.validation.FieldError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        Result<Void> result;
        if (ex.getErrorDetail() != null) {
            result = Result.failureWithDetail(errorCode, ex.getDetailMessage(), ex.getErrorDetail());
        } else {
            result = Result.failure(errorCode, ex.getDetailMessage());
        }
        return ResponseEntity.status(errorCode.httpStatus()).body(result);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = ErrorCode.VALIDATION_FAILED.message();
        }
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations()
                .stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = ErrorCode.VALIDATION_FAILED.message();
        }
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, "请求体无法解析"));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingServletRequestParameter(MissingServletRequestParameterException ex) {
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, ex.getParameterName() + " is required"));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Result<Void>> handleMissingRequestHeader(MissingRequestHeaderException ex) {
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, ex.getHeaderName() + " is required"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity
                .badRequest()
                .body(Result.failure(ErrorCode.VALIDATION_FAILED, "参数格式或枚举值非法: " + ex.getName()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleHttpRequestMethodNotSupported(
            HttpRequestMethodNotSupportedException ex) {
        String message = "请求方法不支持: " + ex.getMethod();
        if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
            message += "，允许的方法: " + ex.getSupportedHttpMethods();
        }
        return ResponseEntity
                .status(ErrorCode.METHOD_NOT_ALLOWED.httpStatus())
                .body(Result.failure(ErrorCode.METHOD_NOT_ALLOWED, message));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Result<Void>> handleAuthenticationException(AuthenticationException ex) {
        return ResponseEntity
                .status(ErrorCode.AUTH_REQUIRED.httpStatus())
                .body(Result.failure(ErrorCode.AUTH_REQUIRED));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<Void>> handleAccessDeniedException(AccessDeniedException ex) {
        return ResponseEntity
                .status(ErrorCode.FORBIDDEN.httpStatus())
                .body(Result.failure(ErrorCode.FORBIDDEN));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleException(Exception ex) {
        if (isNoResourceFoundException(ex)) {
            return ResponseEntity
                    .status(ErrorCode.NOT_FOUND.httpStatus())
                    .body(Result.failure(ErrorCode.NOT_FOUND, "接口不存在"));
        }
        if (isOptimisticLockingException(ex)) {
            return ResponseEntity
                    .status(ErrorCode.STATE_CONFLICT.httpStatus())
                    .body(Result.failure(ErrorCode.STATE_CONFLICT, "数据已被并发修改，请刷新后重试"));
        }
        if (isDataIntegrityViolationException(ex)) {
            return ResponseEntity
                    .status(ErrorCode.STATE_CONFLICT.httpStatus())
                    .body(Result.failure(ErrorCode.STATE_CONFLICT, "数据冲突或违反唯一约束，请检查后重试"));
        }
        log.error("Unhandled request exception", ex);
        return ResponseEntity
                .internalServerError()
                .body(Result.failure(ErrorCode.INTERNAL_ERROR));
    }

    boolean isNoResourceFoundException(Exception ex) {
        return ex != null && "org.springframework.web.servlet.resource.NoResourceFoundException"
                .equals(ex.getClass().getName());
    }

    boolean isOptimisticLockingException(Throwable ex) {
        return hasClassInHierarchy(ex,
                "org.springframework.dao.OptimisticLockingFailureException",
                "org.springframework.orm.ObjectOptimisticLockingFailureException",
                "jakarta.persistence.OptimisticLockException");
    }

    boolean isDataIntegrityViolationException(Throwable ex) {
        return hasClassInHierarchy(ex,
                "org.springframework.dao.DataIntegrityViolationException",
                "org.hibernate.exception.ConstraintViolationException");
    }

    private boolean hasClassInHierarchy(Throwable ex, String... classNames) {
        Throwable current = ex;
        while (current != null) {
            Class<?> cls = current.getClass();
            while (cls != null) {
                for (String className : classNames) {
                    if (className.equals(cls.getName())) {
                        return true;
                    }
                }
                cls = cls.getSuperclass();
            }
            current = current.getCause();
        }
        return false;
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }
}
