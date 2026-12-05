-- Removes rows that backend tests left in the development database (before tests had their own
-- database). Deletes ONLY rows matching the names, codes and emails the tests use; nothing else.
-- Never touches the ISO27001 framework, its requirements or the demo seed.
-- Safe to run more than once. psql prints "DELETE n" for each step.
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE t_controls ON COMMIT DROP AS
SELECT id FROM controls
WHERE (name = 'Evidence test control'   AND code ~ '^EVD-[0-9A-F]{8}$')
   OR (name = 'Test control'            AND code ~ '^(TST-[0-9A-F]{8}|C[0-9]{1,9})$')
   OR (name = 'Library control'         AND code ~ '^(LIB-[0-9A-F]{8}|CTL-[0-9]{3,8})$')
   OR (name = 'Mapped control'          AND code ~ '^MAP-[0-9A-F]{8}$')
   OR (name = 'Paging control'          AND code ~ '^PG-[0-9A-F]{8}$')
   OR (name = 'Policy test control'     AND code ~ '^POLTEST-[0-9]+$')
   OR (name = 'Evidence screen control' AND code ~ '^EVSTEST-[0-9]+$');

CREATE TEMP TABLE t_policies ON COMMIT DROP AS
SELECT id FROM policies
WHERE title LIKE 'Policy test %' OR title LIKE 'Library policy %' OR title LIKE 'Evidence screen test %';

CREATE TEMP TABLE t_frameworks ON COMMIT DROP AS
SELECT id FROM frameworks WHERE name = 'Test framework' AND code ~ '^T[0-9]{1,9}$';

CREATE TEMP TABLE t_assessments ON COMMIT DROP AS
SELECT id FROM assessments
WHERE title IN ('Test assessment', 'Action test', 'Req test')
   OR framework_id IN (SELECT id FROM t_frameworks);

CREATE TEMP TABLE t_gaps ON COMMIT DROP AS
SELECT g.id FROM compliance_gaps g
JOIN checklist_items ci ON ci.id = g.checklist_item_id
WHERE ci.assessment_id IN (SELECT id FROM t_assessments);

DELETE FROM corrective_actions WHERE gap_id IN (SELECT id FROM t_gaps);
DELETE FROM compliance_gaps    WHERE id IN (SELECT id FROM t_gaps);
DELETE FROM assessments        WHERE id IN (SELECT id FROM t_assessments);  -- cascades to checklist items
DELETE FROM evidence
WHERE control_id IN (SELECT id FROM t_controls)
   OR title LIKE 'Evidence screen test %';
UPDATE evidence SET policy_id = NULL WHERE policy_id IN (SELECT id FROM t_policies);
DELETE FROM policy_versions WHERE policy_id IN (SELECT id FROM t_policies);
DELETE FROM policies        WHERE id IN (SELECT id FROM t_policies);       -- cascades to policy links
DELETE FROM controls        WHERE id IN (SELECT id FROM t_controls);       -- cascades to mappings
DELETE FROM requirements    WHERE framework_id IN (SELECT id FROM t_frameworks);
DELETE FROM frameworks      WHERE id IN (SELECT id FROM t_frameworks);

-- Test users, only when nothing else still refers to them.
DELETE FROM users u
WHERE (u.email IN ('officer@example.com', 'manager@example.com', 'reviewer@example.com',
                   'submitter@example.com', 'tester@example.com', 'req-tester@example.com',
                   'evstest-officer@example.com', 'evstest-assessor@example.com')
       OR u.email LIKE 'useradmin-test-%@example.com'
       OR u.email LIKE 'loginsec-test-%@example.com'
       OR u.email ~ '^lib-[0-9a-f]{8}@example\.test$')
  AND NOT EXISTS (SELECT 1 FROM controls          WHERE owner_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM policies          WHERE owner_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM policy_versions   WHERE author_id = u.id OR reviewer_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM evidence          WHERE submitted_by = u.id OR reviewed_by = u.id)
  AND NOT EXISTS (SELECT 1 FROM assessments       WHERE created_by = u.id)
  AND NOT EXISTS (SELECT 1 FROM checklist_items   WHERE assessed_by = u.id)
  AND NOT EXISTS (SELECT 1 FROM corrective_actions WHERE assignee_id = u.id OR created_by = u.id);

COMMIT;
