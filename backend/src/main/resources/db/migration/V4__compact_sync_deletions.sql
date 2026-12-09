CREATE TABLE activity_deletions (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id text NOT NULL,
    version integer NOT NULL,
    revision bigint NOT NULL,
    deleted_at_millis bigint NOT NULL,
    PRIMARY KEY (user_id, id),
    UNIQUE (user_id, revision)
);

CREATE TABLE document_deletions (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind text NOT NULL,
    id uuid NOT NULL,
    version integer NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, kind, id),
    UNIQUE (user_id, revision)
);

CREATE VIEW activity_sync_history AS
SELECT user_id,id,version,revision,deleted,deleted_at_millis,name,notes,edited_at_millis,edited_device_id,content_hash,doc
FROM activities
UNION ALL
SELECT user_id,id,version,revision,true,deleted_at_millis,NULL,NULL,deleted_at_millis,'server','',NULL
FROM activity_deletions;

CREATE VIEW document_sync_history AS
SELECT user_id,kind,id,version,revision,deleted,name,data,updated_at FROM user_documents
UNION ALL
SELECT user_id,kind,id,version,revision,true,NULL,NULL,updated_at FROM document_deletions;

CREATE INDEX activities_deleted_age ON activities(updated_at) WHERE deleted;
CREATE INDEX documents_deleted_age ON user_documents(updated_at) WHERE deleted;
CREATE INDEX sessions_expired_age ON sessions(refresh_expires_at);
CREATE INDEX sessions_revoked_age ON sessions(revoked_at) WHERE revoked_at IS NOT NULL;
