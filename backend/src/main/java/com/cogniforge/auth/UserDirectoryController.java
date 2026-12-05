package com.cogniforge.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Active users as owner choices (controls, actions). Any signed-in user may read it.
// Only id, name and role are returned: no email or other personal data.
@RestController
@RequestMapping("/api/users")
public class UserDirectoryController {

    public record UserOption(long id, String fullName, String role) {}

    private final JdbcTemplate jdbc;

    public UserDirectoryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<UserOption> active() {
        return jdbc.query("""
                select u.id, u.full_name, r.name as role
                from users u join roles r on r.id = u.role_id
                where u.status = 'ACTIVE'
                order by u.full_name
                """,
                (rs, n) -> new UserOption(rs.getLong("id"), rs.getString("full_name"), rs.getString("role")));
    }
}
