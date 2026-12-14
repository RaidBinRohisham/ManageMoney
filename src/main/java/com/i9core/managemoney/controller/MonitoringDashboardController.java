package com.i9core.managemoney.controller;

import com.i9core.managemoney.service.MonitoringDashboardService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** M8 monitoring dashboard for finance officers and administrators. */
@Controller
public class MonitoringDashboardController {

    private final MonitoringDashboardService dashboardService;

    public MonitoringDashboardController(MonitoringDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/officer/monitoring")
    public String dashboard(@RequestParam(defaultValue = "14") int days, Model model) {
        model.addAttribute("d", dashboardService.build(days));
        return "monitoring/dashboard";
    }
}
