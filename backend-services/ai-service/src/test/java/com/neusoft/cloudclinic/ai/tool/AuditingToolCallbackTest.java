package com.neusoft.cloudclinic.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

class AuditingToolCallbackTest {

    @AfterEach
    void clearThreadLocal() {
        ToolExecutionContext.clearCurrent();
    }

    @Test
    void failedToolCallIsRecordedAndRethrownWithMaskedError() {
        ToolCallback failing = new StubToolCallback() {
            @Override
            public String call(String toolInput, ToolContext toolContext) {
                throw new IllegalStateException("patientName=张三 phone 13800138000 failed");
            }
        };
        AuditingToolCallback auditing = new AuditingToolCallback(failing);
        ToolExecutionContext context = new ToolExecutionContext(user(), "trace-x", "idem-x", "pending-x");

        assertThatThrownBy(() -> auditing.call("{\"name\":\"张三\"}", new ToolContext(context.asToolContextMap())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failed");
        ToolCallTrace trace = context.getTraces().get(0);
        assertThat(trace.success()).isFalse();
        assertThat(trace.argumentsSummary()).contains("张*").doesNotContain("张三");
        assertThat(trace.resultSummary())
                .contains("张*", "138****8000")
                .doesNotContain("张三", "13800138000");
        assertThat(ToolExecutionContext.current()).isNull();
    }

    @Test
    void callWithoutToolContextFallsBackToThreadLocalAndRestoresIt() {
        ToolCallback delegate = new StubToolCallback();
        AuditingToolCallback auditing = new AuditingToolCallback(delegate);
        ToolExecutionContext context = new ToolExecutionContext(user(), "trace-y", "idem-y", "pending-y");
        ToolExecutionContext.setCurrent(context);
        try {
            auditing.call("plain arguments 110101199001011234");
            assertThat(context.getTraces()).hasSize(1);
            assertThat(context.getTraces().get(0).argumentsSummary())
                    .contains("110101********1234")
                    .doesNotContain("110101199001011234");
        } finally {
            assertThat(ToolExecutionContext.current()).isSameAs(context);
            ToolExecutionContext.clearCurrent();
        }
    }

    @Test
    void sanitizerHandlesPlainTextAndTruncatesTo512Characters() {
        String sanitized = AuditingToolCallback.summarize(
                "姓名=张三 phone=13800138000 id=110101199001011234 " + "z".repeat(800));
        assertThat(sanitized).doesNotContain("13800138000", "110101199001011234");
        assertThat(sanitized).hasSizeLessThanOrEqualTo(512);
        assertThat(sanitized).endsWith("...");
    }

    private CurrentUserInfo user() {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 7L, null, null, "default", 1L, 1L);
    }

    private static class StubToolCallback implements ToolCallback {
        private final ToolDefinition definition = ToolDefinition.builder()
                .name("stubTool")
                .description("stub")
                .inputSchema("{\"type\":\"object\"}")
                .build();

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return ToolMetadata.builder().returnDirect(false).build();
        }

        @Override
        public String call(String toolInput) {
            return "{\"status\":\"OK\"}";
        }
    }
}
