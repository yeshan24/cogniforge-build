-- Framework catalogue: seeded frameworks (custom = false) are read-only; custom ones can be
-- edited and archived. Numbered in the controls range because it alters V20's tables: a V1x
-- file would run before V20 on a fresh database.

ALTER TABLE frameworks
    ADD COLUMN description VARCHAR(1000),
    ADD COLUMN custom      BOOLEAN     NOT NULL DEFAULT false,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD COLUMN created_by  BIGINT REFERENCES users (id),
    ADD COLUMN updated_at  TIMESTAMPTZ;

-- Groups above requirements, e.g. NIST CSF Functions (no parent) and Categories (parent = Function).
CREATE TABLE framework_sections (
    id            BIGSERIAL PRIMARY KEY,
    framework_id  BIGINT       NOT NULL REFERENCES frameworks (id),
    parent_id     BIGINT REFERENCES framework_sections (id),
    ref           VARCHAR(30)  NOT NULL,
    name          VARCHAR(150) NOT NULL,
    description   VARCHAR(1000),
    sort_order    INT          NOT NULL,
    UNIQUE (framework_id, ref)
);

ALTER TABLE requirements
    ADD COLUMN section_id  BIGINT REFERENCES framework_sections (id),
    ADD COLUMN domain      VARCHAR(100),
    ADD COLUMN description VARCHAR(2000),
    ADD COLUMN sort_order  INT NOT NULL DEFAULT 0;

-- Display order. ISO refs (A.5.2) keep their numeric order (A.5.2 before A.5.10).
UPDATE requirements r
SET sort_order = o.rn
FROM (SELECT id,
             row_number() OVER (PARTITION BY framework_id
                                ORDER BY string_to_array(substring(clause_ref from 3), '.')::int[]) AS rn
      FROM requirements
      WHERE clause_ref ~ '^A\.[0-9]+(\.[0-9]+)*$') o
WHERE o.id = r.id;

CREATE INDEX idx_requirements_order ON requirements (framework_id, sort_order);
