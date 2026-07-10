package com.neusoft.cloudclinic.kingbase.service;

import com.neusoft.cloudclinic.kingbase.dto.CreateVisitRecordRequest;
import com.neusoft.cloudclinic.kingbase.dto.UpdateRegistrationStatusRequest;
import com.neusoft.cloudclinic.kingbase.dto.VisitRecordResponse;
import com.neusoft.cloudclinic.kingbase.repository.KingbaseVisitRecordRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class KingbaseVisitRecordService {
    private final KingbaseVisitRecordRepository repository;

    public KingbaseVisitRecordService(KingbaseVisitRecordRepository repository) {
        this.repository = repository;
    }

    public List<VisitRecordResponse> search(String keyword, String status) {
        return repository.findAll(keyword, status);
    }

    public VisitRecordResponse create(CreateVisitRecordRequest request) {
        return repository.create(request);
    }

    public VisitRecordResponse updateStatus(Long registrationId, UpdateRegistrationStatusRequest request) {
        return repository.updateStatus(registrationId, request);
    }

    public void delete(Long registrationId) {
        repository.delete(registrationId);
    }
}

