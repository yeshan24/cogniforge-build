package com.cogniforge.controls;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.common.Paging;
import com.cogniforge.controls.ControlDtos.ControlView;
import com.cogniforge.controls.ControlDtos.CreateControlRequest;
import com.cogniforge.controls.ControlDtos.MappingCell;
import com.cogniforge.controls.ControlDtos.UpdateControlRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class ControlService {

    private static final String SELECT = """
            select c.id, c.code, c.name, c.category, c.status, c.owner_id, u.full_name as owner_name,
                   c.description, c.test_frequency,
                   (select count(*) from control_requirement cr where cr.control_id = c.id) as req_count,
                   (select count(*) from evidence e where e.control_id = c.id
                        and e.review_status = 'APPROVED') as ev_approved,
                   (select count(*) from evidence e where e.control_id = c.id
                        and e.review_status <> 'REJECTED') as ev_total
            from controls c
            left join users u on u.id = c.owner_id
            """;

    private final JdbcTemplate jdbc;

    private final AuditService audit;

    public ControlService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    public List<ControlView> list(Paging page) {
        return jdbc.query(SELECT + "where c.deleted_at is null order by c.code, c.id" + Paging.SQL, this::map, page.args());
    }

    public ControlView get(long id) {
        List<ControlView> found = jdbc.query(SELECT + "where c.id = ? and c.deleted_at is null", this::map, id);
        if (found.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Control not found");
        }
        return found.get(0);
    }

    @Transactional
    public ControlView create(CreateControlRequest r) {
        String status = r.status() == null ? "PLANNED" : r.status();
        String frequency = r.testFrequency() == null ? "QUARTERLY" : r.testFrequency();
        try {
            Long id = jdbc.queryForObject(
                    "insert into controls (code, name, category, status, owner_id, description, test_frequency) " +
                    "values (?, ?, ?, ?, ?, ?, ?) returning id",
                    Long.class, r.code(), r.name(), r.category(), status, r.ownerId(),
                    r.description(), frequency);
            ControlView created = get(id);
            audit.record(AuditEventType.CONTROL_CREATED, "control", id, created.code() + " " + created.name());
            return created;
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT, "A control with this code already exists");
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(BAD_REQUEST, "Owner does not exist");
        }
    }

    @Transactional
    public ControlView update(long id, UpdateControlRequest r) {
        int rows;
        try {
            rows = jdbc.update(
                    "update controls set name = ?, category = ?, status = ?, owner_id = ?, description = ?, " +
                    "test_frequency = coalesce(?, test_frequency) where id = ? and deleted_at is null",
                    r.name(), r.category(), r.status(), r.ownerId(), r.description(), r.testFrequency(), id);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(BAD_REQUEST, "Owner does not exist");
        }
        if (rows == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Control not found");
        }
        ControlView changed = get(id);
        audit.record(AuditEventType.CONTROL_CHANGED, "control", id, changed.code() + " " + changed.name());
        return changed;
    }

    // Suggests the next "CTL-nnn" code: one above the highest numeric CTL code in use (deleted rows count too).
    public String nextCode() {
        Integer max = jdbc.queryForObject(
                "select coalesce(max(substring(code from 5)::int), 0) from controls where code ~ '^CTL-[0-9]{3,8}$'",
                Integer.class);
        return "CTL-%03d".formatted((max == null ? 0 : max) + 1);
    }

    // Every control-requirement pair for live controls, for the mapping matrix.
    public List<MappingCell> mappings() {
        return jdbc.query("""
                select cr.control_id, cr.requirement_id
                from control_requirement cr
                join controls c on c.id = cr.control_id
                where c.deleted_at is null
                """,
                (rs, n) -> new MappingCell(rs.getLong("control_id"), rs.getLong("requirement_id")));
    }

    // Soft delete keeps the row, so past assessments that reference the control stay valid
    @Transactional
    public void softDelete(long id) {
        int rows = jdbc.update(
                "update controls set deleted_at = now() where id = ? and deleted_at is null", id);
        if (rows == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Control not found");
        }
        audit.record(AuditEventType.CONTROL_DELETED, "control", id,
                jdbc.queryForObject("select code || ' ' || name from controls where id = ?", String.class, id));
    }

    private ControlView map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        long owner = rs.getLong("owner_id");
        Long ownerId = rs.wasNull() ? null : owner;
        return new ControlView(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("status"),
                ownerId,
                rs.getString("owner_name"),
                rs.getString("description"),
                rs.getString("test_frequency"),
                rs.getInt("req_count"),
                rs.getInt("ev_approved"),
                rs.getInt("ev_total"));
    }
}
