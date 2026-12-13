package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.ClaimStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.AuthService;
import com.i9core.managemoney.service.ClaimService;
import com.i9core.managemoney.service.ReconciliationService;
import com.i9core.managemoney.service.WalletService;
import com.i9core.managemoney.service.WithdrawalService;
import com.i9core.managemoney.service.WithdrawalVerificationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardController {

    private final WalletService walletService;
    private final ClaimService claimService;
    private final WithdrawalService withdrawalService;
    private final WithdrawalVerificationService verificationService;
    private final ReconciliationService reconciliationService;
    private final AuditService auditService;
    private final AuthService authService;

    public DashboardController(WalletService walletService, ClaimService claimService, WithdrawalService withdrawalService,
                               WithdrawalVerificationService verificationService, ReconciliationService reconciliationService,
                               AuditService auditService, AuthService authService) {
        this.walletService = walletService;
        this.claimService = claimService;
        this.withdrawalService = withdrawalService;
        this.verificationService = verificationService;
        this.reconciliationService = reconciliationService;
        this.auditService = auditService;
        this.authService = authService;
    }

    @GetMapping("/dashboard")
    public String dashboard(@CurrentUser User user, Model model) {
        if (user.getRole() == Role.CUSTOMER) {
            model.addAttribute("wallet", walletService.getWallet(user));
            model.addAttribute("recent", walletService.recent(user, 5));
            model.addAttribute("claims", claimService.myClaims(user).stream().limit(5).toList());
            model.addAttribute("withdrawals", withdrawalService.myWithdrawals(user).stream().limit(5).toList());
            model.addAttribute("remainingLimit", withdrawalService.remainingToday(user));
            return "dashboard/customer";
        }
        model.addAttribute("pendingClaims", claimService.count(ClaimStatus.SUBMITTED));
        model.addAttribute("flaggedClaims", claimService.count(ClaimStatus.FLAGGED));
        model.addAttribute("pendingWithdrawals", verificationService.count(WithdrawalStatus.PENDING));
        model.addAttribute("approvedWithdrawals", verificationService.count(WithdrawalStatus.APPROVED));
        model.addAttribute("failedPayouts", verificationService.count(WithdrawalStatus.FAILED));
        model.addAttribute("recon", reconciliationService.report());
        model.addAttribute("latestLogs", auditService.latest());
        model.addAttribute("criticalCount", auditService.count(Severity.CRITICAL));
        model.addAttribute("warningCount", auditService.count(Severity.WARNING));
        if (user.getRole() == Role.ADMIN) {
            model.addAttribute("userCount", authService.allUsers().size());
            model.addAttribute("lockedCount", authService.allUsers().stream()
                    .filter(u -> u.getStatus() == AccountStatus.LOCKED).count());
        }
        return "dashboard/staff";
    }

    @GetMapping("/modules")
    public String modules() {
        return "dashboard/modules";
    }
}
