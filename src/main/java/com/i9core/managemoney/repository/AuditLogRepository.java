package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.Severity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop200ByOrderByTimestampDesc();
    List<AuditLog> findTop200ByModuleOrderByTimestampDesc(String module);
    List<AuditLog> findTop200BySeverityInOrderByTimestampDesc(List<Severity> severities);
    List<AuditLog> findTop10ByOrderByTimestampDesc();
    long countBySeverity(Severity severity);

    /** UC021 / reporting: filter the audit trail. Empty strings mean "any". */
    @Query("select a from AuditLog a where (:module = '' or a.module = :module) and a.severity in :severities"
            + " and lower(a.actor) like :actor and a.timestamp >= :from and a.timestamp < :to"
            + " and (:flaggedOnly = false or a.flagged = true) order by a.timestamp desc")
    List<AuditLog> search(@Param("module") String module, @Param("severities") Collection<Severity> severities,
                          @Param("actor") String actor, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                          @Param("flaggedOnly") boolean flaggedOnly, Pageable pageable);

    List<AuditLog> findByActionInAndTimestampBetweenOrderByTimestampAsc(Collection<String> actions, LocalDateTime from, LocalDateTime to);

    long countByActionAndTimestampBetween(String action, LocalDateTime from, LocalDateTime to);

    List<AuditLog> findByFlaggedTrueAndReviewedByIsNullOrderByTimestampDesc();

    List<AuditLog> findTop50ByFlaggedTrueAndReviewedByIsNotNullOrderByReviewedAtDesc();

    long countByFlaggedTrueAndReviewedByIsNull();
}
