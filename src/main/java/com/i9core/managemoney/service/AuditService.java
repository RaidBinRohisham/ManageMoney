package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.repository.AuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class AuditService {

    public static final String AUTH = "AUTHENTICATION";
    public static final String ACCESS = "USER_ACCESS";
    public static final String CLAIM = "CLAIM";
    public static final String WITHDRAWAL = "WITHDRAWAL";
    public static final String VERIFICATION = "WITHDRAWAL_VERIFICATION";
    public static final String WALLET = "WALLET";
    public static final String RECON = "RECONCILIATION";
    public static final String MONITORING = "MONITORING";

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String actor, String action, String module, String details, Severity severity) {
        AuditLog log = new AuditLog();
        log.setTimestamp(LocalDateTime.now());
        log.setActor(actor == null ? "SYSTEM" : actor);
        log.setAction(action);
        log.setModule(module);
        log.setDetails(details);
        log.setSeverity(severity);
        auditLogRepository.save(log);
    }

    public void info(String actor, String action, String module, String details) {
        log(actor, action, module, details, Severity.INFO);
    }

    public void warn(String actor, String action, String module, String details) {
        log(actor, action, module, details, Severity.WARNING);
    }

    public void critical(String actor, String action, String module, String details) {
        log(actor, action, module, details, Severity.CRITICAL);
    }

    public List<AuditLog> recent(String module) {
        if (module == null || module.isBlank()) {
            return auditLogRepository.findTop200ByOrderByTimestampDesc();
        }
        return auditLogRepository.findTop200ByModuleOrderByTimestampDesc(module);
    }

    public List<AuditLog> securityEvents() {
        return auditLogRepository.findTop200BySeverityInOrderByTimestampDesc(List.of(Severity.WARNING, Severity.CRITICAL));
    }

    public List<AuditLog> latest() {
        return auditLogRepository.findTop10ByOrderByTimestampDesc();
    }

    public long count(Severity severity) {
        return auditLogRepository.countBySeverity(severity);
    }
}
