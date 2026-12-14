package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.repository.AuditLogRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * M8 UC021 Relation &amp; Change Logging.
 * Every important action is written here. Data changes also keep the old and new value,
 * the affected entity and its related owner. Warnings, critical events and sensitive
 * changes are flagged so the administrator (auditor) must review them.
 */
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
    public static final String CHANGE = "DATA_CHANGE";

    public static final List<String> MODULES = List.of(AUTH, ACCESS, CLAIM, WITHDRAWAL, VERIFICATION, WALLET, RECON,
            MONITORING, CHANGE);

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String actor, String action, String module, String details, Severity severity) {
        AuditLog log = newLog(actor, action, module, details, severity);
        log.setFlagged(severity != Severity.INFO);
        auditLogRepository.save(log);
    }

    /** UC021: data change with old and new values. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void change(String actor, String entityType, String entityId, String relatedTo,
                       String field, String oldValue, String newValue, boolean flag) {
        AuditLog log = newLog(actor, "DATA_CHANGED", CHANGE,
                entityType + " #" + entityId + " " + field + " changed", flag ? Severity.WARNING : Severity.INFO);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setRelatedTo(relatedTo);
        log.setOldValue(cut(field + " = " + oldValue));
        log.setNewValue(cut(field + " = " + newValue));
        log.setFlagged(flag);
        auditLogRepository.save(log);
    }

    private AuditLog newLog(String actor, String action, String module, String details, Severity severity) {
        AuditLog log = new AuditLog();
        log.setTimestamp(LocalDateTime.now());
        log.setActor(actor == null ? "SYSTEM" : actor);
        log.setAction(action);
        log.setModule(module);
        log.setDetails(details);
        log.setSeverity(severity);
        return log;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 1000 ? s : s.substring(0, 997) + "...";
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

    /** Audit trail search used by the audit page, the CSV export and the compliance report. */
    public List<AuditLog> search(Filter f, int limit) {
        List<Severity> severities = f.severity() == null ? Arrays.asList(Severity.values()) : List.of(f.severity());
        String actor = "%" + (f.actor() == null ? "" : f.actor().trim().toLowerCase()) + "%";
        Pageable page = PageRequest.of(0, limit);
        return auditLogRepository.search(f.module() == null ? "" : f.module(), severities, actor,
                f.from().atStartOfDay(), f.to().plusDays(1).atStartOfDay(), f.flaggedOnly(), page);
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

    // ---- Auditor review (UC021 "Flag log entry for audit review" -> "Review change log entry") ----

    public List<AuditLog> pendingReview() {
        return auditLogRepository.findByFlaggedTrueAndReviewedByIsNullOrderByTimestampDesc();
    }

    public List<AuditLog> recentlyReviewed() {
        return auditLogRepository.findTop50ByFlaggedTrueAndReviewedByIsNotNullOrderByReviewedAtDesc();
    }

    public long pendingReviewCount() {
        return auditLogRepository.countByFlaggedTrueAndReviewedByIsNull();
    }

    @Transactional
    public void review(Long id, String auditor, String note) {
        AuditLog log = auditLogRepository.findById(id).orElseThrow(() -> new BusinessException("Log entry not found."));
        if (!log.isFlagged()) {
            throw new BusinessException("This entry is not flagged for review.");
        }
        if (log.getReviewedBy() != null) {
            throw new BusinessException("This entry was already reviewed by " + log.getReviewedBy() + ".");
        }
        if (log.getActor() != null && log.getActor().equals(auditor)) {
            throw new BusinessException("You cannot review an entry about your own action.");
        }
        log.setReviewedBy(auditor);
        log.setReviewedAt(LocalDateTime.now());
        log.setReviewNote(note == null || note.isBlank() ? "Reviewed, no further action" : note.trim());
    }

    /** Reviews every pending entry except the auditor's own actions. Returns how many were reviewed. */
    @Transactional
    public int reviewAll(String auditor, String note) {
        int n = 0;
        for (AuditLog log : auditLogRepository.findByFlaggedTrueAndReviewedByIsNullOrderByTimestampDesc()) {
            if (log.getActor() != null && log.getActor().equals(auditor)) {
                continue;
            }
            log.setReviewedBy(auditor);
            log.setReviewedAt(LocalDateTime.now());
            log.setReviewNote(note == null || note.isBlank() ? "Bulk reviewed" : note.trim());
            n++;
        }
        return n;
    }

    public record Filter(String module, Severity severity, String actor, LocalDate from, LocalDate to, boolean flaggedOnly) {

        public static Filter of(String module, String severity, String actor, LocalDate from, LocalDate to, boolean flaggedOnly) {
            Severity sev = null;
            if (severity != null && !severity.isBlank()) {
                try {
                    sev = Severity.valueOf(severity);
                } catch (IllegalArgumentException ignored) {
                    sev = null;
                }
            }
            LocalDate t = to == null ? LocalDate.now() : to;
            LocalDate f = from == null ? t.minusDays(30) : from;
            if (f.isAfter(t)) {
                LocalDate tmp = f;
                f = t;
                t = tmp;
            }
            return new Filter(module == null ? "" : module, sev, actor == null ? "" : actor, f, t, flaggedOnly);
        }
    }
}
