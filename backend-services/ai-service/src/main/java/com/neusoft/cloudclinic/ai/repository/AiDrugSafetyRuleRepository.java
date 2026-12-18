package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiDrugSafetyRuleRepository extends JpaRepository<AiDrugSafetyRule, Long> {

    List<AiDrugSafetyRule> findByEnabledTrueOrderByRuleCodeAsc();

    List<AiDrugSafetyRule> findAllByOrderByRuleCodeAsc();
}
