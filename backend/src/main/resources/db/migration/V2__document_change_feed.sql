-- Change feed for goals, workouts, plans and the profile (ADR 0014). Documents get their own per-user revision counter, so the activity
-- feed and its cursor are untouched. A deleted document stays as a tombstone so other devices learn about the deletion.
ALTER TABLE sync_counters ADD COLUMN last_doc_revision bigint NOT NULL DEFAULT 0;
ALTER TABLE user_documents ADD COLUMN revision bigint, ADD COLUMN deleted boolean NOT NULL DEFAULT false;
ALTER TABLE profiles ADD COLUMN revision bigint;

-- Existing rows get revisions in creation order, profiles after documents of the same age, so a first pull from 0 returns everything.
WITH all_rows AS (
    SELECT user_id, 'doc'::text AS src, kind, id::text AS rid, created_at AS ts FROM user_documents
    UNION ALL
    SELECT user_id, 'profile'::text, 'profile'::text, 'profile'::text, updated_at FROM profiles
), numbered AS (
    SELECT *, row_number() OVER (PARTITION BY user_id ORDER BY ts, src, kind, rid) AS n FROM all_rows
), docs AS (
    UPDATE user_documents d SET revision = n.n FROM numbered n WHERE n.src = 'doc' AND d.user_id = n.user_id AND d.kind = n.kind AND d.id::text = n.rid RETURNING 1
), profs AS (
    UPDATE profiles p SET revision = n.n FROM numbered n WHERE n.src = 'profile' AND p.user_id = n.user_id RETURNING 1
)
INSERT INTO sync_counters (user_id, last_doc_revision)
SELECT user_id, count(*) FROM all_rows GROUP BY user_id
ON CONFLICT (user_id) DO UPDATE SET last_doc_revision = EXCLUDED.last_doc_revision;

ALTER TABLE user_documents ALTER COLUMN revision SET NOT NULL;
ALTER TABLE profiles ALTER COLUMN revision SET NOT NULL;
CREATE UNIQUE INDEX user_documents_revision_idx ON user_documents (user_id, revision);
CREATE UNIQUE INDEX profiles_revision_idx ON profiles (user_id, revision);
