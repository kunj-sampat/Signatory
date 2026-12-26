package com.signatory.common;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<IdempotencyRecord> findExisting(UUID companyId, String key) {
        return repository.findByCompanyIdAndIdempotencyKey(companyId, key);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveRecord(
            UUID companyId,
            String key,
            String method,
            String requestPath,
            String requestHash,
            int statusCode,
            String responseJson
    ) {
        if (repository.findByCompanyIdAndIdempotencyKey(companyId, key).isPresent()) {
            return;
        }
        IdempotencyRecord rec = new IdempotencyRecord();
        rec.setCompanyId(companyId);
        rec.setIdempotencyKey(key);
        rec.setMethod(method);
        rec.setRequestPath(requestPath);
        rec.setRequestHash(requestHash);
        rec.setStatusCode(statusCode);
        rec.setResponseJson(responseJson);
        repository.save(rec);
    }
}
