package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiClinicalRule;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiClinicalRuleRepository extends JpaRepository<AiClinicalRule, Long> {

    Optional<AiClinicalRule> findByRuleCode(String ruleCode);

    List<AiClinicalRule> findByEnabledTrueOrderByRuleCodeAsc();

    List<AiClinicalRule> findAllByOrderByRuleCodeAsc();
}
