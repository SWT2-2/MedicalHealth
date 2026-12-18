package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class AiControllerStreamLifecycleTest {

    private static final String SESSION_NO = "AIS-controller-test";
    private static final String TOKEN = "0123456789abcdef0123456789abcdef.1893456000";

    @Test
    void emitterDisconnectCallbacksStopPollingLoopImmediately() {
        for (String callbackField : List.of("completionCallback", "timeoutCallback", "errorCallback")) {
            AiApplicationService aiApplicationService = mock(AiApplicationService.class);
            AiController controller = new AiController(aiApplicationService);
            ThreadPoolExecutor realExecutor =
                    (ThreadPoolExecutor) ReflectionTestUtils.getField(controller, "sseExecutor");
            ThreadPoolExecutor recordingExecutor = mock(ThreadPoolExecutor.class);
            AtomicReference<Runnable> submittedTask = new AtomicReference<>();
            doAnswer(invocation -> {
                submittedTask.set(invocation.getArgument(0));
                return null;
            }).when(recordingExecutor).execute(any(Runnable.class));
            ReflectionTestUtils.setField(controller, "sseExecutor", recordingExecutor);
            when(aiApplicationService.streamStatusWithReadToken(SESSION_NO, TOKEN)).thenReturn(openResponse());

            ResponseEntity<?> response = controller.events(SESSION_NO, TOKEN, null);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).isInstanceOf(SseEmitter.class);
            SseEmitter emitter = (SseEmitter) response.getBody();
            assertThat(submittedTask.get()).as("stream task submitted for %s", callbackField).isNotNull();
            verify(aiApplicationService, times(1)).streamStatusWithReadToken(SESSION_NO, TOKEN);

            Object callback = ReflectionTestUtils.getField(emitter, callbackField);
            assertThat(callback).as("emitter callback %s", callbackField).isNotNull();
            if ("errorCallback".equals(callbackField)) {
                ReflectionTestUtils.invokeMethod(callback, "accept", new RuntimeException("client disconnected"));
            } else {
                ReflectionTestUtils.invokeMethod(callback, "run");
            }

            submittedTask.get().run();

            verify(aiApplicationService, times(1)).streamStatusWithReadToken(SESSION_NO, TOKEN);
            verify(aiApplicationService, never())
                    .streamChunksWithReadToken(eq(SESSION_NO), eq(TOKEN), any());
            realExecutor.shutdownNow();
        }
    }

    @Test
    void sseExecutorIsBoundedDaemonPoolAndSaturationReturnsBusinessError() {
        AiApplicationService aiApplicationService = mock(AiApplicationService.class);
        when(aiApplicationService.streamStatusWithReadToken(SESSION_NO, TOKEN)).thenReturn(openResponse());
        AiController controller = new AiController(aiApplicationService);
        ThreadPoolExecutor executor = (ThreadPoolExecutor) ReflectionTestUtils.getField(controller, "sseExecutor");

        assertThat(executor).isNotNull();
        assertThat(executor.getCorePoolSize()).isEqualTo(4);
        assertThat(executor.getMaximumPoolSize()).isEqualTo(16);
        assertThat(executor.getQueue()).isInstanceOf(LinkedBlockingQueue.class);
        assertThat(executor.getQueue().remainingCapacity()).isEqualTo(64);
        Thread thread = executor.getThreadFactory().newThread(() -> { });
        assertThat(thread.isDaemon()).isTrue();
        assertThat(thread.getName()).startsWith("ai-sse-emitter");
        assertThatThrownBy(() -> executor.getRejectedExecutionHandler().rejectedExecution(() -> { }, executor))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
                    assertThat(ex.getDetailMessage()).isEqualTo("AI SSE worker pool is saturated");
                });

        controller.shutdownSseExecutor();
        assertThat(executor.isShutdown()).isTrue();
        ResponseEntity<?> rejected = controller.events(SESSION_NO, TOKEN, null);
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(rejected.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(rejected.getBody()).isInstanceOf(Result.class);
        Result<?> body = (Result<?>) rejected.getBody();
        assertThat(body.getCode()).isEqualTo("DOWNSTREAM_UNAVAILABLE");
        assertThat(body.getMessage()).isEqualTo("AI SSE worker pool is saturated");
        System.out.println("saturated sse executor anomaly: httpStatus=" + rejected.getStatusCode().value()
                + ", code=" + body.getCode() + ", message=" + body.getMessage());
    }

    @Test
    void emitterCompletionCallbackDuringPollingStopsFurtherDatabasePolls() throws Exception {
        AiApplicationService aiApplicationService = mock(AiApplicationService.class);
        AiController controller = new AiController(aiApplicationService);
        ThreadPoolExecutor realExecutor =
                (ThreadPoolExecutor) ReflectionTestUtils.getField(controller, "sseExecutor");
        ThreadPoolExecutor recordingExecutor = mock(ThreadPoolExecutor.class);
        AtomicReference<Runnable> submittedTask = new AtomicReference<>();
        doAnswer(invocation -> {
            submittedTask.set(invocation.getArgument(0));
            return null;
        }).when(recordingExecutor).execute(any(Runnable.class));
        ReflectionTestUtils.setField(controller, "sseExecutor", recordingExecutor);
        CountDownLatch loopPolled = new CountDownLatch(1);
        when(aiApplicationService.streamStatusWithReadToken(SESSION_NO, TOKEN)).thenReturn(openResponse());
        when(aiApplicationService.streamChunksWithReadToken(SESSION_NO, TOKEN, 0)).thenAnswer(invocation -> {
            loopPolled.countDown();
            return List.of();
        });

        ResponseEntity<?> response = controller.events(SESSION_NO, TOKEN, null);

        assertThat(response.getBody()).isInstanceOf(SseEmitter.class);
        SseEmitter emitter = (SseEmitter) response.getBody();
        assertThat(submittedTask.get()).isNotNull();
        Thread workerThread = new Thread(submittedTask.get(), "test-sse-loop");
        workerThread.start();
        try {
            assertThat(loopPolled.await(2, TimeUnit.SECONDS)).isTrue();
            Object completionCallback = ReflectionTestUtils.getField(emitter, "completionCallback");
            ReflectionTestUtils.invokeMethod(completionCallback, "run");
            workerThread.join(2000L);
            assertThat(workerThread.isAlive()).isFalse();
        } finally {
            workerThread.interrupt();
            realExecutor.shutdownNow();
        }
        verify(aiApplicationService, times(2)).streamStatusWithReadToken(SESSION_NO, TOKEN);
        verify(aiApplicationService, times(1)).streamChunksWithReadToken(SESSION_NO, TOKEN, 0);
    }

    private AiStreamSessionResponse openResponse() {
        return new AiStreamSessionResponse(1L, "AIR-controller-test", 1L, SESSION_NO, AiStreamStatus.OPEN,
                "/api/ai/stream-sessions/" + SESSION_NO + "/events?streamAccessToken=" + TOKEN, TOKEN,
                "/api/ai/stream-sessions/" + SESSION_NO,
                "/api/ai/stream-sessions/" + SESSION_NO + "/final-result",
                null, 1, null, Map.of(), List.of());
    }
}
