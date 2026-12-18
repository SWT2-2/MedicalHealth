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
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class KnowledgeApplicationService {

    private static final int MAX_TOKENIZE_CHARS = 4000;
    private static final int MAX_TOKENS = 512;

    private final KnowledgeDocumentRepository documentRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final EmbeddingJobRepository embeddingJobRepository;
    private final VectorIndexMetadataRepository vectorIndexRepository;
    private final ObjectMapper objectMapper;
    private final EmbeddingModel embeddingModel;
    private final VectorStore vectorStore;

    public KnowledgeApplicationService(KnowledgeDocumentRepository documentRepository,
            KnowledgeChunkRepository chunkRepository, EmbeddingJobRepository embeddingJobRepository,
            VectorIndexMetadataRepository vectorIndexRepository, ObjectMapper objectMapper,
            ObjectProvider<EmbeddingModel> embeddingModel, ObjectProvider<VectorStore> vectorStore) {
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.embeddingJobRepository = embeddingJobRepository;
        this.vectorIndexRepository = vectorIndexRepository;
        this.objectMapper = objectMapper;
        this.embeddingModel = embeddingModel.getIfAvailable();
        this.vectorStore = vectorStore.getIfAvailable();
    }

    @Transactional
    public KnowledgeDocumentResponse importDocument(KnowledgeDocumentImportRequest request) {
        if (request.scenario() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "knowledge document scenario is required");
        }
        String sourceKey = textOrDefault(request.sourceKey(), "manual:" + request.title());
        List<KnowledgeDocument> previousVersions = request.scenario() == null
                ? documentRepository.findBySourceKeyOrderByKnowledgeVersionDesc(sourceKey)
                : documentRepository.findBySourceKeyAndScenarioOrderByKnowledgeVersionDesc(
                        sourceKey, request.scenario());
        int nextVersion = previousVersions.stream()
                .map(KnowledgeDocument::getKnowledgeVersion)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .map(version -> version + 1)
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
            var activeIndex = vectorIndexRepository.findFirstByActiveTrueAndEnabledTrueOrderByIdDesc();
            // Every document must land in the same active index: tagging a document with a brand-new
            // index version hides all previously indexed documents as soon as it is activated.
            String indexVersion = activeIndex.map(VectorIndexMetadata::getIndexVersion)
                    .orElseGet(() -> "local-" + job.getJobNo().toLowerCase(Locale.ROOT));
            List<KnowledgeChunk> chunks = chunkRepository.findByDocumentIdOrderBySequenceNoAsc(document.getId());
            List<Document> vectorDocuments = new ArrayList<>();
            for (KnowledgeChunk chunk : chunks) {
                chunk.setEmbeddingJson(embeddingJson(chunk.getContent()));
                chunk.setIndexVersion(indexVersion);
                chunk.setEnabled(document.isEnabled());
                vectorDocuments.add(new Document(chunk.getChunkNo(), chunk.getContent(), Map.of(
                        "chunkId", chunk.getId(),
                        "chunkNo", chunk.getChunkNo(),
                        "documentId", document.getId(),
                        "documentNo", document.getDocumentNo(),
                        "title", document.getTitle(),
                        "scenario", chunk.getScenario().name(),
                        "indexVersion", indexVersion)));
            }
            if (vectorStore != null && !vectorDocuments.isEmpty()) {
                vectorStore.add(vectorDocuments);
            }
            retirePreviousVersions(document);
            job.setChunkCount(chunks.size());
            job.setIndexVersion(indexVersion);
            job.setStatus(EmbeddingJobStatus.COMPLETED);
            job.setCompletedAt(LocalDateTime.now());

            if (activeIndex.isPresent()) {
                VectorIndexMetadata index = activeIndex.get();
                index.setChunkCount(Math.toIntExact(
                        chunkRepository.countByIndexVersionAndEnabledTrue(indexVersion)));
                index.setStatus("READY");
                vectorIndexRepository.save(index);
            } else {
                VectorIndexMetadata index = new VectorIndexMetadata();
                index.setIndexNo(nextNo("VIDX"));
                index.setIndexVersion(indexVersion);
                index.setProvider(embeddingModel == null ? "KEYWORD_INDEX" : "SPRING_AI_EMBEDDING");
                index.setStatus("READY");
                index.setChunkCount(Math.toIntExact(
                        chunkRepository.countByIndexVersionAndEnabledTrue(indexVersion)));
                index.setEnabled(true);
                index.setActive(true);
                index.setDescription(vectorStore == null
                        ? "Spring AI EmbeddingModel backed database vector index; VectorStore bean not configured."
                        : "Spring AI EmbeddingModel and VectorStore backed vector index.");
                vectorIndexRepository.save(index);
            }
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
        RagQueryResponse primary = querySingleScenario(scenario, keyword, limit);
        AiScenario fallbackScenario = fallbackScenario(scenario);
        if (primary.hit() || fallbackScenario == null) {
            return primary;
        }
        RagQueryResponse fallback = querySingleScenario(fallbackScenario, keyword, limit);
        Map<String, Object> metadata = new LinkedHashMap<>(primary.metadata());
        metadata.put("requestedScenario", scenario == null ? null : scenario.name());
        metadata.put("fallbackScenario", fallbackScenario.name());
        metadata.put("fallbackApplied", fallback.hit());
        if (!fallback.hit()) {
            return new RagQueryResponse(scenario, keyword, primary.hit(), primary.warnings(), primary.hits(),
                    metadata);
        }
        metadata.putAll(fallback.metadata());
        metadata.put("requestedScenario", scenario == null ? null : scenario.name());
        metadata.put("fallbackScenario", fallbackScenario.name());
        metadata.put("fallbackApplied", true);
        List<String> warnings = primary.warnings().stream()
                .filter(warning -> !"RAG_MISSED".equals(warning))
                .toList();
        return new RagQueryResponse(scenario, keyword, true, warnings, fallback.hits(), metadata);
    }

    private AiScenario fallbackScenario(AiScenario scenario) {
        if (scenario == null) {
            return null;
        }
        return switch (scenario) {
            case TRIAGE_AGENT -> AiScenario.TRIAGE;
            case PRESCRIPTION_ASSISTANT -> AiScenario.PRESCRIPTION_REVIEW;
            case MEDICAL_RECORD_ASSISTANT -> AiScenario.MEDICAL_RECORD_DRAFT;
            default -> null;
        };
    }

    private RagQueryResponse querySingleScenario(AiScenario scenario, String keyword, int limit) {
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

        List<RagChunkHitResponse> hits = vectorStoreHits(scenario, keyword, limit,
                activeIndex.get().getIndexVersion());
        if (hits.isEmpty()) {
            double[] queryEmbedding = embeddingVector(keyword);
            List<String> queryTokens = tokenize(keyword);
            hits = chunks.stream()
                .map(chunk -> scoredHit(chunk, queryTokens, queryEmbedding))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingInt(RagChunkHitResponse::score).reversed())
                .limit(limit)
                .toList();
        }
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

    private RagChunkHitResponse scoredHit(KnowledgeChunk chunk, List<String> tokens, double[] queryEmbedding) {
        KnowledgeDocument document = documentRepository.findById(chunk.getDocumentId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!document.isEnabled()) {
            return new RagChunkHitResponse(chunk.getId(), chunk.getChunkNo(), document.getId(),
                    document.getDocumentNo(), document.getTitle(), chunk.getContent(), 0, chunk.getIndexVersion());
        }
        String haystack = (chunk.getContent() + " " + chunk.getKeywordText() + " " + document.getTitle())
                .toLowerCase(Locale.ROOT);
        int keywordScore = 0;
        for (String token : tokens) {
            if (haystack.contains(token)) {
                keywordScore += token.length();
            }
        }
        int vectorScore = 0;
        if (embeddingModel != null) {
            double cosine = cosine(queryEmbedding, parseEmbedding(chunk.getEmbeddingJson()));
            vectorScore = (int) Math.round(cosine * 1000);
        }
        int score = Math.max(keywordScore, vectorScore);
        return new RagChunkHitResponse(chunk.getId(), chunk.getChunkNo(), document.getId(), document.getDocumentNo(),
                document.getTitle(), chunk.getContent(), score, chunk.getIndexVersion());
    }

    private List<RagChunkHitResponse> vectorStoreHits(AiScenario scenario, String keyword, int limit,
            String activeIndexVersion) {
        if (vectorStore == null || keyword == null || keyword.isBlank()) {
            return List.of();
        }
        try {
            return vectorStore.similaritySearch(SearchRequest.builder()
                            .query(keyword)
                            .topK(limit)
                            .build())
                    .stream()
                    .filter(document -> activeIndexVersion.equals(String.valueOf(document.getMetadata().get("indexVersion"))))
                    .filter(document -> scenario == null
                            || scenario.name().equals(String.valueOf(document.getMetadata().get("scenario"))))
                    .map(this::toHit)
                    .filter(java.util.Objects::nonNull)
                    .filter(hit -> hit.score() > 0)
                    .limit(limit)
                    .toList();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private RagChunkHitResponse toHit(Document vectorDocument) {
        Long chunkId = longMetadata(vectorDocument, "chunkId");
        Long documentId = longMetadata(vectorDocument, "documentId");
        KnowledgeDocument knowledgeDocument = documentId == null ? null : documentRepository.findById(documentId).orElse(null);
        if (knowledgeDocument == null || !knowledgeDocument.isEnabled()) {
            return null;
        }
        if (chunkId != null && chunkRepository.findById(chunkId)
                .map(chunk -> !chunk.isEnabled()).orElse(true)) {
            return null;
        }
        String title = knowledgeDocument.getTitle();
        double score = vectorDocument.getScore() == null ? 0.1 : vectorDocument.getScore();
        return new RagChunkHitResponse(chunkId, String.valueOf(vectorDocument.getMetadata().get("chunkNo")),
                documentId, String.valueOf(vectorDocument.getMetadata().get("documentNo")), title,
                vectorDocument.getText(), (int) Math.round(score * 1000),
                String.valueOf(vectorDocument.getMetadata().get("indexVersion")));
    }

    private Long longMetadata(Document document, String key) {
        Object value = document.getMetadata().get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void retirePreviousVersions(KnowledgeDocument current) {
        List<KnowledgeDocument> previousVersions = current.getScenario() == null
                ? documentRepository.findBySourceKeyOrderByKnowledgeVersionDesc(current.getSourceKey())
                : documentRepository.findBySourceKeyAndScenarioOrderByKnowledgeVersionDesc(
                        current.getSourceKey(), current.getScenario());
        previousVersions.stream()
                .filter(previous -> previous.getKnowledgeVersion() < current.getKnowledgeVersion())
                .forEach(previous -> {
                    previous.setEnabled(false);
                    chunkRepository.findByDocumentIdOrderBySequenceNoAsc(previous.getId())
                            .forEach(chunk -> chunk.setEnabled(false));
                });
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
                    .filter(keyword -> keyword.length() <= 100)
                    .limit(50)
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
        String normalized = text.toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_TOKENIZE_CHARS) {
            normalized = normalized.substring(0, MAX_TOKENIZE_CHARS);
        }
        Set<String> tokens = new LinkedHashSet<>();
        StringBuilder latin = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (isCjk(ch)) {
                flushLatin(latin, tokens);
                cjk.append(ch);
            } else if (Character.isLetterOrDigit(ch)) {
                flushCjk(cjk, tokens);
                latin.append(ch);
            } else {
                flushLatin(latin, tokens);
                flushCjk(cjk, tokens);
            }
        }
        flushLatin(latin, tokens);
        flushCjk(cjk, tokens);
        return List.copyOf(tokens);
    }

    private void flushLatin(StringBuilder latin, Set<String> tokens) {
        if (tokens.size() >= MAX_TOKENS) {
            latin.setLength(0);
            return;
        }
        if (latin.length() > 0) {
            tokens.add(latin.toString());
            latin.setLength(0);
        }
    }

    private void flushCjk(StringBuilder cjk, Set<String> tokens) {
        if (cjk.length() == 0) {
            return;
        }
        String run = cjk.toString();
        cjk.setLength(0);
        if (run.length() == 1) {
            if (tokens.size() < MAX_TOKENS) {
                tokens.add(run);
            }
            return;
        }
        // Chinese has no word delimiters: character bigrams give practical term matching without
        // pulling in a full segmentation library.
        for (int i = 0; i + 1 < run.length() && tokens.size() < MAX_TOKENS; i++) {
            tokens.add(run.substring(i, i + 2));
        }
    }

    private boolean isCjk(char ch) {
        Character.UnicodeScript script = Character.UnicodeScript.of(ch);
        return script == Character.UnicodeScript.HAN;
    }

    private String embeddingJson(String content) {
        try {
            double[] embedding = embeddingVector(content);
            return objectMapper.writeValueAsString(Arrays.stream(embedding).boxed().toList());
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "json serialization failed");
        }
    }

    private double[] embeddingVector(String content) {
        if (embeddingModel != null) {
            float[] vector = embeddingModel.embed(content == null ? "" : content);
            double[] converted = new double[vector.length];
            for (int i = 0; i < vector.length; i++) {
                converted[i] = vector[i];
            }
            return converted;
        }
        // Without an embedding model the local index is keyword-only. A hash-derived pseudo vector
        // would produce meaningless cosine scores and would outrank real keyword matches.
        return new double[0];
    }

    private double[] parseEmbedding(String json) {
        if (json == null || json.isBlank()) {
            return new double[0];
        }
        try {
            List<Double> values = objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Double.class));
            return values.stream().mapToDouble(Double::doubleValue).toArray();
        } catch (JsonProcessingException ex) {
            return new double[0];
        }
    }

    private double cosine(double[] left, double[] right) {
        if (left.length == 0 || right.length == 0) {
            return 0.0;
        }
        int length = Math.min(left.length, right.length);
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int i = 0; i < length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private String textOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private String nextNo(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 28);
    }
}
