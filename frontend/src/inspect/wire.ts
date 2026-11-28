import { reactive, shallowReactive } from 'vue'
import type { HrpcInspector, HrpcWire } from '@/hrpc/HrpcTransport'

/** The protocol that carried an entry, as the playground names it. */
export type WireProtocol = 'REST' | 'GraphQL' | 'hRPC' | 'SSE' | 'WebSocket'

/** A body or frame as it went over the wire: text, or binary bytes with their decoded form. */
export type Payload =
  | { kind: 'text'; text: string; bytes: number }
  | { kind: 'binary'; data: Uint8Array; type: string; decoded: string; bytes: number }

/**
 * Something that went over the wire. An HTTP request is one entry that its response completes,
 * every stream frame is an entry of its own, and a note marks a connection that opens or closes.
 */
export interface WireEntry {
  id: number
  /** When it started, in milliseconds since the epoch. */
  at: number
  protocol: WireProtocol
  direction: 'out' | 'in' | 'note'
  title: string
  headers?: Record<string, string>
  sent?: Payload
  received?: Payload
  /** The HTTP status, once the response is there. */
  status?: number
  millis?: number
  error?: string
}

const MAX_ENTRIES = 300

let nextId = 1

/** The most recent entries, oldest first. */
export const wireLog = shallowReactive<WireEntry[]>([])

/** Adds an entry. It stays reactive, so a response can complete it later. */
export function record(entry: Omit<WireEntry, 'id' | 'at'>): WireEntry {
  const added = reactive({ ...entry, id: nextId++, at: Date.now() }) as WireEntry
  wireLog.push(added)
  if (wireLog.length > MAX_ENTRIES) wireLog.splice(0, wireLog.length - MAX_ENTRIES)
  return added
}

export function clearWireLog() {
  wireLog.splice(0)
}

const encoder = new TextEncoder()

export function text(value: string): Payload {
  return { kind: 'text', text: value, bytes: encoder.encode(value).length }
}

export function binary({ data, type, json }: HrpcWire): Payload {
  return { kind: 'binary', data, type, decoded: JSON.stringify(json, null, 2), bytes: data.length }
}

/** Headers as the wire log shows them, with the access token shortened. */
export function shownHeaders(headers: Record<string, string>): Record<string, string> {
  return Object.fromEntries(
    Object.entries(headers).map(([name, value]) => [
      name,
      name === 'Authorization' ? shorten(value) : value,
    ]),
  )
}

/** The text that a search for a message ID looks at: what was sent and received. */
export function searchable(entry: WireEntry): string {
  return [entry.title, entry.sent, entry.received]
    .map((part) =>
      typeof part === 'string' ? part : part?.kind === 'text' ? part.text : part?.decoded,
    )
    .join('\n')
}

// the value is a JSON string, which may contain escaped quotes
const SECRET_FIELD = /"(password|accessToken|ticket|Authorization)"(\s*:\s*)"((?:[^"\\]|\\.)*)"/g
const SECRET_PARAMETER = /([?&]ticket=)([^&]+)/g

/**
 * Hides secrets before they hit the screen: passwords completely, tokens and tickets except for the
 * start, which is enough to tell them apart.
 */
export function redact(value: string): string {
  return value
    .replace(SECRET_FIELD, (_, name: string, colon: string, secret: string) => {
      return `"${name}"${colon}"${name === 'password' ? '•••' : shorten(secret)}"`
    })
    .replace(SECRET_PARAMETER, (_, name: string, secret: string) => name + shorten(secret))
}

export function shorten(secret: string): string {
  return secret.length > 20 ? `${secret.slice(0, 16)}…` : secret
}

/** The first bytes of a binary payload as rows of offset, hex and printable ASCII. */
export function hexDump(data: Uint8Array, maxBytes = 512): string {
  const rows: string[] = []
  for (let offset = 0; offset < Math.min(data.length, maxBytes); offset += 16) {
    const row = data.subarray(offset, offset + 16)
    const hex = Array.from(row, (byte) => byte.toString(16).padStart(2, '0')).join(' ')
    const ascii = Array.from(row, (byte) =>
      byte >= 0x20 && byte < 0x7f ? String.fromCharCode(byte) : '.',
    ).join('')
    rows.push(`${offset.toString(16).padStart(4, '0')}  ${hex.padEnd(47)}  ${ascii}`)
  }
  if (data.length > maxBytes) rows.push(`… ${data.length - maxBytes} more bytes`)
  return rows.join('\n')
}

/**
 * A WebSocket whose frames and lifecycle end up in the wire log, for clients like graphql-ws that
 * create their sockets themselves (`webSocketImpl`). Text frames are titled by their `type`.
 */
export function inspectedWebSocket(protocol: WireProtocol): typeof WebSocket {
  return class InspectedWebSocket extends WebSocket {
    constructor(url: string | URL, protocols?: string | string[]) {
      super(url, protocols)
      record({ protocol, direction: 'note', title: `connect ${redact(this.url)}` })
      this.addEventListener('open', () =>
        record({ protocol, direction: 'note', title: `open, subprotocol "${this.protocol}"` }),
      )
      this.addEventListener('message', ({ data }: MessageEvent<unknown>) => {
        if (typeof data === 'string') {
          record({
            protocol,
            direction: 'in',
            title: frameType(data),
            received: text(redact(data)),
          })
        }
      })
      this.addEventListener('close', ({ code, reason }) =>
        record({
          protocol,
          direction: 'note',
          title: `closed ${code}${reason ? `: ${reason}` : ''}`,
        }),
      )
    }

    override send(data: Parameters<WebSocket['send']>[0]) {
      if (typeof data === 'string') {
        record({ protocol, direction: 'out', title: frameType(data), sent: text(redact(data)) })
      }
      super.send(data)
    }
  }
}

function frameType(data: string): string {
  try {
    const { type } = JSON.parse(data) as { type?: unknown }
    return typeof type === 'string' ? type : 'frame'
  } catch {
    return 'frame'
  }
}

/** Records the bodies and frames of hRPC, decoded next to their bytes. */
export const hrpcInspector: HrpcInspector = {
  unary(path, headers, request) {
    const entry = record({
      protocol: 'hRPC',
      direction: 'out',
      title: `POST ${path}`,
      headers: shownHeaders(headers),
      sent: binary(request),
    })
    const started = performance.now()
    return (answer) => {
      if ('failure' in answer) {
        entry.error = answer.failure
        return
      }
      entry.status = answer.status
      entry.millis = performance.now() - started
      entry.received = binary(answer.response)
    }
  },

  stream(url) {
    const protocol = 'hRPC'
    record({ protocol, direction: 'note', title: `connect ${redact(url)}` })
    return {
      sent: (request) =>
        record({ protocol, direction: 'out', title: request.type, sent: binary(request) }),
      received: (frame) =>
        record({ protocol, direction: 'in', title: frame.type, received: binary(frame) }),
      closed: (code, reason) =>
        record({
          protocol,
          direction: 'note',
          title: `closed ${code}${reason ? `: ${reason}` : ''}`,
        }),
    }
  },
}
