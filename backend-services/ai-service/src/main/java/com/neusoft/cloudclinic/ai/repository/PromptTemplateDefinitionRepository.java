package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromptTemplateDefinitionRepository extends JpaRepository<PromptTemplateDefinition, Long> {

    Optional<PromptTemplateDefinition> findFirstByScenarioAndActiveTrueOrderByIdDesc(AiScenario scenario);

    List<PromptTemplateDefinition> findByScenarioOrderByIdDesc(AiScenario scenario);
}
