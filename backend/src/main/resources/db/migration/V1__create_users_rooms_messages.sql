create table users (
    id            uuid primary key,
    username      text        not null,
    display_name  text        not null,
    password_hash text        not null,
    created_at    timestamptz not null,
    constraint users_username_key unique (username),
    constraint users_username_check check (username ~ '^[a-z0-9_]{3,32}$'),
    constraint users_display_name_check check (char_length(display_name) between 1 and 64 and display_name ~ '\S')
);

create table rooms (
    id               uuid primary key,
    name             text        not null,
    created_by       uuid        not null references users (id),
    last_message_seq bigint      not null default 0,
    created_at       timestamptz not null,
    constraint rooms_name_key unique (name),
    constraint rooms_name_check check (char_length(name) between 1 and 64 and name ~ '\S'),
    constraint rooms_last_message_seq_check check (last_message_seq >= 0)
);

-- keyset pagination of rooms, newest first
create index rooms_created_at_id_idx on rooms (created_at desc, id desc);

create table messages (
    id                uuid primary key,
    room_id           uuid        not null references rooms (id),
    seq               bigint      not null,
    author_id         uuid        not null references users (id),
    text              text        not null,
    client_message_id text,
    created_at        timestamptz not null,
    -- also used for keyset pagination of messages (room_id = ? and seq < ? order by seq desc)
    constraint messages_room_id_seq_key unique (room_id, seq),
    -- idempotent sending; NULLs never collide, so no partial index is needed
    constraint messages_room_id_author_id_client_message_id_key unique (room_id, author_id, client_message_id),
    constraint messages_seq_check check (seq > 0),
    constraint messages_text_check check (char_length(text) between 1 and 4000 and text ~ '\S'),
    constraint messages_client_message_id_check check (char_length(client_message_id) between 1 and 64)
);
