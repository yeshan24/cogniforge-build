package com.cogniforge.evidence;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.common.Paging;
import com.cogniforge.evidence.EvidenceFileStore.StoredFile;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class EvidenceService {

    public record EvidenceView(long id, long controlId, String title, String evidenceType,
                               LocalDate collectedOn, LocalDate validUntil, String reviewStatus) {}

    // status is the display status: SUBMITTED, APPROVED, EXPIRING, EXPIRED or REJECTED.
    public record EvidenceSummary(long id, String title, String evidenceType, long controlId, String controlCode,
                                  Long policyId, String policyTitle, String submittedBy, String fileName,
                                  Long fileSize, LocalDate collectedOn, LocalDate validUntil, String status) {}

    // mine: the signed-in user submitted it, so they cannot review it.
    public record EvidenceDetail(long id, String title, String evidenceType, long controlId, String controlCode,
                                 String controlName, Long policyId, String policyTitle, String notes,
                                 String submittedBy, boolean mine, OffsetDateTime submittedAt,
                                 String fileName, Long fileSize, OffsetDateTime fileUploadedAt,
                                 LocalDate collectedOn, LocalDate validUntil, String reviewStatus, String status,
                                 String reviewer, String reviewComment, OffsetDateTime reviewedAt) {}

    public record NewEvidence(long controlId, String title, String evidenceType, LocalDate collectedOn,
                              LocalDate validUntil, Long policyId, String notes) {}

    public record FileDownload(Resource resource, String fileName, String contentType) {}

    static final Set<String> TYPES = Set.of("POLICY", "REPORT", "LOG", "CONFIGURATION", "OTHER",
            "REVIEW", "TEST_RESULT", "REGISTER", "ASSESSMENT", "RECORD");

    static final int EXPIRING_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final EvidenceFileStore files;

    private final AuditService audit;

    public EvidenceService(JdbcTemplate jdbc, EvidenceFileStore files, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
        this.files = files;
    }

    // Approved evidence shows as EXPIRING or EXPIRED based on its valid-until date.
    public static String displayStatus(String reviewStatus, LocalDate validUntil, LocalDate today) {
        if ("APPROVED".equals(reviewStatus)) {
            if (validUntil.isBefore(today)) {
                return "EXPIRED";
            }
            if (!validUntil.isAfter(today.plusDays(EXPIRING_DAYS))) {
                return "EXPIRING";
            }
        }
        return reviewStatus;
    }

    @Transactional
    public long submit(NewEvidence e, long submittedBy) {
        if (!TYPES.contains(e.evidenceType())) {
            throw new ResponseStatusException(BAD_REQUEST, "Unknown evidence type");
        }
        if (e.validUntil().isBefore(e.collectedOn())) {
            throw new ResponseStatusException(BAD_REQUEST, "Valid-until date is before the collection date");
        }
        Integer control = jdbc.queryForObject(
                "select count(*) from controls where id = ? and deleted_at is null", Integer.class, e.controlId());
        if (control == null || control == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Control not found");
        }
        if (e.policyId() != null) {
            Integer policy = jdbc.queryForObject(
                    "select count(*) from policies where id = ?", Integer.class, e.policyId());
            if (policy == null || policy == 0) {
                throw new ResponseStatusException(BAD_REQUEST, "Unknown policy");
            }
        }
        String notes = e.notes() == null || e.notes().isBlank() ? null : e.notes().trim();
        Long id = jdbc.queryForObject(
                "insert into evidence (control_id, title, evidence_type, collected_on, valid_until, submitted_by, " +
                "policy_id, notes) values (?, ?, ?, ?, ?, ?, ?, ?) returning id",
                Long.class, e.controlId(), e.title().trim(), e.evidenceType(), e.collectedOn(), e.validUntil(),
                submittedBy, e.policyId(), notes);
        audit.record(AuditEventType.EVIDENCE_SUBMITTED, "evidence", id, e.title());
        return id;
    }

    // A reviewer approves or rejects. Approving your own evidence is refused.
    @Transactional
    public void review(long evidenceId, String decision, String comment, long reviewerId) {
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            throw new ResponseStatusException(BAD_REQUEST, "Decision must be APPROVED or REJECTED");
        }
        List<Long> submitter = jdbc.queryForList(
                "select submitted_by from evidence where id = ?", Long.class, evidenceId);
        if (submitter.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Evidence not found");
        }
        if (submitter.get(0) == reviewerId) {
            throw new ResponseStatusException(BAD_REQUEST, "You cannot review your own evidence");
        }
        jdbc.update(
                "update evidence set review_status = ?, reviewed_by = ?, review_comment = ?, reviewed_at = now() " +
                "where id = ?",
                decision, reviewerId, comment, evidenceId);
        audit.record(AuditEventType.EVIDENCE_REVIEWED, "evidence", evidenceId,
                title(evidenceId) + " · " + decision.toLowerCase(java.util.Locale.ROOT));
    }

    private String title(long evidenceId) {
        return jdbc.queryForObject("select title from evidence where id = ?", String.class, evidenceId);
    }

    // Attach or replace the file. A new file needs a fresh review, so the review is cleared.
    @Transactional
    public void attachFile(long evidenceId, MultipartFile file) {
        List<String> old = jdbc.query("select stored_name from evidence where id = ? for update",
                (rs, n) -> rs.getString(1), evidenceId);
        if (old.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Evidence not found");
        }
        StoredFile stored = files.save(file);
        // Keep disk and database in step: drop the new file on rollback, the old one after commit.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                files.delete(status == STATUS_COMMITTED ? old.get(0) : stored.storedName());
            }
        });
        jdbc.update("update evidence set file_name = ?, stored_name = ?, content_type = ?, file_size = ?, " +
                        "file_uploaded_at = now(), review_status = 'SUBMITTED', reviewed_by = null, " +
                        "review_comment = null, reviewed_at = null where id = ?",
                stored.fileName(), stored.storedName(), stored.contentType(), stored.size(), evidenceId);
        // File name and size only; the content is never part of the audit trail.
        audit.record(AuditEventType.EVIDENCE_FILE_UPLOADED, "evidence", evidenceId,
                title(evidenceId) + " · " + stored.fileName() + " (" + stored.size() + " bytes)");
    }

    public FileDownload file(long evidenceId) {
        List<String[]> rows = jdbc.query(
                "select stored_name, file_name, content_type from evidence where id = ?",
                (rs, n) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)}, evidenceId);
        if (rows.isEmpty() || rows.get(0)[0] == null) {
            throw new ResponseStatusException(NOT_FOUND, "No file attached");
        }
        String[] r = rows.get(0);
        FileDownload download = new FileDownload(files.load(r[0]), r[1], r[2]);
        audit.record(AuditEventType.EVIDENCE_FILE_DOWNLOADED, "evidence", evidenceId, title(evidenceId) + " · " + r[1]);
        return download;
    }

    public List<EvidenceView> forControl(long controlId) {
        return jdbc.query(
                "select id, control_id, title, evidence_type, collected_on, valid_until, review_status " +
                "from evidence where control_id = ? order by collected_on desc",
                (rs, n) -> new EvidenceView(
                        rs.getLong("id"), rs.getLong("control_id"), rs.getString("title"),
                        rs.getString("evidence_type"),
                        rs.getObject("collected_on", LocalDate.class),
                        rs.getObject("valid_until", LocalDate.class),
                        rs.getString("review_status")),
                controlId);
    }

    private static final String SELECT =
            "select e.*, c.code as control_code, c.name as control_name, p.title as policy_title, " +
            "s.full_name as submitter, r.full_name as reviewer " +
            "from evidence e join controls c on c.id = e.control_id " +
            "join users s on s.id = e.submitted_by " +
            "left join users r on r.id = e.reviewed_by " +
            "left join policies p on p.id = e.policy_id ";

    // All evidence, newest first.
    public List<EvidenceSummary> list(Paging page) {
        LocalDate today = LocalDate.now();
        return jdbc.query(SELECT + "order by e.created_at desc, e.id desc" + Paging.SQL,
                (rs, n) -> {
                    LocalDate validUntil = rs.getObject("valid_until", LocalDate.class);
                    return new EvidenceSummary(rs.getLong("id"), rs.getString("title"),
                            rs.getString("evidence_type"), rs.getLong("control_id"), rs.getString("control_code"),
                            nullableLong(rs, "policy_id"), rs.getString("policy_title"), rs.getString("submitter"),
                            rs.getString("file_name"), nullableLong(rs, "file_size"),
                            rs.getObject("collected_on", LocalDate.class), validUntil,
                            displayStatus(rs.getString("review_status"), validUntil, today));
                }, page.args());
    }

    public EvidenceDetail detail(long evidenceId, long userId) {
        LocalDate today = LocalDate.now();
        List<EvidenceDetail> rows = jdbc.query(SELECT + "where e.id = ?",
                (rs, n) -> {
                    LocalDate validUntil = rs.getObject("valid_until", LocalDate.class);
                    String reviewStatus = rs.getString("review_status");
                    return new EvidenceDetail(rs.getLong("id"), rs.getString("title"),
                            rs.getString("evidence_type"), rs.getLong("control_id"), rs.getString("control_code"),
                            rs.getString("control_name"), nullableLong(rs, "policy_id"),
                            rs.getString("policy_title"), rs.getString("notes"), rs.getString("submitter"),
                            rs.getLong("submitted_by") == userId,
                            rs.getObject("created_at", OffsetDateTime.class),
                            rs.getString("file_name"), nullableLong(rs, "file_size"),
                            rs.getObject("file_uploaded_at", OffsetDateTime.class),
                            rs.getObject("collected_on", LocalDate.class), validUntil, reviewStatus,
                            displayStatus(reviewStatus, validUntil, today),
                            rs.getString("reviewer"), rs.getString("review_comment"),
                            rs.getObject("reviewed_at", OffsetDateTime.class));
                },
                evidenceId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Evidence not found");
        }
        return rows.get(0);
    }

    // Controls with at least one approved, unexpired evidence record
    public int supportedControlCount() {
        Integer n = jdbc.queryForObject(
                "select count(distinct c.id) from controls c " +
                "join evidence e on e.control_id = c.id " +
                "where c.deleted_at is null and e.review_status = 'APPROVED' and e.valid_until >= current_date",
                Integer.class);
        return n == null ? 0 : n;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }
}
