import { createClient } from 'graphql-ws'
import { ApiError, apiUrl, byteLength, webSocketUrl } from '@/api/http'
import { streamTicket, type MessageJson } from '@/api/rest'
import { ChatStreamServiceClient } from '@/gen/chat/v1/chat.client'
import type { Message } from '@/gen/chat/v1/chat'
import { Timestamp } from '@/gen/google/protobuf/timestamp'
import type { HrpcTransport } from '@/hrpc/HrpcTransport'
import { inspectedWebSocket, record, redact, text } from '@/inspect/wire'
import {
  describe,
  errorCode,
  fromJson,
  type ChatMessage,
  type ReceiveTransport,
  type Received,
  type Session,
  type StreamState,
} from './model'

export interface StreamHandlers {
  onMessage(received: Received): void
  onState(state: StreamState): void
}

/** The live feed of a room over one protocol. */
export interface Receiver {
  /** Delivers the messages after `afterSeq`, then new ones; the returned function closes the feed. */
  open(roomId: string, afterSeq: number, handlers: StreamHandlers): () => void
}

/** One connection, which settles when the connection ends: by closing, failing or the abort. */
interface Attempt {
  roomId: string
  afterSeq: number
  signal: AbortSignal
  live(): void
  message(received: Received): void
}

type Connect = (attempt: Attempt) => Promise<void>

const MAX_BACKOFF_MILLIS = 10_000

// sockets whose frames show up in the wire log
const ChatSocket = inspectedWebSocket('WebSocket')
const GraphQlSocket = inspectedWebSocket('GraphQL')

/**
 * Keeps a feed open: after every end it connects again and resumes after the last `seq` it
 * delivered, so no message gets lost or repeated. Browsers have to do this themselves, since a
 * stream ticket only opens one connection. An expired access token stops the feed.
 */
function resumable(connect: Connect): Receiver {
  return {
    open(roomId, afterSeq, { onMessage, onState }) {
      const abort = new AbortController()
      let lastSeq = afterSeq
      void (async () => {
        onState({ kind: 'connecting' })
        for (let failures = 0; !abort.signal.aborted;) {
          try {
            await connect({
              roomId,
              afterSeq: lastSeq,
              signal: abort.signal,
              live() {
                failures = 0
                onState({ kind: 'live' })
              },
              message(received) {
                // a closed feed delivers nothing more, even if its connection is still closing
                if (abort.signal.aborted || received.message.seq <= lastSeq) return
                lastSeq = received.message.seq
                onMessage(received)
              },
            })
            if (abort.signal.aborted) return
            failures = 0
            onState({ kind: 'reconnecting', reason: 'the stream ended' }) // e.g. a server restart
          } catch (error) {
            if (abort.signal.aborted) return
            if (errorCode(error) === 'unauthenticated') {
              onState({ kind: 'stopped', reason: describe(error) })
              return
            }
            failures++
            onState({ kind: 'reconnecting', reason: describe(error) })
          }
          await pause(Math.min(1000 * 2 ** failures, MAX_BACKOFF_MILLIS), abort.signal)
        }
      })()
      return () => abort.abort()
    },
  }
}

/**
 * Waits until a connection ends: `end()` when it closes, `end(error)` when it fails, or the abort.
 * If the signal is already aborted, it resolves right away without running.
 */
function untilEnded(signal: AbortSignal, run: (end: (error?: unknown) => void) => void) {
  return new Promise<void>((resolve, reject) => {
    if (signal.aborted) {
      resolve()
      return
    }
    const aborted = () => resolve()
    signal.addEventListener('abort', aborted, { once: true })
    run((error) => {
      signal.removeEventListener('abort', aborted)
      if (error === undefined) resolve()
      else reject(error)
    })
  })
}

function pause(millis: number, signal: AbortSignal) {
  return untilEnded(signal, (end) => setTimeout(end, millis))
}

/** Records an SSE event as it arrived, or a note on the connection. */
function sse(direction: 'in' | 'note', title: string, raw?: string) {
  record({ protocol: 'SSE', direction, title, received: raw === undefined ? undefined : text(raw) })
}

export function receivers(
  session: Session,
  hrpc: HrpcTransport,
): Record<ReceiveTransport, Receiver> {
  const { accessToken } = session

  /**
   * A stream ticket, or `undefined` if the feed was closed while the ticket was on its way. Such a
   * feed opens no connection at all, since creating an `EventSource` or `WebSocket` already
   * connects, which would redeem the ticket and open a subscription on the server for nobody.
   */
  const ticketFor = async (signal: AbortSignal) => {
    const value = await streamTicket(accessToken)
    return signal.aborted ? undefined : value
  }

  return {
    SSE: resumable(async ({ roomId, afterSeq, signal, live, message }) => {
      const ticket = await ticketFor(signal)
      if (ticket === undefined) return
      const query = `ticket=${encodeURIComponent(ticket)}&lastEventId=${afterSeq}`
      const path = `/api/v1/rooms/${roomId}/stream?${query}`
      sse('note', `connect GET ${redact(path)}`)
      const source = new EventSource(apiUrl + path)
      try {
        await untilEnded(signal, (end) => {
          source.onopen = () => {
            sse('note', 'open')
            live()
          }
          source.addEventListener('message.new', ({ data, lastEventId }: MessageEvent<string>) => {
            // the event as the server writes it, EventSource only hands over its fields
            const raw = `id:${lastEventId}\nevent:message.new\ndata: ${data}\n\n`
            sse('in', 'message.new', raw)
            message({ message: fromJson(JSON.parse(data) as MessageJson), bytes: byteLength(raw) })
          })
          // a lost connection, and the server's "error" event that ends a stream that's too slow
          source.addEventListener('error', (event) => {
            if (event instanceof MessageEvent) {
              const data = event.data as string
              sse('in', 'error', `event:error\ndata: ${data}\n\n`)
              end(new ApiError((JSON.parse(data) as { code: string }).code, 'Stream ended'))
            } else {
              sse('note', 'connection lost')
              end(new Error('Connection lost'))
            }
          })
        })
      } finally {
        source.close() // otherwise EventSource would reconnect with the used ticket
      }
    }),

    WebSocket: resumable(async ({ roomId, afterSeq, signal, live, message }) => {
      const ticket = await ticketFor(signal)
      if (ticket === undefined) return
      const query = `ticket=${encodeURIComponent(ticket)}`
      const socket = new ChatSocket(`${webSocketUrl}/ws/v1/chat?${query}`)
      try {
        await untilEnded(signal, (end) => {
          socket.onopen = () =>
            socket.send(
              JSON.stringify({
                type: 'room.join',
                requestId: 'join',
                payload: { roomId, afterSeq },
              }),
            )
          socket.onmessage = ({ data }: MessageEvent<string>) => {
            const frame = JSON.parse(data) as { type: string; requestId?: string; payload: unknown }
            if (frame.type === 'message.new') {
              message({ message: fromJson(frame.payload as MessageJson), bytes: byteLength(data) })
            } else if (frame.type === 'ack' && frame.requestId === 'join') {
              live()
            } else if (frame.type === 'error') {
              const { code, message } = frame.payload as { code: string; message: string }
              end(new ApiError(code, message))
            }
          }
          socket.onclose = ({ code, reason }) =>
            end(new Error(`Closed with ${code}${reason ? `: ${reason}` : ''}`))
        })
      } finally {
        socket.close(1000)
      }
    }),

    GraphQL: resumable(async ({ roomId, afterSeq, signal, live, message }) => {
      const client = createClient({
        url: `${webSocketUrl}/graphql-ws`,
        webSocketImpl: GraphQlSocket,
        connectionParams: { Authorization: `Bearer ${accessToken}` }, // not in the URL
        retryAttempts: 0, // the receiver resumes on its own, after the last seq
        on: {
          connected: live,
          // this client carries just one subscription, so every "next" belongs to it. Read here, the
          // message comes with its frame, the sink would only get the result
          message: (frame) => {
            const data = frame.type === 'next' ? frame.payload.data : undefined
            if (data) {
              const { messageAdded } = data as { messageAdded: GraphQlMessage }
              message({
                message: fromGraphQl(messageAdded),
                bytes: byteLength(JSON.stringify(frame)),
              })
            }
          },
        },
      })
      try {
        await untilEnded(signal, (end) => {
          client.subscribe(
            { query: MESSAGE_ADDED, variables: { roomId, afterSeq } },
            {
              next: ({ errors }) => {
                const [error] = errors ?? []
                if (error)
                  end(new ApiError(String(error.extensions?.code ?? 'internal'), error.message))
              },
              error: (error) => end(closeError(error)),
              complete: () => end(),
            },
          )
        })
      } finally {
        await client.dispose()
      }
    }),

    hRPC: resumable(async ({ roomId, afterSeq, signal, live, message }) => {
      let bytes = 0
      const call = new ChatStreamServiceClient(hrpc).subscribeToRoom(
        { roomId, afterSeq: BigInt(afterSeq) },
        { abort: signal, sizes: { onResponseBytes: (frameBytes: number) => (bytes = frameBytes) } },
      )
      call.headers.then(live, () => {}) // failures come through the responses
      for await (const response of call.responses) {
        if (response.message) message({ message: fromProto(response.message), bytes })
      }
    }),
  }
}

const MESSAGE_ADDED = `subscription ($roomId: ID!, $afterSeq: Long) {
  messageAdded(roomId: $roomId, afterSeq: $afterSeq) {
    id seq text clientMessageId createdAt author { id }
  }
}`

interface GraphQlMessage {
  id: string
  seq: number
  text: string
  clientMessageId: string | null
  createdAt: string
  author: { id: string }
}

function fromGraphQl({ id, seq, text, clientMessageId, createdAt, author }: GraphQlMessage) {
  return { id, seq, authorId: author.id, text, clientMessageId, createdAt } satisfies ChatMessage
}

function fromProto(message: Message): ChatMessage {
  return {
    id: message.id,
    seq: Number(message.seq),
    authorId: message.authorId,
    text: message.text,
    clientMessageId: message.clientMessageId || null, // Protobuf has no null, only ""
    createdAt: message.createTime ? Timestamp.toDate(message.createTime).toISOString() : '',
  }
}

/** graphql-ws ends a subscription with the socket's close event; 4401 means no valid token. */
function closeError(error: unknown): Error {
  const { code, reason } = (error ?? {}) as { code?: number; reason?: string }
  if (code === 4401) return new ApiError('unauthenticated', reason || 'Unauthorized')
  return error instanceof Error ? error : new Error(`Closed with ${code ?? 'an error'}`)
}
