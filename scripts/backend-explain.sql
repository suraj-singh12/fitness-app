-- Seeds synthetic data and prints EXPLAIN (ANALYZE, BUFFERS) for the backend's hot queries. Run by scripts/backend-explain.sh.
-- Synthetic only: one large account (5000 activities, 3 streams of 300 points each = 4.5 million points, the same order as a heavy real user),
-- 100 small accounts with 200 activities (no streams), 30000 sessions, and a few hundred documents.
\set ON_ERROR_STOP on
\timing off
INSERT INTO users SELECT ('00000000-0000-4000-8000-' || lpad(g::text, 12, '0'))::uuid, 'u' || g || '@example.test', 'x', now() FROM generate_series(1, 101) g;
INSERT INTO sync_counters (user_id, last_revision, last_doc_revision)
  SELECT id, CASE WHEN id = '00000000-0000-4000-8000-000000000001' THEN 5000 ELSE 200 END, 300 FROM users ON CONFLICT (user_id) DO UPDATE SET last_revision = EXCLUDED.last_revision, last_doc_revision = EXCLUDED.last_doc_revision;
INSERT INTO activities (user_id, id, version, revision, deleted, device_id, type, started_at_millis, ended_at_millis, name, edited_at_millis, edited_device_id, content_hash, doc, created_at, updated_at)
  SELECT u.id, 'a' || n, 1, n, false, 'd', (ARRAY['RUN','WALK','RIDE'])[1 + n % 3], 1600000000000 + n * 3600000::bigint, 1600000000000 + n * 3600000::bigint + 1800000, 'Activity ' || n, 1, 'd', md5(n::text),
         jsonb_build_object('summary', jsonb_build_object('distanceMeters', 5000, 'padding', repeat('x', 400))), now(), now()
  FROM users u, generate_series(1, 5000) n WHERE (u.id = '00000000-0000-4000-8000-000000000001' AND n <= 5000) OR (u.id <> '00000000-0000-4000-8000-000000000001' AND n <= 200);
INSERT INTO activity_streams (user_id, activity_id, kind, unit, t_millis, vals)
  SELECT '00000000-0000-4000-8000-000000000001', 'a' || n, k, 'u', ARRAY(SELECT 1600000000000 + n * 3600000::bigint + i * 1000 FROM generate_series(1, 300) i), ARRAY(SELECT random() FROM generate_series(1, 300) i)
  FROM generate_series(1, 5000) n, unnest(ARRAY['LATITUDE', 'LONGITUDE', 'HEART_RATE']) k;
INSERT INTO sessions (id, user_id, access_hash, refresh_hash, previous_refresh_hash, access_expires_at, refresh_expires_at, created_at)
  SELECT gen_random_uuid(), ('00000000-0000-4000-8000-' || lpad((1 + g % 101)::text, 12, '0'))::uuid, decode(md5('a' || g), 'hex'), decode(md5('r' || g), 'hex'), CASE WHEN g % 2 = 0 THEN decode(md5('p' || g), 'hex') END,
         now() - interval '1 day', now() + interval '20 days', now() FROM generate_series(1, 30000) g;
INSERT INTO user_documents (user_id, kind, id, name, data, version, revision, created_at, updated_at)
  SELECT '00000000-0000-4000-8000-000000000001', (ARRAY['goal','workout','plan'])[1 + n % 3], gen_random_uuid(), 'Doc ' || n, '{}', 1, n, now() + n * interval '1 second', now() FROM generate_series(1, 300) n;
ANALYZE;
SELECT 'activities ' || count(*) || ', stream rows ' || (SELECT count(*) FROM activity_streams) || ', stream points ' || (SELECT sum(cardinality(t_millis)) FROM activity_streams) || ', sessions ' || (SELECT count(*) FROM sessions) || ', table sizes: activities ' || pg_size_pretty(pg_table_size('activities')) || ', streams ' || pg_size_pretty(pg_table_size('activity_streams')) FROM activities;

\echo '### Q1 change feed page (SyncService.changes): big user, since=4900'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND revision > 4900 ORDER BY revision LIMIT 51;
\echo '### Q1b change feed first sync: since=0 limit 51'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND revision > 0 ORDER BY revision LIMIT 51;
\echo '### Q2 activity list first page'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc, started_at_millis FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND NOT deleted ORDER BY started_at_millis DESC, id DESC LIMIT 26;
\echo '### Q2b activity list with cursor and date range'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc, started_at_millis FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND NOT deleted AND started_at_millis >= 1610000000000 AND started_at_millis < 1615000000000 AND (started_at_millis, id) < (1612000000000, 'a999') ORDER BY started_at_millis DESC, id DESC LIMIT 26;
\echo '### Q2c activity list filtered by type'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc, started_at_millis FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND NOT deleted AND type = 'WALK' ORDER BY started_at_millis DESC, id DESC LIMIT 26;
\echo '### Q2d activity list name search (ILIKE)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc, started_at_millis FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND NOT deleted AND name ILIKE '%ity 49%' ORDER BY started_at_millis DESC, id DESC LIMIT 26;
\echo '### Q3 stream fetch for a page of 50 activities'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT activity_id, kind, unit, source, t_millis, vals FROM activity_streams WHERE user_id = '00000000-0000-4000-8000-000000000001' AND activity_id = ANY(ARRAY(SELECT 'a' || n FROM generate_series(4900, 4949) n)) ORDER BY activity_id, kind;
\echo '### Q4 quota check run on every push (SyncService.push)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT (SELECT count(*) FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND NOT deleted), (SELECT coalesce(sum(cardinality(t_millis)), 0) FROM activity_streams WHERE user_id = '00000000-0000-4000-8000-000000000001');
\echo '### Q5 single activity lookup'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, version, revision, deleted, deleted_at_millis, name, notes, edited_at_millis, doc FROM activities WHERE user_id = '00000000-0000-4000-8000-000000000001' AND id = 'a2500';
\echo '### Q6 document change feed (UNION of documents and profile)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT revision, kind, id::text AS id, version, deleted, name, data, updated_at FROM user_documents WHERE user_id = '00000000-0000-4000-8000-000000000001' AND revision > 250 UNION ALL SELECT revision, 'profile', 'profile', version, false, 'Profile', data, updated_at FROM profiles WHERE user_id = '00000000-0000-4000-8000-000000000001' AND revision > 250 ORDER BY revision LIMIT 51;
\echo '### Q7 document list'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT * FROM user_documents WHERE user_id = '00000000-0000-4000-8000-000000000001' AND kind = 'goal' AND NOT deleted ORDER BY created_at, id LIMIT 26;
\echo '### Q8 authenticate: access token lookup (every request)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, user_id FROM sessions WHERE access_hash = decode(md5('a77'), 'hex') AND revoked_at IS NULL AND access_expires_at > now() - interval '2 days';
\echo '### Q9 refresh: lookup by current refresh token'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, user_id, refresh_expires_at, revoked_at FROM sessions WHERE refresh_hash = decode(md5('r77'), 'hex') FOR UPDATE;
\echo '### Q10 refresh: lookup by previous refresh token (reuse detection)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, user_id, refresh_hash, refresh_expires_at, revoked_at, last_refreshed_at FROM sessions WHERE previous_refresh_hash = decode(md5('p78'), 'hex') FOR UPDATE;
\echo '### Q11 session list'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, device_label, created_at, last_refreshed_at FROM sessions WHERE user_id = '00000000-0000-4000-8000-000000000005' AND revoked_at IS NULL AND refresh_expires_at > now() ORDER BY created_at;
\echo '### Q12 login: user by lower(email)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF) SELECT id, password_hash FROM users WHERE lower(email) = 'u50@example.test';
