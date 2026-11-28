import { requestJson } from '@/api/http'

/** A span as the server recorded it; times in microseconds. */
export interface Span {
  spanId: string
  /** The span that started this one, possibly in the browser; `null` for the root of a trace. */
  parentSpanId: string | null
  name: string
  kind: 'server' | 'client' | 'producer' | 'consumer' | 'internal'
  startMicros: number
  durationMicros: number
  status: 'unset' | 'ok' | 'error'
  error: string | null
  attributes: Record<string, string>
}

/** A span in waterfall order, parents before their children, with its depth. */
export interface Row {
  span: Span
  depth: number
}

/**
 * Starts a trace in the browser: a new trace ID and the W3C `traceparent` that makes the request
 * its child. The flag `01` marks it as sampled, and the server's sampler follows the parent, so
 * it records this trace completely.
 */
export function newTrace(): { traceId: string; traceparent: string } {
  const traceId = randomHex(16)
  return { traceId, traceparent: `00-${traceId}-${randomHex(8)}-01` }
}

/**
 * The spans of a trace that have ended so far. The server only has them with
 * `chat.traces.enabled`, as in the dev profile; otherwise the path doesn't exist (`not_found`).
 */
export async function traceSpans(accessToken: string, traceId: string): Promise<Span[]> {
  const { value } = await requestJson<{ spans: Span[] }>(`/dev/traces/${traceId}`, {
    accessToken,
    inspect: false,
  })
  return value.spans
}

/** Orders spans for a waterfall: each one after its parent, siblings by their start. */
export function waterfall(spans: Span[]): Row[] {
  const known = new Set(spans.map((span) => span.spanId))
  const children = new Map<string | null, Span[]>()
  for (const span of spans) {
    // the server's first span has the browser's span as parent, which isn't part of the trace
    const parent = span.parentSpanId && known.has(span.parentSpanId) ? span.parentSpanId : null
    children.set(parent, [...(children.get(parent) ?? []), span])
  }
  const rows: Row[] = []
  const visit = (parent: string | null, depth: number) => {
    const siblings = [...(children.get(parent) ?? [])].sort((a, b) => a.startMicros - b.startMicros)
    for (const span of siblings) {
      rows.push({ span, depth })
      visit(span.spanId, depth + 1)
    }
  }
  visit(null, 0)
  return rows
}

function randomHex(bytes: number): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(bytes)), (byte) =>
    byte.toString(16).padStart(2, '0'),
  ).join('')
}
