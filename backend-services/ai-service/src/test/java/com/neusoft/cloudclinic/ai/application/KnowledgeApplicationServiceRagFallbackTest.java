package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.KnowledgeChunk;
import com.neusoft.cloudclinic.ai.domain.KnowledgeDocument;
import com.neusoft.cloudclinic.ai.domain.VectorIndexMetadata;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.repository.EmbeddingJobRepository;
import com.neusoft.cloudclinic.ai.repository.KnowledgeChunkRepository;
import com.neusoft.cloudclinic.ai.repository.KnowledgeDocumentRepository;
import com.neusoft.cloudclinic.ai.repository.VectorIndexMetadataRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

class KnowledgeApplicationServiceRagFallbackTest {

    private static final String INDEX_VERSION = "medical-knowledge-100-v1";

    private final KnowledgeDocumentRepository documentRepository = mock(KnowledgeDocumentRepository.class);
    private final KnowledgeChunkRepository chunkRepository = mock(KnowledgeChunkRepository.class);
    private final EmbeddingJobRepository embeddingJobRepository = mock(EmbeddingJobRepository.class);
    private final VectorIndexMetadataRepository vectorIndexRepository = mock(VectorIndexMetadataRepository.class);
    private final KnowledgeApplicationService service = new KnowledgeApplicationService(
            documentRepository, chunkRepository, embeddingJobRepository, vectorIndexRepository,
            new ObjectMapper(), nullProvider(), nullProvider());

    @BeforeEach
    void activeIndex() {
        VectorIndexMetadata index = new VectorIndexMetadata();
        index.setIndexNo("VIDX-TEST");
        index.setIndexVersion(INDEX_VERSION);
        index.setProvider("KEYWORD_INDEX");
        index.setStatus("READY");
        index.setChunkCount(10);
        index.setActive(true);
        index.setEnabled(true);
        when(vectorIndexRepository.findFirstByActiveTrueAndEnabledTrueOrderByIdDesc())
                .thenReturn(Optional.of(index));
    }

    @Test
    void agentScenariosFallBackToBaseScenarioKnowledgeWhenExclusiveHitsAreEmpty() {
        List<ScenarioPair> pairs = List.of(
                new ScenarioPair(AiScenario.TRIAGE_AGENT, AiScenario.TRIAGE, 77L, 501L),
                new ScenarioPair(AiScenario.PRESCRIPTION_ASSISTANT, AiScenario.PRESCRIPTION_REVIEW, 78L, 502L),
                new ScenarioPair(AiScenario.MEDICAL_RECORD_ASSISTANT, AiScenario.MEDICAL_RECORD_DRAFT, 79L, 503L));
        for (ScenarioPair pair : pairs) {
            KnowledgeDocument document = document(pair.documentId(), pair.baseScenario());
            KnowledgeChunk chunk = chunk(pair.chunkId(), pair.documentId(), pair.baseScenario());
            when(documentRepository.findById(pair.documentId())).thenReturn(Optional.of(document));
            when(chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                    eq(INDEX_VERSION), eq(pair.agentScenario()))).thenReturn(List.of());
            when(chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                    eq(INDEX_VERSION), eq(pair.baseScenario()))).thenReturn(List.of(chunk));

            RagQueryResponse response = service.query(pair.agentScenario(), "咳嗽低热", 3);

            assertThat(response.hit()).as("fallback hit for %s", pair.agentScenario()).isTrue();
            assertThat(response.scenario()).isEqualTo(pair.agentScenario());
            assertThat(response.warnings()).doesNotContain("RAG_MISSED");
            assertThat(response.hits()).hasSize(1);
            assertThat(response.hits().get(0).documentTitle()).isEqualTo(pair.baseScenario().name() + " 知识");
            assertThat(response.metadata())
                    .containsEntry("fallbackApplied", true)
                    .containsEntry("fallbackScenario", pair.baseScenario().name())
                    .containsEntry("requestedScenario", pair.agentScenario().name());
            verify(chunkRepository).findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                    eq(INDEX_VERSION), eq(pair.baseScenario()));
        }
    }

    @Test
    void primaryHitsDoNotTriggerFallbackQuery() {
        KnowledgeDocument document = document(80L, AiScenario.TRIAGE_AGENT);
        KnowledgeChunk chunk = chunk(504L, 80L, AiScenario.TRIAGE_AGENT);
        when(documentRepository.findById(80L)).thenReturn(Optional.of(document));
        when(chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                eq(INDEX_VERSION), eq(AiScenario.TRIAGE_AGENT))).thenReturn(List.of(chunk));

        RagQueryResponse response = service.query(AiScenario.TRIAGE_AGENT, "咳嗽低热", 3);

        assertThat(response.hit()).isTrue();
        assertThat(response.scenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(response.metadata()).doesNotContainKey("fallbackApplied");
        verify(chunkRepository, never()).findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                eq(INDEX_VERSION), eq(AiScenario.TRIAGE));
    }

    @Test
    void fallbackMissKeepsRequestedScenarioAndRecordsAttempt() {
        when(chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                eq(INDEX_VERSION), eq(AiScenario.TRIAGE_AGENT))).thenReturn(List.of());
        when(chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                eq(INDEX_VERSION), eq(AiScenario.TRIAGE))).thenReturn(List.of());

        RagQueryResponse response = service.query(AiScenario.TRIAGE_AGENT, "完全不匹配的词", 3);

        assertThat(response.hit()).isFalse();
        assertThat(response.scenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(response.warnings()).contains("RAG_MISSED");
        assertThat(response.metadata()).containsEntry("fallbackApplied", false);
    }

    private KnowledgeDocument document(Long id, AiScenario scenario) {
        KnowledgeDocument document = new KnowledgeDocument();
        ReflectionTestUtils.setField(document, "id", id);
        document.setDocumentNo("KDOC-" + id);
        document.setTitle(scenario.name() + " 知识");
        document.setScenario(scenario);
        document.setSourceType("MANUAL");
        document.setSourceKey("test:" + scenario.name());
        document.setVersionLabel("v1");
        document.setKnowledgeVersion(1);
        document.setKeywordText("咳嗽,低热,呼吸内科");
        document.setContent("咳嗽低热患者建议就诊呼吸内科，并结合主诉与体征判断。");
        document.setEnabled(true);
        return document;
    }

    private KnowledgeChunk chunk(Long id, Long documentId, AiScenario scenario) {
        KnowledgeChunk chunk = new KnowledgeChunk();
        ReflectionTestUtils.setField(chunk, "id", id);
        chunk.setChunkNo("KCHK-" + id);
        chunk.setDocumentId(documentId);
        chunk.setSequenceNo(1);
        chunk.setScenario(scenario);
        chunk.setContent("咳嗽低热患者建议就诊呼吸内科，并结合主诉与体征判断。");
        chunk.setKeywordText("咳嗽,低热,呼吸内科");
        chunk.setIndexVersion(INDEX_VERSION);
        chunk.setEnabled(true);
        return chunk;
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> nullProvider() {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        return provider;
    }

    private record ScenarioPair(AiScenario agentScenario, AiScenario baseScenario, Long documentId, Long chunkId) {
    }
}
