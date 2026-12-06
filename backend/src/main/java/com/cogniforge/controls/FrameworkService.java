package com.cogniforge.controls;

import com.cogniforge.audit.AuditEventType;
import com.cogniforge.audit.AuditService;

import com.cogniforge.controls.CsvReader.MalformedCsvException;
import com.cogniforge.controls.CsvReader.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

// Seeded frameworks (ISO27001, NIST CSF) are read-only. Only custom ones can be changed.
@Service
public class FrameworkService {

    public record FrameworkSummary(long id, String code, String name, String version, String description,
                                   boolean custom, boolean archived, long clauseCount, OffsetDateTime createdAt) {}

    // domain: what the Compliance screen groups by (NIST Function, or a custom domain; null for ISO).
    // section: the finer group (NIST Category), when there is one.
    public record RequirementView(long id, String clauseRef, String title, String description,
                                  String domainRef, String domainName, String sectionRef, String sectionName) {}

    public record FrameworkInput(String code, String name, String version, String description) {}
    public record RequirementInput(String clauseRef, String title, String description, String domain) {}

    static final int MAX_CSV_BYTES = 256 * 1024;
    static final int MAX_CSV_ROWS = 1000;
    static final int MAX_REPORTED_ERRORS = 5;
    static final Pattern CODE = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,29}$");
    static final Pattern CLAUSE_REF = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,29}$");
    static final List<String> REQUIRED_COLUMNS = List.of("id", "title");
    static final List<String> KNOWN_COLUMNS = List.of("id", "title", "description", "domain");

    private static final String SUMMARY_SQL = """
            select f.id, f.code, f.name, f.version, f.description, f.custom, f.archived_at is not null as archived,
                   f.created_at, count(r.id) as clause_count
            from frameworks f
            left join requirements r on r.framework_id = f.id
            """;

    private final JdbcTemplate jdbc;

    private final AuditService audit;

    public FrameworkService(JdbcTemplate jdbc, AuditService audit) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    public List<FrameworkSummary> listFrameworks(boolean includeArchived) {
        return jdbc.query(SUMMARY_SQL + (includeArchived ? "" : "where f.archived_at is null ") +
                        "group by f.id order by f.custom, f.code",
                (rs, n) -> new FrameworkSummary(
                        rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("version"),
                        rs.getString("description"), rs.getBoolean("custom"), rs.getBoolean("archived"),
                        rs.getLong("clause_count"), rs.getObject("created_at", OffsetDateTime.class)));
    }

    public FrameworkSummary get(String code) {
        return listFrameworks(true).stream().filter(f -> f.code().equals(code)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Framework not found."));
    }

    public List<RequirementView> listRequirements(String code) {
        return jdbc.query("""
                select r.id, r.clause_ref, r.title, r.description, r.domain,
                       s.ref as s_ref, s.name as s_name, p.ref as p_ref, p.name as p_name
                from requirements r
                join frameworks f on f.id = r.framework_id
                left join framework_sections s on s.id = r.section_id
                left join framework_sections p on p.id = s.parent_id
                where f.code = ?
                order by r.sort_order, r.clause_ref
                """,
                (rs, n) -> {
                    String pRef = rs.getString("p_ref");
                    String sRef = rs.getString("s_ref");
                    // A section with a parent is a Category under a Function; one without is itself the domain.
                    String domainRef = pRef != null ? pRef : sRef;
                    String domainName = pRef != null ? rs.getString("p_name")
                            : sRef != null ? rs.getString("s_name") : rs.getString("domain");
                    return new RequirementView(rs.getLong("id"), rs.getString("clause_ref"), rs.getString("title"),
                            rs.getString("description"), domainRef, domainName,
                            pRef != null ? sRef : null, pRef != null ? rs.getString("s_name") : null);
                },
                code);
    }

    // ---- Writes (custom frameworks only) ----

    @Transactional
    public FrameworkSummary create(FrameworkInput input, String userEmail) {
        String code = clean(input.code()).toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Code must be 2 to 30 characters: capital letters, digits, - or _.");
        }
        String name = required(input.name(), "Name", 150);
        String version = required(input.version(), "Version", 30);
        String description = optional(input.description(), "Description", 1000);
        try {
            jdbc.update("""
                    insert into frameworks (code, name, version, description, custom, created_by)
                    values (?, ?, ?, ?, true, (select id from users where email = ?))
                    """, code, name, version, description, userEmail);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT, "A framework with code " + code + " already exists.");
        }
        audit.record(AuditEventType.FRAMEWORK_CREATED, "framework", code, code + " " + name);
        return get(code);
    }

    @Transactional
    public FrameworkSummary update(String code, FrameworkInput input) {
        long id = editableId(code);
        String name = required(input.name(), "Name", 150);
        String version = required(input.version(), "Version", 30);
        String description = optional(input.description(), "Description", 1000);
        jdbc.update("update frameworks set name = ?, version = ?, description = ?, updated_at = now() where id = ?",
                name, version, description, id);
        audit.record(AuditEventType.FRAMEWORK_EDITED, "framework", code, code + " " + name);
        return get(code);
    }

    @Transactional
    public void archive(String code) {
        long id = editableId(code);
        jdbc.update("update frameworks set archived_at = now(), updated_at = now() where id = ?", id);
        audit.record(AuditEventType.FRAMEWORK_ARCHIVED, "framework", code.toUpperCase(Locale.ROOT), code.toUpperCase(Locale.ROOT));
    }

    @Transactional
    public RequirementView addRequirement(String code, RequirementInput input) {
        long frameworkId = editableId(code);
        List<String> errors = new ArrayList<>();
        RequirementInput row = validate(input, "", errors);
        if (!errors.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, errors.get(0));
        if (existingRefs(frameworkId).contains(row.clauseRef().toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(CONFLICT, "Requirement " + row.clauseRef() + " already exists.");
        }
        insert(frameworkId, List.of(row));
        audit.record(AuditEventType.FRAMEWORK_EDITED, "framework", code.toUpperCase(Locale.ROOT),
                code.toUpperCase(Locale.ROOT) + " · requirement " + row.clauseRef() + " added");
        return listRequirements(code).stream().filter(r -> r.clauseRef().equals(row.clauseRef())).findFirst()
                .orElseThrow();
    }

    // All or nothing: every row is checked first and one bad row rejects the whole file.
    @Transactional
    public int importCsv(String code, byte[] bytes) {
        long frameworkId = editableId(code);
        if (bytes == null || bytes.length == 0) throw new ResponseStatusException(BAD_REQUEST, "The file is empty.");
        if (bytes.length > MAX_CSV_BYTES) {
            throw new ResponseStatusException(BAD_REQUEST, "The file is larger than 256 KB.");
        }
        String text;
        try {
            text = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            throw new ResponseStatusException(BAD_REQUEST, "The file is not UTF-8 text.");
        }
        if (text.indexOf('\0') >= 0) throw new ResponseStatusException(BAD_REQUEST, "The file is not a text CSV.");

        List<Row> rows;
        try {
            rows = CsvReader.read(text);
        } catch (MalformedCsvException e) {
            throw new ResponseStatusException(BAD_REQUEST, e.getMessage());
        }
        if (rows.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "The file is empty.");

        Map<String, Integer> columns = header(rows.get(0));
        List<Row> data = rows.subList(1, rows.size());
        if (data.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "The file has a header but no requirements.");
        if (data.size() > MAX_CSV_ROWS) {
            throw new ResponseStatusException(BAD_REQUEST, "The file has more than " + MAX_CSV_ROWS + " requirements.");
        }

        Set<String> existing = existingRefs(frameworkId);
        Map<String, Integer> seen = new HashMap<>();
        List<String> errors = new ArrayList<>();
        List<RequirementInput> valid = new ArrayList<>();
        int width = rows.get(0).cells().size();
        for (Row row : data) {
            String at = "Line " + row.line() + ": ";
            if (row.cells().size() != width) {
                errors.add(at + "expected " + width + " columns but found " + row.cells().size() + ".");
                continue;
            }
            RequirementInput parsed = validate(new RequirementInput(
                    cell(row, columns, "id"), cell(row, columns, "title"),
                    cell(row, columns, "description"), cell(row, columns, "domain")), at, errors);
            if (parsed == null) continue;
            String key = parsed.clauseRef().toLowerCase(Locale.ROOT);
            Integer first = seen.putIfAbsent(key, row.line());
            if (first != null) {
                errors.add(at + "id " + parsed.clauseRef() + " repeats line " + first + ".");
            } else if (existing.contains(key)) {
                errors.add(at + "id " + parsed.clauseRef() + " already exists in this framework.");
            } else {
                valid.add(parsed);
            }
        }
        if (!errors.isEmpty()) {
            String shown = String.join(" ", errors.subList(0, Math.min(MAX_REPORTED_ERRORS, errors.size())));
            int more = errors.size() - MAX_REPORTED_ERRORS;
            throw new ResponseStatusException(BAD_REQUEST, "Nothing was imported. " + shown +
                    (more > 0 ? " And " + more + " more problem" + (more == 1 ? "." : "s.") : ""));
        }
        insert(frameworkId, valid);
        audit.record(AuditEventType.FRAMEWORK_IMPORTED, "framework", code.toUpperCase(Locale.ROOT),
                code.toUpperCase(Locale.ROOT) + " · " + valid.size() + " requirement(s) imported from CSV");
        return valid.size();
    }

    // ---- Helpers ----

    private long editableId(String code) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, custom, archived_at from frameworks where code = ?", code);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Framework not found.");
        Map<String, Object> f = rows.get(0);
        if (!Boolean.TRUE.equals(f.get("custom"))) {
            throw new ResponseStatusException(FORBIDDEN, "Built-in frameworks cannot be changed.");
        }
        if (f.get("archived_at") != null) {
            throw new ResponseStatusException(CONFLICT, "This framework is archived and cannot be changed.");
        }
        return ((Number) f.get("id")).longValue();
    }

    private Map<String, Integer> header(Row row) {
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < row.cells().size(); i++) {
            String name = row.cells().get(i).trim().toLowerCase(Locale.ROOT);
            if (!KNOWN_COLUMNS.contains(name)) {
                throw new ResponseStatusException(BAD_REQUEST, "Line 1: unknown column \"" + abbreviate(name) +
                        "\". Use id, title and optionally description and domain.");
            }
            if (columns.put(name, i) != null) {
                throw new ResponseStatusException(BAD_REQUEST, "Line 1: column \"" + name + "\" appears twice.");
            }
        }
        for (String required : REQUIRED_COLUMNS) {
            if (!columns.containsKey(required)) {
                throw new ResponseStatusException(BAD_REQUEST, "Line 1: the header must include an \"" + required + "\" column.");
            }
        }
        return columns;
    }

    private static String cell(Row row, Map<String, Integer> columns, String name) {
        Integer i = columns.get(name);
        return i == null ? null : row.cells().get(i);
    }

    // Returns the cleaned row, or null after adding its problems to errors.
    private static RequirementInput validate(RequirementInput in, String at, List<String> errors) {
        int before = errors.size();
        String ref = clean(in.clauseRef());
        String title = clean(in.title());
        String description = clean(in.description());
        String domain = clean(in.domain());
        if (ref.isEmpty()) errors.add(at + "id is required.");
        else if (ref.length() > 30) errors.add(at + "id is longer than 30 characters.");
        else if (!CLAUSE_REF.matcher(ref).matches()) {
            errors.add(at + "id may only use letters, digits, '.', '-' and '_'.");
        }
        if (title.isEmpty()) errors.add(at + "title is required.");
        else if (title.length() > 255) errors.add(at + "title is longer than 255 characters.");
        if (description.length() > 2000) errors.add(at + "description is longer than 2000 characters.");
        if (domain.length() > 100) errors.add(at + "domain is longer than 100 characters.");
        if (errors.size() > before) return null;
        return new RequirementInput(ref, title, description.isEmpty() ? null : description,
                domain.isEmpty() ? null : domain);
    }

    private Set<String> existingRefs(long frameworkId) {
        return new HashSet<>(jdbc.queryForList(
                "select lower(clause_ref) from requirements where framework_id = ?", String.class, frameworkId));
    }

    private void insert(long frameworkId, List<RequirementInput> rows) {
        Integer last = jdbc.queryForObject(
                "select coalesce(max(sort_order), 0) from requirements where framework_id = ?", Integer.class, frameworkId);
        int order = last == null ? 0 : last;
        List<Object[]> args = new ArrayList<>();
        for (RequirementInput r : rows) {
            args.add(new Object[]{frameworkId, r.clauseRef(), r.title(), r.description(), r.domain(), ++order});
        }
        jdbc.batchUpdate("insert into requirements (framework_id, clause_ref, title, description, domain, sort_order) " +
                "values (?, ?, ?, ?, ?, ?)", args);
        jdbc.update("update frameworks set updated_at = now() where id = ?", frameworkId);
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static String required(String value, String label, int max) {
        String v = clean(value);
        if (v.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, label + " is required.");
        if (v.length() > max) throw new ResponseStatusException(BAD_REQUEST, label + " is longer than " + max + " characters.");
        return v;
    }

    private static String optional(String value, String label, int max) {
        String v = clean(value);
        if (v.length() > max) throw new ResponseStatusException(BAD_REQUEST, label + " is longer than " + max + " characters.");
        return v.isEmpty() ? null : v;
    }

    private static String abbreviate(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "..." : s;
    }
}
