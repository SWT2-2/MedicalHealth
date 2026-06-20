package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiStreamFragment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiStreamFragmentRepository extends JpaRepository<AiStreamFragment, Long> {

    List<AiStreamFragment> findByStreamSessionIdOrderBySequenceNoAsc(Long streamSessionId);

    List<AiStreamFragment> findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(
            Long streamSessionId, Integer sequenceNo);
}
