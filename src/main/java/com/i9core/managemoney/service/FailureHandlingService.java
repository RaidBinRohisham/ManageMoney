package com.i9core.managemoney.service;

import com.i9core.managemoney.model.CaseStatus;
import com.i9core.managemoney.model.EscalationCase;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.repository.EscalationCaseRepository;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * M8 UC019 Handle Failure / Retry.
 * Detect failure -> log -> status FAILED -> notify customer -> retry allowed?
 *   yes: the scheduler retries automatically (up to {@link #MAX_RETRIES} times)
 *   no / retry unsuccessful at the limit: the case is escalated to a finance officer,
 *   who reviews it and approves a manual resolution (retry once more, or reverse and refund).
 */
@Service
public class FailureHandlingService {

    public static final int MAX_RETRIES = 3;
    public static final BigDecimal HIGH_PRIORITY_AMOUNT = new BigDecimal("1000");

    private static final List<CaseStatus> ACTIVE = List.of(CaseStatus.OPEN, CaseStatus.IN_REVIEW);
    private static final DateTimeFormatter NOTE_TIME = DateTimeFormatter.ofPattern("dd MMM HH:mm");

    private final WithdrawalRequestRepository withdrawalRepository;
    private final EscalationCaseRepository caseRepository;
    private final WithdrawalVerificationService verificationService;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public FailureHandlingService(WithdrawalRequestRepository withdrawalRepository, EscalationCaseRepository caseRepository,
                                  WithdrawalVerificationService verificationService, WalletCreditService walletCreditService,
                                  AuditService auditService, NotificationService notificationService) {
        this.withdrawalRepository = withdrawalRepository;
        this.caseRepository = caseRepository;
        this.verificationService = verificationService;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    // ---------------------------------------------------------------- queries

    public List<WithdrawalRequest> failed() {
        return withdrawalRepository.findByStatusInOrderByRequestedAtAsc(List.of(WithdrawalStatus.FAILED));
    }

    public List<WithdrawalRequest> reversed() {
        return withdrawalRepository.findByStatusInOrderByRequestedAtAsc(List.of(WithdrawalStatus.REVERSED));
    }

    /** Ids of withdrawals that currently have an open escalation case. */
    public Set<Long> escalatedIds() {
        return caseRepository.findByStatusInOrderByEscalatedAtDesc(ACTIVE).stream()
                .map(c -> c.getWithdrawal().getId()).collect(Collectors.toSet());
    }

    /** Failed payouts the scheduler should retry now. */
    public List<Long> dueForAutoRetry() {
        Set<Long> escalated = escalatedIds();
        return failed().stream()
                .filter(w -> w.getRetryCount() < MAX_RETRIES && !escalated.contains(w.getId()))
                .map(WithdrawalRequest::getId)
                .toList();
    }

    // ---------------------------------------------------------------- retry

    /** Retry triggered by the scheduler. */
    @Transactional
    public String autoRetry(Long id) {
        return retry(id, "SCHEDULER");
    }

    /** Retry triggered by an officer from the Failed Payouts page, or by the scheduler. */
    @Transactional
    public String retry(Long id, String actor) {
        WithdrawalRequest w = verificationService.get(id);
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            throw new BusinessException(w.getRefNo() + " is not in FAILED status.");
        }
        if (hasActiveCase(w)) {
            throw new BusinessException(w.getRefNo() + " is escalated. Resolve it from the Escalations page.");
        }
        if (w.getRetryCount() >= MAX_RETRIES) {
            throw new BusinessException("Retry limit reached for " + w.getRefNo() + ". Escalate it for manual resolution.");
        }
        w.setRetryCount(w.getRetryCount() + 1);
        auditService.info(actor, "PAYOUT_RETRY", AuditService.MONITORING,
                w.getRefNo() + " retry " + w.getRetryCount() + " of " + MAX_RETRIES);
        BankGatewaySimulator.Result result = verificationService.send(w, actor);
        if (result.success()) {
            return "Retry successful. " + w.getRefNo() + " has been credited.";
        }
        if (w.getRetryCount() >= MAX_RETRIES) {
            escalate(w, actor, "Automatic retries exhausted (" + MAX_RETRIES + "): " + result.message());
            return "Retry failed " + MAX_RETRIES + " times. " + w.getRefNo() + " was escalated to a finance officer.";
        }
        return "Retry failed: " + result.message() + ". Attempts left: " + (MAX_RETRIES - w.getRetryCount());
    }

    // ---------------------------------------------------------------- escalation (CRUD on EscalationCase)

    /** Officer escalates a failed payout before the retries run out. */
    @Transactional
    public EscalationCase escalateNow(Long withdrawalId, User officer, String reason) {
        WithdrawalRequest w = verificationService.get(withdrawalId);
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            throw new BusinessException("Only failed payouts can be escalated.");
        }
        if (hasActiveCase(w)) {
            throw new BusinessException(w.getRefNo() + " already has an open case.");
        }
        String why = reason == null || reason.isBlank() ? "Escalated manually by officer" : reason.trim();
        return escalate(w, officer.getUsername(), why);
    }

    private EscalationCase escalate(WithdrawalRequest w, String actor, String reason) {
        EscalationCase c = new EscalationCase();
        c.setCaseNo(RefGenerator.next("ESC"));
        c.setWithdrawal(w);
        c.setStatus(CaseStatus.OPEN);
        c.setPriority(w.getAmount().compareTo(HIGH_PRIORITY_AMOUNT) >= 0 ? Severity.CRITICAL : Severity.WARNING);
        c.setReason(reason);
        c.setEscalatedBy(actor);
        c.setEscalatedAt(LocalDateTime.now());
        caseRepository.save(c);
        auditService.warn(actor, "CASE_ESCALATED", AuditService.MONITORING, c.getCaseNo() + " for " + w.getRefNo() + ": " + reason);
        notificationService.notifyRole(Role.OFFICER, "Payout escalated",
                c.getCaseNo() + ": " + w.getRefNo() + " (RM " + w.getAmount() + ") needs manual resolution.");
        notificationService.notify(w.getUser(), "Withdrawal under manual review",
                w.getRefNo() + " could not be sent to your bank automatically. An Etiqa officer is reviewing it.");
        return c;
    }

    public List<EscalationCase> cases(String status) {
        if ("ACTIVE".equals(status)) {
            return caseRepository.findByStatusInOrderByEscalatedAtDesc(ACTIVE);
        }
        if (status != null && !status.isBlank()) {
            try {
                return caseRepository.findByStatusInOrderByEscalatedAtDesc(List.of(CaseStatus.valueOf(status)));
            } catch (IllegalArgumentException ignored) {
                // fall through to all
            }
        }
        return caseRepository.findAllByOrderByEscalatedAtDesc();
    }

    public long activeCaseCount() {
        return caseRepository.countByStatusIn(ACTIVE);
    }

    public EscalationCase getCase(Long id) {
        return caseRepository.findById(id).orElseThrow(() -> new BusinessException("Case not found."));
    }

    /** "Review failed transaction": the officer takes the case. */
    @Transactional
    public void take(Long caseId, User officer) {
        EscalationCase c = getCase(caseId);
        requireActive(c);
        c.setAssignedTo(officer.getUsername());
        c.setStatus(CaseStatus.IN_REVIEW);
        appendNote(c, officer, "Took the case");
        auditService.info(officer.getUsername(), "CASE_ASSIGNED", AuditService.MONITORING, c.getCaseNo());
    }

    /** Update: add a note and/or change the priority. */
    @Transactional
    public void update(Long caseId, User officer, String note, Severity priority) {
        EscalationCase c = getCase(caseId);
        requireActive(c);
        boolean changed = false;
        if (priority != null && priority != c.getPriority()) {
            appendNote(c, officer, "Priority " + c.getPriority() + " -> " + priority);
            c.setPriority(priority);
            changed = true;
        }
        if (note != null && !note.isBlank()) {
            appendNote(c, officer, note.trim());
            changed = true;
        }
        if (!changed) {
            throw new BusinessException("Nothing to update. Write a note or change the priority.");
        }
    }

    /** "Approve manual resolution": RETRY (one more bank transfer) or REVERSE (refund to wallet). */
    @Transactional
    public String resolve(Long caseId, User officer, String action, String note) {
        EscalationCase c = getCase(caseId);
        requireActive(c);
        if (note == null || note.isBlank()) {
            throw new BusinessException("Please write a resolution note.");
        }
        WithdrawalRequest w = c.getWithdrawal();
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            close(c, officer, "Closed: withdrawal is already " + w.getStatus(), note);
            return "Case closed. " + w.getRefNo() + " is already " + w.getStatus() + ".";
        }
        if ("RETRY".equals(action)) {
            w.setRetryCount(w.getRetryCount() + 1);
            auditService.info(officer.getUsername(), "PAYOUT_MANUAL_RETRY", AuditService.MONITORING,
                    c.getCaseNo() + " " + w.getRefNo() + " manual retry approved");
            BankGatewaySimulator.Result result = verificationService.send(w, officer.getUsername());
            if (result.success()) {
                close(c, officer, "Manual retry succeeded", note);
                return "Manual retry succeeded. " + w.getRefNo() + " was credited and the case is resolved.";
            }
            appendNote(c, officer, "Manual retry failed: " + result.message());
            c.setStatus(CaseStatus.IN_REVIEW);
            c.setAssignedTo(officer.getUsername());
            return "Manual retry failed again (" + result.message() + "). Consider reversing the payout.";
        }
        if ("REVERSE".equals(action)) {
            reverse(w, officer.getUsername(), "Reversed after escalation " + c.getCaseNo() + ": " + note.trim());
            close(c, officer, "Reversed and refunded to wallet", note);
            return "Payout reversed. RM " + w.getAmount() + " was refunded to the customer's wallet. Case resolved.";
        }
        throw new BusinessException("Choose a resolution: retry or reverse.");
    }

    private void close(EscalationCase c, User officer, String resolution, String note) {
        appendNote(c, officer, note.trim());
        c.setStatus(CaseStatus.RESOLVED);
        c.setResolution(resolution);
        c.setResolvedBy(officer.getUsername());
        c.setResolvedAt(LocalDateTime.now());
        if (c.getAssignedTo() == null) {
            c.setAssignedTo(officer.getUsername());
        }
        auditService.info(officer.getUsername(), "CASE_RESOLVED", AuditService.MONITORING, c.getCaseNo() + ": " + resolution);
        notificationService.notify(c.getWithdrawal().getUser(), "Withdrawal review completed",
                c.getWithdrawal().getRefNo() + ": " + resolution + ".");
    }

    private void appendNote(EscalationCase c, User officer, String text) {
        String line = "[" + LocalDateTime.now().format(NOTE_TIME) + " " + officer.getUsername() + "] " + text;
        String notes = c.getOfficerNotes() == null ? line : c.getOfficerNotes() + "\n" + line;
        c.setOfficerNotes(notes.length() > 2000 ? notes.substring(notes.length() - 2000) : notes);
    }

    private void requireActive(EscalationCase c) {
        if (c.getStatus() == CaseStatus.RESOLVED) {
            throw new BusinessException(c.getCaseNo() + " is already resolved.");
        }
    }

    private boolean hasActiveCase(WithdrawalRequest w) {
        return caseRepository.existsByWithdrawalAndStatusIn(w, ACTIVE);
    }

    // ---------------------------------------------------------------- reversal

    @Transactional
    public void manualReverse(Long id, User officer) {
        WithdrawalRequest w = verificationService.get(id);
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            throw new BusinessException("Only failed payouts can be reversed.");
        }
        reverse(w, officer.getUsername(), "Reversed manually by officer");
        for (EscalationCase c : caseRepository.findByStatusInOrderByEscalatedAtDesc(ACTIVE)) {
            if (c.getWithdrawal().getId().equals(w.getId())) {
                close(c, officer, "Reversed and refunded to wallet", "Reversed from the Failed Payouts page");
            }
        }
    }

    private void reverse(WithdrawalRequest w, String actor, String reason) {
        w.setStatus(WithdrawalStatus.REVERSED);
        w.setFailureReason(reason);
        walletCreditService.credit(w.getUser(), w.getAmount(), "REFUND",
                "Refund for failed withdrawal " + w.getRefNo(), w.getRefNo() + "-REV", actor);
        auditService.critical(actor, "PAYOUT_REVERSED", AuditService.MONITORING, w.getRefNo() + ": " + reason);
        notificationService.notify(w.getUser(), "Withdrawal reversed",
                w.getRefNo() + " could not be sent to your bank. RM " + w.getAmount() + " has been returned to your wallet.");
        notificationService.notifyRole(Role.ADMIN, "Payout reversed", w.getRefNo() + ": " + reason);
    }
}
