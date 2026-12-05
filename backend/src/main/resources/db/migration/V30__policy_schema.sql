CREATE TABLE policies (
    id          BIGSERIAL PRIMARY KEY,
    title       VARCHAR(150) NOT NULL UNIQUE,
    category    VARCHAR(50)  NOT NULL,
    owner_id    BIGINT       NOT NULL REFERENCES users (id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE policy_versions (
    id              BIGSERIAL PRIMARY KEY,
    policy_id       BIGINT       NOT NULL REFERENCES policies (id),
    version_label   VARCHAR(20)  NOT NULL,
    change_note     VARCHAR(255) NOT NULL,
    author_id       BIGINT       NOT NULL REFERENCES users (id),
    status          VARCHAR(20)  NOT NULL DEFAULT 'DRAFT'
                    CHECK (status IN ('DRAFT', 'IN_REVIEW', 'CHANGES_REQUESTED',
                                      'APPROVED', 'PUBLISHED', 'SUPERSEDED')),
    file_name       VARCHAR(255),
    effective_date  DATE         NOT NULL,
    expiry_date     DATE         NOT NULL,
    submitted_at    TIMESTAMPTZ,
    reviewer_id     BIGINT REFERENCES users (id),
    review_comment  VARCHAR(500),
    reviewed_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (policy_id, version_label),
    CONSTRAINT chk_policy_dates CHECK (expiry_date > effective_date)
);

CREATE TABLE policy_control (
    policy_id   BIGINT NOT NULL REFERENCES policies (id) ON DELETE CASCADE,
    control_id  BIGINT NOT NULL REFERENCES controls (id) ON DELETE CASCADE,
    PRIMARY KEY (policy_id, control_id)
);

CREATE INDEX idx_policy_versions_policy ON policy_versions (policy_id);
CREATE INDEX idx_policy_versions_status ON policy_versions (status);
