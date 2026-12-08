-- Refresh reuse detection looks sessions up by previous_refresh_hash (AuthService.refresh). Without an index that is a sequential scan of the
-- whole sessions table on every refresh of a rotated token (EXPLAIN ANALYZE in evidence/backend-db/explain.md, query Q10: 30000 rows scanned).
-- Partial, because most rows never rotated and the column is NULL there.
CREATE INDEX sessions_previous_refresh_idx ON sessions (previous_refresh_hash) WHERE previous_refresh_hash IS NOT NULL;
