-- Demo data for the development database. Run on purpose; this is NOT a Flyway migration.
-- Safe to run more than once: every insert skips rows that already exist.
-- Reads the ISO27001 framework and requirements but never changes them.
-- Demo users have no password, so nobody can sign in as them.
\set ON_ERROR_STOP on
BEGIN;

-- Users ---------------------------------------------------------------------
INSERT INTO users (email, full_name, status, role_id)
SELECT v.email, v.full_name, 'ACTIVE', r.id
FROM (VALUES
    ('amara.perera@demo.example.com',    'Amara Perera',    'SECURITY_MANAGER'),
    ('kasun.silva@demo.example.com',     'Kasun Silva',     'SECURITY_OFFICER'),
    ('dilini.fernando@demo.example.com', 'Dilini Fernando', 'IT_ADMINISTRATOR'),
    ('ruwan.jaya@demo.example.com',      'Ruwan Jayasinghe','COMPLIANCE_OFFICER'),
    ('nadee.wick@demo.example.com',      'Nadeesha Wickramasinghe', 'INTERNAL_ASSESSOR')
) AS v(email, full_name, role)
JOIN roles r ON r.name = v.role
ON CONFLICT (email) DO NOTHING;

-- Controls (3 per category) ---------------------------------------------------
INSERT INTO controls (code, name, category, status, test_frequency, description, owner_id)
SELECT v.code, v.name, v.category, v.status, v.freq, v.descr, u.id
FROM (VALUES
    ('ORG-01', 'Information security policy set', 'ORGANIZATIONAL', 'EFFECTIVE',    'ANNUALLY',
     'Top-level security policies are approved by management, published and reviewed every year.', 'amara.perera@demo.example.com'),
    ('ORG-02', 'Supplier security reviews',       'ORGANIZATIONAL', 'NEEDS_REVIEW', 'ANNUALLY',
     'Key suppliers complete a security questionnaire before onboarding and once a year.', 'ruwan.jaya@demo.example.com'),
    ('ORG-03', 'Incident response plan',          'ORGANIZATIONAL', 'EFFECTIVE',    'SEMI_ANNUALLY',
     'A documented plan with roles, contacts and steps for handling security incidents.', 'kasun.silva@demo.example.com'),
    ('PPL-01', 'Pre-employment screening',        'PEOPLE',         'EFFECTIVE',    'ANNUALLY',
     'References and identity are checked for every new starter before access is granted.', 'ruwan.jaya@demo.example.com'),
    ('PPL-02', 'Security awareness training',     'PEOPLE',         'NEEDS_REVIEW', 'ANNUALLY',
     'All staff complete security awareness training when they join and every year after.', 'kasun.silva@demo.example.com'),
    ('PPL-03', 'Leaver access removal',           'PEOPLE',         'PLANNED',      'QUARTERLY',
     'Accounts and equipment of leavers are removed or returned on their last working day.', 'dilini.fernando@demo.example.com'),
    ('PHY-01', 'Office entry badge control',      'PHYSICAL',       'EFFECTIVE',    'QUARTERLY',
     'Office doors open only with a personal badge; visitors sign in and are escorted.', 'dilini.fernando@demo.example.com'),
    ('PHY-02', 'Clear desk and clear screen',     'PHYSICAL',       'PLANNED',      'QUARTERLY',
     'Papers are locked away and screens are locked when desks are left unattended.', 'kasun.silva@demo.example.com'),
    ('PHY-03', 'Secure disposal of equipment',    'PHYSICAL',       'NEEDS_REVIEW', 'SEMI_ANNUALLY',
     'Disks are wiped or destroyed, with a certificate, before equipment leaves the company.', 'dilini.fernando@demo.example.com'),
    ('TEC-01', 'Multi-factor authentication',     'TECHNOLOGICAL',  'EFFECTIVE',    'QUARTERLY',
     'Email, VPN and admin consoles require a second factor for every user.', 'dilini.fernando@demo.example.com'),
    ('TEC-02', 'Daily backups and restore tests', 'TECHNOLOGICAL',  'INEFFECTIVE',  'MONTHLY',
     'Business systems are backed up every night and a restore is tested every month.', 'dilini.fernando@demo.example.com'),
    ('TEC-03', 'Patch management',                'TECHNOLOGICAL',  'NEEDS_REVIEW', 'MONTHLY',
     'Critical security updates are installed on servers and laptops within 14 days.', 'dilini.fernando@demo.example.com')
) AS v(code, name, category, status, freq, descr, owner)
JOIN users u ON u.email = v.owner
ON CONFLICT (code) DO NOTHING;

INSERT INTO control_requirement (control_id, requirement_id)
SELECT c.id, r.id
FROM (VALUES
    ('ORG-01', 'A.5.1'), ('ORG-02', 'A.5.19'), ('ORG-02', 'A.5.20'), ('ORG-03', 'A.5.24'), ('ORG-03', 'A.5.26'),
    ('PPL-01', 'A.6.1'), ('PPL-02', 'A.6.3'), ('PPL-03', 'A.6.5'), ('PPL-03', 'A.5.11'),
    ('PHY-01', 'A.7.2'), ('PHY-02', 'A.7.7'), ('PHY-03', 'A.7.14'),
    ('TEC-01', 'A.8.5'), ('TEC-02', 'A.8.13'), ('TEC-03', 'A.8.8')
) AS v(code, clause)
JOIN controls c ON c.code = v.code
JOIN frameworks f ON f.code = 'ISO27001'
JOIN requirements r ON r.framework_id = f.id AND r.clause_ref = v.clause
ON CONFLICT DO NOTHING;

-- Policies (one current version each, five different statuses) -----------------
INSERT INTO policies (title, category, owner_id)
SELECT v.title, v.category, u.id
FROM (VALUES
    ('Information Security Policy', 'Governance',  'amara.perera@demo.example.com'),
    ('Access Control Policy',       'Access',      'dilini.fernando@demo.example.com'),
    ('Acceptable Use Policy',       'People',      'kasun.silva@demo.example.com'),
    ('Backup and Recovery Policy',  'Operations',  'dilini.fernando@demo.example.com'),
    ('Supplier Security Policy',    'Third party', 'ruwan.jaya@demo.example.com')
) AS v(title, category, owner)
JOIN users u ON u.email = v.owner
ON CONFLICT (title) DO NOTHING;

INSERT INTO policy_versions (policy_id, version_label, change_note, author_id, status, effective_date,
                             expiry_date, submitted_at, reviewer_id, review_comment, reviewed_at)
SELECT p.id, v.label, v.note, p.owner_id, v.status, current_date + v.eff, current_date + v.eff + 365,
       CASE WHEN v.status <> 'DRAFT' THEN now() - interval '10 days' END,
       CASE WHEN v.status IN ('APPROVED', 'PUBLISHED', 'CHANGES_REQUESTED') THEN mgr.id END,
       v.comment,
       CASE WHEN v.status IN ('APPROVED', 'PUBLISHED', 'CHANGES_REQUESTED') THEN now() - interval '5 days' END
FROM (VALUES
    ('Information Security Policy', '2.0', 'Annual review, no major changes', 'PUBLISHED',         -120, NULL),
    ('Access Control Policy',       '1.0', 'Initial version for review',      'IN_REVIEW',           14, NULL),
    ('Acceptable Use Policy',       '0.1', 'First draft',                     'DRAFT',               30, NULL),
    ('Backup and Recovery Policy',  '1.0', 'Initial version for review',      'CHANGES_REQUESTED',   14,
     'Please add the restore test frequency and who signs off a restore.'),
    ('Supplier Security Policy',    '1.0', 'Initial version',                 'APPROVED',             7, NULL)
) AS v(title, label, note, status, eff, comment)
JOIN policies p ON p.title = v.title
JOIN users mgr ON mgr.email = 'amara.perera@demo.example.com'
ON CONFLICT (policy_id, version_label) DO NOTHING;

INSERT INTO policy_control (policy_id, control_id)
SELECT p.id, c.id
FROM (VALUES
    ('Information Security Policy', 'ORG-01'), ('Access Control Policy', 'TEC-01'),
    ('Access Control Policy', 'PPL-03'), ('Acceptable Use Policy', 'PHY-02'),
    ('Backup and Recovery Policy', 'TEC-02'), ('Supplier Security Policy', 'ORG-02')
) AS v(title, code)
JOIN policies p ON p.title = v.title
JOIN controls c ON c.code = v.code
ON CONFLICT DO NOTHING;

-- Evidence (8 items: submitted, approved, rejected, one approved but expired) -----
INSERT INTO evidence (control_id, title, evidence_type, collected_on, valid_until, review_status,
                      submitted_by, reviewed_by, review_comment, reviewed_at, notes)
SELECT c.id, v.title, v.etype, current_date + v.collected, current_date + v.valid, v.status,
       sub.id,
       CASE WHEN v.status <> 'SUBMITTED' THEN rev.id END,
       v.comment,
       CASE WHEN v.status <> 'SUBMITTED' THEN now() - interval '3 days' END,
       v.notes
FROM (VALUES
    ('ORG-01', 'Signed information security policy 2026',  'POLICY',      -110, 255, 'APPROVED',  NULL,
     'Board minutes with the signed approval are attached to the policy record.'),
    ('TEC-01', 'MFA enrolment report from identity provider', 'REPORT',     -12,  78, 'APPROVED',  NULL,
     'All 48 active accounts enrolled.'),
    ('PHY-01', 'Badge access log, last quarter',            'LOG',         -40,  -5, 'APPROVED',  NULL,
     'Due for a fresh export.'),
    ('PPL-02', 'Awareness training completion list',        'RECORD',       -6, 359, 'SUBMITTED', NULL,
     '41 of 48 staff completed so far.'),
    ('TEC-03', 'Server patch status export',                'CONFIGURATION', -2,  28, 'SUBMITTED', NULL, NULL),
    ('ORG-02', 'Cloud hosting supplier questionnaire',      'ASSESSMENT',   -20, 345, 'SUBMITTED', NULL, NULL),
    ('TEC-02', 'Backup restore test result, October',       'TEST_RESULT',  -35, 330, 'REJECTED',
     'The restore did not finish; please attach a successful test.', NULL),
    ('PHY-03', 'Disposal certificate for old laptops',      'RECORD',       -60, 305, 'REJECTED',
     'Certificate does not list the serial numbers.', NULL)
) AS v(code, title, etype, collected, valid, status, comment, notes)
JOIN controls c ON c.code = v.code
JOIN users sub ON sub.email = 'kasun.silva@demo.example.com'
JOIN users rev ON rev.email = 'nadee.wick@demo.example.com'
WHERE NOT EXISTS (SELECT 1 FROM evidence e WHERE e.control_id = c.id AND e.title = v.title);

-- Assessment, partly completed --------------------------------------------------
INSERT INTO assessments (title, framework_id, created_by)
SELECT 'ISO 27001 readiness review (demo)', f.id, u.id
FROM frameworks f
JOIN users u ON u.email = 'nadee.wick@demo.example.com'
WHERE f.code = 'ISO27001'
  AND NOT EXISTS (SELECT 1 FROM assessments a WHERE a.title = 'ISO 27001 readiness review (demo)');

INSERT INTO checklist_items (assessment_id, requirement_id)
SELECT a.id, r.id
FROM assessments a
JOIN requirements r ON r.framework_id = a.framework_id
WHERE a.title = 'ISO 27001 readiness review (demo)'
ON CONFLICT (assessment_id, requirement_id) DO NOTHING;

-- Record results only on items that have none yet, so a re-run keeps any later changes.
UPDATE checklist_items ci
SET result = v.result, assessed_at = now() - interval '2 days', assessed_by = u.id
FROM (VALUES
    ('A.5.1', 'PASS'), ('A.5.2', 'PASS'), ('A.5.9', 'PASS'), ('A.5.15', 'PASS'), ('A.5.24', 'PASS'),
    ('A.5.26', 'PASS'), ('A.6.1', 'PASS'), ('A.7.2', 'PASS'), ('A.8.5', 'PASS'), ('A.8.7', 'PASS'),
    ('A.5.19', 'FAIL'), ('A.6.3', 'FAIL'), ('A.6.5', 'FAIL'), ('A.8.8', 'FAIL'), ('A.8.13', 'FAIL')
) AS v(clause, result),
     assessments a, requirements r, users u
WHERE a.title = 'ISO 27001 readiness review (demo)'
  AND ci.assessment_id = a.id
  AND r.id = ci.requirement_id AND r.clause_ref = v.clause
  AND u.email = 'nadee.wick@demo.example.com'
  AND ci.result IS NULL;

INSERT INTO compliance_gaps (checklist_item_id, description, status)
SELECT ci.id, v.descr, v.status
FROM (VALUES
    ('A.5.19', 'Two key suppliers have not completed a security review', 'OPEN'),
    ('A.6.3',  'Security awareness training not completed by all staff', 'OPEN'),
    ('A.6.5',  'No checklist for removing leaver access',                'OPEN'),
    ('A.8.8',  'Critical patches older than 14 days on three servers',   'RESOLVED'),
    ('A.8.13', 'Monthly backup restore test failed in October',          'OPEN')
) AS v(clause, descr, status)
JOIN assessments a ON a.title = 'ISO 27001 readiness review (demo)'
JOIN requirements r ON r.framework_id = a.framework_id AND r.clause_ref = v.clause
JOIN checklist_items ci ON ci.assessment_id = a.id AND ci.requirement_id = r.id
ON CONFLICT (checklist_item_id) DO NOTHING;

-- Corrective actions, one per gap -----------------------------------------------
INSERT INTO corrective_actions (gap_id, title, description, assignee_id, due_date, status,
                                created_by, completed_at)
SELECT g.id, v.title, v.descr, asg.id, current_date + v.due, v.status, mgr.id,
       CASE WHEN v.status = 'DONE' THEN now() - interval '1 day' END
FROM (VALUES
    ('A.5.19', 'Send security questionnaire to remaining suppliers',
     'Cloud hosting and payroll providers still to respond.', 'ruwan.jaya@demo.example.com',      21, 'IN_PROGRESS'),
    ('A.6.3',  'Chase staff with incomplete awareness training',
     'Seven people still to finish the online module.',       'kasun.silva@demo.example.com',     14, 'OPEN'),
    ('A.6.5',  'Write and adopt a leaver checklist',
     'Agree the checklist with HR and IT and use it for every leaver.', 'dilini.fernando@demo.example.com', 30, 'OPEN'),
    ('A.8.8',  'Patch the three outdated servers',
     'Install pending critical updates and confirm with a fresh scan.', 'dilini.fernando@demo.example.com', -3, 'DONE'),
    ('A.8.13', 'Repeat the backup restore test',
     'Fix the failed job and run a full restore of the finance share.', 'dilini.fernando@demo.example.com', -2, 'IN_PROGRESS')
) AS v(clause, title, descr, assignee, due, status)
JOIN assessments a ON a.title = 'ISO 27001 readiness review (demo)'
JOIN requirements r ON r.framework_id = a.framework_id AND r.clause_ref = v.clause
JOIN checklist_items ci ON ci.assessment_id = a.id AND ci.requirement_id = r.id
JOIN compliance_gaps g ON g.checklist_item_id = ci.id
JOIN users asg ON asg.email = v.assignee
JOIN users mgr ON mgr.email = 'amara.perera@demo.example.com'
WHERE NOT EXISTS (SELECT 1 FROM corrective_actions ca WHERE ca.gap_id = g.id AND ca.title = v.title);

COMMIT;

SELECT 'controls' AS item, count(*) FROM controls WHERE code ~ '^(ORG|PPL|PHY|TEC)-0[1-3]$'
UNION ALL SELECT 'policies', count(*) FROM policies p JOIN users u ON u.id = p.owner_id WHERE u.email LIKE '%@demo.example.com'
UNION ALL SELECT 'evidence', count(*) FROM evidence e JOIN users u ON u.id = e.submitted_by WHERE u.email LIKE '%@demo.example.com'
UNION ALL SELECT 'actions', count(*) FROM corrective_actions ca JOIN users u ON u.id = ca.created_by WHERE u.email LIKE '%@demo.example.com'
UNION ALL SELECT 'assessed items', count(*) FROM checklist_items ci JOIN assessments a ON a.id = ci.assessment_id
          WHERE a.title = 'ISO 27001 readiness review (demo)' AND ci.result IS NOT NULL;
