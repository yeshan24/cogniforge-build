-- Append-only audit trail (SCRUM-12). Rows are never changed or removed by the application.
-- No foreign key to users: the trail must outlive the accounts it mentions.
CREATE TABLE audit_events (
    id            BIGSERIAL    PRIMARY KEY,
    occurred_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_user_id BIGINT,
    actor_role    VARCHAR(50),
    event_type    VARCHAR(60)  NOT NULL,
    target_type   VARCHAR(40),
    target_id     VARCHAR(100),
    outcome       VARCHAR(10)  NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE')),
    detail        VARCHAR(300)
);

CREATE INDEX audit_events_time_idx  ON audit_events (occurred_at DESC, id DESC);
CREATE INDEX audit_events_actor_idx ON audit_events (actor_user_id, occurred_at DESC);
CREATE INDEX audit_events_type_idx  ON audit_events (event_type, occurred_at DESC);

-- Database-level protection: UPDATE is always rejected. DELETE and TRUNCATE are rejected too,
-- except in a test database (name ending in _test) when the session explicitly opts in, so the
-- test suite can remove the rows it wrote. A production database never allows either.
CREATE FUNCTION audit_events_append_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'UPDATE'
       AND current_database() LIKE '%\_test'
       AND coalesce(current_setting('cogniforge.audit_test_cleanup', true), '') = 'on' THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        END IF;
        RETURN NULL;
    END IF;
    RAISE EXCEPTION 'audit_events is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER audit_events_no_change
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION audit_events_append_only();

CREATE TRIGGER audit_events_no_truncate
    BEFORE TRUNCATE ON audit_events
    FOR EACH STATEMENT EXECUTE FUNCTION audit_events_append_only();

REVOKE UPDATE, DELETE, TRUNCATE ON audit_events FROM PUBLIC;
