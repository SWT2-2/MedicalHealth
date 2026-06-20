package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiInteractionRecordRepository extends JpaRepository<AiInteractionRecord, Long> {

    Optional<AiInteractionRecord> findByRecordNo(String recordNo);

    List<AiInteractionRecord> findByScenarioOrderByIdDesc(AiScenario scenario);

    List<AiInteractionRecord> findByBusinessTypeAndBusinessIdOrderByIdDesc(String businessType, String businessId);
}
