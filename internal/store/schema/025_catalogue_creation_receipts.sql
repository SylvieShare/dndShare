CREATE TABLE dndshare.catalogue_creation_receipt (
    user_id bigint NOT NULL REFERENCES dndshare.users(id) ON DELETE CASCADE,
    client_action_id uuid NOT NULL,
    entity_kind text NOT NULL CHECK (entity_kind IN ('item', 'suggest')),
    entity_id bigint NOT NULL,
    request_hash character(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, client_action_id)
);
