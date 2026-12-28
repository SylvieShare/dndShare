CREATE TABLE dndshare.character_snapshot_receipt (
    source_id bigint NOT NULL REFERENCES dndshare."char"(id) ON DELETE CASCADE,
    client_action_id uuid NOT NULL,
    copy_id bigint NOT NULL UNIQUE REFERENCES dndshare."char"(id) ON DELETE CASCADE,
    request_hash character(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (source_id, client_action_id)
);
