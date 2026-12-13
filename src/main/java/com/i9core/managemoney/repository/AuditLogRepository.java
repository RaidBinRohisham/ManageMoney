package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.Severity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop200ByOrderByTimestampDesc();
    List<AuditLog> findTop200ByModuleOrderByTimestampDesc(String module);
    List<AuditLog> findTop200BySeverityInOrderByTimestampDesc(List<Severity> severities);
    List<AuditLog> findTop10ByOrderByTimestampDesc();
    long countBySeverity(Severity severity);
}
