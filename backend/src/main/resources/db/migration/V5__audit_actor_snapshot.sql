-- Snapshot of the actor's display name and email at the time of the event (SCRUM-12), so a later
-- rename or email change does not rewrite history. actor_user_id stays for linking.
ALTER TABLE audit_events
    ADD COLUMN actor_name  VARCHAR(150),
    ADD COLUMN actor_email VARCHAR(255);

-- One-off backfill of rows written before this migration, from the accounts as they are now.
-- The append-only trigger is switched off only for this statement, inside the migration's transaction.
ALTER TABLE audit_events DISABLE TRIGGER audit_events_no_change;
UPDATE audit_events a
   SET actor_name = u.full_name, actor_email = u.email
  FROM users u
 WHERE u.id = a.actor_user_id;
ALTER TABLE audit_events ENABLE TRIGGER audit_events_no_change;
