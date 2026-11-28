# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Playground inspector, tab "Wire": every request and frame of every protocol as it travelled, with headers and body, SSE events as the server writes them, the graphql-ws protocol from `connection_init` to `next`, and hRPC as a hex dump next to the decoded protobuf. Selecting a message keeps only its entries. Tokens, tickets and passwords appear shortened.
- Playground inspector, tab "Server": each sent message starts its own trace with a W3C `traceparent`, and the inspector draws it as a waterfall: the request, the delivery to every open stream, the publish to RabbitMQ and both consumers.
- `GET /dev/traces/{traceId}` serves the spans of the 100 most recent traces from memory, only with `chat.traces.enabled` (dev profile), so the playground needs no tracing backend.
- Span `room deliver` per subscription and live message: the wait in its buffer, tagged with the transport, as a child of the sending request. With an OTLP export it shows the fan-out in production as well.

### Changed

- CORS allows the request header `traceparent`.
- NullAway checks the tests as well: every test package is null-marked, and the contract clients check for missing response bodies explicitly. All tests register and log in through one helper.
- A settled webhook delivery refuses every further change, not only another attempt.
- The OpenAPI descriptions take the limits of rooms, messages and hooks from the code.
- The GraphQL schema describes every type, field and argument, and the stream messages of `chat.proto` mark their required fields with `field_behavior`. `Message` marks the fields that the server assigns as `OUTPUT_ONLY`, as `User` and `Room` do.
- Quality gates: Spotless wraps long string literals as google-java-format does, so no line of code exceeds 100 columns, and the architecture rules forbid every system clock of java.time outside the clock configuration: `now()` and `now(ZoneId)` of all its types, every factory `Clock.system…` and `Clock.tick…` for a system clock, and `InstantSource.system()`.
- The Vite dev server of the playground insists on port 5173, the origin that the dev profile allows, instead of moving to another port.
- The README starts with what the playground shows and keeps only what matters to get going.
- gRPC pings a connection on which nothing arrived for 30 seconds (`spring.grpc.server.keepalive.time`), so the streams of a client that vanished without closing end within a minute instead of after two hours.

### Fixed

- Playground: a feed closed while it waited for its stream ticket, as on a quick switch of the receiving protocol, opened its connection anyway. It went on delivering messages and left its subscription on the server open (SSE, WebSocket, hRPC). Switching while the history of a room loads no longer replays the room from its first message, and a display name that could not be loaded is asked for again.
- Texts (messages, room and display names, `clientMessageId`) with a control character other than tab and line breaks, or with half of a surrogate pair, are invalid input in every protocol, and so is a text of no-break spaces alone. PostgreSQL cannot store `U+0000` and took a text of `U+0085` for blank, and its JDBC driver turned a lone surrogate into `?`: such a text ended as an unexpected error with a log entry each, in a chat session it ended the session, and the answer to a text with a lone surrogate differed from what was stored.
- A login whose credentials could not be checked, for example while the database is unreachable, is an unexpected error (500, `internal`, logged once) instead of "Invalid username or password" without any log entry. A username that no account can have is refused without asking the database.
- Chat sessions (WebSocket, gRPC, hRPC): leaving a room and joining it again right away, while a message of the room was still on its way to the client, acknowledged the join without opening a feed, and no further message of the room arrived.
- Errors that the servlet container answers itself, such as a path that the firewall of Spring Security rejects for a semicolon or an encoded period, or a request body that stops arriving (408), are problem details, and below `/chat.v1.` hRPC errors, instead of Spring Boot's own JSON.
- hRPC: a request body that cannot be read, because the client went away or stalled, no longer shows up in the log as an unexpected error with a stack trace.
- Playground: an hRPC stream removes its listener from the abort signal when it closes, instead of leaving one behind per connection, and error texts and links reach a contrast of 4.5:1 in dark mode as well.

### Removed

- The architecture decision records in `docs/adr`; the code and `docs/PROTOCOLS.md` explain the decisions that matter.

### Security

- A client of a chat session that sends commands but reads none of the replies loses the session once 256 replies are unread (`chat.transport.reply-buffer`): with `RESOURCE_EXHAUSTED`, an hRPC error frame `resource_exhausted` or the WebSocket close code 1008. Before, gRPC kept every reply that its client did not read in memory, without limit.
- `compose.yaml` publishes all ports on `127.0.0.1` only, so the default credentials of PostgreSQL and RabbitMQ cannot be reached from the network.
- The container image builds on base images pinned by digest, and the Gradle wrapper verifies the checksum of its distribution.

## [1.1.0] - 2026-11-24

### Added

- A playground in `frontend/`: a small chat in Vue 3 and TypeScript that sends over REST, GraphQL or hRPC and receives over SSE, WebSocket, GraphQL or hRPC, switchable while it runs, with the latency and size of every message. Its streams reconnect by themselves with a new ticket and resume after the last `seq`.
- A transport for protobuf-ts written from the hRPC specification alone: a second implementation of hRPC besides the server, running in the browser.
- The CI job `frontend` (code generation, type check, build, lint and format) and Dependabot updates for npm.
- The size of a message per protocol in `docs/PROTOCOLS.md`, measured with the playground.

### Fixed

- GraphQL subscriptions from browsers on allowed origins. Since Spring Framework 7.1, which came with Spring Boot 4.2 in 1.0.0, the WebSocket handshake of `/graphql-ws` refused every other origin with 403. `spring.graphql.cors.allowed-origins` now takes the allowlist `chat.security.cors.allowed-origins`, and `AuthIT` checks the CORS preflight and the handshakes of all three browser WebSockets from an allowed and a foreign origin.

## [1.0.0] - 2026-11-24

### Added

- `README.md` with purpose, architecture, quickstart, the protocols at a glance and the deliberate simplifications.
- A comparison of all protocols at the top of `docs/PROTOCOLS.md`: direction, transport, format, schema, browser support, caching, resume and typical use.
- The CI job `image`: a version tag publishes the container image to the GitHub Container Registry as `ghcr.io/<owner>/chat-showcase`, with provenance and SBOM attestations, once the build and the contract lint passed.
- Every request protocol is tested to reject access tokens from another issuer and tokens signed with another key, as the security checklist claims.

### Changed

- Spring Boot 4.2.0 with Spring Framework 7.1, Spring Security 7.2, Spring for GraphQL 2.1 (graphql-java 26.1) and Spring AMQP 4.2. The application uses `spring-boot-starter-rabbitmq`, because Boot 4.2 gives `spring-boot-starter-amqp` to AMQP 1.0.
- Gradle 9.9.2, springdoc-openapi 3.2.1, Error Prone 2.53.0, NullAway 0.14.4, Spotless 8.12.0 with google-java-format 2.0, whose formatting the code now follows, and `actions/setup-java` 6.3.0.
- Observations no longer register long task timers (a default of Boot 4.2), so the `*_active_seconds` metrics are gone.
- The RabbitMQ listeners have the IDs `chat.stats` and `chat.webhooks`; the tag `spring_rabbit_listener_id` no longer depends on the order of registration.

## [0.6.0] - 2026-11-22

### Added

- Events over RabbitMQ: every stored message is published after its commit as a CloudEvent 1.0 in structured mode (`io.github.g1thappens.chat.message.posted.v1`) to the topic exchange `chat.events`. Each consumer reads a durable quorum queue of its own, and events that fail for good move to its dead letter queue `<queue>.dlq`, at least once. The request never waits for the broker; publisher confirms and returns are counted as `chat.events.published{outcome}`. Described in `docs/asyncapi.yaml`.
- Room statistics, counted from these events once per event: `GET /api/v1/rooms/{roomId}/stats` and the GraphQL field `Room.stats`, loaded in batches.
- Outgoing webhooks after Standard Webhooks: the creator of a room registers up to ten URLs on `/api/v1/rooms/{roomId}/webhooks`, and each new message is posted to them as the CloudEvent, signed with HMAC-SHA256 in the headers `webhook-id`, `webhook-timestamp` and `webhook-signature`. 408, 429, 5xx and timeouts are attempted again with exponential backoff and jitter, up to six times, then the event moves to the dead letter queue. Five failed deliveries in a row or `410 Gone` deactivate a webhook. Every webhook has a delivery log, and the `webhooks` section of the OpenAPI document describes the request.
- Protection against server-side request forgery: webhooks reach public addresses only, checked after the host is resolved, and follow no redirects.
- Incoming hooks: external senders such as bots post messages with `POST /api/v1/incoming-hooks/{hookId}`, signed after Standard Webhooks with the secret of the hook instead of an access token. Timestamps may be five minutes off, several signatures allow rotating the secret, and the `webhook-id` makes a retry safe.
- The error code `forbidden` for the service layer: only the creator of a room manages its webhooks and incoming hooks.
- Readiness includes RabbitMQ. Metrics `chat.events.published`, `chat.events.consumed` and `chat.webhooks.deliveries`; the trace of a request continues in the consumers of its event.
- RabbitMQ 4 in `compose.yaml` and in the integration tests, and tests for the signatures (with the official test vector), the protection against request forgery, the delivery of webhooks, incoming hooks and the statistics.
- Events and webhooks in `docs/PROTOCOLS.md`.

### Changed

- CORS allows `DELETE`.
- `compose.yaml` gives the application 30 seconds to shut down gracefully; Docker Compose would kill it after three.

## [0.5.0] - 2026-11-14

### Added

- GraphQL API on `POST /graphql`, schema first in `backend/src/main/resources/graphql/schema.graphqls`: the queries `me`, `rooms` and `room`, the mutations `createRoom` and `postMessage`, rooms and messages as forward-only Relay connections, and the scalars `DateTime` and `Long`.
- The GraphQL subscription `messageAdded` over WebSocket on `/graphql-ws` with the protocol graphql-ws: the resumable feed of a room, delivered in the order of `seq`. The access token travels in `connection_init`; a connection without a valid one is closed with 4401.
- References of rooms and messages (`createdBy`, `author`, `room`) are loaded in batches, one query per kind for a whole response. Requests are limited to a depth of 8 and a complexity of 600, which counts every object a request can return and weighs pages by their size; introspection is exempt.
- GraphQL errors carry the error code shared by all protocols, the request ID and the invalid fields in their extensions. The messages of graphql-java itself are always English.
- GraphiQL on `/graphiql` and introspection in the `dev` profile.
- GraphQL clients in every contract test, for requests and the subscription, `GraphQlQueryCostIT` for the statement count and the limits, the 64 KB limit of GraphQL requests in the transport tests, and `chat.streams.active{transport="graphql"}`.
- GraphQL in `docs/PROTOCOLS.md`.

### Changed

- IDs that arrive as text are parsed in one place for gRPC, hRPC and GraphQL.
- The resume contract replays ten missed messages instead of three, enough for several to be in flight at once.

## [0.4.0] - 2026-11-11

### Added

- hRPC API on port 8080 after version 1 of the hRPC specification, implemented from the specification because no SDK exists for Java: the calls of `chat.v1.ChatService` as HTTP `POST` requests with `application/hrpc` bodies, on the paths that gRPC uses.
- hRPC streams over WebSocket with the subprotocol `hrpc1`: `SubscribeToRoom` is the resumable feed of a room, `Chat` the bidirectional session with the logic of the gRPC chat. Server frames carry the opcodes of the specification.
- hRPC errors as `hrpc.v1.Error` (`backend/src/main/proto/hrpc/v1/hrpc.proto`) with the status codes of the REST API: the identifier is the error code shared by all protocols, the details are the `google.rpc.Status` of the gRPC API. Authentication failures, unknown RPCs and unexpected failures have this form as well, so every answer below `/chat.v1.` is an hRPC one.
- One-time stream tickets open hRPC streams; `Hrpc-Version` is an allowed and exposed CORS header; binary WebSocket messages are limited to 64 KB.
- hRPC clients in every contract test, for request/response calls, the room feed and the chat, the 64 KB limit of hRPC requests in the transport tests, and `chat.streams.active{transport="hrpc"}`.
- hRPC in `docs/PROTOCOLS.md`.

### Changed

- The streams of `chat.v1.ChatStreamService` and the classification of failures exist once for gRPC and hRPC.
- The OpenAPI document describes the paths below `/api` only.

### Fixed

- The `websocat` example in `docs/PROTOCOLS.md` passes its header as `-H="…"`; otherwise websocat reads the URL as another header.

## [0.3.0] - 2026-11-10

### Added

- gRPC API on port 9090, contract first in `backend/src/main/proto/chat/v1/chat.proto`: `chat.v1.ChatService` offers the request/response calls of the REST API by the conventions of the Google AIPs, with a request message per call, `page_size` and `page_token` (AIP-158) and `field_behavior` annotations.
- gRPC streams in `chat.v1.ChatStreamService`: `SubscribeToRoom` is the resumable feed of a room, `Chat` a bidirectional session with the logic of the WebSocket chat. Both write only as fast as the client reads and release their subscriptions when a call is cancelled or its deadline expires.
- gRPC errors as statuses with `google.rpc.ErrorInfo`, `google.rpc.RequestInfo` and, for invalid input, `google.rpc.BadRequest` (AIP-193).
- Bearer-token authentication of gRPC calls with the token validation of the HTTP endpoints; the gRPC health service reflects the application health; server reflection in the `dev` profile; 64 KB limit for inbound messages; calls run on virtual threads.
- gRPC clients in every contract test, for request/response calls, the room feed and the chat, and `chat.streams.active{transport="grpc"}`.
- Buf configuration with lint and breaking-change rules, and the CI job `proto-lint` that checks them.
- gRPC in `docs/PROTOCOLS.md`.

### Changed

- The Gradle configuration cache is off, because Spring Boot's Protobuf integration cannot be combined with it ([spring-boot#51459](https://github.com/spring-projects/spring-boot/issues/51459)); the build cache stays on.

## [0.2.0] - 2026-11-03

### Added

- Live room feeds that deliver every message exactly once, in `seq` order and without gaps: a resume point replays up to 1000 missed messages, overtaking events are reordered from the database, and a slow subscriber loses only its own subscription.
- Server-sent events on `GET /api/v1/rooms/{roomId}/stream` with resume via `Last-Event-ID` or `?lastEventId=`, heartbeat comments and an `error` event for subscribers that fall too far behind.
- WebSocket chat on `/ws/v1/chat` with a JSON envelope: join and leave rooms, send messages, typing indicators; documented in `docs/asyncapi.yaml` (AsyncAPI 3).
- One-time stream tickets (`POST /api/v1/auth/stream-tickets`) for browsers, which cannot send headers with `EventSource` and `WebSocket`.
- Metric `chat.streams.active{transport}` for open room subscriptions.
- Graceful shutdown ends all streams at once: SSE completes, WebSocket closes with 1001.
- Contract tests across every request and stream protocol, resume contract, broadcaster tests and the 16 KB WebSocket limit.
- SSE and WebSocket in `docs/PROTOCOLS.md`.

### Changed

- The JSON form of a message (`MessageResponse`) is shared by REST, SSE and WebSocket.

## [0.1.0] - 2026-11-01

### Added

- Project foundation: Spring Boot 4.1 application generated with Spring Initializr, Gradle build with quality gates (Spotless, Error Prone, NullAway, `-Werror`, ArchUnit, JaCoCo).
- PostgreSQL schema for users, rooms and messages (Flyway `V1`).
- Actuator health probes and Prometheus metrics on a separate management port.
- Multi-stage Docker image, Compose setup and GitHub Actions CI with Dependabot.
- Registration and login with self-issued JWT access tokens (HS256, 15 minutes) and bcrypt passwords.
- Rooms and messages with a gapless sequence number per room, idempotent sending via `clientMessageId` and cursor pagination, newest first.
- REST API under `/api/v1`; every error, including those of Spring MVC and Spring Security, is an RFC 9457 problem with `code`, `requestId` (the W3C trace ID) and, for invalid input, `errors`.
- OpenAPI 3.1 document and Swagger UI in the `dev` profile.
- Stateless security with CORS allowlist, security headers and RFC 9728 protected resource metadata.
- Metric `chat.messages.posted`, counted after commit.
- Contract tests over the real REST transport, plus tests for sequencing under concurrency, authentication and the 64 KB JSON limit.
- `docs/PROTOCOLS.md`.

[unreleased]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.6.0...v1.0.0
[0.6.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/G1t-Happens/multi-protocol-chat/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/G1t-Happens/multi-protocol-chat/releases/tag/v0.1.0
