package com.cogniforge.audit;

import com.cogniforge.audit.AuditService.AuditEntry;
import com.cogniforge.audit.AuditService.Filter;
import com.cogniforge.common.Paging;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** The audit trail, read-only. There is no endpoint that changes or removes an event. */
@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('IT_ADMINISTRATOR','SECURITY_MANAGER')")
    public List<AuditEntry> list(@RequestParam(required = false) String type,
                                 @RequestParam(required = false) Long actor,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(required = false) Integer limit,
                                 @RequestParam(required = false) Integer offset) {
        String eventType = blankToNull(type);
        if (eventType != null && !AuditEventType.isCode(eventType)) {
            throw new ResponseStatusException(BAD_REQUEST, "Unknown event type");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(BAD_REQUEST, "The period must start before it ends");
        }
        String search = blankToNull(q);
        if (search != null && search.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Search is too long");
        }
        return audit.list(new Filter(eventType, actor, from, to, search), Paging.of(limit, offset));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
