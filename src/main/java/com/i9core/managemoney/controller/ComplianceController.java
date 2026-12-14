package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CsvUtil;
import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.ComplianceReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** M8 UC021 audit trail, auditor review, CSV export and the compliance report. */
@Controller
public class ComplianceController {

    private static final int PAGE_LIMIT = 500;
    private static final int EXPORT_LIMIT = 10000;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AuditService auditService;
    private final ComplianceReportService reportService;

    public ComplianceController(AuditService auditService, ComplianceReportService reportService) {
        this.auditService = auditService;
        this.reportService = reportService;
    }

    // ---------------------------------------------------------------- audit trail (officer / admin)

    @GetMapping("/officer/audit")
    public String audit(@RequestParam(required = false) String module,
                        @RequestParam(required = false) String severity,
                        @RequestParam(required = false) String actor,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(defaultValue = "false") boolean flagged,
                        Model model) {
        AuditService.Filter f = AuditService.Filter.of(module, severity, actor, from, to, flagged);
        List<AuditLog> logs = auditService.search(f, PAGE_LIMIT);
        model.addAttribute("logs", logs);
        model.addAttribute("f", f);
        model.addAttribute("limit", PAGE_LIMIT);
        model.addAttribute("modules", AuditService.MODULES);
        model.addAttribute("severities", Severity.values());
        model.addAttribute("pendingReview", auditService.pendingReviewCount());
        return "monitoring/audit";
    }

    @GetMapping("/officer/audit/export.csv")
    public ResponseEntity<byte[]> exportAudit(@CurrentUser User user,
                                              @RequestParam(required = false) String module,
                                              @RequestParam(required = false) String severity,
                                              @RequestParam(required = false) String actor,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(defaultValue = "false") boolean flagged) {
        AuditService.Filter f = AuditService.Filter.of(module, severity, actor, from, to, flagged);
        StringBuilder csv = new StringBuilder("Timestamp,Actor,Action,Module,Severity,Entity,Entity ID,Related to,Old value,New value,Details,Flagged,Reviewed by,Review note\n");
        for (AuditLog l : auditService.search(f, EXPORT_LIMIT)) {
            csv.append(String.join(",", List.of(
                    cell(l.getTimestamp() == null ? "" : l.getTimestamp().format(TS)), cell(l.getActor()), cell(l.getAction()),
                    cell(l.getModule()), cell(String.valueOf(l.getSeverity())), cell(l.getEntityType()), cell(l.getEntityId()),
                    cell(l.getRelatedTo()), cell(l.getOldValue()), cell(l.getNewValue()), cell(l.getDetails()),
                    l.isFlagged() ? "YES" : "NO", cell(l.getReviewedBy()), cell(l.getReviewNote())))).append('\n');
        }
        auditService.info(user.getUsername(), "AUDIT_EXPORTED", AuditService.MONITORING,
                "Audit CSV exported for " + f.from() + " to " + f.to());
        return csv("audit-log_" + f.from() + "_to_" + f.to() + ".csv", csv);
    }

    // ---------------------------------------------------------------- compliance report

    @GetMapping("/officer/compliance-report")
    public String report(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         Model model) {
        model.addAttribute("report", reportService.build(from, to));
        model.addAttribute("columns", ComplianceReportService.DAILY_COLUMNS);
        return "monitoring/compliance-report";
    }

    @GetMapping("/officer/compliance-report/export.csv")
    public ResponseEntity<byte[]> exportReport(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ComplianceReportService.Report r = reportService.build(from, to);
        StringBuilder csv = new StringBuilder("Date");
        ComplianceReportService.DAILY_COLUMNS.values().forEach(t -> csv.append(',').append(cell(t)));
        csv.append('\n');
        for (ComplianceReportService.DayRow row : r.days()) {
            csv.append(row.date());
            for (String key : ComplianceReportService.DAILY_COLUMNS.keySet()) {
                csv.append(',').append(row.counts().getOrDefault(key, 0L));
            }
            csv.append('\n');
        }
        csv.append("\nTotals for period\n");
        for (Map.Entry<String, Long> e : r.totals().entrySet()) {
            csv.append(cell(e.getKey())).append(',').append(e.getValue()).append('\n');
        }
        return csv("compliance-report_" + r.from() + "_to_" + r.to() + ".csv", csv);
    }

    // ---------------------------------------------------------------- auditor review (admin)

    @GetMapping("/admin/audit-review")
    public String review(Model model) {
        model.addAttribute("pending", auditService.pendingReview());
        model.addAttribute("reviewed", auditService.recentlyReviewed());
        return "admin/audit-review";
    }

    @PostMapping("/admin/audit-review/{id}")
    public String reviewOne(@CurrentUser User admin, @PathVariable Long id, @RequestParam(required = false) String note,
                            RedirectAttributes ra) {
        try {
            auditService.review(id, admin.getUsername(), note);
            ra.addFlashAttribute("success", "Entry marked as reviewed.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/audit-review";
    }

    @PostMapping("/admin/audit-review/all")
    public String reviewAll(@CurrentUser User admin, @RequestParam(required = false) String note, RedirectAttributes ra) {
        int n = auditService.reviewAll(admin.getUsername(), note);
        ra.addFlashAttribute("success", n + " entr" + (n == 1 ? "y" : "ies") + " marked as reviewed. Your own actions are left for another administrator.");
        return "redirect:/admin/audit-review";
    }

    // ---------------------------------------------------------------- helpers

    private static ResponseEntity<byte[]> csv(String filename, StringBuilder body) {
        return CsvUtil.download(filename, body);
    }

    private static String cell(String v) {
        return CsvUtil.cell(v);
    }
}
