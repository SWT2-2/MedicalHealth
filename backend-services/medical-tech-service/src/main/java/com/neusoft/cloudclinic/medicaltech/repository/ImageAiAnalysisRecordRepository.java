package com.neusoft.cloudclinic.medicaltech.repository;

import com.neusoft.cloudclinic.medicaltech.domain.ImageAiAnalysisRecord;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImageAiAnalysisRecordRepository extends JpaRepository<ImageAiAnalysisRecord, Long> {
    List<ImageAiAnalysisRecord> findByTaskIdOrderByCreatedAtDesc(Long taskId);
}
