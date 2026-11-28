# Protokolle

Pro Protokoll steht hier, was es ist, warum es so umgesetzt ist, wie man es aufruft und worüber man stolpert. Die Tabelle am Anfang vergleicht alle auf einen Blick.

Alle Beispiele laufen gegen `http://localhost:8080` (gRPC: `localhost:9090`), entweder über den Quickstart (`docker compose --profile full up --build`) oder über `./gradlew bootRun --args='--spring.profiles.active=dev'` in `backend/`. Die Beispiele nutzen `curl`, `jq`, `openssl`, [`websocat`](https://github.com/vi/websocat), [`grpcurl`](https://github.com/fullstorydev/grpcurl) und [`buf`](https://buf.build/docs/cli/) und setzen die Variablen `API`, `TOKEN`, `AUTH` und `ROOM` aus dem REST-Beispiel voraus.

Im Browser zeigt der Playground in `frontend/` die Protokolle, die Browser sprechen: Er sendet über REST, GraphQL oder hRPC und empfängt über SSE, WebSocket, GraphQL oder hRPC, umschaltbar im laufenden Chat und mit Latenz und Größe jeder Nachricht.

## Vergleich

| | Richtung | Transport | Format | Schema | Browser | HTTP-Caching | Resume | Typischer Einsatz |
|---|---|---|---|---|---|---|---|---|
| [REST](#rest) | Request/Response | HTTP | JSON, Fehler als Problem Details | OpenAPI 3.1 | ja | möglich (`GET`), hier `no-store` | Cursor beim Blättern | Öffentliche APIs, Verwaltung, jeder Client |
| [SSE](#sse) | Server → Client | HTTP, `text/event-stream` | Text, `data` als JSON | OpenAPI (Endpunkt) | ja, `EventSource` mit Ticket | nein | `Last-Event-ID` | Live-Feeds und Benachrichtigungen im Browser |
| [WebSocket](#websocket) | bidirektional | WebSocket | JSON-Textframes | AsyncAPI 3 | ja, mit Ticket | nein | `afterSeq` in `room.join` | Interaktive Echtzeit-Apps |
| [gRPC](#grpc) | Unary, Server-Streaming, bidirektional | HTTP/2, Port 9090 | Protobuf (binär) | `.proto` | nein, nur über einen gRPC-Web-Proxy | nein | `after_seq` | Service zu Service, mobile Clients, viele Sprachen |
| [hRPC](#hrpc) | Unary, Server-Streaming, bidirektional | HTTP-`POST`, Streams über WebSocket | Protobuf (binär) | dieselbe `.proto` | ja, mit Ticket | nein | `after_seq` | Protobuf-Verträge im Browser ohne Proxy |
| [GraphQL](#graphql) | Request/Response, Subscription | HTTP-`POST`, Subscription über WebSocket (graphql-ws) | JSON | SDL | ja | nein (`POST`), Caches im Client | `afterSeq` | Frontends mit wechselndem Datenbedarf |
| [RabbitMQ](#rabbitmq-und-cloudevents) | asynchron, Publish/Subscribe | AMQP 0.9.1 | CloudEvents 1.0, JSON | AsyncAPI 3 | nein | nein | Queue hält Events, Dead Letter Queue | Interne Konsumenten entkoppeln |
| [Webhooks](#webhooks-ausgehend) | Server → fremdes System | HTTPS-`POST` | CloudEvents 1.0, signiert (Standard Webhooks) | OpenAPI (`webhooks`) | nein | nein | Wiederholungen, Zustellprotokoll | Fremde Systeme ohne offene Verbindung benachrichtigen |
| [Incoming Hooks](#webhooks-eingehend) | fremdes System → Server | HTTP-`POST` | JSON, signiert (Standard Webhooks) | OpenAPI | nein, das Secret gehört nicht in den Browser | nein | Idempotenz über `webhook-id` | Bots und Integrationen, die schreiben |

Alle Protokolle teilen sich die Fachlogik, die Fehlercodes (`not_found`, `conflict`, …) und die lückenlose `seq` pro Room. Jeder Stream setzt über sie ohne Lücke fort.

Was eine Nachricht mit 15 Zeichen Text kostet, gemessen im Playground, ohne HTTP- und WebSocket-Header:

| | Senden: Request | Senden: Response | Empfangen: Event bzw. Frame |
|---|---|---|---|
| REST / SSE | 80 B | 270 B (die ganze Nachricht) | 300 B |
| WebSocket | | | 310 B (mit Umschlag `type`, `payload`) |
| GraphQL | 245 B (das Query-Dokument reist mit) | 35 B (nur die gewählte `seq`) | 325 B |
| hRPC | 90 B | 185 B | 185 B |

Protobuf spart vor allem die Feldnamen; die drei UUIDs und der Zeitstempel bleiben Text bzw. Zahlen. GraphQL schickt bei jedem Request das Dokument mit, liefert dafür nur, was gefragt war. Die Latenz liegt lokal bei allen Wegen zwischen 10 und 50 ms und unterscheidet sie nicht.

## REST

**Was:** Eine ressourcenorientierte JSON-API unter `/api/v1` für Registrierung, Login, Rooms und Nachrichten. Fehler kommen als Problem Details nach RFC 9457.

**Warum:** REST ist die gemeinsame Basis, die jeder Client spricht. Registrierung, Login und Verwaltung gibt es nur hier. Die übrigen Protokolle bieten nur das Lesen und Schreiben von Rooms und Nachrichten.

### Beispielaufruf

```bash
API=http://localhost:8080/api/v1

# Registrieren: 201 mit Location /api/v1/users/{id}
curl -i -X POST $API/auth/register -H 'Content-Type: application/json' \
  -d '{"username":"alice","displayName":"Alice","password":"correct horse battery staple"}'

# Einloggen: {"accessToken":"…","tokenType":"Bearer","expiresIn":900}
TOKEN=$(curl -s -X POST $API/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"correct horse battery staple"}' | jq -r .accessToken)
AUTH="Authorization: Bearer $TOKEN"

# Room anlegen und aktuellen User lesen
ROOM=$(curl -s -X POST $API/rooms -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"name":"general"}' | jq -r .id)
curl -s $API/users/me -H "$AUTH"

# Nachricht senden; eine Wiederholung mit derselben clientMessageId liefert dieselbe Nachricht
curl -s -X POST $API/rooms/$ROOM/messages -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"text":"Hallo","clientMessageId":"7c0e8a52-3d4f-4b1e-9a77-2f5c1d9e0b13"}'

# Nachrichten lesen, neueste zuerst; nextCursor führt zur nächsten Seite
curl -s "$API/rooms/$ROOM/messages?limit=20" -H "$AUTH"
curl -s "$API/rooms/$ROOM/messages?limit=20&cursor=<nextCursor>" -H "$AUTH"
```

Im Profil `dev` gibt es die OpenAPI-Beschreibung unter `/v3/api-docs` und Swagger UI unter `/swagger-ui.html`.

Ein Fehler sieht so aus:

```json
{
  "title": "Not Found",
  "status": 404,
  "detail": "Room 0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d not found",
  "instance": "/api/v1/rooms/0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d",
  "code": "not_found",
  "requestId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

### Stolpersteine

- **`code` statt `title` auswerten.** `code` ist in allen Protokollen gleich. Die `requestId` ist die Trace-ID der Anfrage und findet den Eintrag im Log. `type` fehlt und bedeutet damit laut RFC 9457 `about:blank`.
- **Tokens laufen nach 15 Minuten ab.** Refresh-Tokens gibt es nicht, der Client loggt sich erneut ein. Der Header `WWW-Authenticate` folgt RFC 6750 und verweist auf die Metadaten nach RFC 9728 unter `/.well-known/oauth-protected-resource`.
- **Passwörter haben mindestens 12 Zeichen und höchstens 72 Byte in UTF-8.** bcrypt verwendet nur die ersten 72 Byte. Längere Passwörter lehnt die Registrierung mit 400 ab, der Login mit 401.
- **Cursor sind undurchsichtig.** Man reicht `nextCursor` unverändert weiter. Ein selbst gebauter oder veralteter Cursor ergibt 400. `limit` liegt zwischen 1 und 100, der Default ist 20.
- **Idempotenz über `clientMessageId`:** Dieselbe ID mit demselben Text liefert 201 und die Originalnachricht, mit anderem Text 409.
- **`seq` ist pro Room lückenlos.** Ein Sprung bedeutet, dass Nachrichten fehlen. Alle Streams setzen über diese Zahl fort.
- **`Location` ist relativ** (`/api/v1/rooms/…`), wie es RFC 9110 erlaubt.
- **JSON-Bodys sind auf 64 KB begrenzt.** Größere ergeben 413 mit `resource_exhausted`.
- **Texte** (Nachricht, Room-Name, Anzeigename, `clientMessageId`) bestehen nicht nur aus Leerraum, auch nicht aus geschützten Leerzeichen, und enthalten außer Tab und Zeilenumbruch keine Steuerzeichen wie `U+0000` und keine halben Surrogatpaare (`�` in JSON). Sonst kommt 400 mit `invalid_argument`, in jedem Protokoll.
- **Zeitstempel sind UTC mit Millisekunden**, in jedem Protokoll derselbe Wert.

## SSE

**Was:** Der Nachrichten-Feed eines Rooms als Server-Sent Events unter `GET /api/v1/rooms/{roomId}/stream`. Jede Nachricht ist ein Event `message.new`, seine `id` ist die `seq`, `data` dasselbe JSON wie bei REST.

**Warum:** SSE ist der einfachste Live-Kanal: reines HTTP, im Browser per `EventSource` und mit Resume über den Standard-Header `Last-Event-ID`. Für alles, was nur empfängt, braucht es kein weiteres Protokoll.

### Beispielaufruf

```bash
# Nur neue Nachrichten; -N schaltet den Puffer von curl ab
curl -N $API/rooms/$ROOM/stream -H "$AUTH"

# Nach einem Abbruch: erst alles nach seq 41, dann live
curl -N $API/rooms/$ROOM/stream -H "$AUTH" -H 'Last-Event-ID: 41'

# Wie ein Browser: Einmal-Ticket statt Header
TICKET=$(curl -s -X POST $API/auth/stream-tickets -H "$AUTH" | jq -r .ticket)
curl -N "$API/rooms/$ROOM/stream?ticket=$TICKET&lastEventId=41"
```

```
retry:3000
:connected

id:42
event:message.new
data:{"id":"…","roomId":"…","seq":42,"authorId":"…","text":"Hallo","clientMessageId":null,"createdAt":"2026-11-03T12:00:00.123Z"}

:ping
```

Im Browser:

```js
const response = await fetch('/api/v1/auth/stream-tickets', {
  method: 'POST',
  headers: { Authorization: `Bearer ${accessToken}` },
});
const { ticket } = await response.json();
const source = new EventSource(`/api/v1/rooms/${roomId}/stream?ticket=${ticket}&lastEventId=${lastSeq}`);
source.addEventListener('message.new', (event) => show(JSON.parse(event.data)));
```

### Stolpersteine

- **Fehler vor dem Stream sind Problem Details:** Ein unbekannter Room ergibt 404, ein Resume-Punkt über der neuesten `seq` 400 mit dem Feld `afterSeq`.
- **Ein Ticket öffnet genau einen Stream** und gilt 30 Sekunden. Das automatische Reconnect von `EventSource` scheitert danach mit 401. Browser schließen die Quelle deshalb beim ersten Fehler, holen ein neues Ticket und verbinden mit `?lastEventId=<seq>` neu.
- **Höchstens 1000 verpasste Nachrichten** kommen nach, und zwar die neuesten. Ein Sprung in `seq` zeigt ältere Lücken an, die man per REST nachlädt.
- **Zu langsame Clients:** Wer rund 256 Ereignisse zurückliegt, bekommt noch die gepufferten Nachrichten, dann ein letztes Event `error` mit `{"code":"resource_exhausted"}`, und der Stream endet. Fortsetzen mit der letzten `seq`.
- **Heartbeat:** Alle 20 Sekunden kommt der Kommentar `:ping`. Er hält Proxys offen, und erst beim Schreiben merkt der Server, dass ein Client weg ist.
- **Proxys:** `X-Accel-Buffering: no` schaltet den Puffer von nginx ab. Andere Proxys müssen Antworten ungepuffert weiterreichen.
- **Shutdown:** Der Stream endet sofort und sauber; der Client verbindet neu und setzt fort.

## WebSocket

**Was:** Ein bidirektionaler Chat auf `/ws/v1/chat` mit JSON-Textframes `{"type", "requestId", "payload"}`. Eine Verbindung tritt Rooms bei, sendet Nachrichten und setzt den Tipp-Status. Die vollständige Beschreibung steht in [`asyncapi.yaml`](asyncapi.yaml) (AsyncAPI 3).

**Warum:** Wer gleichzeitig sendet und empfängt, etwa mit Tipp-Indikator, braucht nur eine Verbindung. Plain WebSocket statt STOMP hält das Protokoll klein, und dieselbe Sitzungslogik bedient auch den gRPC-Chat.

### Beispielaufruf

```bash
# -H mit Gleichheitszeichen: sonst liest websocat die URL als weiteren Header
websocat -H="$AUTH" ws://localhost:8080/ws/v1/chat
# Browser ohne Header: new WebSocket(`ws://localhost:8080/ws/v1/chat?ticket=${ticket}`)
```

```
→ {"type":"room.join","requestId":"r1","payload":{"roomId":"…","afterSeq":41}}
← {"type":"ack","requestId":"r1","payload":{}}
← {"type":"message.new","payload":{"id":"…","roomId":"…","seq":42,…}}
→ {"type":"message.send","requestId":"r2","payload":{"roomId":"…","text":"Hi","clientMessageId":"c-1"}}
← {"type":"message.new","payload":{"id":"…","roomId":"…","seq":43,"clientMessageId":"c-1",…}}
← {"type":"ack","requestId":"r2","payload":{"messageId":"…","seq":43}}
→ {"type":"typing.set","requestId":"r3","payload":{"roomId":"…","typing":true}}
→ {"type":"room.leave","requestId":"r4","payload":{"roomId":"…"}}
← {"type":"ack","requestId":"r4","payload":{}}
```

### Stolpersteine

- **`ack` und `message.new` haben keine feste Reihenfolge.** Die eigene Nachricht kann vor ihrem `ack` über den Room kommen. Clients gleichen über `clientMessageId` oder `messageId` ab.
- **Fehler schließen die Verbindung nicht:** Ein fehlgeschlagener Befehl ergibt `{"type":"error","requestId":…,"payload":{"code":…,"message":…}}`, bei ungültiger Eingabe mit `errors`. Nur ein Frame, das sich nicht als `{type, requestId, payload}` lesen lässt, bekommt einen Fehler ohne `requestId`.
- **Join ist idempotent:** Ein zweites Join liefert nur ein `ack`. Höchstens 50 Rooms pro Verbindung, darüber `resource_exhausted`.
- **Tippen** geht nur in beigetretenen Rooms und wird nicht bestätigt. Eigene Tipp-Ereignisse kommen nicht zurück. Leave und Verbindungsende setzen den Status zurück; Clients blenden den Indikator trotzdem nach einigen Sekunden ohne Update aus.
- **Close-Codes:** 1001 Shutdown oder Idle-Timeout, 1003 Binärframe, 1008 Client zu langsam (Grund im Close-Frame), 1009 Text über 16 KB, 1011 unerwarteter Fehler.
- **Zu langsame Clients** werden mit 1008 getrennt: wer rund 256 Ereignisse eines Rooms zurückliegt, 256 Antworten (`ack`, `error`) nicht abholt oder den Sendepuffer der Verbindung überschreitet (512 KB, 10 Sekunden).
- **Pings:** Der Server pingt alle 25 Sekunden. Wer 60 Sekunden lang kein Frame schickt, auch keinen Pong, wird getrennt. Browser und websocat antworten automatisch.
- **Origin:** Browser senden einen `Origin`-Header. Nur Origins aus `chat.security.cors.allowed-origins` dürfen verbinden, im Profil `dev` `http://localhost:5173`.
- **Resume:** Nach einem Abbruch neu verbinden und mit `afterSeq` gleich der letzten empfangenen `seq` beitreten.

## gRPC

**Was:** Dieselben Operationen als gRPC-API auf Port 9090, beschrieben in [`chat.proto`](../backend/src/main/proto/chat/v1/chat.proto). `chat.v1.ChatService` bietet Request/Response, `chat.v1.ChatStreamService` zwei Streams: `SubscribeToRoom` ist der Nachrichten-Feed eines Rooms (Server-Streaming), `Chat` der bidirektionale Chat mit denselben Befehlen wie der WebSocket.

**Warum:** gRPC ist der Standard zwischen Services: ein typisierter Vertrag, aus dem jede Sprache ihren Client generiert, binär über HTTP/2, mit Deadlines, Abbruch und Flow Control. Der Vertrag entsteht zuerst und folgt den Google AIPs. Den Java-Code generiert der Build daraus.

### Beispielaufruf

```bash
# Im Profil dev beschreibt der Server seine Services selbst (Reflection)
grpcurl -plaintext localhost:9090 list
GRPC="grpcurl -plaintext"

# Sonst, etwa im Quickstart, bekommt grpcurl den Vertrag als Descriptor-Set. buf gibt es auch als
# Image: docker run --rm -v "$PWD:/workspace" -w /workspace bufbuild/buf build -o chat.binpb
buf build -o chat.binpb
GRPC="grpcurl -plaintext -protoset chat.binpb"

# Request/Response; $AUTH ist derselbe Header wie bei REST
$GRPC -H "$AUTH" localhost:9090 chat.v1.ChatService/GetMe
$GRPC -H "$AUTH" -d "{\"roomId\":\"$ROOM\",\"text\":\"Hallo\",\"clientMessageId\":\"c-1\"}" \
  localhost:9090 chat.v1.ChatService/PostMessage
$GRPC -H "$AUTH" -d "{\"roomId\":\"$ROOM\",\"pageSize\":20}" \
  localhost:9090 chat.v1.ChatService/ListMessages

# Feed eines Rooms: erst alles nach seq 41, dann live; -max-time setzt eine Deadline in Sekunden
$GRPC -H "$AUTH" -max-time 60 -d "{\"roomId\":\"$ROOM\",\"afterSeq\":41}" \
  localhost:9090 chat.v1.ChatStreamService/SubscribeToRoom

# Chat: jede Zeile ist ein ChatRequest; mit dem Ende der Eingabe endet die Sitzung
$GRPC -H "$AUTH" -d @ localhost:9090 chat.v1.ChatStreamService/Chat <<EOF
{"requestId":"r1","joinRoom":{"roomId":"$ROOM","afterSeq":41}}
{"requestId":"r2","sendMessage":{"roomId":"$ROOM","text":"Hi","clientMessageId":"c-2"}}
{"requestId":"r3","setTyping":{"roomId":"$ROOM","typing":true}}
EOF
```

Der Chat antwortet im Stream:

```
{"ack":{"requestId":"r1"}}
{"message":{"id":"…","roomId":"…","seq":"42","authorId":"…","text":"Hi","clientMessageId":"c-2","createTime":"2026-11-10T12:00:00.123Z"}}
{"ack":{"requestId":"r2","messageId":"…","seq":"42"}}
```

Ein Fehler ist ein Status mit Details:

```
ERROR:
  Code: NotFound
  Message: Room 0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d not found
  Details:
  1) {"@type":"type.googleapis.com/google.rpc.ErrorInfo","domain":"chat-showcase","reason":"NOT_FOUND"}
  2) {"@type":"type.googleapis.com/google.rpc.RequestInfo","requestId":"4bf92f3577b34da6a3ce929d0e0e4736"}
```

### Stolpersteine

- **Eigener Port, Klartext:** gRPC läuft als eigener Server auf 9090 neben dem HTTP-Port und ohne TLS, daher `-plaintext`. TLS gehört vor den Server (Proxy) oder über `spring.grpc.server.ssl` hinein.
- **Token als Metadata:** `authorization: Bearer <jwt>`, geprüft wie bei REST. Tickets gibt es hier nicht, weil Browser kein gRPC sprechen. Der Health-Service `grpc.health.v1.Health` und die Reflection sind ohne Token erreichbar.
- **Fehler sind Statuscodes mit Details (AIP-193):** `conflict` heißt hier `ALREADY_EXISTS`, `forbidden` heißt `PERMISSION_DENIED`. Der gemeinsame Code steht als `reason` im `ErrorInfo`, die `requestId` im `RequestInfo`, ungültige Felder im `BadRequest`, benannt wie im Vertrag (`room_id`, `page_token`, `room.name`).
- **grpcurl zeigt die Details nur dekodiert, wenn es ihre Typen kennt.** Dafür ein zweites Descriptor-Set mitgeben: `buf build buf.build/googleapis/googleapis --path google/rpc/error_details.proto -o rpc.binpb`, dann zusätzlich `-protoset rpc.binpb`. Generierte Clients kennen die Typen bereits.
- **Leer statt `null`:** Protobuf kennt kein `null`. Ein leerer `client_message_id` oder `next_page_token` bedeutet „nicht gesetzt“. `after_seq` ist `optional`: Ohne Wert kommen nur neue Nachrichten, mit `0` alle von Anfang an (höchstens die neuesten 1000).
- **JSON ist nur die Darstellung von grpcurl:** `int64` wie `seq` erscheint als String, Feldnamen mit Descriptor-Set in camelCase und über Reflection wie im Vertrag (`request_id`). Beim Senden gelten beide Schreibweisen. Übertragen wird binär.
- **Pagination nach AIP-158:** `page_size` 0 bedeutet 20, Werte über 100 werden zu 100, wo REST mit 400 antwortet. Nur negative Werte ergeben `INVALID_ARGUMENT`.
- **IDs statt Resource Names:** IDs sind UUIDs wie in allen Protokollen, eine bewusste Abweichung von AIP-122.
- **Keepalive:** Kommt auf einer Verbindung 30 Sekunden lang nichts an, pingt der Server sie per HTTP/2-PING. Bleibt die Antwort 20 Sekunden aus, schließt er sie, und ihre Streams enden. Ein Client, der ohne Abmelden verschwindet, belegt sein Abo also höchstens etwa eine Minute.
- **Deadlines und Abbruch:** Läuft die Deadline ab oder bricht der Client ab, endet das Abo auf dem Server sofort. Eine Deadline begrenzt auch Streams. Clients setzen dort eine lange oder keine und verbinden mit `after_seq` neu.
- **Backpressure:** Der Server schreibt nur so schnell, wie der Client liest (Flow Control von HTTP/2). Wer rund 256 Ereignisse zurückliegt, verliert den Stream mit `RESOURCE_EXHAUSTED` und setzt mit der letzten `seq` fort. Im Chat gilt dasselbe für 256 Antworten (`ack`, `error`), die der Client nicht abholt.
- **Chat:** `ack` und `error` tragen die `request_id` des Requests, `set_typing` wird nicht bestätigt. Ein fehlgeschlagener Request beendet den Stream nicht: Er kommt als `error` mit dem gemeinsamen `code` im Stream, nicht als Status. Die eigene Nachricht kann vor ihrem `ack` über den Room kommen. Schließt der Client seine Seite, endet die Sitzung mit `OK`.
- **Shutdown:** Alle Streams enden mit `OK`. Clients verbinden neu und setzen fort.
- **Größenlimit:** Eine eingehende Nachricht über 64 KB ergibt `RESOURCE_EXHAUSTED`.
- **Reflection gibt es nur im Profil `dev`.** Sonst arbeiten Clients mit `chat.proto`. Die Datei importiert `google/api/field_behavior.proto`; `buf build` löst das über `buf.yaml` auf und legt die Abhängigkeit mit ins Descriptor-Set.
- **Health:** `grpc.health.v1.Health/Check` spiegelt die Health der Anwendung und wird alle fünf Sekunden aktualisiert.

## hRPC

**Was:** Der Vertrag von gRPC ([`chat.proto`](../backend/src/main/proto/chat/v1/chat.proto)) über schlichtes HTTP auf Port 8080, nach Version 1 der [hRPC-Spezifikation](https://github.com/harmony-development/hrpc/blob/main/protocol/SPEC.md). Ein Unary-RPC ist ein `POST` auf `/chat.v1.ChatService/<Rpc>` mit der binären Protobuf-Nachricht als Body, ein Streaming-RPC ein WebSocket auf `/chat.v1.ChatStreamService/<Rpc>`. Alle acht RPCs des Vertrags sind umgesetzt, auch der bidirektionale `Chat`.

**Warum:** Browser sprechen kein gRPC. hRPC bringt denselben typisierten Vertrag ohne Proxy dorthin: `fetch` für Aufrufe, `WebSocket` für Streams. In der Praxis lösen gRPC-Web und Connect dasselbe Problem und sind gepflegt. Hier zeigt hRPC, wie man ein Protokoll ohne SDK allein nach seiner Spezifikation umsetzt.

### Beispielaufruf

```bash
HRPC=http://localhost:8080/chat.v1.ChatService

# hRPC überträgt binäres Protobuf. buf übersetzt zwischen JSON und dem Binärformat,
# mit dem Descriptor-Set aus dem gRPC-Beispiel (buf build -o chat.binpb)
encode() { buf convert chat.binpb --type "$1" --from -#format=json; }
decode() { buf convert chat.binpb --type "$1" --to -#format=json; }
hrpc() {
  curl -s "$HRPC/$1" -H "$AUTH" -H 'Content-Type: application/hrpc' -H 'Hrpc-Version: 1' --data-binary @-
}

# Request/Response mit den Nachrichten von gRPC
echo '{}' | encode chat.v1.GetMeRequest | hrpc GetMe | decode chat.v1.User
echo "{\"roomId\":\"$ROOM\",\"text\":\"Hallo\",\"clientMessageId\":\"c-3\"}" \
  | encode chat.v1.PostMessageRequest | hrpc PostMessage | decode chat.v1.Message
echo "{\"roomId\":\"$ROOM\",\"pageSize\":20}" \
  | encode chat.v1.ListMessagesRequest | hrpc ListMessages | decode chat.v1.ListMessagesResponse

# Ein Fehler ist ein hrpc.v1.Error mit dem HTTP-Status von REST, hier 404
echo '{"roomId":"0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d"}' \
  | encode chat.v1.GetRoomRequest | hrpc GetRoom | decode hrpc.v1.Error

# Feed eines Rooms von Anfang an: ein WebSocket mit dem Subprotokoll hrpc1. Der Request ist eine
# Binärnachricht, jede Antwort beginnt mit einem Opcode-Byte. -1 endet nach der ersten Antwort.
echo "{\"roomId\":\"$ROOM\",\"afterSeq\":0}" | encode chat.v1.SubscribeToRoomRequest \
  | websocat -b -n -1 --protocol hrpc1 -H="$AUTH" \
      ws://localhost:8080/chat.v1.ChatStreamService/SubscribeToRoom \
  | tail -c +2 | decode chat.v1.SubscribeToRoomResponse
```

Der Fehler aus dem Beispiel:

```json
{"identifier":"not_found","humanMessage":"Room 0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d not found","details":"CAUSM1Jvb20g…"}
```

Im Browser, mit den Nachrichtentypen, die etwa protobuf-ts aus `chat.proto` und [`hrpc.proto`](../backend/src/main/proto/hrpc/v1/hrpc.proto) generiert (`HrpcError` steht für `hrpc.v1.Error`):

```js
const socket = new WebSocket(
  `ws://localhost:8080/chat.v1.ChatStreamService/SubscribeToRoom?ticket=${ticket}`, 'hrpc1');
socket.binaryType = 'arraybuffer';
socket.onopen = () => socket.send(SubscribeToRoomRequest.toBinary({ roomId, afterSeq: lastSeq }));
socket.onmessage = ({ data }) => {
  const [opcode, body] = [new Uint8Array(data)[0], new Uint8Array(data, 1)];
  if (opcode === 0) show(SubscribeToRoomResponse.fromBinary(body).message);
  else fail(HrpcError.fromBinary(body)); // danach schließt der Server
};
```

### Stolpersteine

- **Pfade von gRPC, Port von REST:** `/chat.v1.ChatService/<Rpc>` und `/chat.v1.ChatStreamService/<Rpc>` auf 8080. Jede Antwort unter `/chat.v1.` trägt `Content-Type: application/hrpc` und `Hrpc-Version: 1`, auch 401, 404 und 500.
- **Unary streng nach Spec:** nur `POST` mit `Content-Type: application/hrpc`. Eine andere Methode, ein anderer Content-Type, ein nicht lesbarer Body oder `Hrpc-Version` ungleich `1` ergeben 400 mit `hrpc.http.bad-unary-request`. Fehlt `Hrpc-Version`, gilt die Anfrage, denn die Spec empfiehlt den Header nur.
- **Ein leerer Body ist gültig:** Eine Nachricht aus lauter Default-Werten wie `GetMeRequest` hat null Bytes.
- **Fehler:** Der HTTP-Status ist der von REST, der Body ein `hrpc.v1.Error`. `identifier` ist der gemeinsame Code (`not_found`, `invalid_argument`, …). Nur was die Spec selbst benennt, trägt deren Identifier: `hrpc.not-found` für einen unbekannten RPC, `hrpc.http.bad-unary-request`, `hrpc.http.bad-streaming-request` und `hrpc.internal-server-error`.
- **`details` ist der Status von gRPC:** ein serialisierter `google.rpc.Status` mit `ErrorInfo`, `RequestInfo` und bei ungültiger Eingabe `BadRequest`, dieselben Bytes wie `grpc-status-details-bin`. Clients lesen die Fehler beider Protokolle mit demselben Code.
- **Auth:** `Authorization: Bearer <jwt>` wie bei REST, bei 401 mit `WWW-Authenticate`. Browser können beim WebSocket keinen Header setzen und hängen ein Einmal-Ticket an (`?ticket=…`).
- **Handshake der Streams:** ein WebSocket-Upgrade, das `hrpc1` in `Sec-WebSocket-Protocol` anbietet. Die Antwort bestätigt `hrpc1`. Ohne das Subprotokoll oder mit `POST` kommt 400 mit `hrpc.http.bad-streaming-request`. Für den `Origin`-Header gilt dieselbe Liste wie beim WebSocket-Chat.
- **Frames:** Client-Frames sind die rohe Request-Nachricht, ohne Opcode. Server-Frames beginnen mit einem Byte: `0` vor einer Response, `1` vor einem `hrpc.v1.Error`. Nach einem Fehler-Frame schließt der Server mit 1000.
- **`SubscribeToRoom`:** Der erste Frame ist der Request, weitere ignoriert der Server. Ein unbekannter Room oder ein `after_seq` über der neuesten `seq` kommt als Fehler-Frame, nicht als HTTP-Status, denn der Handshake ist dann schon beantwortet.
- **`Chat`:** Jeder Client-Frame ist ein `ChatRequest`, jede Antwort ein `ChatResponse`, mit dem Verhalten des gRPC-Chats. Ein fehlgeschlagener Request kommt als `error` im Stream (Opcode `0`), und der Chat läuft weiter. Nur was den ganzen Chat beendet, ist ein Fehler-Frame (Opcode `1`). Der Chat endet, wenn der Client die Verbindung schließt.
- **Close-Codes:** 1000 nach einem Fehler-Frame, 1001 beim Shutdown, 1003 bei einem Textframe, 1009 bei einem Frame über 64 KB.
- **Kein Heartbeat:** Die Spec kennt keinen, und anders als der WebSocket-Chat pingt der Server hier nicht. Proxys können stille Verbindungen trennen. Clients verbinden dann neu und setzen mit `after_seq` fort.
- **Zu langsame Clients:** Wer rund 256 Ereignisse zurückliegt, bekommt noch die gepufferten Nachrichten und dann einen Fehler-Frame mit `resource_exhausted`. Im `Chat` endet der Stream ebenso mit `resource_exhausted`, wenn der Client 256 Antworten nicht abholt. Wer gar nicht mehr liest, wird nach 20 Sekunden ohne Fehler-Frame getrennt.
- **Größenlimit:** Ein Unary-Request über 64 KB ergibt 413 mit `resource_exhausted`. `hrpc.resource-exhausted` wäre falsch: Der Identifier steht in der Spec für Quoten und Rate Limits mit 429.
- **Wie bei gRPC:** Pagination nach AIP-158, leere Strings statt `null`, `after_seq` als `optional`, UUIDs statt Resource Names.
- **CORS:** `Hrpc-Version` ist als Request-Header erlaubt und für Skripte lesbar (`Access-Control-Expose-Headers`).

### Selbst implementiert, weil kein Java-SDK existiert

hRPC gibt es für Rust, TypeScript, C++, C#, Dart und Elixir, für Java nicht. Der Server setzt die Spezifikation deshalb selbst um, mit protobuf-java, Spring MVC und Spring WebSocket.

- **Aufwand:** elf Klassen mit rund 400 Zeilen Code. Die RPCs selbst existieren einmal für gRPC und hRPC (`api.rpc`). hRPC-eigen sind nur das Drahtformat, der Handshake und die Form der Fehler.
- **Konformität:** Einen gepflegten Client für Spec-Version 1 gibt es nicht. Die Clients der Contract-Tests sind strikt nach Spec gebaut und prüfen bei jeder Antwort Content-Type und Version. Der Playground bringt eine zweite Implementierung in TypeScript mit: einen Transport für protobuf-ts ([`HrpcTransport.ts`](../frontend/src/hrpc/HrpcTransport.ts)), allein nach der Spec geschrieben, der im Browser Unary-Aufrufe und `SubscribeToRoom` gegen den Server spricht.
- **Eigene Auslegung, wo die Spec schweigt:** die Close-Codes, der Inhalt von `details`, ein fehlender `Hrpc-Version`-Header und das Verhalten nach einem Fehler-Frame.
- **Nicht umgesetzt:** `hrpc.unavailable` und `RetryInfo`, weil es kein Rate Limiting gibt.
- **Nicht im hRPC-Format:** was Spring ablehnt, bevor hRPC-Code läuft. Das sind eine falsche WebSocket-Version (426) und ein fremder `Origin` (403).

## GraphQL

**Was:** Eine GraphQL-API auf `POST /graphql`, Schema first in [`schema.graphqls`](../backend/src/main/resources/graphql/schema.graphqls): die Queries `me`, `rooms` und `room`, die Mutations `createRoom` und `postMessage` und die Subscription `messageAdded`, der Nachrichten-Feed eines Rooms. Die Subscription läuft über WebSocket auf `/graphql-ws` mit dem Protokoll [graphql-ws](https://github.com/enisdenjo/graphql-ws/blob/master/PROTOCOL.md). Listen sind Relay-Connections.

**Warum:** Der Client wählt die Felder selbst und holt Verschachteltes in einem Request, etwa einen Room mit seinen Nachrichten samt Autor. Dafür muss der Server zwei Dinge begrenzen, die bei REST der Endpunkt festlegt: die Zahl der Datenbankabfragen (N+1) und die Kosten einer Anfrage. Spring for GraphQL bringt dafür Batch-Loading, Instrumentations, Relay-Connections und graphql-ws mit.

### Beispielaufruf

```bash
# Ein Request ist {"query", "variables"} als JSON; $AUTH ist derselbe Header wie bei REST
gql() {
  jq -n --arg query "$1" --argjson variables "${2:-null}" '{$query, $variables}' \
    | curl -s http://localhost:8080/graphql -H "$AUTH" -H 'Content-Type: application/json' -d @-
}

gql '{ me { username displayName } }'

# Rooms mit Ersteller: eine Abfrage für die Ersteller der ganzen Seite, nicht eine pro Room
gql '{ rooms(first: 10) { edges { node { id name createdBy { displayName } } } pageInfo { hasNextPage endCursor } } }'

# Nachricht senden; eine Wiederholung mit derselben clientMessageId liefert dieselbe Nachricht
gql 'mutation($input: PostMessageInput!) { postMessage(input: $input) { id seq createdAt } }' \
  "{\"input\":{\"roomId\":\"$ROOM\",\"text\":\"Hallo\",\"clientMessageId\":\"c-4\"}}"

# Nachrichten lesen, neueste zuerst; endCursor ist after der nächsten Seite
gql 'query($id: ID!) { room(id: $id) { name messages(first: 20) {
       edges { node { seq text author { displayName } } } pageInfo { hasNextPage endCursor } } } }' \
  "{\"id\":\"$ROOM\"}"

# Subscription: erst alles nach seq 0, dann live. Das Token steht in connection_init, nicht im
# Handshake, und subscribe folgt erst auf connection_ack. Ctrl+C beendet.
(echo "{\"type\":\"connection_init\",\"payload\":{\"Authorization\":\"Bearer $TOKEN\"}}"; sleep 1
 echo "{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":{\"query\":\"subscription(\$roomId: ID!) { messageAdded(roomId: \$roomId, afterSeq: 0) { seq text author { displayName } } }\",\"variables\":{\"roomId\":\"$ROOM\"}}}"
 cat) | websocat --protocol graphql-transport-ws ws://localhost:8080/graphql-ws
```

```
{"id":null,"payload":{},"type":"connection_ack"}
{"id":"1","payload":{"data":{"messageAdded":{"seq":1,"text":"Hallo","author":{"displayName":"Alice"}}}},"type":"next"}
{"id":null,"payload":{},"type":"ping"}
```

Ein fehlgeschlagenes Feld steht in `errors`, die Antwort hat trotzdem den Status 200:

```json
{
  "errors": [{
    "message": "Room 0192f0c4-5d6e-7a8b-9c0d-1e2f3a4b5c6d not found",
    "locations": [{"line": 1, "column": 3}],
    "path": ["room"],
    "extensions": {"code": "not_found", "requestId": "4bf92f3577b34da6a3ce929d0e0e4736", "classification": "NOT_FOUND"}
  }],
  "data": {"room": null}
}
```

Im Browser mit dem Client [graphql-ws](https://github.com/enisdenjo/graphql-ws):

```js
import { createClient } from 'graphql-ws';

const client = createClient({
  url: 'ws://localhost:8080/graphql-ws',
  connectionParams: { Authorization: `Bearer ${accessToken}` },
});
client.subscribe(
  {
    query: 'subscription($roomId: ID!, $afterSeq: Long) { messageAdded(roomId: $roomId, afterSeq: $afterSeq) { seq text } }',
    variables: { roomId, afterSeq: lastSeq },
  },
  { next: ({ data, errors }) => (errors ? fail(errors) : show(data.messageAdded)), error: fail, complete: resubscribe },
);
```

### Stolpersteine

- **Feldfehler kommen mit Status 200** in `errors`. `extensions.code` ist der gemeinsame Code, `extensions.requestId` die Trace-ID, und bei ungültiger Eingabe nennt `extensions.errors` die Felder wie das Schema (`first`, `after`, `id`, `roomId`). `classification` ist der `ErrorType` von Spring for GraphQL; `conflict` und `resource_exhausted` sind dort `BAD_REQUEST`. Nur ohne gültiges Token lehnt der Server vorher mit 401 und Problem Details ab.
- **Fehler im Dokument selbst** meldet graphql-java, bevor etwas läuft: Syntax, unbekannte Felder, falsche Typen und die Limits. Diese Fehler haben kein `data`, kein `code` und keine `requestId`, nur `classification` (`InvalidSyntax`, `ValidationError`, `ExecutionAborted`). So unterscheidet auch die GraphQL-Spec Request- von Feldfehlern. Die Meldungen sind englisch, unabhängig von `Accept-Language`.
- **Limits:** höchstens 8 Ebenen tief und eine Komplexität von 600. Die Komplexität zählt die Objekte, die eine Anfrage liefern kann: jedes Objekt 1, und ein Feld mit `first` zählt seinen Inhalt `first`-mal. Eine volle Seite von 100 Nachrichten samt Autor und Room passt, `rooms(first: 20) { … messages(first: 20) … }` (861) nicht. Introspection ist ausgenommen, graphql-java begrenzt sie selbst.
- **N+1:** `createdBy`, `author`, `room` und `stats` lädt der Server gesammelt, je eine Abfrage für alle Objekte einer Antwort. `Room.messages` ist eine Seite pro Room und deshalb einzeln; das begrenzt die Komplexität.
- **Pagination nach Relay:** `first` von 1 bis 100 (Default 20), `after` ist der `endCursor` der vorigen Seite. Nur vorwärts: `hasPreviousPage` ist immer `false`, `last` und `before` gibt es nicht.
- **Scalars:** IDs sind UUIDs im Typ `ID`; eine ungültige ergibt `invalid_argument` mit dem Namen des Arguments. `seq` hat den Typ `Long`, weil `Int` nur 32 Bit hat. `DateTime` ist RFC 3339 in UTC mit Millisekunden.
- **Nur `POST`:** `GET /graphql` ergibt 405. Ein Body über 64 KB ergibt 413 mit `resource_exhausted`.
- **Subscription über graphql-ws:** Subprotokoll `graphql-transport-ws`, nicht das veraltete `subscriptions-transport-ws`. Der Handshake braucht kein Token, weil Browser dort keinen Header setzen können. Das Token steht in `connection_init` als `{"Authorization": "Bearer …"}`, Tickets braucht es deshalb nicht. Ohne gültiges Token oder mit `subscribe` vor `connection_ack` schließt der Server mit 4401. Für den `Origin`-Header gilt dieselbe Liste wie beim WebSocket-Chat. Spring Boot liest sie für diesen Endpunkt aus `spring.graphql.cors.allowed-origins`, das die Liste übernimmt; ohne Eintrag lehnt Spring Framework 7.1 jeden fremden Origin mit 403 ab.
- **Resume über `afterSeq`:** ohne Wert nur neue Nachrichten, mit `0` alle von Anfang an (höchstens die neuesten 1000), sonst alles nach dieser `seq`. Ein unbekannter Room oder ein `afterSeq` über der neuesten `seq` kommt als `error`-Nachricht; die Verbindung bleibt offen.
- **Reihenfolge:** Nachrichten kommen in der Reihenfolge ihrer `seq`. graphql-java löst die Felder mehrerer Nachrichten gleichzeitig auf und würde jede senden, sobald sie fertig ist; mit gesammelt geladenen Feldern überholten sich Nachrichten. Der Server setzt deshalb `KEEP_SUBSCRIPTION_EVENTS_ORDERED`.
- **Jede Nachricht ist eine kleine Query:** Wer `author` oder `room` auswählt, löst pro zugestellter Nachricht und Abonnent eine Datenbankabfrage aus. Felder der Nachricht selbst (`seq`, `text`, `createdAt`, …) kosten nichts.
- **Zu langsame Clients:** Wer zu weit zurückfällt (256 Ereignisse pro Abo plus die Puffer der Verbindung), bekommt die gepufferten Nachrichten und dann eine `error`-Nachricht mit `resource_exhausted`. Nur die Subscription endet, die Verbindung bleibt. Wer gar nicht mehr liest, wird nach 20 Sekunden getrennt.
- **Pings:** Der Server schickt alle 20 Sekunden `ping`; graphql-ws-Clients antworten mit `pong`.
- **Shutdown:** Jede Subscription endet mit `complete`, danach bricht die Verbindung ohne Close-Frame ab (1006), denn Spring for GraphQL schließt seine Sitzungen beim Shutdown nicht selbst. Clients verbinden neu und setzen mit `afterSeq` fort.
- **GraphiQL und Introspection gibt es nur im Profil `dev`.** GraphiQL liegt unter `/graphiql`. Im Tab „Headers“ trägt man `{"Authorization": "Bearer …"}` ein; GraphiQL sendet den Header bei Queries per HTTP und bei Subscriptions in `connection_init`. Außerhalb von `dev` arbeiten Clients mit `schema.graphqls`.

## RabbitMQ und CloudEvents

**Was:** Jede gespeicherte Nachricht geht nach dem Commit als [CloudEvent](https://github.com/cloudevents/spec/blob/v1.0.2/cloudevents/spec.md) `io.github.g1thappens.chat.message.posted.v1` an die Topic-Exchange `chat.events`, Routing-Key `message.posted`. Zwei Consumer lesen es aus eigenen Quorum Queues: `chat.stats` zählt die Statistik der Rooms (`GET /api/v1/rooms/{roomId}/stats`, in GraphQL `Room.stats`), `chat.webhooks` stellt die ausgehenden Webhooks zu. Beschrieben in [`asyncapi.yaml`](asyncapi.yaml).

**Warum:** Was nicht zum Senden einer Nachricht gehört, läuft asynchron und darf scheitern, ohne den Chat zu stören. RabbitMQ bringt Bestätigungen, Wiederholungen und Dead Letter Queues mit. CloudEvents ist ein herstellerneutrales Format, und dasselbe Dokument erreicht die Webhooks Byte für Byte.

### Beispielaufruf

```bash
# Statistik eines Rooms; sie folgt den Nachrichten um einen Moment
curl -s $API/rooms/$ROOM/stats -H "$AUTH"
# {"messageCount":2,"lastMessageAt":"2026-11-22T15:45:31.311Z"}

# Queues mit Nachrichten und Consumern; die Management-UI liegt auf http://localhost:15672 (chat/chat)
docker compose exec rabbitmq rabbitmqctl list_queues name messages consumers

# Ein Event aus einer Dead Letter Queue ansehen, ohne es zu entfernen
curl -s -u chat:chat -H 'Content-Type: application/json' \
  -d '{"count":1,"ackmode":"ack_requeue_true","encoding":"auto"}' \
  http://localhost:15672/api/queues/%2F/chat.webhooks.dlq/get | jq '.[0] | {properties, payload}'
```

Ein Event im Structured Mode: Attribute und Daten stehen in einem JSON-Dokument.

```json
{
  "specversion": "1.0",
  "id": "dde15bb2-98cf-40e7-96d3-68510c9764d2",
  "source": "/chat-showcase",
  "type": "io.github.g1thappens.chat.message.posted.v1",
  "time": "2026-11-22T15:45:26.865Z",
  "datacontenttype": "application/json",
  "data": {
    "messageId": "01a203ef-0952-74aa-90af-427b4f537b00",
    "roomId": "01a203ee-fe9e-770c-a103-851a1d3bbffa",
    "seq": 1,
    "authorId": "01a203ee-fa5c-73e3-b2ab-ad5433b29263",
    "text": "Hallo",
    "createdAt": "2026-11-22T15:45:26.865Z"
  }
}
```

### Stolpersteine

- **Eventual Consistency:** Die Statistik folgt den Nachrichten um einen Moment. Ist alles verarbeitet, entspricht `messageCount` der höchsten `seq`.
- **Der `POST` wartet nie auf den Broker.** Das Publish läuft nach dem Commit auf eigenen Threads, auch wenn RabbitMQ nicht erreichbar ist. Ohne Outbox kostet ein Ausfall die Events dieser Zeit; sichtbar als `chat.events.published{outcome="error"}` und als WARN-Zeile mit der Event-ID. Die Readiness meldet ohne Broker `DOWN`.
- **At-least-once:** Der Broker kann ein Event doppelt zustellen. Die Statistik merkt sich verarbeitete Event-IDs (`processed_events`) und zählt jedes einmal; ein Duplikat erscheint als `chat.events.consumed{outcome="duplicate"}`.
- **Dead Letter Queues:** Ein unlesbares Event geht ohne Wiederholung in `<queue>.dlq`, jeder andere Fehler nach den Wiederholungen (Statistik: drei Versuche in drei Sekunden, Webhooks: siehe unten). Jede Ablage steht genau einmal im Log und zählt als `chat.events.consumed{outcome="error"}`. Was in einer Dead Letter Queue liegt, bleibt dort, bis jemand es ansieht oder per Shovel zurückspielt.
- **Format:** `content_type` ist `application/cloudevents+json`, `message_id` die ID und `type` der Typ des Events, damit Werkzeuge den Body nicht parsen müssen. Der Typ trägt die Version: Neue Felder kommen nur hinzu, eine inkompatible Änderung bekommt einen neuen Typ. Die Consumer ignorieren unbekannte Felder.
- **Reihenfolge:** Wiederholungen und mehrere Consumer einer Queue können Events umsortieren. Die Statistik hängt nicht davon ab, Empfänger von Webhooks ordnen über `data.seq`.
- **Trace:** Jedes Event trägt den `traceparent` seiner Anfrage. Die Consumer loggen unter derselben Trace-ID wie der `POST`, der die Nachricht gespeichert hat.
- **Zugang:** Benutzer `chat`, Passwort aus `RABBITMQ_PASSWORD` (Default `chat`). Der Benutzer `guest` darf sich nur innerhalb des Containers anmelden.
- **Shutdown:** Ein Consumer mitten in Wiederholungen bekommt fünf Sekunden. Danach gibt er sein Event an den Broker zurück, der es nach dem Neustart erneut zustellt; Spring AMQP meldet das als WARN „Closing channel for unresponsive consumer“. `compose.yaml` gibt der App deshalb 30 Sekunden statt der drei, nach denen Docker Compose sonst hart beendet.

## Webhooks (ausgehend)

**Was:** Der Ersteller eines Rooms registriert bis zu zehn URLs, an die jede neue Nachricht des Rooms als signierter `POST` geht: das CloudEvent aus RabbitMQ mit den Headern von [Standard Webhooks](https://github.com/standard-webhooks/standard-webhooks/blob/main/spec/standard-webhooks.md). Ein Zustellprotokoll zeigt jede Delivery mit ihren Versuchen. Die OpenAPI-Beschreibung beschreibt den Request im Abschnitt `webhooks`.

**Warum:** Webhooks benachrichtigen fremde Systeme ohne offene Verbindung. Standard Webhooks legt Header, Signatur und Schutz vor Replays fest, und es gibt Bibliotheken in vielen Sprachen. Zugestellt wird im Consumer der Queue `chat.webhooks`, mit Wiederholungen und Dead Letter Queue.

### Beispielaufruf

```bash
# Registrieren; das Secret steht nur in dieser Antwort. https ist Pflicht, http geht nur im Profil dev.
WEBHOOK=$(curl -s -X POST $API/rooms/$ROOM/webhooks -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"url":"https://example.com/hooks/chat"}')
WEBHOOK_ID=$(echo "$WEBHOOK" | jq -r .id)
SECRET=$(echo "$WEBHOOK" | jq -r .secret)

# Webhooks des Rooms und Zustellprotokoll, neueste zuerst
curl -s $API/rooms/$ROOM/webhooks -H "$AUTH"
curl -s $API/rooms/$ROOM/webhooks/$WEBHOOK_ID/deliveries -H "$AUTH"
# {"items":[{"id":"01a203ef-…","eventId":"dde15bb2-…","status":"SUCCESS","attempts":1,"lastStatusCode":204,…}],…}

# Löschen; ein deaktivierter Webhook wird gelöscht und neu registriert
curl -s -X DELETE $API/rooms/$ROOM/webhooks/$WEBHOOK_ID -H "$AUTH"
```

So kommt eine Nachricht beim Empfänger an:

```
POST /hooks/chat
Content-Type: application/cloudevents+json
webhook-id: 01a203ef-099c-717c-8d4a-4992ab4a2b5d
webhook-timestamp: 1795362326
webhook-signature: v1,Ygj/ScNN5kxBS5UFoGkWuriWfXZyfOJnRcZqjulZDYU=

{"specversion":"1.0","id":"dde15bb2-98cf-40e7-96d3-68510c9764d2","source":"/chat-showcase",…}
```

Der Empfänger prüft die Signatur über die empfangenen Bytes, hier mit `openssl` statt einer Bibliothek:

```bash
# HMAC-SHA256 über "{webhook-id}.{webhook-timestamp}.{body}"; der Schlüssel ist das Secret ohne whsec_, Base64-dekodiert
KEY=$(printf '%s' "${SECRET#whsec_}" | base64 -d | od -An -tx1 | tr -d ' \n')
echo "v1,$(printf '%s' "$ID.$TS.$BODY" | openssl dgst -sha256 -mac HMAC -macopt "hexkey:$KEY" -binary | base64)"
```

Ein eigener Empfänger auf `localhost` braucht den gelockerten SSRF-Schutz, also nur lokal: `./gradlew bootRun --args='--spring.profiles.active=dev --chat.webhooks.allow-private-addresses=true'`.

### Stolpersteine

- **Die Signatur deckt die rohen Bytes.** Wer den Body erst als JSON parst und wieder serialisiert, prüft etwas anderes. Mehrere Signaturen im Header sind möglich, eine passende genügt.
- **Zeitstempel prüfen:** Er nennt den Versuch, nicht das Event. Ein Empfänger lehnt zu alte ab, die Bibliotheken nehmen dafür fünf Minuten.
- **Duplikate über `webhook-id` erkennen.** Die Zustellung ist at-least-once: Jede Delivery behält ihre ID über alle Versuche, und nach einem Absturz mitten im Versuch kann sie doppelt kommen.
- **Antworten:** 2xx heißt angenommen. 408, 429, 5xx, Timeouts und Verbindungsfehler werden wiederholt, bis zu sechs Versuche in etwa einer Minute: 2 s Pause, jeweils verdoppelt bis 30 s und um bis zur Hälfte gestreut. Danach scheitert die Delivery, und das Event landet in `chat.webhooks.dlq`. Jede andere Antwort, auch ein Redirect, lässt die Delivery sofort scheitern. Der Body der Antwort wird nie gelesen.
- **Deaktivierung:** Nach fünf gescheiterten Deliveries in Folge deaktiviert sich ein Webhook, nach `410 Gone` sofort. Er wird gelöscht und neu registriert, ein Reaktivieren gibt es nicht.
- **Timeouts:** 3 s für die Verbindung und 5 s bis zum Status. Wer länger braucht, antwortet sofort mit 2xx und arbeitet danach.
- **Nur öffentliche Adressen:** Die aufgelöste Adresse wird vor dem Verbindungsaufbau geprüft. `localhost`, private Netze, Link-Local (darunter die Cloud-Metadaten auf `169.254.169.254`) und weitere Sonderbereiche sind gesperrt. Eine gesperrte Adresse scheitert sofort, ein Host, der sich nicht auflösen lässt, wird wiederholt.
- **Wer was erhält:** Ein Webhook bekommt nur Nachrichten, die nach seiner Registrierung gepostet wurden, auch die von eingehenden Hooks. Verwalten darf ihn nur der Ersteller des Rooms, alle anderen bekommen 403.
- **Head-of-Line:** Vier Consumer stellen zu. Ein Event in Wiederholung belegt einen von ihnen bis zu einer Minute, die übrigen Events laufen an ihm vorbei.
- **Neustart:** Die Zahl der Versuche steht in der Datenbank. Eine Delivery wird auch nach einem Neustart höchstens sechsmal versucht.

## Webhooks (eingehend)

**Was:** Ein externer Absender, etwa ein Bot, postet Nachrichten per `POST /api/v1/incoming-hooks/{hookId}` mit `{"text": "…"}`, ohne Access Token. Stattdessen signiert er jeden Request nach Standard Webhooks mit dem Secret des Hooks. Die Nachricht erscheint im Namen des Erstellers des Hooks. Der Ersteller eines Rooms legt bis zu zehn Hooks an.

**Warum:** Ein Bot braucht so weder Benutzer noch Passwort noch ein Token, das abläuft. Es ist dieselbe Signatur wie bei den ausgehenden Webhooks, also ein Verfahren und eine Implementierung für beide Richtungen.

### Beispielaufruf

```bash
# Hook anlegen; das Secret steht nur in dieser Antwort
HOOK=$(curl -s -X POST $API/rooms/$ROOM/incoming-hooks -H "$AUTH")
HOOK_URL=http://localhost:8080$(echo "$HOOK" | jq -r .url)
HOOK_SECRET=$(echo "$HOOK" | jq -r .secret)

# Signiert senden, wie es eine Standard-Webhooks-Bibliothek tut; ohne Access Token
ID=bot-$(date +%s%N); TS=$(date +%s); BODY='{"text":"Beep boop"}'
KEY=$(printf '%s' "${HOOK_SECRET#whsec_}" | base64 -d | od -An -tx1 | tr -d ' \n')
SIG=$(printf '%s' "$ID.$TS.$BODY" | openssl dgst -sha256 -mac HMAC -macopt "hexkey:$KEY" -binary | base64)
curl -i -X POST $HOOK_URL -H 'Content-Type: application/json' \
  -H "webhook-id: $ID" -H "webhook-timestamp: $TS" -H "webhook-signature: v1,$SIG" -d "$BODY"
# 204; dieselbe webhook-id noch einmal ergibt wieder 204, aber keine zweite Nachricht
```

### Stolpersteine

- **401 mit `WWW-Authenticate: Webhook-Signature`:** Signatur fehlt oder passt nicht, oder der Zeitstempel weicht mehr als fünf Minuten ab. Welcher Teil scheiterte, verrät die Antwort nicht.
- **404** für einen unbekannten oder gelöschten Hook; die Signatur kann erst ein existierender Hook prüfen.
- **Genau die gesendeten Bytes signieren**, nicht ein vorher anders formatiertes JSON.
- **`webhook-id` macht Wiederholungen sicher.** Sie wird zur `clientMessageId` der Nachricht und hat deshalb höchstens 64 Zeichen. Eine Wiederholung ergibt 204 ohne zweite Nachricht, dieselbe ID mit anderem Text 409.
- **Secret-Rotation:** Mehrere Signaturen im Header, durch Leerzeichen getrennt, sind erlaubt; eine passende genügt.
- **Grenzen:** `Content-Type: application/json` (sonst 415), Body höchstens 64 KB (413). Der Server liest den Body roh, weil die Signatur seine Bytes deckt, und prüft die Grenze deshalb selbst.
