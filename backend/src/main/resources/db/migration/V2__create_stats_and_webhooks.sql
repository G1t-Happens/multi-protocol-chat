-- statistics per room: a read model that only the consumer of message events writes. A row exists
-- once the first message of the room is counted
create table room_stats (
    room_id         uuid primary key references rooms (id),
    message_count   bigint      not null,
    last_message_at timestamptz not null,
    constraint room_stats_message_count_check check (message_count > 0)
);

-- events a consumer has applied, so a redelivered event is only applied once
create table processed_events (
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null,
    constraint processed_events_pkey primary key (consumer, event_id)
);

-- outgoing webhooks: every message of the room is posted to the URL, signed with the secret
create table webhooks (
    id                   uuid primary key,
    room_id              uuid        not null references rooms (id),
    url                  text        not null,
    secret               text        not null,
    active               boolean     not null,
    consecutive_failures integer     not null,
    created_at           timestamptz not null,
    constraint webhooks_url_check check (char_length(url) <= 2048),
    constraint webhooks_consecutive_failures_check check (consecutive_failures >= 0)
);
create index webhooks_room_id_idx on webhooks (room_id);

-- one delivery per webhook and event, its ID is the webhook-id header of every attempt
create table webhook_deliveries (
    id               uuid primary key,
    webhook_id       uuid        not null references webhooks (id) on delete cascade,
    event_id         uuid        not null,
    status           text        not null,
    attempts         integer     not null,
    last_status_code integer,
    last_error       text,
    created_at       timestamptz not null,
    updated_at       timestamptz not null,
    constraint webhook_deliveries_webhook_id_event_id_key unique (webhook_id, event_id),
    constraint webhook_deliveries_status_check check (status in ('PENDING', 'SUCCESS', 'FAILED')),
    constraint webhook_deliveries_attempts_check check (attempts >= 0),
    constraint webhook_deliveries_last_error_check check (char_length(last_error) <= 200)
);
create index webhook_deliveries_webhook_id_created_at_id_idx
    on webhook_deliveries (webhook_id, created_at desc, id desc);
create index webhook_deliveries_event_id_idx on webhook_deliveries (event_id);

-- incoming hooks: a bot posts signed messages to the room, in the name of the hook's creator
create table incoming_hooks (
    id         uuid primary key,
    room_id    uuid        not null references rooms (id),
    secret     text        not null,
    created_by uuid        not null references users (id),
    created_at timestamptz not null
);
create index incoming_hooks_room_id_idx on incoming_hooks (room_id);
