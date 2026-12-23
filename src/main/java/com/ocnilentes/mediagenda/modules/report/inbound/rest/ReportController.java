package com.ocnilentes.mediagenda.modules.report.inbound.rest;

import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService;
import com.ocnilentes.mediagenda.modules.report.application.CommissionReportService;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Panel reports. Each report is its own sub-path.
 */
@PanelApi
@RestController
@RequestMapping("/api/v1/panel/reports")
public class ReportController {

    private final CommissionReportService commissions;
    private final AttendanceReportService attendance;

    public ReportController(CommissionReportService commissions, AttendanceReportService attendance) {
        this.commissions = commissions;
        this.attendance = attendance;
    }

    /**
     * Weekly commission (Saturday to Friday) of the week containing {@code weekOf}, at {@code rate}
     * percent of the sale price.
     */
    @GetMapping("/commissions")
    public CommissionReportService.CommissionReport commissions(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf,
            @RequestParam(required = false) BigDecimal rate
    ) {
        return commissions.weekly(weekOf, rate);
    }

    /** Patients who attended in the day, week, month or year that contains {@code date}. */
    @GetMapping("/attendance")
    public AttendanceReportService.AttendanceReport attendance(
            @RequestParam(required = false) AttendanceReportService.Period period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return attendance.report(period, date);
    }
}
