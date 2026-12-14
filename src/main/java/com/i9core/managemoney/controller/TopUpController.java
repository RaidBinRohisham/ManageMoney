package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CsvUtil;
import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.TopUpStatus;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.BankAccountService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.OtpService;
import com.i9core.managemoney.service.TopUpService;
import com.i9core.managemoney.service.WalletService;
import jakarta.servlet.http.HttpSession;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** M7 UC017 Credit eMoney Wallet: customer tops up the wallet from a registered bank account. */
@Controller
@RequestMapping("/topup")
public class TopUpController {

    private static final String OTP_PURPOSE = "topup";
    private static final String PENDING_ACCOUNT = "TOPUP_ACCOUNT";
    private static final String PENDING_AMOUNT = "TOPUP_AMOUNT";
    private static final String OTP_ATTEMPTS = "TOPUP_OTP_ATTEMPTS";
    private static final int MAX_OTP_ATTEMPTS = 3;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TopUpService topUpService;
    private final BankAccountService bankAccountService;
    private final WalletService walletService;
    private final OtpService otpService;
    private final AuditService auditService;

    public TopUpController(TopUpService topUpService, BankAccountService bankAccountService, WalletService walletService,
                           OtpService otpService, AuditService auditService) {
        this.topUpService = topUpService;
        this.bankAccountService = bankAccountService;
        this.walletService = walletService;
        this.otpService = otpService;
        this.auditService = auditService;
    }

    // ---------------------------------------------------------------- create (form -> OTP -> submit)

    @GetMapping("/new")
    public String form(@CurrentUser User user, Model model) {
        model.addAttribute("accounts", bankAccountService.list(user));
        model.addAttribute("wallet", walletService.getWallet(user));
        model.addAttribute("minAmount", topUpService.getMinAmount());
        model.addAttribute("dailyLimit", topUpService.getDailyLimit());
        model.addAttribute("remaining", topUpService.remainingToday(user));
        return "topup/form";
    }

    @PostMapping("/request")
    public String request(@CurrentUser User user, @RequestParam(required = false) Long bankAccountId,
                          @RequestParam(required = false) BigDecimal amount, HttpSession session, RedirectAttributes ra) {
        try {
            BigDecimal value = topUpService.validate(user, bankAccountId, amount);
            session.setAttribute(PENDING_ACCOUNT, bankAccountId);
            session.setAttribute(PENDING_AMOUNT, value);
            session.setAttribute(OTP_ATTEMPTS, 0);
            otpService.generate(session, OTP_PURPOSE);
            return "redirect:/topup/confirm";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/topup/new";
        }
    }

    @GetMapping("/confirm")
    public String confirmPage(@CurrentUser User user, HttpSession session, Model model) {
        Long accountId = (Long) session.getAttribute(PENDING_ACCOUNT);
        BigDecimal amount = (BigDecimal) session.getAttribute(PENDING_AMOUNT);
        if (accountId == null || amount == null) {
            return "redirect:/topup/new";
        }
        model.addAttribute("account", bankAccountService.getOwned(user, accountId));
        model.addAttribute("amount", amount);
        model.addAttribute("simulatedOtp", otpService.current(session, OTP_PURPOSE));
        return "topup/confirm";
    }

    @PostMapping("/confirm")
    public String confirm(@CurrentUser User user, @RequestParam(required = false) String otp, HttpSession session,
                          RedirectAttributes ra) {
        Long accountId = (Long) session.getAttribute(PENDING_ACCOUNT);
        BigDecimal amount = (BigDecimal) session.getAttribute(PENDING_AMOUNT);
        if (accountId == null || amount == null) {
            return "redirect:/topup/new";
        }
        if (!otpService.verify(session, OTP_PURPOSE, otp)) {
            Integer previous = (Integer) session.getAttribute(OTP_ATTEMPTS);
            int attempts = (previous == null ? 0 : previous) + 1;
            session.setAttribute(OTP_ATTEMPTS, attempts);
            auditService.warn(user.getUsername(), "TOPUP_OTP_FAILED", AuditService.WALLET,
                    "Invalid top-up OTP (attempt " + attempts + ")");
            if (attempts >= MAX_OTP_ATTEMPTS) {
                clear(session);
                ra.addFlashAttribute("error", "Top-up cancelled after " + MAX_OTP_ATTEMPTS + " wrong OTP attempts.");
                return "redirect:/topup";
            }
            ra.addFlashAttribute("error", "Wrong OTP. Attempts left: " + (MAX_OTP_ATTEMPTS - attempts));
            return "redirect:/topup/confirm";
        }
        try {
            TopUpRequest t = topUpService.submit(user, accountId, amount);
            clear(session);
            switch (t.getStatus()) {
                case SUCCESSFUL -> ra.addFlashAttribute("success", "RM " + t.getAmount() + " was added to your eMoney wallet.");
                case FAILED -> ra.addFlashAttribute("error", "The bank could not process " + t.getRefNo() + " yet ("
                        + t.getFailureReason() + "). It will be retried automatically.");
                default -> ra.addFlashAttribute("error", t.getRefNo() + " failed: " + t.getFailureReason());
            }
            return "redirect:/topup/" + t.getId();
        } catch (BusinessException e) {
            clear(session);
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/topup/new";
        }
    }

    @PostMapping("/abort")
    public String abort(HttpSession session) {
        clear(session);
        return "redirect:/topup";
    }

    // ---------------------------------------------------------------- read (history = reporting)

    @GetMapping
    public String list(@CurrentUser User user, @RequestParam(required = false) String status,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                       Model model) {
        TopUpService.Range range = TopUpService.Range.of(from, to);
        TopUpStatus st = TopUpService.parseStatus(status);
        List<TopUpRequest> list = topUpService.search(user, st, range.from(), range.to());
        model.addAttribute("topups", list);
        model.addAttribute("summary", topUpService.summarize(list));
        model.addAttribute("statuses", TopUpStatus.values());
        model.addAttribute("status", st == null ? "" : st.name());
        model.addAttribute("from", range.from());
        model.addAttribute("to", range.to());
        model.addAttribute("maxRetries", topUpService.getMaxRetries());
        return "topup/list";
    }

    @GetMapping("/export.csv")
    public ResponseEntity<byte[]> export(@CurrentUser User user, @RequestParam(required = false) String status,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        TopUpService.Range range = TopUpService.Range.of(from, to);
        List<TopUpRequest> list = topUpService.search(user, TopUpService.parseStatus(status), range.from(), range.to());
        StringBuilder csv = new StringBuilder("Reference,Requested,Bank,Account,Amount (RM),Status,Retries,Failure reason,Wallet transaction,Completed\n");
        for (TopUpRequest t : list) {
            csv.append(String.join(",", List.of(
                    CsvUtil.cell(t.getRefNo()), CsvUtil.cell(t.getRequestedAt() == null ? "" : t.getRequestedAt().format(TS)),
                    CsvUtil.cell(t.getBankAccount().getBankName()), CsvUtil.cell(BankAccountService.mask(t.getBankAccount().getAccountNo())),
                    t.getAmount().toPlainString(), t.getStatus().name(), String.valueOf(t.getRetryCount()),
                    CsvUtil.cell(t.getFailureReason()), CsvUtil.cell(t.getWalletTxnRef()),
                    CsvUtil.cell(t.getCompletedAt() == null ? "" : t.getCompletedAt().format(TS))))).append('\n');
        }
        return CsvUtil.download("my-topups_" + range.from() + "_to_" + range.to() + ".csv", csv);
    }

    @GetMapping("/{id}")
    public String detail(@CurrentUser User user, @PathVariable Long id, Model model) {
        model.addAttribute("t", topUpService.getForUser(user, id));
        model.addAttribute("wallet", walletService.getWallet(user));
        model.addAttribute("maxRetries", topUpService.getMaxRetries());
        return "topup/detail";
    }

    // ---------------------------------------------------------------- update / cancel

    @PostMapping("/{id}/retry")
    public String retry(@CurrentUser User user, @PathVariable Long id, RedirectAttributes ra) {
        try {
            String msg = topUpService.retryByCustomer(user, id);
            ra.addFlashAttribute(msg.startsWith("Retry successful") ? "success" : "error", msg);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/topup/" + id;
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@CurrentUser User user, @PathVariable Long id, RedirectAttributes ra) {
        try {
            topUpService.cancel(user, id);
            ra.addFlashAttribute("success", "Top-up cancelled. No money was taken from your bank account.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/topup/" + id;
    }

    private void clear(HttpSession session) {
        session.removeAttribute(PENDING_ACCOUNT);
        session.removeAttribute(PENDING_AMOUNT);
        session.removeAttribute(OTP_ATTEMPTS);
    }
}
