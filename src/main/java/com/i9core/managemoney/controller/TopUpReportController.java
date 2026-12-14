package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CsvUtil;
import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.TopUpStatus;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.BankAccountService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.TopUpService;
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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

/** M7 UC017 reporting for finance officers: all wallet top-ups, filters, CSV export, manual retry. */
@Controller
@RequestMapping("/officer/topups")
public class TopUpReportController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TopUpService topUpService;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public TopUpReportController(TopUpService topUpService, UserRepository userRepository, AuditService auditService) {
        this.topUpService = topUpService;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @GetMapping
    public String report(@RequestParam(required = false) String customer, @RequestParam(required = false) String status,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         Model model) {
        TopUpService.Range range = TopUpService.Range.of(from, to);
        TopUpStatus st = TopUpService.parseStatus(status);
        List<TopUpRequest> list = find(customer, st, range);
        model.addAttribute("topups", list);
        model.addAttribute("summary", topUpService.summarize(list));
        model.addAttribute("statuses", TopUpStatus.values());
        model.addAttribute("customer", customer == null ? "" : customer.trim());
        model.addAttribute("status", st == null ? "" : st.name());
        model.addAttribute("from", range.from());
        model.addAttribute("to", range.to());
        model.addAttribute("maxRetries", topUpService.getMaxRetries());
        return "monitoring/topups";
    }

    @GetMapping("/export.csv")
    public ResponseEntity<byte[]> export(@CurrentUser User officer, @RequestParam(required = false) String customer,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        TopUpService.Range range = TopUpService.Range.of(from, to);
        List<TopUpRequest> list = find(customer, TopUpService.parseStatus(status), range);
        StringBuilder csv = new StringBuilder("Reference,Customer,Full name,Requested,Bank,Account,Amount (RM),Status,Retries,Failure reason,Wallet transaction,Completed\n");
        for (TopUpRequest t : list) {
            csv.append(String.join(",", List.of(
                    CsvUtil.cell(t.getRefNo()), CsvUtil.cell(t.getUser().getUsername()), CsvUtil.cell(t.getUser().getFullName()),
                    CsvUtil.cell(t.getRequestedAt() == null ? "" : t.getRequestedAt().format(TS)),
                    CsvUtil.cell(t.getBankAccount().getBankName()), CsvUtil.cell(BankAccountService.mask(t.getBankAccount().getAccountNo())),
                    t.getAmount().toPlainString(), t.getStatus().name(), String.valueOf(t.getRetryCount()),
                    CsvUtil.cell(t.getFailureReason()), CsvUtil.cell(t.getWalletTxnRef()),
                    CsvUtil.cell(t.getCompletedAt() == null ? "" : t.getCompletedAt().format(TS))))).append('\n');
        }
        TopUpService.Summary s = topUpService.summarize(list);
        csv.append("\nRequests,").append(s.count()).append('\n')
                .append("Successful,").append(s.successful()).append('\n')
                .append("Waiting for retry,").append(s.failed()).append('\n')
                .append("Permanently failed,").append(s.permanentlyFailed()).append('\n')
                .append("Total credited (RM),").append(s.totalCredited().toPlainString()).append('\n')
                .append("Success rate (%),").append(s.successRate()).append('\n');
        auditService.info(officer.getUsername(), "TOPUP_REPORT_EXPORTED", AuditService.MONITORING,
                "Top-up report CSV exported for " + range.from() + " to " + range.to());
        return CsvUtil.download("topup-report_" + range.from() + "_to_" + range.to() + ".csv", csv);
    }

    @PostMapping("/{id}/retry")
    public String retry(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            String msg = topUpService.retry(id, officer.getUsername());
            ra.addFlashAttribute(msg.startsWith("Retry successful") ? "success" : "error", msg);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/topups";
    }

    /** Unknown customer username -> empty result instead of "all customers". */
    private List<TopUpRequest> find(String customer, TopUpStatus status, TopUpService.Range range) {
        User user = null;
        if (customer != null && !customer.isBlank()) {
            user = userRepository.findByUsername(customer.trim()).orElse(null);
            if (user == null) {
                return Collections.emptyList();
            }
        }
        return topUpService.search(user, status, range.from(), range.to());
    }
}
