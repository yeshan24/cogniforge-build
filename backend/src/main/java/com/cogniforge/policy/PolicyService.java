package com.cogniforge.policy;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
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
                              LocalDate effectiveDate, LocalDate expiryDate, String reviewComment) {}

    public record PolicyDetail(long id, String title, String category, String owner,
                               List<VersionView> versions, List<String> controls) {}

    public record QueueItem(long versionId, String title, String version, String submittedBy, int waitingDays) {}

    public record Counts(int draft, int inReview, int approved, int expiring) {}

    private record VersionRow(long policyId, String status, long authorId) {}

    static final int EXPIRING_DAYS = 30;

    private final JdbcTemplate jdbc;

    public PolicyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Approved or published versions show as EXPIRING or EXPIRED based on the expiry date.
    static String displayStatus(String status, LocalDate expiry, LocalDate today) {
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
    public long create(String title, String category, LocalDate effective, LocalDate expiry, long userId) {
        checkDates(effective, expiry);
        Integer n = jdbc.queryForObject("select count(*) from policies where title = ?", Integer.class, title);
        if (n != null && n > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A policy with this title already exists");
        }
        Long id = jdbc.queryForObject(
                "insert into policies (title, category, owner_id) values (?, ?, ?) returning id",
                Long.class, title, category, userId);
        jdbc.update("insert into policy_versions (policy_id, version_label, change_note, author_id, " +
                        "effective_date, expiry_date) values (?, '1.0', 'Initial draft', ?, ?, ?)",
                id, userId, effective, expiry);
        return id == null ? 0 : id;
    }

    @Transactional
    public long addVersion(long policyId, String version, String changeNote,
                           LocalDate effective, LocalDate expiry, long userId) {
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
                "effective_date, expiry_date) values (?, ?, ?, ?, ?, ?) returning id",
                Long.class, policyId, version, changeNote, userId, effective, expiry);
        return id == null ? 0 : id;
    }

    @Transactional
    public void submit(long versionId) {
        VersionRow v = version(versionId);
        if (!("DRAFT".equals(v.status()) || "CHANGES_REQUESTED".equals(v.status()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a draft can be submitted");
        }
        jdbc.update("update policy_versions set status = 'IN_REVIEW', submitted_at = now() where id = ?", versionId);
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
    }

    public List<PolicySummary> list() {
        LocalDate today = LocalDate.now();
        return jdbc.query(
                "select p.id, p.title, p.category, u.full_name as owner_name, v.version_label, v.status, v.expiry_date " +
                "from policies p join users u on u.id = p.owner_id " +
                "join lateral (select version_label, status, expiry_date from policy_versions " +
                "where policy_id = p.id order by id desc limit 1) v on true " +
                "order by p.title",
                (rs, i) -> {
                    LocalDate expiry = rs.getObject("expiry_date", LocalDate.class);
                    return new PolicySummary(rs.getLong("id"), rs.getString("title"), rs.getString("category"),
                            rs.getString("version_label"),
                            displayStatus(rs.getString("status"), expiry, today),
                            rs.getString("owner_name"), expiry);
                });
    }

    public Counts counts() {
        int draft = 0;
        int inReview = 0;
        int approved = 0;
        int expiring = 0;
        for (PolicySummary p : list()) {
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
        List<VersionView> versions = jdbc.query(
                "select v.id, v.version_label, v.status, v.change_note, a.full_name as author, " +
                "v.effective_date, v.expiry_date, v.review_comment " +
                "from policy_versions v join users a on a.id = v.author_id " +
                "where v.policy_id = ? order by v.id desc",
                (rs, i) -> new VersionView(rs.getLong("id"), rs.getString("version_label"),
                        rs.getString("status"), rs.getString("change_note"), rs.getString("author"),
                        rs.getObject("effective_date", LocalDate.class),
                        rs.getObject("expiry_date", LocalDate.class),
                        rs.getString("review_comment")),
                policyId);
        List<String> controls = jdbc.queryForList(
                "select c.code from policy_control pc join controls c on c.id = pc.control_id " +
                "where pc.policy_id = ? order by c.code", String.class, policyId);
        Map<String, Object> row = rows.get(0);
        return new PolicyDetail(policyId, (String) row.get("title"), (String) row.get("category"),
                (String) row.get("full_name"), versions, controls);
    }

    public List<QueueItem> approvals() {
        return jdbc.query(
                "select v.id, p.title, v.version_label, u.full_name as submitted_by, " +
                "(current_date - v.submitted_at::date) as waiting " +
                "from policy_versions v join policies p on p.id = v.policy_id " +
                "join users u on u.id = v.author_id " +
                "where v.status = 'IN_REVIEW' order by v.submitted_at",
                (rs, i) -> new QueueItem(rs.getLong("id"), rs.getString("title"),
                        rs.getString("version_label"), rs.getString("submitted_by"), rs.getInt("waiting")));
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
