package com.i9core.managemoney.config;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.Claim;
import com.i9core.managemoney.model.ClaimType;
import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.ReconStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.repository.ClaimRepository;
import com.i9core.managemoney.repository.PayoutRecordRepository;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.repository.WalletTransactionRepository;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import com.i9core.managemoney.service.AuthService;
import com.i9core.managemoney.service.BankAccountService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.DuplicatePayoutService;
import com.i9core.managemoney.service.FailureHandlingService;
import com.i9core.managemoney.service.NotificationService;
import com.i9core.managemoney.service.TopUpService;
import com.i9core.managemoney.service.ClaimService;
import com.i9core.managemoney.service.UserAccessService;
import com.i9core.managemoney.service.WalletCreditService;
import com.i9core.managemoney.service.WithdrawalService;
import com.i9core.managemoney.service.WithdrawalVerificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final UserAccessService userAccessService;
    private final AuthService authService;
    private final ClaimService claimService;
    private final ClaimRepository claimRepository;
    private final BankAccountService bankAccountService;
    private final WithdrawalService withdrawalService;
    private final WithdrawalVerificationService verificationService;
    private final WithdrawalRequestRepository withdrawalRepository;
    private final WalletCreditService walletCreditService;
    private final WalletTransactionRepository transactionRepository;
    private final PayoutRecordRepository payoutRecordRepository;
    private final NotificationService notificationService;
    private final FailureHandlingService failureHandlingService;
    private final DuplicatePayoutService duplicatePayoutService;
    private final TopUpService topUpService;

    public DataSeeder(UserRepository userRepository, UserAccessService userAccessService, AuthService authService,
                      ClaimService claimService, ClaimRepository claimRepository, BankAccountService bankAccountService,
                      WithdrawalService withdrawalService, WithdrawalVerificationService verificationService,
                      WithdrawalRequestRepository withdrawalRepository, WalletCreditService walletCreditService,
                      WalletTransactionRepository transactionRepository, PayoutRecordRepository payoutRecordRepository,
                      NotificationService notificationService, FailureHandlingService failureHandlingService,
                      DuplicatePayoutService duplicatePayoutService, TopUpService topUpService) {
        this.topUpService = topUpService;
        this.notificationService = notificationService;
        this.failureHandlingService = failureHandlingService;
        this.duplicatePayoutService = duplicatePayoutService;
        this.userRepository = userRepository;
        this.userAccessService = userAccessService;
        this.authService = authService;
        this.claimService = claimService;
        this.claimRepository = claimRepository;
        this.bankAccountService = bankAccountService;
        this.withdrawalService = withdrawalService;
        this.verificationService = verificationService;
        this.withdrawalRepository = withdrawalRepository;
        this.walletCreditService = walletCreditService;
        this.transactionRepository = transactionRepository;
        this.payoutRecordRepository = payoutRecordRepository;
    }

    @Override
    public void run(String... args) {
        if (userRepository.count() > 0) {
            return;
        }
        userAccessService.createUser("admin", "Admin@123", "Nur Aisyah Kamal", "admin@etiqa-demo.my", "0123000001", Role.ADMIN);
        // M8 UC021: second administrator acting as the compliance auditor (nobody may review their own action)
        userAccessService.createUser("auditor", "Auditor@123", "Rosli Hamzah", "rosli@etiqa-demo.my", "0123000004", Role.ADMIN);
        User officer = userAccessService.createUser("officer", "Officer@123", "Farid Hakimi", "farid@etiqa-demo.my", "0123000002", Role.OFFICER);
        userAccessService.createUser("officer2", "Officer@123", "Lim Mei Ling", "meiling@etiqa-demo.my", "0123000003", Role.OFFICER);
        User ali = customer("ali", "Ali bin Ahmad", "ali@mail.com", "0191234567");
        User siti = customer("siti", "Siti Nurhaliza binti Omar", "siti@mail.com", "0179876543");
        customer("chong", "Chong Wei Ming", "chong@mail.com", "0162223333");
        // M8 UC020: Siti gets SMS too. Her number ends in 3, so the first SMS fails and the retry succeeds.
        notificationService.savePreferences(siti, true, true, true, true, true);

        Claim c1 = claimService.submit(ali, "ETQ20250011", ClaimType.CLAIM, new BigDecimal("3200.00"), "Hospitalisation claim for dengue treatment at Hospital Sultanah Aminah.");
        Claim c2 = claimService.submit(ali, "ETQ20250012", ClaimType.CASHBACK, new BigDecimal("150.00"), "No-claim cashback for motor policy renewal 2026.");
        Claim c3 = claimService.submit(siti, "TKF30001234", ClaimType.SURPLUS_SHARING, new BigDecimal("820.00"), "Annual takaful surplus sharing distribution.");
        claimService.approve(c1.getId(), officer, "Documents verified with hospital bill.");
        claimService.approve(c2.getId(), officer, null);
        claimService.approve(c3.getId(), officer, null);
        claimService.submit(ali, "ETQ20240099", ClaimType.SURRENDER, new BigDecimal("12500.00"), "Surrender of endowment policy before maturity.");
        claimService.submit(siti, "TKF30001234", ClaimType.CLAIM, new BigDecimal("68000.00"), "Critical illness claim, diagnosis report attached.");
        shiftClaim(c1, 12);
        shiftClaim(c2, 9);
        shiftClaim(c3, 6);

        BankAccount aliMaybank = bankAccountService.add(ali, "Maybank", "114012345678", "Ali bin Ahmad");
        BankAccount aliCimb = bankAccountService.add(ali, "CIMB Bank", "7012345670", "Ali bin Ahmad");
        BankAccount sitiPublic = bankAccountService.add(siti, "Public Bank", "3123456700", "Siti Nurhaliza binti Omar");
        BankAccount sitiRhb = bankAccountService.add(siti, "RHB Bank", "21234567891", "Siti Nurhaliza binti Omar");

        WithdrawalRequest w1 = withdrawalService.submit(ali, aliMaybank.getId(), new BigDecimal("500.00"));
        verificationService.approve(w1.getId(), officer, "Verified");
        verificationService.processPayout(w1.getId(), officer);
        WithdrawalRequest w2 = withdrawalService.submit(ali, aliCimb.getId(), new BigDecimal("300.00"));
        verificationService.approve(w2.getId(), officer, null);
        verificationService.processPayout(w2.getId(), officer);
        WithdrawalRequest w3 = withdrawalService.submit(siti, sitiPublic.getId(), new BigDecimal("200.00"));
        verificationService.approve(w3.getId(), officer, null);
        verificationService.processPayout(w3.getId(), officer);
        WithdrawalRequest w4 = withdrawalService.submit(siti, sitiRhb.getId(), new BigDecimal("100.00"));
        verificationService.approve(w4.getId(), officer, null);
        withdrawalService.submit(ali, aliMaybank.getId(), new BigDecimal("250.00"));
        shiftWithdrawal(w1, 4);

        // M8 UC019: a payout to an account ending in 00 always fails. Retried 3 times, then escalated.
        WithdrawalRequest w5 = withdrawalService.submit(siti, sitiPublic.getId(), new BigDecimal("150.00"));
        verificationService.approve(w5.getId(), officer, "Verified");
        verificationService.processPayout(w5.getId(), officer);
        for (int i = 0; i < FailureHandlingService.MAX_RETRIES; i++) {
            failureHandlingService.retry(w5.getId(), "SCHEDULER");
        }

        PayoutRecord missing = payoutRecord("PO-251201-700001", ali, ClaimType.CASHBACK, "450.00", 3);
        PayoutRecord mismatch = payoutRecord("PO-251203-700002", siti, ClaimType.SURPLUS_SHARING, "1500.00", 2);
        walletCreditService.credit(siti, new BigDecimal("1050.00"), "CLAIM_PAYOUT", "Surplus sharing payout (batch file)",
                mismatch.getPayoutRef(), "BATCH_JOB");
        log.info("Seeded {} with missing credit and {} with amount mismatch", missing.getPayoutRef(), mismatch.getPayoutRef());

        // M8 MC004: same amount as Siti's RM 1,050 batch credit above, different reference -> held for a second officer.
        BigDecimal surplus = new BigDecimal("1050.00");
        duplicatePayoutService.findPotentialDuplicate(siti, surplus, "PO-ADJ-001050").ifPresent(match ->
                duplicatePayoutService.hold(siti, surplus, "PO-ADJ-001050", "Surplus sharing adjustment (manual)", match, officer));

        // M7 UC017: Ali tops up from Maybank (succeeds). Siti tops up from the Public Bank account ending in 00,
        // which has insufficient funds, so it stays FAILED for the scheduler / "Run scheduler now" demo.
        seedTopUp(ali, aliMaybank, "200.00");
        seedTopUp(siti, sitiPublic, "120.00");

        for (int i = 0; i < 3; i++) {
            try {
                authService.authenticate("chong", "wrong-password");
            } catch (BusinessException ignored) {
            }
        }
        log.info("Demo data ready. Login: admin/Admin@123, officer/Officer@123, ali/Customer@123, siti/Customer@123");
    }

    private void seedTopUp(User user, BankAccount account, String amount) {
        try {
            topUpService.submit(user, account.getId(), new BigDecimal(amount));
        } catch (BusinessException e) {
            log.warn("Demo top-up for {} skipped: {}", user.getUsername(), e.getMessage());
        }
    }

    private User customer(String username, String name, String email, String phone) {
        User u = userAccessService.createUser(username, "Customer@123", name, email, phone, Role.CUSTOMER);
        u.setCreatedAt(LocalDateTime.now().minusDays(90));
        return userRepository.save(u);
    }

    private void shiftClaim(Claim claim, int days) {
        Claim c = claimRepository.findById(claim.getId()).orElseThrow();
        c.setSubmittedAt(c.getSubmittedAt().minusDays(days));
        if (c.getReviewedAt() != null) {
            c.setReviewedAt(c.getReviewedAt().minusDays(days - 1));
        }
        claimRepository.save(c);
        payoutRecordRepository.findAll().stream()
                .filter(p -> p.getClaim() != null && p.getClaim().getId().equals(c.getId()))
                .forEach(p -> {
                    p.setPayoutDate(p.getPayoutDate().minusDays(days - 1));
                    payoutRecordRepository.save(p);
                    transactionRepository.findFirstBySourceRefAndType(p.getPayoutRef(), com.i9core.managemoney.model.TxnType.CREDIT).ifPresent(t -> {
                        t.setCreatedAt(t.getCreatedAt().minusDays(days - 1));
                        transactionRepository.save(t);
                    });
                });
    }

    private void shiftWithdrawal(WithdrawalRequest request, int days) {
        WithdrawalRequest w = withdrawalRepository.findById(request.getId()).orElseThrow();
        w.setRequestedAt(w.getRequestedAt().minusDays(days));
        w.setReviewedAt(w.getReviewedAt().minusDays(days));
        w.setProcessedAt(w.getProcessedAt().minusDays(days));
        withdrawalRepository.save(w);
        transactionRepository.findFirstBySourceRefAndType(w.getRefNo(), com.i9core.managemoney.model.TxnType.DEBIT).ifPresent(t -> {
            t.setCreatedAt(t.getCreatedAt().minusDays(days));
            transactionRepository.save(t);
        });
    }

    private PayoutRecord payoutRecord(String ref, User customer, ClaimType type, String amount, int daysAgo) {
        PayoutRecord p = new PayoutRecord();
        p.setPayoutRef(ref);
        p.setCustomer(customer);
        p.setPayoutType(type);
        p.setAmount(new BigDecimal(amount));
        p.setPayoutDate(LocalDateTime.now().minusDays(daysAgo));
        p.setReconStatus(ReconStatus.UNRECONCILED);
        return payoutRecordRepository.save(p);
    }
}
