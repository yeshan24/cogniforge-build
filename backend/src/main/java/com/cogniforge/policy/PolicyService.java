package com.cogniforge.policy;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.common.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Policies and their versions: draft, review, approval and publishing.
@Service
public class PolicyService {

    public record PolicySummary(long id, String title, String category, String version,
                                String status, String ownerName, LocalDate expiry) {}

    public record VersionView(long id, String version, String status, String changeNote, String author,
                              LocalDate effectiveDate, LocalDate expiryDate, String reviewComment,
                              String reviewer, OffsetDateTime reviewedAt, String fileName) {}

    // status is the display status of the latest version, as in the list.
    public record PolicyDetail(long id, String title, String category, String owner, String status,
                               List<VersionView> versions, List<String> controls) {}

    public record QueueItem(long versionId, long policyId, String title, String version, String submittedBy,
                            int waitingDays, String changeNote, String status, String reviewer,
                            String reviewComment) {}

    // Fields of a new policy. version, changeNote, fileName and ownerId are optional.
    public record NewPolicy(String title, String category, LocalDate effectiveDate, LocalDate expiryDate,
                            String version, String changeNote, String fileName, Long ownerId) {}

    public record Counts(int draft, int inReview, int approved, int expiring) {}

    private record VersionRow(long policyId, String status, long authorId) {}

    static final int EXPIRING_DAYS = 30;

    private final JdbcTemplate jdbc;

    private final AuditService audit;

    public PolicyService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // Approved or published versions show as EXPIRING or EXPIRED based on the expiry date.
    public static String displayStatus(String status, LocalDate expiry, LocalDate today) {
        boolean live = "APPROVED".equals(status) || "PUBLISHED".equals(status);
        if (live && expiry != null) {
            if (expiry.isBefore(today)) {
                return "EXPIRED";
            }
            if (!expiry.isAfter(today.plusDays(EXPIRING_DAYS))) {
                return "EXPIRING";
            }
        }
        return status;
    }

    private static void checkDates(LocalDate effective, LocalDate expiry) {
        if (!expiry.isAfter(effective)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expiry date must be after the effective date");
        }
    }

    @Transactional
    public long create(NewPolicy p, long userId) {
        checkDates(p.effectiveDate(), p.expiryDate());
        Integer n = jdbc.queryForObject("select count(*) from policies where title = ?", Integer.class, p.title());
        if (n != null && n > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A policy with this title already exists");
        }
        long ownerId = userId;
        if (p.ownerId() != null) {
            Integer u = jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, p.ownerId());
            if (u == null || u == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown owner");
            }
            ownerId = p.ownerId();
        }
        Long id = jdbc.queryForObject(
                "insert into policies (title, category, owner_id) values (?, ?, ?) returning id",
                Long.class, p.title(), p.category(), ownerId);
        jdbc.update("insert into policy_versions (policy_id, version_label, change_note, author_id, " +
                        "effective_date, expiry_date, file_name) values (?, ?, ?, ?, ?, ?, ?)",
                id, orDefault(p.version(), "1.0"), orDefault(p.changeNote(), "Initial draft"), userId,
                p.effectiveDate(), p.expiryDate(), blankToNull(p.fileName()));
        return id == null ? 0 : id;
    }

    @Transactional
    public long addVersion(long policyId, String version, String changeNote,
                           LocalDate effective, LocalDate expiry, String fileName, long userId) {
        ensurePolicy(policyId);
        checkDates(effective, expiry);
        Integer open = jdbc.queryForObject(
                "select count(*) from policy_versions where policy_id = ? " +
                "and status in ('DRAFT', 'IN_REVIEW', 'CHANGES_REQUESTED')", Integer.class, policyId);
        if (open != null && open > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Finish the open version first");
        }
        Integer dup = jdbc.queryForObject(
                "select count(*) from policy_versions where policy_id = ? and version_label = ?",
                Integer.class, policyId, version);
        if (dup != null && dup > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Version already exists");
        }
        Long id = jdbc.queryForObject(
                "insert into policy_versions (policy_id, version_label, change_note, author_id, " +
                "effective_date, expiry_date, file_name) values (?, ?, ?, ?, ?, ?, ?) returning id",
                Long.class, policyId, version, changeNote, userId, effective, expiry, blankToNull(fileName));
        return id == null ? 0 : id;
    }

    @Transactional
    public void submit(long versionId) {
        VersionRow v = version(versionId);
        if (!("DRAFT".equals(v.status()) || "CHANGES_REQUESTED".equals(v.status()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a draft can be submitted");
        }
        jdbc.update("update policy_versions set status = 'IN_REVIEW', submitted_at = now() where id = ?", versionId);
        audit.record(AuditEventType.POLICY_SUBMITTED, "policy_version", versionId, versionLabel(versionId));
    }

    @Transactional
    public void review(long versionId, String decision, String comment, long reviewerId) {
        boolean approve = "APPROVE".equals(decision);
        if (!approve && !"REQUEST_CHANGES".equals(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown decision");
        }
        if (!approve && (comment == null || comment.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A comment is required when requesting changes");
        }
        VersionRow v = version(versionId);
        if (!"IN_REVIEW".equals(v.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Version is not waiting for review");
        }
        if (v.authorId() == reviewerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Authors cannot review their own version");
        }
        jdbc.update("update policy_versions set status = ?, reviewer_id = ?, review_comment = ?, " +
                        "reviewed_at = now() where id = ?",
                approve ? "APPROVED" : "CHANGES_REQUESTED", reviewerId, comment, versionId);
        audit.record(AuditEventType.POLICY_REVIEWED, "policy_version", versionId,
                versionLabel(versionId) + " · " + (approve ? "approved" : "changes requested"));
    }

    @Transactional
    public void publish(long versionId) {
        VersionRow v = version(versionId);
        if (!"APPROVED".equals(v.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only an approved version can be published");
        }
        jdbc.update("update policy_versions set status = 'SUPERSEDED' where policy_id = ? and status = 'PUBLISHED'",
                v.policyId());
        jdbc.update("update policy_versions set status = 'PUBLISHED' where id = ?", versionId);
        audit.record(AuditEventType.POLICY_PUBLISHED, "policy_version", versionId, versionLabel(versionId));
    }

    // Replace the set of controls linked to a policy.
    @Transactional
    public void setControls(long policyId, List<Long> controlIds) {
        ensurePolicy(policyId);
        Set<Long> unique = new LinkedHashSet<>(controlIds);
        for (Long id : unique) {
            Integer n = jdbc.queryForObject(
                    "select count(*) from controls where id = ? and deleted_at is null", Integer.class, id);
            if (n == null || n == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown control " + id);
            }
        }
        jdbc.update("delete from policy_control where policy_id = ?", policyId);
        for (Long id : unique) {
            jdbc.update("insert into policy_control (policy_id, control_id) values (?, ?)", policyId, id);
        }
        audit.record(AuditEventType.MAPPING_SAVED, "policy", policyId,
                jdbc.queryForObject("select title from policies where id = ?", String.class, policyId)
                        + " · " + unique.size() + " linked control(s)");
    }

    // "Information Security Policy v3.0", for audit details.
    private String versionLabel(long versionId) {
        return jdbc.queryForObject("select p.title || ' v' || v.version_label from policy_versions v " +
                "join policies p on p.id = v.policy_id where v.id = ?", String.class, versionId);
    }

    public List<PolicySummary> list(Paging page) {
        return summaries("order by p.title, p.id" + Paging.SQL, page.args());
    }

    // Counts cover every policy, so they are not paged.
    private List<PolicySummary> summaries(String orderAndLimit, Object... args) {
        LocalDate today = LocalDate.now();
        return jdbc.query(
                "select p.id, p.title, p.category, u.full_name as owner_name, v.version_label, v.status, v.expiry_date " +
                "from policies p join users u on u.id = p.owner_id " +
                "join lateral (select version_label, status, expiry_date from policy_versions " +
                "where policy_id = p.id order by id desc limit 1) v on true " +
                orderAndLimit,
                (rs, i) -> {
                    LocalDate expiry = rs.getObject("expiry_date", LocalDate.class);
                    return new PolicySummary(rs.getLong("id"), rs.getString("title"), rs.getString("category"),
                            rs.getString("version_label"),
                            displayStatus(rs.getString("status"), expiry, today),
                            rs.getString("owner_name"), expiry);
                }, args);
    }

    public Counts counts() {
        int draft = 0;
        int inReview = 0;
        int approved = 0;
        int expiring = 0;
        for (PolicySummary p : summaries("")) {
            switch (p.status()) {
                case "DRAFT", "CHANGES_REQUESTED" -> draft++;
                case "IN_REVIEW" -> inReview++;
                case "APPROVED", "PUBLISHED" -> approved++;
                case "EXPIRING" -> expiring++;
                default -> { }
            }
        }
        return new Counts(draft, inReview, approved, expiring);
    }

    public PolicyDetail detail(long policyId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select p.title, p.category, u.full_name from policies p " +
                "join users u on u.id = p.owner_id where p.id = ?", policyId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Policy not found");
        }
        LocalDate today = LocalDate.now();
        List<VersionView> versions = jdbc.query(
                "select v.id, v.version_label, v.status, v.change_note, a.full_name as author, " +
                "v.effective_date, v.expiry_date, v.review_comment, r.full_name as reviewer, " +
                "v.reviewed_at, v.file_name " +
                "from policy_versions v join users a on a.id = v.author_id " +
                "left join users r on r.id = v.reviewer_id " +
                "where v.policy_id = ? order by v.id desc",
                (rs, i) -> {
                    LocalDate expiry = rs.getObject("expiry_date", LocalDate.class);
                    return new VersionView(rs.getLong("id"), rs.getString("version_label"),
                            displayStatus(rs.getString("status"), expiry, today),
                            rs.getString("change_note"), rs.getString("author"),
                            rs.getObject("effective_date", LocalDate.class), expiry,
                            rs.getString("review_comment"), rs.getString("reviewer"),
                            rs.getObject("reviewed_at", OffsetDateTime.class), rs.getString("file_name"));
                },
                policyId);
        List<String> controls = jdbc.queryForList(
                "select c.code from policy_control pc join controls c on c.id = pc.control_id " +
                "where pc.policy_id = ? order by c.code", String.class, policyId);
        Map<String, Object> row = rows.get(0);
        String status = versions.isEmpty() ? null : versions.get(0).status();
        return new PolicyDetail(policyId, (String) row.get("title"), (String) row.get("category"),
                (String) row.get("full_name"), status, versions, controls);
    }

    private static final String QUEUE_SELECT =
            "select v.id, v.policy_id, p.title, v.version_label, u.full_name as submitted_by, " +
            "coalesce(current_date - v.submitted_at::date, 0) as waiting, v.change_note, v.status, " +
            "r.full_name as reviewer, v.review_comment " +
            "from policy_versions v join policies p on p.id = v.policy_id " +
            "join users u on u.id = v.author_id left join users r on r.id = v.reviewer_id ";

    private List<QueueItem> queue(String where, Object... args) {
        return jdbc.query(QUEUE_SELECT + where,
                (rs, i) -> new QueueItem(rs.getLong("id"), rs.getLong("policy_id"), rs.getString("title"),
                        rs.getString("version_label"), rs.getString("submitted_by"), rs.getInt("waiting"),
                        rs.getString("change_note"), rs.getString("status"), rs.getString("reviewer"),
                        rs.getString("review_comment")),
                args);
    }

    // Versions waiting for review, oldest first.
    public List<QueueItem> approvals() {
        return queue("where v.status = 'IN_REVIEW' order by v.submitted_at");
    }

    // Versions this reviewer approved (including ones published or superseded since).
    public List<QueueItem> reviewedBy(long reviewerId) {
        return queue("where v.reviewer_id = ? and v.status in ('APPROVED', 'PUBLISHED', 'SUPERSEDED') " +
                "order by v.reviewed_at desc", reviewerId);
    }

    // Versions sent back to the author.
    public List<QueueItem> changesRequested() {
        return queue("where v.status = 'CHANGES_REQUESTED' order by v.reviewed_at desc");
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void ensurePolicy(long policyId) {
        Integer n = jdbc.queryForObject("select count(*) from policies where id = ?", Integer.class, policyId);
        if (n == null || n == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Policy not found");
        }
    }

    private VersionRow version(long versionId) {
        List<VersionRow> rows = jdbc.query(
                "select policy_id, status, author_id from policy_versions where id = ?",
                (rs, i) -> new VersionRow(rs.getLong("policy_id"), rs.getString("status"), rs.getLong("author_id")),
                versionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Version not found");
        }
        return rows.get(0);
    }
}
