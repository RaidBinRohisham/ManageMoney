package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Discrepancy;
import com.i9core.managemoney.model.DiscrepancyStatus;
import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.ReconStatus;
import com.i9core.managemoney.model.TxnType;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.DiscrepancyRepository;
import com.i9core.managemoney.repository.PayoutRecordRepository;
import com.i9core.managemoney.repository.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class ReconciliationService {

    private final PayoutRecordRepository payoutRecordRepository;
    private final WalletTransactionRepository transactionRepository;
    private final DiscrepancyRepository discrepancyRepository;
    private final AuditService auditService;

    public ReconciliationService(PayoutRecordRepository payoutRecordRepository, WalletTransactionRepository transactionRepository,
                                 DiscrepancyRepository discrepancyRepository, AuditService auditService) {
        this.payoutRecordRepository = payoutRecordRepository;
        this.transactionRepository = transactionRepository;
        this.discrepancyRepository = discrepancyRepository;
        this.auditService = auditService;
    }

    public List<PayoutRecord> payoutRecords(String status) {
        if (status == null || status.isBlank()) {
            return payoutRecordRepository.findAllByOrderByPayoutDateDesc();
        }
        return payoutRecordRepository.findByReconStatusOrderByPayoutDateDesc(ReconStatus.valueOf(status));
    }

    public Optional<WalletTransaction> matchingTransaction(PayoutRecord record) {
        return transactionRepository.findFirstBySourceRefAndType(record.getPayoutRef(), TxnType.CREDIT);
    }

    @Transactional
    public RunResult runMatching(String officer) {
        int matched = 0;
        int newIssues = 0;
        int checked = 0;
        for (PayoutRecord record : payoutRecordRepository.findByReconStatusOrderByPayoutDateDesc(ReconStatus.UNRECONCILED)) {
            checked++;
            Optional<WalletTransaction> txn = matchingTransaction(record);
            if (txn.isPresent() && txn.get().getAmount().compareTo(record.getAmount()) == 0) {
                record.setReconStatus(ReconStatus.MATCHED);
                record.setReconciledAt(LocalDateTime.now());
                matched++;
                continue;
            }
            record.setReconStatus(ReconStatus.DISCREPANCY);
            record.setReconciledAt(LocalDateTime.now());
            if (!discrepancyRepository.existsByPayoutRecordAndStatus(record, DiscrepancyStatus.OPEN)) {
                Discrepancy d = new Discrepancy();
                d.setPayoutRecord(record);
                d.setExpectedAmount(record.getAmount());
                d.setActualAmount(txn.map(WalletTransaction::getAmount).orElse(BigDecimal.ZERO));
                d.setIssueType(txn.isPresent() ? "AMOUNT_MISMATCH" : "MISSING_WALLET_CREDIT");
                d.setStatus(DiscrepancyStatus.OPEN);
                d.setDetectedAt(LocalDateTime.now());
                discrepancyRepository.save(d);
                newIssues++;
            }
        }
        auditService.info(officer, "RECONCILIATION_RUN", AuditService.RECON,
                "Checked " + checked + ", matched " + matched + ", new discrepancies " + newIssues);
        return new RunResult(checked, matched, newIssues);
    }

    public List<Discrepancy> discrepancies(String status) {
        if (status == null || status.isBlank()) {
            return discrepancyRepository.findAllByOrderByDetectedAtDesc();
        }
        return discrepancyRepository.findByStatusOrderByDetectedAtDesc(DiscrepancyStatus.valueOf(status));
    }

    public Discrepancy getDiscrepancy(Long id) {
        return discrepancyRepository.findById(id).orElseThrow(() -> new BusinessException("Discrepancy not found."));
    }

    @Transactional
    public void resolve(Long id, String officer, String note) {
        Discrepancy d = getDiscrepancy(id);
        if (d.getStatus() == DiscrepancyStatus.RESOLVED) {
            throw new BusinessException("This discrepancy is already resolved.");
        }
        if (note == null || note.trim().length() < 5) {
            throw new BusinessException("Please write a resolution note (at least 5 characters).");
        }
        d.setStatus(DiscrepancyStatus.RESOLVED);
        d.setResolvedBy(officer);
        d.setResolvedAt(LocalDateTime.now());
        d.setResolutionNote(note.trim());
        PayoutRecord record = d.getPayoutRecord();
        record.setReconStatus(ReconStatus.MATCHED);
        record.setReconciledAt(LocalDateTime.now());
        auditService.info(officer, "DISCREPANCY_RESOLVED", AuditService.RECON,
                record.getPayoutRef() + " (" + d.getIssueType() + "): " + note.trim());
    }

    public Report report() {
        List<PayoutRecord> all = payoutRecordRepository.findAll();
        BigDecimal total = all.stream().map(PayoutRecord::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal matchedAmount = all.stream().filter(p -> p.getReconStatus() == ReconStatus.MATCHED)
                .map(PayoutRecord::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal openVariance = discrepancyRepository.findByStatusOrderByDetectedAtDesc(DiscrepancyStatus.OPEN).stream()
                .map(d -> d.getExpectedAmount().subtract(d.getActualAmount()).abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long matched = payoutRecordRepository.countByReconStatus(ReconStatus.MATCHED);
        double rate = all.isEmpty() ? 0 : matched * 100.0 / all.size();
        return new Report(all.size(), matched, payoutRecordRepository.countByReconStatus(ReconStatus.UNRECONCILED),
                payoutRecordRepository.countByReconStatus(ReconStatus.DISCREPANCY),
                discrepancyRepository.countByStatus(DiscrepancyStatus.OPEN),
                discrepancyRepository.countByStatus(DiscrepancyStatus.RESOLVED),
                total, matchedAmount, openVariance, Math.round(rate * 10) / 10.0, LocalDateTime.now());
    }

    public record RunResult(int checked, int matched, int newIssues) {
    }

    public record Report(long totalRecords, long matched, long unreconciled, long discrepancy, long openIssues,
                         long resolvedIssues, BigDecimal totalAmount, BigDecimal matchedAmount, BigDecimal openVariance,
                         double matchRate, LocalDateTime generatedAt) {
    }
}
