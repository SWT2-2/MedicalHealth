package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateVersion;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromptTemplateVersionRepository extends JpaRepository<PromptTemplateVersion, Long> {

    List<PromptTemplateVersion> findByTemplateIdOrderByIdDesc(Long templateId);

    List<PromptTemplateVersion> findByTemplateIdAndStatusOrderByIdDesc(Long templateId, PromptTemplateStatus status);

    Optional<PromptTemplateVersion> findByTemplateIdAndTemplateVersion(Long templateId, String templateVersion);

    Optional<PromptTemplateVersion> findFirstByTemplateIdOrderByIdDesc(Long templateId);

    long countByScenario(AiScenario scenario);
}
