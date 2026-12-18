package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.EmbeddingJobResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeChunkResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentImportRequest;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryRequest;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.VectorIndexMetadataResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/knowledge")
public class KnowledgeController {

    private final KnowledgeApplicationService knowledgeApplicationService;

    public KnowledgeController(KnowledgeApplicationService knowledgeApplicationService) {
        this.knowledgeApplicationService = knowledgeApplicationService;
    }

    @PostMapping("/documents")
    public Result<KnowledgeDocumentResponse> importDocument(
            @CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody KnowledgeDocumentImportRequest request) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.importDocument(request));
    }

    @GetMapping("/documents")
    public Result<List<KnowledgeDocumentResponse>> documents(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) AiScenario scenario,
            @RequestParam(required = false) String sourceKey) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.documents(scenario, sourceKey));
    }

    @GetMapping("/documents/{documentId}")
    public Result<KnowledgeDocumentResponse> document(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long documentId) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.document(documentId));
    }

    @PutMapping("/documents/{documentId}/enabled")
    public Result<KnowledgeDocumentResponse> setDocumentEnabled(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long documentId,
            @RequestParam boolean enabled) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.setDocumentEnabled(documentId, enabled));
    }

    @GetMapping("/documents/{documentId}/chunks")
    public Result<List<KnowledgeChunkResponse>> chunks(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long documentId) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.chunks(documentId));
    }

    @PostMapping("/documents/{documentId}/embedding-jobs")
    public Result<EmbeddingJobResponse> createEmbeddingJob(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long documentId) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.createEmbeddingJob(documentId));
    }

    @PostMapping("/embedding-jobs/{jobNo}/execute")
    public Result<EmbeddingJobResponse> executeEmbeddingJob(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String jobNo) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.executeEmbeddingJob(jobNo));
    }

    @GetMapping("/embedding-jobs/{jobNo}")
    public Result<EmbeddingJobResponse> embeddingJob(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String jobNo) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.embeddingJob(jobNo));
    }

    @GetMapping("/vector-indexes")
    public Result<List<VectorIndexMetadataResponse>> vectorIndexes(@CurrentUser CurrentUserInfo currentUser) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.vectorIndexes());
    }

    @PostMapping("/vector-indexes/{indexVersion}/activate")
    public Result<VectorIndexMetadataResponse> activateIndex(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String indexVersion) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.activateIndex(indexVersion));
    }

    @PutMapping("/vector-indexes/{indexVersion}/enabled")
    public Result<VectorIndexMetadataResponse> setIndexEnabled(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String indexVersion,
            @RequestParam boolean enabled) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.setIndexEnabled(indexVersion, enabled));
    }

    @PostMapping("/rag/query")
    public Result<RagQueryResponse> query(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody RagQueryRequest request) {
        requireAdmin(currentUser);
        return Result.success(knowledgeApplicationService.query(request));
    }

    private void requireAdmin(CurrentUserInfo currentUser) {
        String role = currentUser == null ? null : currentUser.getActiveRole();
        if (!"ADMIN".equals(role) && !"ROOT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only administrators can maintain the AI knowledge base");
        }
    }
}
