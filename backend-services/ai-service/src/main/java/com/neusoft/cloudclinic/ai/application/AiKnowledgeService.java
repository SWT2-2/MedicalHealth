package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeService {

    private final KnowledgeApplicationService knowledgeApplicationService;

    public AiKnowledgeService(KnowledgeApplicationService knowledgeApplicationService) {
        this.knowledgeApplicationService = knowledgeApplicationService;
    }

    public RagQueryResponse retrieve(AiScenario scenario, String keyword, int topK) {
        return knowledgeApplicationService.query(scenario, keyword, topK);
    }
}
