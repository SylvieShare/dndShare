CREATE TABLE dndshare.character_creation_receipt (
    user_id bigint NOT NULL REFERENCES dndshare.users(id) ON DELETE CASCADE,
    client_action_id uuid NOT NULL,
    character_id bigint NOT NULL,
    request_hash character(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, client_action_id)
);
