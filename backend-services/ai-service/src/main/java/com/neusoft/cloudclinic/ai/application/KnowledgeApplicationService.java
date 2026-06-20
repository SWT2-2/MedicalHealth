package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.EmbeddingJob;
import com.neusoft.cloudclinic.ai.domain.EmbeddingJobStatus;
import com.neusoft.cloudclinic.ai.domain.KnowledgeChunk;
import com.neusoft.cloudclinic.ai.domain.KnowledgeDocument;
import com.neusoft.cloudclinic.ai.domain.VectorIndexMetadata;
import com.neusoft.cloudclinic.ai.dto.EmbeddingJobResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeChunkResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentImportRequest;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentResponse;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryRequest;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.VectorIndexMetadataResponse;
import com.neusoft.cloudclinic.ai.repository.EmbeddingJobRepository;
import com.neusoft.cloudclinic.ai.repository.KnowledgeChunkRepository;
import com.neusoft.cloudclinic.ai.repository.KnowledgeDocumentRepository;
import com.neusoft.cloudclinic.ai.repository.VectorIndexMetadataRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class KnowledgeApplicationService {

    private final KnowledgeDocumentRepository documentRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final EmbeddingJobRepository embeddingJobRepository;
    private final VectorIndexMetadataRepository vectorIndexRepository;
    private final ObjectMapper objectMapper;

    public KnowledgeApplicationService(KnowledgeDocumentRepository documentRepository,
            KnowledgeChunkRepository chunkRepository, EmbeddingJobRepository embeddingJobRepository,
            VectorIndexMetadataRepository vectorIndexRepository, ObjectMapper objectMapper) {
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.embeddingJobRepository = embeddingJobRepository;
        this.vectorIndexRepository = vectorIndexRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public KnowledgeDocumentResponse importDocument(KnowledgeDocumentImportRequest request) {
        String sourceKey = textOrDefault(request.sourceKey(), "manual:" + request.title());
        int nextVersion = documentRepository.findFirstBySourceKeyOrderByKnowledgeVersionDesc(sourceKey)
                .map(document -> document.getKnowledgeVersion() + 1)
                .orElse(1);

        KnowledgeDocument document = new KnowledgeDocument();
        document.setDocumentNo(nextNo("KDOC"));
        document.setTitle(request.title());
        document.setScenario(request.scenario());
        document.setSourceType(textOrDefault(request.sourceType(), "MANUAL"));
        document.setSourceKey(sourceKey);
        document.setVersionLabel(textOrDefault(request.versionLabel(), "v" + nextVersion));
        document.setKnowledgeVersion(nextVersion);
        document.setKeywordText(String.join(",", normalizeKeywords(request.keywords(), request.title(), request.content())));
        document.setContent(request.content());
        document.setEnabled(true);
        documentRepository.save(document);

        List<String> parts = splitContent(request.content());
        for (int i = 0; i < parts.size(); i++) {
            KnowledgeChunk chunk = new KnowledgeChunk();
            chunk.setChunkNo(nextNo("KCHK"));
            chunk.setDocumentId(document.getId());
            chunk.setSequenceNo(i + 1);
            chunk.setScenario(request.scenario());
            chunk.setContent(parts.get(i));
            chunk.setKeywordText(document.getKeywordText());
            chunk.setEnabled(true);
            chunkRepository.save(chunk);
        }
        return toDocumentResponse(document);
    }

    @Transactional(readOnly = true)
    public List<KnowledgeDocumentResponse> documents(AiScenario scenario, String sourceKey) {
        List<KnowledgeDocument> documents;
        if (sourceKey != null && !sourceKey.isBlank()) {
            documents = documentRepository.findBySourceKeyOrderByKnowledgeVersionDesc(sourceKey);
        } else if (scenario != null) {
            documents = documentRepository.findByScenarioOrderByKnowledgeVersionDesc(scenario);
        } else {
            documents = documentRepository.findAll();
        }
        return documents.stream().map(this::toDocumentResponse).toList();
    }

    @Transactional(readOnly = true)
    public KnowledgeDocumentResponse document(Long documentId) {
        return toDocumentResponse(requireDocument(documentId));
    }

    @Transactional
    public KnowledgeDocumentResponse setDocumentEnabled(Long documentId, boolean enabled) {
        KnowledgeDocument document = requireDocument(documentId);
        document.setEnabled(enabled);
        chunkRepository.findByDocumentIdOrderBySequenceNoAsc(documentId)
                .forEach(chunk -> chunk.setEnabled(enabled));
        return toDocumentResponse(document);
    }

    @Transactional(readOnly = true)
    public List<KnowledgeChunkResponse> chunks(Long documentId) {
        requireDocument(documentId);
        return chunkRepository.findByDocumentIdOrderBySequenceNoAsc(documentId).stream()
                .map(this::toChunkResponse)
                .toList();
    }

    @Transactional
    public EmbeddingJobResponse createEmbeddingJob(Long documentId) {
        requireDocument(documentId);
        EmbeddingJob job = new EmbeddingJob();
        job.setJobNo(nextNo("EMB"));
        job.setDocumentId(documentId);
        job.setStatus(EmbeddingJobStatus.CREATED);
        embeddingJobRepository.save(job);
        return toJobResponse(job);
    }

    @Transactional
    public EmbeddingJobResponse executeEmbeddingJob(String jobNo) {
        EmbeddingJob job = embeddingJobRepository.findByJobNo(jobNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        KnowledgeDocument document = requireDocument(job.getDocumentId());
        job.setStatus(EmbeddingJobStatus.RUNNING);
        job.setStartedAt(LocalDateTime.now());
        try {
            String indexVersion = "local-" + job.getJobNo().toLowerCase(Locale.ROOT);
            List<KnowledgeChunk> chunks = chunkRepository.findByDocumentIdOrderBySequenceNoAsc(document.getId());
            for (KnowledgeChunk chunk : chunks) {
                chunk.setEmbeddingJson(localEmbedding(chunk.getContent()));
                chunk.setIndexVersion(indexVersion);
                chunk.setEnabled(document.isEnabled());
            }
            job.setChunkCount(chunks.size());
            job.setIndexVersion(indexVersion);
            job.setStatus(EmbeddingJobStatus.COMPLETED);
            job.setCompletedAt(LocalDateTime.now());

            VectorIndexMetadata index = new VectorIndexMetadata();
            index.setIndexNo(nextNo("VIDX"));
            index.setIndexVersion(indexVersion);
            index.setProvider("LOCAL_DETERMINISTIC");
            index.setStatus("READY");
            index.setChunkCount(chunks.size());
            index.setEnabled(true);
            index.setActive(vectorIndexRepository.findFirstByActiveTrueAndEnabledTrueOrderByIdDesc().isEmpty());
            index.setDescription("Local deterministic vector index; Redis VectorStore boundary reserved by provider field.");
            vectorIndexRepository.save(index);
        } catch (RuntimeException ex) {
            job.setStatus(EmbeddingJobStatus.FAILED);
            job.setFailureReason(ex.getMessage());
            throw ex;
        }
        return toJobResponse(job);
    }

    @Transactional(readOnly = true)
    public EmbeddingJobResponse embeddingJob(String jobNo) {
        return toJobResponse(embeddingJobRepository.findByJobNo(jobNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND)));
    }

    @Transactional(readOnly = true)
    public List<VectorIndexMetadataResponse> vectorIndexes() {
        return vectorIndexRepository.findAll().stream().map(this::toIndexResponse).toList();
    }

    @Transactional
    public VectorIndexMetadataResponse activateIndex(String indexVersion) {
        VectorIndexMetadata target = vectorIndexRepository.findByIndexVersion(indexVersion)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!target.isEnabled() || !"READY".equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "vector index is not ready");
        }
        vectorIndexRepository.findAll().forEach(index -> index.setActive(false));
        target.setActive(true);
        return toIndexResponse(target);
    }

    @Transactional
    public VectorIndexMetadataResponse setIndexEnabled(String indexVersion, boolean enabled) {
        VectorIndexMetadata index = vectorIndexRepository.findByIndexVersion(indexVersion)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        index.setEnabled(enabled);
        if (!enabled) {
            index.setActive(false);
            index.setStatus("DISABLED");
        } else {
            index.setStatus("READY");
        }
        return toIndexResponse(index);
    }

    @Transactional(readOnly = true)
    public RagQueryResponse query(RagQueryRequest request) {
        return query(request.scenario(), request.keyword(), request.topK());
    }

    @Transactional(readOnly = true)
    public RagQueryResponse query(AiScenario scenario, String keyword, Integer topK) {
        int limit = topK == null || topK <= 0 ? 3 : Math.min(topK, 10);
        List<String> warnings = new ArrayList<>();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "local-deterministic-index");
        metadata.put("redisVectorStoreBoundary", "reserved-by-vector-index-provider");

        var activeIndex = vectorIndexRepository.findFirstByActiveTrueAndEnabledTrueOrderByIdDesc();
        if (activeIndex.isEmpty()) {
            warnings.add("VECTOR_INDEX_MISSING");
            warnings.add("RAG_MISSED");
            metadata.put("activeIndexVersion", null);
            return new RagQueryResponse(scenario, keyword, false, warnings, List.of(), metadata);
        }
        metadata.put("activeIndexVersion", activeIndex.get().getIndexVersion());
        List<KnowledgeChunk> chunks = scenario == null
                ? chunkRepository.findByEnabledTrueAndIndexVersionOrderByIdDesc(activeIndex.get().getIndexVersion())
                : chunkRepository.findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(
                        activeIndex.get().getIndexVersion(), scenario);

        List<RagChunkHitResponse> hits = chunks.stream()
                .map(chunk -> scoredHit(chunk, keyword))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingInt(RagChunkHitResponse::score).reversed())
                .limit(limit)
                .toList();
        if (hits.isEmpty()) {
            warnings.add("RAG_MISSED");
        }
        metadata.put("hitCount", hits.size());
        metadata.put("topK", limit);
        return new RagQueryResponse(scenario, keyword, !hits.isEmpty(), warnings, hits, metadata);
    }

    KnowledgeDocument requireDocument(Long documentId) {
        return documentRepository.findById(documentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private RagChunkHitResponse scoredHit(KnowledgeChunk chunk, String keyword) {
        KnowledgeDocument document = documentRepository.findById(chunk.getDocumentId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!document.isEnabled()) {
            return new RagChunkHitResponse(chunk.getId(), chunk.getChunkNo(), document.getId(),
                    document.getDocumentNo(), document.getTitle(), chunk.getContent(), 0, chunk.getIndexVersion());
        }
        String haystack = (chunk.getContent() + " " + chunk.getKeywordText() + " " + document.getTitle())
                .toLowerCase(Locale.ROOT);
        int score = 0;
        for (String token : tokenize(keyword)) {
            if (haystack.contains(token)) {
                score += token.length();
            }
        }
        return new RagChunkHitResponse(chunk.getId(), chunk.getChunkNo(), document.getId(), document.getDocumentNo(),
                document.getTitle(), chunk.getContent(), score, chunk.getIndexVersion());
    }

    private KnowledgeDocumentResponse toDocumentResponse(KnowledgeDocument document) {
        int chunkCount = chunkRepository.findByDocumentIdOrderBySequenceNoAsc(document.getId()).size();
        return new KnowledgeDocumentResponse(document.getId(), document.getDocumentNo(), document.getTitle(),
                document.getScenario(), document.getSourceType(), document.getSourceKey(), document.getVersionLabel(),
                document.getKnowledgeVersion(), parseKeywords(document.getKeywordText()), document.isEnabled(),
                chunkCount);
    }

    private KnowledgeChunkResponse toChunkResponse(KnowledgeChunk chunk) {
        return new KnowledgeChunkResponse(chunk.getId(), chunk.getChunkNo(), chunk.getDocumentId(),
                chunk.getSequenceNo(), chunk.getScenario(), chunk.getContent(), chunk.getKeywordText(),
                chunk.getIndexVersion(), chunk.isEnabled());
    }

    private EmbeddingJobResponse toJobResponse(EmbeddingJob job) {
        return new EmbeddingJobResponse(job.getId(), job.getJobNo(), job.getDocumentId(), job.getStatus(),
                job.getChunkCount(), job.getIndexVersion(), job.getFailureReason());
    }

    private VectorIndexMetadataResponse toIndexResponse(VectorIndexMetadata index) {
        return new VectorIndexMetadataResponse(index.getId(), index.getIndexNo(), index.getIndexVersion(),
                index.getProvider(), index.getStatus(), index.getChunkCount(), index.isActive(), index.isEnabled(),
                index.getDescription());
    }

    private List<String> splitContent(String content) {
        List<String> parts = Arrays.stream(content.split("(\\r?\\n)+|(?<=[。.!?])\\s*"))
                .map(String::trim)
                .filter(part -> !part.isBlank())
                .toList();
        return parts.isEmpty() ? List.of(content.trim()) : parts;
    }

    private List<String> normalizeKeywords(List<String> requestKeywords, String title, String content) {
        Set<String> keywords = new LinkedHashSet<>();
        if (requestKeywords != null) {
            requestKeywords.stream().filter(keyword -> keyword != null && !keyword.isBlank())
                    .map(String::trim)
                    .forEach(keywords::add);
        }
        keywords.addAll(tokenize(title));
        keywords.addAll(tokenize(content).stream().limit(8).toList());
        return List.copyOf(keywords);
    }

    private List<String> parseKeywords(String keywordText) {
        if (keywordText == null || keywordText.isBlank()) {
            return List.of();
        }
        return Arrays.stream(keywordText.split(",")).filter(value -> !value.isBlank()).toList();
    }

    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[\\s,，。；;:：、/\\\\()（）\\[\\]{}]+"))
                .map(String::trim)
                .filter(token -> !token.isBlank())
                .distinct()
                .toList();
    }

    private String localEmbedding(String content) {
        try {
            return objectMapper.writeValueAsString(List.of(
                    Math.abs(content.hashCode() % 1000) / 1000.0,
                    Math.min(content.length(), 1000) / 1000.0,
                    tokenize(content).size() / 100.0));
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "json serialization failed");
        }
    }

    private String textOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private String nextNo(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 28);
    }
}
