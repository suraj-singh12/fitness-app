-- Backend schema, version 1. Every owned table carries user_id and every query filters on it (user isolation).
CREATE TABLE users (
    id            uuid PRIMARY KEY,
    email         text NOT NULL,
    password_hash text NOT NULL,
    created_at    timestamptz NOT NULL
);
CREATE UNIQUE INDEX users_email_lower_uq ON users (lower(email));

CREATE TABLE sessions (
    id                    uuid PRIMARY KEY,
    user_id               uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_label          text,
    access_hash           bytea NOT NULL UNIQUE,
    refresh_hash          bytea NOT NULL UNIQUE,
    previous_refresh_hash bytea,
    access_expires_at     timestamptz NOT NULL,
    refresh_expires_at    timestamptz NOT NULL,
    created_at            timestamptz NOT NULL,
    last_refreshed_at     timestamptz,
    revoked_at            timestamptz
);
CREATE INDEX sessions_user_idx ON sessions (user_id);

-- One row per user. Locked FOR UPDATE by a push so revisions are assigned serially and without gaps per user.
CREATE TABLE sync_counters (
    user_id       uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    last_revision bigint NOT NULL DEFAULT 0
);

CREATE TABLE activities (
    user_id          uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    id               text NOT NULL,
    version          integer NOT NULL CHECK (version >= 1),
    revision         bigint NOT NULL,
    deleted          boolean NOT NULL DEFAULT false,
    deleted_at_millis bigint,
    device_id        text NOT NULL,
    type             text,
    started_at_millis bigint,
    ended_at_millis  bigint,
    name             text,
    notes            text,
    edited_at_millis bigint NOT NULL,
    edited_device_id text NOT NULL,
    content_hash     text NOT NULL,
    doc              jsonb,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    PRIMARY KEY (user_id, id),
    UNIQUE (user_id, revision),
    CONSTRAINT activities_live_has_content CHECK (deleted OR (type IS NOT NULL AND started_at_millis IS NOT NULL AND ended_at_millis IS NOT NULL AND doc IS NOT NULL))
);
CREATE INDEX activities_user_started_idx ON activities (user_id, started_at_millis DESC, id DESC);

CREATE TABLE activity_streams (
    user_id     uuid NOT NULL,
    activity_id text NOT NULL,
    kind        text NOT NULL,
    unit        text NOT NULL,
    source      text,
    t_millis    bigint[] NOT NULL,
    vals        double precision[] NOT NULL,
    PRIMARY KEY (user_id, activity_id, kind),
    FOREIGN KEY (user_id, activity_id) REFERENCES activities (user_id, id) ON DELETE CASCADE
);

CREATE TABLE profiles (
    user_id    uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    data       jsonb NOT NULL,
    version    integer NOT NULL,
    updated_at timestamptz NOT NULL
);

-- Goals, workouts and training plans share one shape: a named JSON document per user.
CREATE TABLE user_documents (
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind       text NOT NULL CHECK (kind IN ('goal', 'workout', 'plan')),
    id         uuid NOT NULL,
    name       text NOT NULL,
    data       jsonb NOT NULL,
    version    integer NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, kind, id)
);
CREATE INDEX user_documents_list_idx ON user_documents (user_id, kind, created_at, id);
