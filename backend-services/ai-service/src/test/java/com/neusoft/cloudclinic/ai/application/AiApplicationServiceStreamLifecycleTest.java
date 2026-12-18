package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.AiStreamFragment;
import com.neusoft.cloudclinic.ai.domain.AiStreamSession;
import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.AiStreamCancelRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

class AiApplicationServiceStreamLifecycleTest {

    private final AiInteractionRecordRepository recordRepository = mock(AiInteractionRecordRepository.class);
    private final PromptTemplateDefinitionRepository templateRepository = mock(PromptTemplateDefinitionRepository.class);
    private final PromptTemplateVersionRepository templateVersionRepository =
            mock(PromptTemplateVersionRepository.class);
    private final AiStreamSessionRepository streamSessionRepository = mock(AiStreamSessionRepository.class);
    private final AiStreamFragmentRepository streamFragmentRepository = mock(AiStreamFragmentRepository.class);
    private final KnowledgeApplicationService knowledgeApplicationService = mock(KnowledgeApplicationService.class);
    private final AiModelAdapter aiModelAdapter = mock(AiModelAdapter.class);
    private final AiOutboxEventPublisher outboxEventPublisher = mock(AiOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final AiApplicationService service = new AiApplicationService(
            recordRepository,
            templateRepository,
            templateVersionRepository,
            streamSessionRepository,
            streamFragmentRepository,
            knowledgeApplicationService,
            aiModelAdapter,
            outboxEventPublisher,
            idempotencyService,
            new ObjectMapper(),
            mock(TransactionTemplate.class),
            notificationPublishClient);

    @AfterEach
    void tearDown() {
        service.shutdownStreamExecutor();
    }

    @Test
    void cancellingActiveStreamCancelsFutureAndInterruptsUpstreamModelCall() throws Exception {
        PromptTemplateDefinition template = activeTemplate();
        when(templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(AiScenario.TRIAGE))
                .thenReturn(Optional.of(template));
        when(knowledgeApplicationService.query(eq(AiScenario.TRIAGE), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE, "咳嗽", false, List.of(), List.of(), Map.of()));

        AtomicReference<AiInteractionRecord> savedRecord = new AtomicReference<>();
        AtomicReference<AiStreamSession> savedSession = new AtomicReference<>();
        when(recordRepository.save(any(AiInteractionRecord.class))).thenAnswer(invocation -> {
            AiInteractionRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 99L);
            savedRecord.set(record);
            return record;
        });
        when(recordRepository.findById(99L)).thenAnswer(invocation -> Optional.ofNullable(savedRecord.get()));
        when(streamSessionRepository.save(any(AiStreamSession.class))).thenAnswer(invocation -> {
            AiStreamSession session = invocation.getArgument(0);
            ReflectionTestUtils.setField(session, "id", 501L);
            savedSession.set(session);
            return session;
        });
        when(streamSessionRepository.findBySessionNo(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(savedSession.get()));
        when(streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(501L)).thenReturn(List.of());
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiStreamSessionResponse.class), ArgumentMatchers.<Supplier<AiStreamSessionResponse>>any()))
                .thenAnswer(invocation -> invocation.<Supplier<AiStreamSessionResponse>>getArgument(5).get());

        CountDownLatch upstreamStarted = new CountDownLatch(1);
        CountDownLatch upstreamInterrupted = new CountDownLatch(1);
        AtomicBoolean interruptedFlag = new AtomicBoolean(false);
        when(aiModelAdapter.stream(any(AiModelRequest.class), ArgumentMatchers.<Consumer<String>>any()))
                .thenAnswer(invocation -> {
                    upstreamStarted.countDown();
                    try {
                        Thread.sleep(60_000L);
                    } catch (InterruptedException ex) {
                        interruptedFlag.set(true);
                        upstreamInterrupted.countDown();
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("upstream interrupted", ex);
                    }
                    return new AiModelResult(Map.of("streamFinal", "late"), List.of(), Map.of(),
                            AiCallMode.SPRING_AI, AiCallStatus.COMPLETED);
                });

        AiStreamCreateRequest request = new AiStreamCreateRequest(AiScenario.TRIAGE, "REGISTRATION", "REG-1", 7L,
                null, Map.of("symptomDescription", "咳嗽"), "AUTO", true, null, "client-cancel");
        AiStreamSessionResponse created = service.createStreamSession(request, "idem-create-cancel");
        String sessionNo = created.streamSessionNo();
        String createdToken = created.streamAccessToken();
        assertThat(createdToken).matches("[0-9a-f]{32}\\.\\d+");
        assertThat(createdToken.length()).isLessThanOrEqualTo(64);
        long expiresAt = Long.parseLong(createdToken.substring(createdToken.indexOf('.') + 1));
        assertThat(expiresAt).isBetween(Instant.now().getEpochSecond(),
                Instant.now().plusSeconds(905L).getEpochSecond());
        assertThat(upstreamStarted.await(5, TimeUnit.SECONDS)).isTrue();

        @SuppressWarnings("unchecked")
        Map<String, Future<?>> activeStreams =
                (Map<String, Future<?>>) ReflectionTestUtils.getField(service, "activeStreams");
        assertThat(activeStreams).isNotNull().containsKey(sessionNo);
        Future<?> activeFuture = activeStreams.get(sessionNo);
        assertThat(activeFuture).isNotNull();

        AiStreamSessionResponse cancelled = service.cancelStreamSession(sessionNo,
                new AiStreamCancelRequest("user-cancel", null), "idem-cancel");
        assertThat(cancelled.status()).isEqualTo(AiStreamStatus.CANCELLED);
        assertThat(activeFuture.isCancelled()).isTrue();
        assertThat(upstreamInterrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(interruptedFlag).isTrue();
        System.out.println("stream-cancel normal-path: sessionNo=" + sessionNo
                + ", status=" + cancelled.status() + ", futureCancelled=" + activeFuture.isCancelled()
                + ", upstreamInterrupted=" + interruptedFlag.get());
    }

    @Test
    void expiredStreamAccessTokenIsRejectedUntilRenewed() {
        AiStreamSession session = new AiStreamSession();
        ReflectionTestUtils.setField(session, "id", 601L);
        session.setSessionNo("AIS-expired-1");
        session.setAiRecordId(99L);
        session.setScenario(AiScenario.TRIAGE);
        session.setStatus(AiStreamStatus.OPEN);
        session.setBusinessType("REGISTRATION");
        session.setBusinessId("REG-1");
        String expiredToken = "0123456789abcdef0123456789abcdef."
                + (Instant.now().getEpochSecond() - 60L);
        session.setStreamAccessToken(expiredToken);

        AiInteractionRecord record = new AiInteractionRecord();
        ReflectionTestUtils.setField(record, "id", 99L);
        record.setRecordNo("AIR-expired-test");
        record.setScenario(AiScenario.TRIAGE);
        record.setStatus(AiCallStatus.STREAMING);
        record.setMode(AiCallMode.SPRING_AI);
        record.setPromptVersion("triage-v1");

        AiStreamFragment fragment = new AiStreamFragment();
        fragment.setStreamSessionId(601L);
        fragment.setSequenceNo(1);
        fragment.setContent("renewed chunk");
        fragment.setFinalChunk(false);
        fragment.setEventType("chunk");
        fragment.setChecksum("checksum-1");

        when(streamSessionRepository.findBySessionNo("AIS-expired-1")).thenReturn(Optional.of(session));
        when(recordRepository.findById(99L)).thenReturn(Optional.of(record));
        when(streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(601L)).thenReturn(List.of());
        when(streamFragmentRepository.findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(601L, 0))
                .thenReturn(List.of(fragment));
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiStreamSessionResponse.class), ArgumentMatchers.<Supplier<AiStreamSessionResponse>>any()))
                .thenAnswer(invocation -> invocation.<Supplier<AiStreamSessionResponse>>getArgument(5).get());

        BusinessException statusError = assertExpired(
                () -> service.streamStatusWithReadToken("AIS-expired-1", expiredToken));
        BusinessException chunksError = assertExpired(
                () -> service.streamChunksWithReadToken("AIS-expired-1", expiredToken, 0));
        assertThatThrownBy(() -> service.streamStatusWithReadToken("AIS-expired-1", "wrong-token"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
                    assertThat(ex.getDetailMessage()).isEqualTo("streamAccessToken mismatch");
                });

        AiStreamSessionResponse renewed = service.renewReadToken("AIS-expired-1", null, "idem-renew");
        String renewedToken = renewed.streamAccessToken();
        assertThat(renewedToken).isNotEqualTo(expiredToken).matches("[0-9a-f]{32}\\.\\d+");
        assertThat(renewedToken.length()).isLessThanOrEqualTo(64);
        long renewedExpiry = Long.parseLong(renewedToken.substring(renewedToken.indexOf('.') + 1));
        assertThat(renewedExpiry).isGreaterThan(Instant.now().getEpochSecond());
        assertThat(session.getStreamAccessToken()).isEqualTo(renewedToken);

        assertThat(service.streamStatusWithReadToken("AIS-expired-1", renewedToken).status())
                .isEqualTo(AiStreamStatus.OPEN);
        List<AiStreamChunkResponse> chunks = service.streamChunksWithReadToken("AIS-expired-1", renewedToken, 0);
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).content()).isEqualTo("renewed chunk");
        System.out.println("expiredToken anomaly: httpStatus=" + statusError.getErrorCode().httpStatus().value()
                + ", code=" + statusError.getErrorCode().code() + ", message=" + statusError.getDetailMessage()
                + ", chunksError=" + chunksError.getErrorCode().code()
                + ", renewedSessionNo=" + renewed.streamSessionNo()
                + ", renewedToken=" + renewedToken + ", renewedStatus=" + session.getStatus());
    }

    @Test
    void streamExecutorIsBoundedDaemonPoolAndRejectsWithBusinessException() {
        ThreadPoolExecutor executor = (ThreadPoolExecutor) ReflectionTestUtils.getField(service, "streamExecutor");
        assertThat(executor).isNotNull();
        assertThat(executor.getCorePoolSize()).isEqualTo(4);
        assertThat(executor.getMaximumPoolSize()).isEqualTo(16);
        assertThat(executor.getQueue()).isInstanceOf(LinkedBlockingQueue.class);
        assertThat(executor.getQueue().remainingCapacity()).isEqualTo(64);
        Thread thread = executor.getThreadFactory().newThread(() -> { });
        assertThat(thread.isDaemon()).isTrue();
        assertThat(thread.getName()).startsWith("ai-stream-worker");

        assertThatThrownBy(() -> executor.getRejectedExecutionHandler().rejectedExecution(() -> { }, executor))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
                    assertThat(ex.getDetailMessage()).isEqualTo("AI stream worker pool is saturated");
                });

        service.shutdownStreamExecutor();
        assertThat(executor.isShutdown()).isTrue();
        assertThatThrownBy(() -> executor.execute(() -> { }))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
                    assertThat(ex.getDetailMessage()).isEqualTo("AI stream worker pool is saturated");
                });
    }

    private PromptTemplateDefinition activeTemplate() {
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.TRIAGE);
        template.setTemplateVersion("triage-v1");
        template.setTemplateBody("triage prompt body");
        template.setActive(true);
        return template;
    }

    private BusinessException assertExpired(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
        Throwable thrown = catchThrowable(callable);
        assertThat(thrown)
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_REQUIRED);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(401);
                    assertThat(ex.getDetailMessage()).isEqualTo("streamAccessToken expired");
                });
        return (BusinessException) thrown;
    }
}
