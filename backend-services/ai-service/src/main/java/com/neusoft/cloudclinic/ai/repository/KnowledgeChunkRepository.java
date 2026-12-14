package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.KnowledgeChunk;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeChunkRepository extends JpaRepository<KnowledgeChunk, Long> {

    List<KnowledgeChunk> findByDocumentIdOrderBySequenceNoAsc(Long documentId);

    List<KnowledgeChunk> findByEnabledTrueAndIndexVersionOrderByIdDesc(String indexVersion);

    List<KnowledgeChunk> findByEnabledTrueAndIndexVersionAndScenarioOrderByIdDesc(String indexVersion, AiScenario scenario);

    long countByIndexVersion(String indexVersion);

    long countByIndexVersionAndEnabledTrue(String indexVersion);
}
