package com.cogniforge.dashboard;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Locale;

// Every signed-in role may read reports, like the dashboard. SecurityConfig already requires authentication.
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    static final int DEFAULT_DAYS = 30;

    private final ReportService service;

    private final AuditService audit;

    public ReportController(ReportService service, AuditService audit) {
        this.audit = audit;
        this.service = service;
    }

    @GetMapping("/{type}")
    public ReportService.Report report(@PathVariable String type,
                                       @RequestParam String framework,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReportService.Type reportType;
        try {
            reportType = ReportService.Type.valueOf(type.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown report");
        }
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(DEFAULT_DAYS) : from;
        ReportService.Report report = service.build(reportType, framework, start, end);
        audit.record(AuditEventType.REPORT_GENERATED, "report", reportType.name(),
                reportType.name() + " · " + framework + " · " + start + " to " + end);
        return report;
    }
}
