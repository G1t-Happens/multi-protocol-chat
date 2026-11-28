# Chat Showcase

[![CI](https://github.com/G1t-Happens/multi-protocol-chat/actions/workflows/ci.yml/badge.svg)](https://github.com/G1t-Happens/multi-protocol-chat/actions/workflows/ci.yml)

Ein Chat, an dem man die gängigen Kommunikationswege direkt nebeneinander ausprobieren kann: REST, GraphQL, gRPC, hRPC, Server-Sent Events, WebSocket, RabbitMQ und Webhooks. Alle laufen gegen dieselbe Fachlogik. Man schickt eine Nachricht zum Beispiel per GraphQL ab, empfängt sie per SSE oder über einen hRPC-Stream und sieht im Playground, was dabei über die Leitung geht und was im Server passiert.

![Playground: fünf Nachrichten über REST, GraphQL und hRPC, empfangen über SSE, WebSocket und hRPC, rechts der Server-Trace der letzten Nachricht](docs/playground.png)

## Der Playground

Eine kleine Web-App in Vue, mit der man die Protokolle im laufenden Chat vergleicht:

- **Senden** über REST, GraphQL oder hRPC, **empfangen** über SSE, WebSocket, GraphQL-Subscription oder hRPC. Beides lässt sich mitten im Chat umschalten, der Empfang setzt ohne Lücke an der letzten Nachricht fort.
- **Zu jeder Nachricht** die Latenz und die Größe von Request, Antwort und empfangenem Frame.
- **Tab „Wire“:** jeder Request und jedes Frame so, wie es übertragen wurde. hRPC erscheint als Hex-Dump neben dem dekodierten Protobuf.
- **Tab „Server“:** der Trace einer Nachricht als Wasserfall, vom Request über die Zustellung an jeden offenen Stream bis zu RabbitMQ und seinen beiden Consumern.

Was eine Nachricht mit 15 Zeichen Text auf der Leitung kostet, ohne HTTP- und WebSocket-Header:

| | Senden | Antwort | Empfangen |
|---|---|---|---|
| REST / SSE | 80 B | 270 B | 300 B |
| WebSocket | | | 310 B |
| GraphQL | 245 B | 35 B | 325 B |
| hRPC | 90 B | 185 B | 185 B |

## Die Protokolle

| | Wofür | Umsetzung |
|---|---|---|
| REST | Registrierung, Login, Rooms, Nachrichten | JSON unter `/api/v1`, Fehler als Problem Details (RFC 9457) |
| GraphQL | Abfragen mit selbst gewählten Feldern, Live-Updates | `/graphql`, Subscriptions über graphql-ws |
| gRPC | typisierte Aufrufe zwischen Services | Port 9090, Vertrag in [`chat.proto`](backend/src/main/proto/chat/v1/chat.proto), Streams mit Backpressure |
| hRPC | derselbe Protobuf-Vertrag im Browser, ohne Proxy | `POST` für Aufrufe, WebSocket für Streams, nach der Spezifikation selbst gebaut |
| SSE | Live-Feed eines Rooms | `text/event-stream`, Fortsetzen über `Last-Event-ID` |
| WebSocket | Chat in beide Richtungen, mit Tipp-Anzeige | JSON-Frames, beschrieben in [`asyncapi.yaml`](docs/asyncapi.yaml) |
| RabbitMQ | Arbeit im Hintergrund | jede Nachricht als CloudEvent, Statistik und Webhooks als Consumer |
| Webhooks | andere Systeme benachrichtigen oder posten lassen | signiert nach Standard Webhooks, mit Retry und SSRF-Schutz |

Jede Nachricht hat pro Room eine lückenlose Nummer (`seq`). Über sie setzt jeder Stream nach einem Abbruch fort, ohne etwas zu verlieren oder doppelt zu liefern. Fehler haben in allen Protokollen dieselben Codes, etwa `not_found` oder `conflict`.

## Starten

Nötig sind Docker, ein JDK ab 17 (Gradle lädt das JDK 25 für den Build selbst) und Node.js 24.

```bash
# Backend im Profil dev, PostgreSQL und RabbitMQ startet es per Docker Compose mit
cd backend
./gradlew bootRun --args='--spring.profiles.active=dev'

# Playground, in einem zweiten Terminal
cd frontend
npm install
npm run dev   # http://localhost:5173
```

Im Profil `dev` gibt es außerdem Swagger UI (`/swagger-ui.html`), GraphiQL (`/graphiql`) und gRPC-Reflection.

Nur das Backend, komplett in Containern: `docker compose --profile full up --build`. Die API liegt dann auf Port 8080 (REST, GraphQL, SSE, WebSocket, hRPC), gRPC auf 9090 und der Actuator auf 8081, alles nur auf `127.0.0.1`. Der Playground braucht das Profil `dev`.

Beispielaufrufe mit curl, grpcurl und websocat stehen für jedes Protokoll in [`docs/PROTOCOLS.md`](docs/PROTOCOLS.md).

## Aufbau

Java 25 und Spring Boot 4.2 (Spring MVC auf virtuellen Threads), PostgreSQL, RabbitMQ, der Playground in Vue 3 und TypeScript.

```mermaid
flowchart LR
    C["Playground, curl, grpcurl, Bots"] --> A["Protokoll-Adapter<br/>REST · GraphQL · gRPC · hRPC<br/>SSE · WebSocket · eingehende Hooks"]
    A --> S["Fachlogik"]
    S --> DB[(PostgreSQL)]
    S -- "nach dem Commit" --> MQ[(RabbitMQ)]
    MQ --> K["Statistik, ausgehende Webhooks"]
```

Die Fachlogik gibt es genau einmal, jedes Protokoll ist nur ein dünner Adapter davor. ArchUnit prüft diese Trennung bei jedem Build. Contract-Tests schicken jeden Fall über jedes Protokoll und vergleichen die Ergebnisse. `./gradlew check` führt alles aus: Formatierung, Error Prone, NullAway, ArchUnit und die Tests gegen echte Datenbank und echten Broker (Testcontainers).

## Bewusst einfach gehalten

- Eine Instanz: Live-Feeds und Stream-Tickets liegen im Speicher.
- Events gehen nach dem Commit an RabbitMQ, ohne Outbox. Stürzt der Server genau dazwischen ab, fehlt das Event.
- Selbst ausgestellte JWTs ohne Refresh-Token, kein Rate Limiting.
- hRPC ohne Heartbeat, weil die Spezifikation keinen vorsieht.

## Mehr dazu

- [`docs/PROTOCOLS.md`](docs/PROTOCOLS.md): pro Protokoll Beispiele, Eigenheiten und Stolpersteine
- Verträge: [`chat.proto`](backend/src/main/proto/chat/v1/chat.proto), [`schema.graphqls`](backend/src/main/resources/graphql/schema.graphqls), [`asyncapi.yaml`](docs/asyncapi.yaml), OpenAPI im Profil `dev` unter `/v3/api-docs`
- [`CHANGELOG.md`](CHANGELOG.md)

## Lizenz

[MIT](LICENSE)
