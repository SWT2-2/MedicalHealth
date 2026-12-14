package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.KnowledgeDocument;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, Long> {

    Optional<KnowledgeDocument> findByDocumentNo(String documentNo);

    List<KnowledgeDocument> findByScenarioOrderByKnowledgeVersionDesc(AiScenario scenario);

    List<KnowledgeDocument> findBySourceKeyOrderByKnowledgeVersionDesc(String sourceKey);

    List<KnowledgeDocument> findBySourceKeyAndScenarioOrderByKnowledgeVersionDesc(String sourceKey,
            com.neusoft.cloudclinic.ai.domain.AiScenario scenario);

    Optional<KnowledgeDocument> findFirstBySourceKeyOrderByKnowledgeVersionDesc(String sourceKey);
}
