package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists staff account binding failures in an independent transaction so the failure state
 * survives the rollback of the surrounding staff creation transaction.
 */
@Service
public class StaffAccountBindingStateWriter {

    private final StaffProfileRepository staffRepository;

    public StaffAccountBindingStateWriter(StaffProfileRepository staffRepository) {
        this.staffRepository = staffRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordBindingFailure(Long staffId, AccountBindingStatus status, String failureReason) {
        if (staffId == null) {
            return;
        }
        staffRepository.findById(staffId).ifPresent(staff -> {
            staff.setAccountBindingStatus(status);
            staff.setBindingFailureReason(failureReason);
            staffRepository.saveAndFlush(staff);
        });
    }
}
