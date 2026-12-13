package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.ReconciliationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/officer/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    public ReconciliationController(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @GetMapping
    public String records(@RequestParam(required = false) String status, Model model) {
        List<PayoutRecord> records = reconciliationService.payoutRecords(status);
        Map<Long, WalletTransaction> matches = new HashMap<>();
        for (PayoutRecord r : records) {
            reconciliationService.matchingTransaction(r).ifPresent(t -> matches.put(r.getId(), t));
        }
        model.addAttribute("records", records);
        model.addAttribute("matches", matches);
        model.addAttribute("status", status);
        model.addAttribute("report", reconciliationService.report());
        return "reconciliation/records";
    }

    @PostMapping("/run")
    public String run(@CurrentUser User officer, RedirectAttributes ra) {
        ReconciliationService.RunResult r = reconciliationService.runMatching(officer.getUsername());
        ra.addFlashAttribute("success", "Matching complete: " + r.checked() + " records checked, " + r.matched()
                + " matched, " + r.newIssues() + " new discrepancies.");
        return "redirect:/officer/reconciliation";
    }

    @GetMapping("/discrepancies")
    public String discrepancies(@RequestParam(defaultValue = "OPEN") String status, Model model) {
        model.addAttribute("discrepancies", reconciliationService.discrepancies("ALL".equals(status) ? null : status));
        model.addAttribute("status", status);
        return "reconciliation/discrepancies";
    }

    @GetMapping("/discrepancies/{id}")
    public String discrepancy(@PathVariable Long id, Model model) {
        var d = reconciliationService.getDiscrepancy(id);
        model.addAttribute("d", d);
        model.addAttribute("txn", reconciliationService.matchingTransaction(d.getPayoutRecord()).orElse(null));
        return "reconciliation/discrepancy-detail";
    }

    @PostMapping("/discrepancies/{id}/resolve")
    public String resolve(@CurrentUser User officer, @PathVariable Long id, @RequestParam String note, RedirectAttributes ra) {
        try {
            reconciliationService.resolve(id, officer.getUsername(), note);
            ra.addFlashAttribute("success", "Discrepancy resolved.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/reconciliation/discrepancies/" + id;
    }

    @GetMapping("/report")
    public String report(Model model) {
        model.addAttribute("report", reconciliationService.report());
        model.addAttribute("open", reconciliationService.discrepancies("OPEN"));
        return "reconciliation/report";
    }
}
