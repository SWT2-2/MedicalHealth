package com.neusoft.cloudclinic.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.ErrorDetail;
import com.neusoft.cloudclinic.common.api.Result;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Nested
    @DisplayName("handleBusinessException")
    class HandleBusinessException {

        @Test
        @DisplayName("无 ErrorDetail 时使用 Result.failure()")
        void withoutErrorDetail() {
            BusinessException ex = new BusinessException(ErrorCode.NOT_FOUND, "资源不存在");
            ResponseEntity<Result<Void>> response = handler.handleBusinessException(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            Result<Void> body = response.getBody();
            assertThat(body).isNotNull();
            assertThat(body.getCode()).isEqualTo("NOT_FOUND");
            assertThat(body.getMessage()).isEqualTo("资源不存在");
            assertThat(body.getError()).isNull();
            assertThat(body.getData()).isNull();
        }

        @Test
        @DisplayName("有 ErrorDetail 时使用 Result.failureWithDetail()")
        void withErrorDetail() {
            ErrorDetail detail = ErrorDetail.of("order-svc", "create", "duplicate", false, "检查订单号");
            BusinessException ex = new BusinessException(ErrorCode.IDEMPOTENCY_REPLAY, "幂等重放", detail);
            ResponseEntity<Result<Void>> response = handler.handleBusinessException(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            Result<Void> body = response.getBody();
            assertThat(body).isNotNull();
            assertThat(body.getCode()).isEqualTo("IDEMPOTENCY_REPLAY");
            assertThat(body.getError()).isSameAs(detail);
        }

        @Test
        @DisplayName("HTTP 状态码取自 ErrorCode")
        void httpStatusFromErrorCode() {
            BusinessException ex = new BusinessException(ErrorCode.FORBIDDEN);
            ResponseEntity<Result<Void>> response = handler.handleBusinessException(ex);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        }

        @Test
        @DisplayName("仅 ErrorCode 构造时，detailMessage 取自枚举")
        void singleArgConstructor() {
            BusinessException ex = new BusinessException(ErrorCode.VALIDATION_FAILED);
            ResponseEntity<Result<Void>> response = handler.handleBusinessException(ex);
            assertThat(response.getBody().getMessage()).isEqualTo("参数校验失败");
        }
    }

    @Nested
    @DisplayName("handleMethodArgumentNotValid")
    class HandleMethodArgumentNotValid {

        @Test
        @DisplayName("字段错误格式为 fieldName: defaultMessage，多个用 ; 连接")
        void fieldErrorFormat() {
            BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "obj");
            bindingResult.addError(new FieldError("obj", "name", "不能为空"));
            bindingResult.addError(new FieldError("obj", "age", "必须为正数"));

            MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);
            ResponseEntity<Result<Void>> response = handler.handleMethodArgumentNotValid(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).isEqualTo("name: 不能为空; age: 必须为正数");
        }

        @Test
        @DisplayName("单个字段错误")
        void singleFieldError() {
            BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "obj");
            bindingResult.addError(new FieldError("obj", "email", "格式不正确"));

            MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);
            ResponseEntity<Result<Void>> response = handler.handleMethodArgumentNotValid(ex);

            assertThat(response.getBody().getMessage()).isEqualTo("email: 格式不正确");
        }

        @Test
        @DisplayName("无 FieldError 时回退到默认消息")
        void noFieldErrors_fallsBackToDefaultMessage() {
            BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "obj");

            MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);
            ResponseEntity<Result<Void>> response = handler.handleMethodArgumentNotValid(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).isEqualTo(ErrorCode.VALIDATION_FAILED.message());
        }
    }

    @Nested
    @DisplayName("handleConstraintViolation")
    class HandleConstraintViolation {

        @Test
        @DisplayName("约束违反格式为 propertyPath: message，多个用 ; 连接")
        void constraintViolationFormat() {
            @SuppressWarnings("unchecked")
            ConstraintViolation<String> cv1 = createMockViolation("name", "不能为空");
            @SuppressWarnings("unchecked")
            ConstraintViolation<String> cv2 = createMockViolation("age", "必须为正数");

            ConstraintViolationException ex = new ConstraintViolationException(new LinkedHashSet<>(List.of(cv1, cv2)));
            ResponseEntity<Result<Void>> response = handler.handleConstraintViolation(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).satisfiesAnyOf(
                    msg -> assertThat(msg).isEqualTo("name: 不能为空; age: 必须为正数"),
                    msg -> assertThat(msg).isEqualTo("age: 必须为正数; name: 不能为空")
            );
            assertThat(body.getMessage()).contains("name: 不能为空", "age: 必须为正数");
        }

        @Test
        @DisplayName("无约束违反时回退到默认消息")
        void noViolations_fallsBackToDefaultMessage() {
            ConstraintViolationException ex = new ConstraintViolationException(Set.of());
            ResponseEntity<Result<Void>> response = handler.handleConstraintViolation(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).isEqualTo(ErrorCode.VALIDATION_FAILED.message());
        }

        @SuppressWarnings("unchecked")
        private <T> ConstraintViolation<T> createMockViolation(String propertyPath, String message) {
            ConstraintViolation<T> mock = org.mockito.Mockito.mock(ConstraintViolation.class);
            Path path = org.mockito.Mockito.mock(Path.class);
            org.mockito.Mockito.when(mock.getPropertyPath()).thenReturn(path);
            org.mockito.Mockito.when(path.toString()).thenReturn(propertyPath);
            org.mockito.Mockito.when(mock.getMessage()).thenReturn(message);
            return mock;
        }
    }

    @Nested
    @DisplayName("handleHttpMessageNotReadable")
    class HandleHttpMessageNotReadable {

        @Test
        @DisplayName("返回 VALIDATION_FAILED，message=请求体无法解析")
        void returnsValidationFailed() {
            HttpMessageNotReadableException ex = new HttpMessageNotReadableException("parse error", (org.springframework.http.HttpInputMessage) null);
            ResponseEntity<Result<Void>> response = handler.handleHttpMessageNotReadable(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).isEqualTo("请求体无法解析");
        }
    }

    @Nested
    @DisplayName("handleMissingServletRequestParameter")
    class HandleMissingServletRequestParameter {

        @Test
        @DisplayName("返回 VALIDATION_FAILED，message 指出缺失参数")
        void returnsValidationFailed() {
            MissingServletRequestParameterException ex =
                    new MissingServletRequestParameterException("doctorProfileId", "Long");
            ResponseEntity<Result<Void>> response = handler.handleMissingServletRequestParameter(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("VALIDATION_FAILED");
            assertThat(body.getMessage()).isEqualTo("doctorProfileId is required");
        }
    }

    @Nested
    @DisplayName("handleException")
    class HandleException {

        @Test
        @DisplayName("返回 INTERNAL_ERROR，不暴露异常消息")
        void returnsInternalError() {
            Exception ex = new RuntimeException("敏感数据库连接信息");
            ResponseEntity<Result<Void>> response = handler.handleException(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            Result<Void> body = response.getBody();
            assertThat(body.getCode()).isEqualTo("INTERNAL_ERROR");
            assertThat(body.getMessage()).isEqualTo("系统内部错误");
            assertThat(body.getMessage()).doesNotContain("敏感");
        }
    }
}
