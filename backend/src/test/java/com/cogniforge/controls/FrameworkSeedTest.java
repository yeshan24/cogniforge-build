package com.cogniforge.controls;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Runs against the test database (name ending in _test).
@SpringBootTest
class FrameworkSeedTest {

    // md5 of "clause_ref|title" lines (byte order) of the 93 rows in V21__seed_iso27001.sql.
    private static final String ISO27001_FINGERPRINT = "aef8a25cc2e10ad695e2005d56929c14";

    @Autowired
    JdbcTemplate jdbc;

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void iso27001SeedLoadsAll93Clauses() {
        assertThat(count("select count(*) from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = 'ISO27001'")).isEqualTo(93);
    }

    @Test
    void iso27001IsUnchanged() {
        Map<String, Object> f = jdbc.queryForMap(
                "select name, version, custom, archived_at from frameworks where code = 'ISO27001'");
        assertThat(f.get("name")).isEqualTo("ISO/IEC 27001 Information Security Management");
        assertThat(f.get("version")).isEqualTo("2022");
        assertThat(f.get("custom")).isEqualTo(false);
        assertThat(f.get("archived_at")).isNull();

        String fingerprint = jdbc.queryForObject("""
                select md5(string_agg(r.clause_ref || '|' || r.title, E'\\n' order by r.clause_ref collate "C"))
                from requirements r join frameworks f on f.id = r.framework_id
                where f.code = 'ISO27001'
                """, String.class);
        assertThat(fingerprint).isEqualTo(ISO27001_FINGERPRINT);
        assertThat(count("select count(*) from requirements r join frameworks f on f.id = r.framework_id " +
                "where f.code = 'ISO27001' and r.section_id is not null")).isZero();
    }

    @Test
    void clauseReferencesAreUniqueWithinEachFramework() {
        assertThat(count("select count(*) - count(distinct (framework_id, clause_ref)) from requirements")).isZero();
    }

    @Test
    void nistCsf2HasSixFunctions22CategoriesAnd106Subcategories() {
        Map<String, Object> f = jdbc.queryForMap(
                "select id, name, version, custom from frameworks where code = 'NIST_CSF'");
        long id = ((Number) f.get("id")).longValue();
        assertThat(f.get("version")).isEqualTo("2.0");
        assertThat(f.get("custom")).isEqualTo(false);

        List<String> functions = jdbc.queryForList(
                "select ref from framework_sections where framework_id = ? and parent_id is null order by sort_order",
                String.class, id);
        assertThat(functions).containsExactly("GV", "ID", "PR", "DE", "RS", "RC");
        assertThat(count("select count(*) from framework_sections where framework_id = ? and parent_id is not null", id))
                .isEqualTo(22);
        assertThat(count("select count(*) from requirements where framework_id = ?", id)).isEqualTo(106);

        // Subcategories per Function in CSWP 29 Appendix A.
        List<Map<String, Object>> perFunction = jdbc.queryForList("""
                select p.ref, count(r.id) as n
                from requirements r
                join framework_sections s on s.id = r.section_id
                join framework_sections p on p.id = s.parent_id
                where r.framework_id = ?
                group by p.ref, p.sort_order order by p.sort_order
                """, id);
        assertThat(perFunction).extracting(m -> m.get("ref") + "=" + m.get("n"))
                .containsExactly("GV=31", "ID=21", "PR=22", "DE=11", "RS=13", "RC=8");

        // Every Subcategory sits under the Category its identifier names.
        assertThat(count("""
                select count(*) from requirements r join framework_sections s on s.id = r.section_id
                where r.framework_id = ? and split_part(r.clause_ref, '-', 1) <> s.ref
                """, id)).isZero();
        assertThat(jdbc.queryForObject(
                "select title from requirements where framework_id = ? and clause_ref = 'GV.OC-01'", String.class, id))
                .isEqualTo("The organizational mission is understood and informs cybersecurity risk management");
    }
}
