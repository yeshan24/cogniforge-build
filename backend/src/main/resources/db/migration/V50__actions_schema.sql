CREATE TABLE corrective_actions (
    id            BIGSERIAL PRIMARY KEY,
    gap_id        BIGINT       NOT NULL REFERENCES compliance_gaps (id),
    title         VARCHAR(150) NOT NULL,
    description   VARCHAR(500),
    assignee_id   BIGINT REFERENCES users (id),
    due_date      DATE         NOT NULL,
    status        VARCHAR(20)  NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN', 'IN_PROGRESS', 'DONE')),
    created_by    BIGINT       NOT NULL REFERENCES users (id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    completed_at  TIMESTAMPTZ,
    CONSTRAINT chk_action_completed CHECK ((status = 'DONE') = (completed_at IS NOT NULL))
);

CREATE INDEX idx_actions_gap ON corrective_actions (gap_id);
CREATE INDEX idx_actions_status ON corrective_actions (status);
