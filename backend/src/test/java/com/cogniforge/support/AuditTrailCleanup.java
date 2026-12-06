package com.cogniforge.support;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Removes the audit events each test class wrote, so the suite leaves the test database as it
 * found it. audit_events is append-only; its trigger lets a session delete rows only in a database
 * whose name ends in _test, and only after opting in with cogniforge.audit_test_cleanup.
 */
public class AuditTrailCleanup implements TestExecutionListener {

    private static final String MARK = AuditTrailCleanup.class.getName() + ".lastId";

    @Override
    public void beforeTestClass(TestContext context) {
        JdbcTemplate jdbc = jdbc(context.getApplicationContext());
        if (jdbc != null) context.setAttribute(MARK, lastId(jdbc));
    }

    @Override
    public void afterTestClass(TestContext context) {
        Object mark = context.getAttribute(MARK);
        if (mark != null && context.hasApplicationContext()) {
            JdbcTemplate jdbc = jdbc(context.getApplicationContext());
            if (jdbc != null) deleteAfter(jdbc, (Long) mark);
        }
    }

    public static long lastId(JdbcTemplate jdbc) {
        Long id = jdbc.queryForObject("select coalesce(max(id), 0) from audit_events", Long.class);
        return id == null ? 0 : id;
    }

    /** Deletes the events with an id above the given one, in one transaction. */
    public static void deleteAfter(JdbcTemplate jdbc, long lastId) {
        jdbc.execute((ConnectionCallback<Void>) con -> {
            boolean auto = con.getAutoCommit();
            con.setAutoCommit(false);
            try (Statement optIn = con.createStatement();
                 PreparedStatement delete = con.prepareStatement("delete from audit_events where id > ?")) {
                optIn.execute("set local cogniforge.audit_test_cleanup = 'on'");
                delete.setLong(1, lastId);
                delete.executeUpdate();
                con.commit();
            } catch (SQLException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(auto);
            }
            return null;
        });
    }

    private static JdbcTemplate jdbc(ApplicationContext context) {
        return context.getBeanProvider(JdbcTemplate.class).getIfAvailable();
    }
}
