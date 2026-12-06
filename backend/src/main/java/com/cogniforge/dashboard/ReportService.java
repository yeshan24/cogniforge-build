package com.cogniforge.dashboard;

import com.cogniforge.compliance.RequirementService;
import com.cogniforge.evidence.EvidenceService;
import com.cogniforge.policy.PolicyService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the Reports screen data: totals and grouped counts only, never record lists.
 * Status counts are as of today (no history is stored); the period counts activity
 * (records added, gaps raised, actions completed) between from and to, both inclusive.
 */
@Service
public class ReportService {

    public enum Type { READINESS, CONTROLS, EVIDENCE, GAPS, POLICIES }

    /** A headline figure. total is null when the value is not "x of y". */
    public record Metric(String key, String label, long value, Long total) {}

    /** One bar of the chart. key is a status or domain the client can colour. */
    public record Bar(String key, String label, long value) {}

    public record Report(String type, String framework, LocalDate from, LocalDate to, Double score,
                         List<Metric> metrics, List<Bar> chart, List<String> head, List<List<Object>> rows) {}

    private static final String FRAMEWORK_CONTROLS =
            "select cr.control_id from control_requirement cr " +
            "join requirements r on r.id = cr.requirement_id where r.framework_id = ?";

    private static final String FRAMEWORK_GAPS =
            "from compliance_gaps g join checklist_items ci on ci.id = g.checklist_item_id " +
            "join assessments a on a.id = ci.assessment_id join requirements r on r.id = ci.requirement_id " +
            "left join framework_sections s on s.id = r.section_id " +
            "left join framework_sections p on p.id = s.parent_id " +
            "where a.framework_id = ? ";

    private static final List<String> CONTROL_STATUSES = List.of("PLANNED", "EFFECTIVE", "NEEDS_REVIEW", "INEFFECTIVE");
    private static final List<String> EVIDENCE_STATUSES = List.of("SUBMITTED", "APPROVED", "EXPIRING", "EXPIRED", "REJECTED");
    private static final List<String> POLICY_STATUSES =
            List.of("DRAFT", "IN_REVIEW", "CHANGES_REQUESTED", "APPROVED", "PUBLISHED", "EXPIRING", "EXPIRED");

    private final JdbcTemplate jdbc;
    private final ReadinessService readiness;
    private final RequirementService requirements;

    public ReportService(JdbcTemplate jdbc, ReadinessService readiness, RequirementService requirements) {
        this.jdbc = jdbc;
        this.readiness = readiness;
        this.requirements = requirements;
    }

    public Report build(Type type, String framework, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The period must start before it ends");
        }
        long frameworkId = frameworkId(framework);
        Period p = new Period(Date.valueOf(from), Date.valueOf(to));
        return switch (type) {
            case READINESS -> readiness(framework, frameworkId, from, to, p);
            case CONTROLS -> controls(framework, frameworkId, from, to, p);
            case EVIDENCE -> evidence(framework, frameworkId, from, to, p);
            case GAPS -> gaps(framework, frameworkId, from, to, p);
            case POLICIES -> policies(framework, from, to, p);
        };
    }

    private record Period(Date from, Date to) {}

    private long frameworkId(String code) {
        List<Long> ids = jdbc.queryForList("select id from frameworks where code = ?", Long.class, code);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown framework");
        }
        return ids.get(0);
    }

    private Report readiness(String code, long fw, LocalDate from, LocalDate to, Period p) {
        ReadinessService.Readiness r = readiness.forFramework(code);
        List<RequirementService.RequirementStatusView> reqs = requirements.list(code);

        // Domain: see domainOf. Covered counts 1, partial 0.5.
        Map<String, long[]> domains = new LinkedHashMap<>();
        for (var req : reqs) {
            long[] c = domains.computeIfAbsent(domainOf(req.clauseRef(), req.domainRef(), req.domainName()),
                    k -> new long[5]);
            c[0]++;
            switch (req.status()) {
                case "COVERED" -> c[1]++;
                case "PARTIAL" -> c[2]++;
                case "GAP" -> c[3]++;
                default -> c[4]++;
            }
        }
        List<Bar> chart = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        domains.forEach((domain, c) -> {
            long percent = Math.round((c[1] + c[2] * 0.5) * 100.0 / c[0]);
            chart.add(new Bar(domain, domain, percent));
            rows.add(List.of(domain, c[0], c[1], c[2], c[3], c[4], percent));
        });

        long covered = reqs.stream().filter(q -> q.controlCount() > 0).count();
        long controls = count("select count(*) from controls where deleted_at is null and id in (" + FRAMEWORK_CONTROLS + ")", fw);
        long effective = count("select count(*) from controls where deleted_at is null and status = 'EFFECTIVE' " +
                "and id in (" + FRAMEWORK_CONTROLS + ")", fw);
        long overdue = count("select count(*) from corrective_actions ca join compliance_gaps g on g.id = ca.gap_id " +
                "join checklist_items ci on ci.id = g.checklist_item_id join assessments a on a.id = ci.assessment_id " +
                "where a.framework_id = ? and ca.status <> 'DONE' and ca.due_date < current_date", fw);

        List<Metric> metrics = List.of(
                new Metric("requirements", "Requirements covered", covered, (long) reqs.size()),
                new Metric("controls", "Controls effective", effective, controls),
                new Metric("evidence", "Controls with valid evidence", r.supportedControls(), (long) r.requiredControls()),
                new Metric("gaps", "Open gaps", r.openGaps(), null),
                new Metric("actions", "Overdue actions", overdue, null),
                new Metric("gapsRaised", "Gaps raised in period", gapsRaised(fw, p), null),
                new Metric("actionsDone", "Actions completed in period", actionsCompleted(fw, p), null));
        return new Report(Type.READINESS.name(), code, from, to, r.score(), metrics, chart,
                List.of("Domain", "Requirements", "Covered", "Partial", "Gaps", "Not assessed", "Readiness %"), rows);
    }

    private Report controls(String code, long fw, LocalDate from, LocalDate to, Period p) {
        Map<String, Map<String, Long>> pivot = new LinkedHashMap<>();
        jdbc.query("select category, status, count(*) as n from controls where deleted_at is null " +
                        "and id in (" + FRAMEWORK_CONTROLS + ") group by category, status order by category",
                rs -> {
                    add(pivot, rs.getString("category"), rs.getString("status"), rs.getLong("n"));
                }, fw);
        Map<String, Long> byStatus = totals(pivot, CONTROL_STATUSES);
        long added = count("select count(*) from controls where deleted_at is null and id in (" + FRAMEWORK_CONTROLS + ") " +
                "and created_at::date between ? and ?", fw, p.from(), p.to());

        List<Metric> metrics = new ArrayList<>();
        metrics.add(new Metric("total", "Controls in framework", sum(byStatus), null));
        CONTROL_STATUSES.forEach(s -> metrics.add(new Metric(s, label(s), byStatus.get(s), null)));
        metrics.add(new Metric("added", "Controls added in period", added, null));
        return pivotReport(Type.CONTROLS, code, from, to, metrics, byStatus, "Category", pivot, CONTROL_STATUSES, true);
    }

    private Report evidence(String code, long fw, LocalDate from, LocalDate to, Period p) {
        LocalDate today = LocalDate.now();
        Map<String, Map<String, Long>> pivot = new LinkedHashMap<>();
        // Grouped by date so the display status (expiring, expired) uses the same rule as the evidence screens.
        jdbc.query("select e.evidence_type, e.review_status, e.valid_until, count(*) as n from evidence e " +
                        "join controls c on c.id = e.control_id where c.deleted_at is null " +
                        "and c.id in (" + FRAMEWORK_CONTROLS + ") " +
                        "group by e.evidence_type, e.review_status, e.valid_until order by e.evidence_type",
                rs -> {
                    String status = EvidenceService.displayStatus(rs.getString("review_status"),
                            rs.getObject("valid_until", LocalDate.class), today);
                    add(pivot, rs.getString("evidence_type"), status, rs.getLong("n"));
                }, fw);
        Map<String, Long> byStatus = totals(pivot, EVIDENCE_STATUSES);
        long collected = count("select count(*) from evidence e join controls c on c.id = e.control_id " +
                "where c.deleted_at is null and c.id in (" + FRAMEWORK_CONTROLS + ") " +
                "and e.collected_on between ? and ?", fw, p.from(), p.to());

        List<Metric> metrics = new ArrayList<>();
        metrics.add(new Metric("total", "Evidence items", sum(byStatus), null));
        EVIDENCE_STATUSES.forEach(s -> metrics.add(new Metric(s, label(s), byStatus.get(s), null)));
        metrics.add(new Metric("collected", "Collected in period", collected, null));
        return pivotReport(Type.EVIDENCE, code, from, to, metrics, byStatus, "Evidence type", pivot, EVIDENCE_STATUSES, true);
    }

    private Report gaps(String code, long fw, LocalDate from, LocalDate to, Period p) {
        // Per domain: open gaps, resolved gaps, open gaps without an action, open actions, overdue actions.
        Map<String, long[]> domains = new LinkedHashMap<>();
        jdbc.query("select r.clause_ref, coalesce(p.ref, s.ref) as domain_ref, " +
                        "coalesce(p.name, s.name, r.domain) as domain_name, g.status, " +
                        "not exists (select 1 from corrective_actions ca where ca.gap_id = g.id) as no_action, " +
                        "(select count(*) from corrective_actions ca where ca.gap_id = g.id and ca.status <> 'DONE') as open_actions, " +
                        "(select count(*) from corrective_actions ca where ca.gap_id = g.id and ca.status <> 'DONE' " +
                        "and ca.due_date < current_date) as overdue " +
                        FRAMEWORK_GAPS,
                rs -> {
                    long[] c = domains.computeIfAbsent(domainOf(rs.getString("clause_ref"),
                            rs.getString("domain_ref"), rs.getString("domain_name")), k -> new long[5]);
                    boolean open = "OPEN".equals(rs.getString("status"));
                    c[open ? 0 : 1]++;
                    if (open && rs.getBoolean("no_action")) c[2]++;
                    c[3] += rs.getLong("open_actions");
                    c[4] += rs.getLong("overdue");
                }, fw);
        long[] t = new long[5];
        List<Bar> chart = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        domains.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            long[] c = e.getValue();
            for (int i = 0; i < 5; i++) t[i] += c[i];
            chart.add(new Bar(e.getKey(), e.getKey(), c[0]));
            rows.add(List.of(e.getKey(), c[0], c[1], c[2], c[3], c[4]));
        });
        List<Metric> metrics = List.of(
                new Metric("open", "Open gaps", t[0], null),
                new Metric("resolved", "Resolved gaps", t[1], null),
                new Metric("noAction", "Open gaps without an action", t[2], null),
                new Metric("openActions", "Open corrective actions", t[3], null),
                new Metric("overdue", "Overdue actions", t[4], null),
                new Metric("gapsRaised", "Gaps raised in period", gapsRaised(fw, p), null),
                new Metric("actionsDone", "Actions completed in period", actionsCompleted(fw, p), null));
        return new Report(Type.GAPS.name(), code, from, to, null, metrics, chart,
                List.of("Domain", "Open gaps", "Resolved gaps", "Without action", "Open actions", "Overdue actions"), rows);
    }

    // Policies are not tied to a framework, so the register covers every policy.
    private Report policies(String code, LocalDate from, LocalDate to, Period p) {
        LocalDate today = LocalDate.now();
        Map<String, Map<String, Long>> pivot = new LinkedHashMap<>();
        jdbc.query("select p.category, v.status, v.expiry_date, count(*) as n from policies p " +
                        "join lateral (select status, expiry_date from policy_versions where policy_id = p.id " +
                        "order by id desc limit 1) v on true " +
                        "group by p.category, v.status, v.expiry_date order by p.category",
                rs -> {
                    String status = PolicyService.displayStatus(rs.getString("status"),
                            rs.getObject("expiry_date", LocalDate.class), today);
                    add(pivot, rs.getString("category"), status, rs.getLong("n"));
                });
        Map<String, Long> byStatus = totals(pivot, POLICY_STATUSES);
        long added = count("select count(*) from policies where created_at::date between ? and ?", p.from(), p.to());

        List<Metric> metrics = new ArrayList<>();
        metrics.add(new Metric("total", "Policies", sum(byStatus), null));
        POLICY_STATUSES.forEach(s -> metrics.add(new Metric(s, label(s), byStatus.get(s), null)));
        metrics.add(new Metric("added", "Policies added in period", added, null));
        return pivotReport(Type.POLICIES, code, from, to, metrics, byStatus, "Category", pivot, POLICY_STATUSES, false);
    }

    private long gapsRaised(long fw, Period p) {
        return count("select count(*) " + FRAMEWORK_GAPS + "and g.created_at::date between ? and ?", fw, p.from(), p.to());
    }

    private long actionsCompleted(long fw, Period p) {
        return count("select count(*) from corrective_actions ca join compliance_gaps g on g.id = ca.gap_id " +
                "join checklist_items ci on ci.id = g.checklist_item_id join assessments a on a.id = ci.assessment_id " +
                "where a.framework_id = ? and ca.completed_at::date between ? and ?", fw, p.from(), p.to());
    }

    private static Report pivotReport(Type type, String code, LocalDate from, LocalDate to, List<Metric> metrics,
                                      Map<String, Long> byStatus, String groupLabel,
                                      Map<String, Map<String, Long>> pivot, List<String> statuses,
                                      boolean labelGroups) {
        List<Bar> chart = statuses.stream().map(s -> new Bar(s, label(s), byStatus.get(s))).toList();
        List<String> head = new ArrayList<>();
        head.add(groupLabel);
        statuses.forEach(s -> head.add(label(s)));
        head.add("Total");
        List<List<Object>> rows = new ArrayList<>();
        pivot.forEach((group, counts) -> {
            List<Object> row = new ArrayList<>();
            row.add(labelGroups ? label(group) : group);
            long total = 0;
            for (String s : statuses) {
                long n = counts.getOrDefault(s, 0L);
                row.add(n);
                total += n;
            }
            row.add(total);
            rows.add(row);
        });
        return new Report(type.name(), code, from, to, null, metrics, chart, head, rows);
    }

    private static void add(Map<String, Map<String, Long>> pivot, String group, String status, long n) {
        pivot.computeIfAbsent(group, k -> new LinkedHashMap<>()).merge(status, n, Long::sum);
    }

    private static Map<String, Long> totals(Map<String, Map<String, Long>> pivot, List<String> statuses) {
        Map<String, Long> totals = new LinkedHashMap<>();
        statuses.forEach(s -> totals.put(s, 0L));
        pivot.values().forEach(m -> m.forEach((s, n) -> totals.computeIfPresent(s, (k, v) -> v + n)));
        return totals;
    }

    private static long sum(Map<String, Long> counts) {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }

    // ISO: first two parts of the clause ref (A.8.5 -> A.8), which the client names.
    // NIST: its Function, e.g. "Govern (GV)". Custom: its domain, or "General".
    static String domainOf(String clauseRef, String domainRef, String domainName) {
        if (domainRef != null) return domainName == null ? domainRef : domainName + " (" + domainRef + ")";
        if (domainName != null) return domainName;
        if (!clauseRef.matches("A\\.\\d+(\\..*)?")) return "General";
        String[] parts = clauseRef.split("\\.");
        return parts.length < 2 ? clauseRef : parts[0] + "." + parts[1];
    }

    // PLANNED -> Planned, NEEDS_REVIEW -> Needs review.
    static String label(String code) {
        String s = code.replace('_', ' ').toLowerCase();
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }
}
