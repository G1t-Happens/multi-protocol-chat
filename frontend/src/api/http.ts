import { record, redact, shownHeaders, text, type WireEntry } from '@/inspect/wire'

/** Base URL of the backend; the dev profile allows the origin of the Vite dev server. */
export const apiUrl: string = import.meta.env.VITE_API_URL ?? 'http://localhost:8080'

/** Same origin for WebSocket connections. */
export const webSocketUrl: string = apiUrl.replace(/^http/, 'ws')

/** A failure reported by the backend, with the error code shared by all protocols. */
export class ApiError extends Error {
  readonly code: string

  constructor(code: string, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

/** A response plus the bytes that went over the wire, without headers. */
export interface Measured<T> {
  value: T
  requestBytes: number
  responseBytes: number
}

export interface RequestOptions {
  method?: 'GET' | 'POST'
  accessToken?: string
  body?: unknown
  /** Extra headers, e.g. a `traceparent` that starts a trace. */
  headers?: Record<string, string>
  /** Whether the exchange shows up in the wire log; polling for traces would drown everything else. */
  inspect?: boolean
}

const encoder = new TextEncoder()

/** Size of a text in UTF-8, as it travels in a body or frame. */
export function byteLength(text: string): number {
  return encoder.encode(text).length
}

/**
 * Sends a JSON request to the backend and records it in the wire log. A response with an error
 * status becomes an {@link ApiError} with the `code` from its problem details.
 */
export async function requestJson<T>(
  path: string,
  options: RequestOptions = {},
): Promise<Measured<T>> {
  const body = options.body === undefined ? undefined : JSON.stringify(options.body)
  const method = options.method ?? (body === undefined ? 'GET' : 'POST')
  const headers: Record<string, string> = { ...options.headers }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (options.accessToken) headers.Authorization = `Bearer ${options.accessToken}`

  const entry = options.inspect === false ? undefined : inspect(method, path, headers, body)
  const started = performance.now()
  try {
    const response = await fetch(apiUrl + path, { method, headers, body })
    const answer = await response.text()
    completed(entry, response.status, answer, started)
    if (!response.ok) {
      throw problem(response.status, answer)
    }
    return {
      value: (answer ? JSON.parse(answer) : undefined) as T,
      requestBytes: body === undefined ? 0 : byteLength(body),
      responseBytes: byteLength(answer),
    }
  } catch (error) {
    if (entry && entry.status === undefined) entry.error = String(error)
    throw error
  }
}

function inspect(
  method: string,
  path: string,
  headers: Record<string, string>,
  body: string | undefined,
): WireEntry {
  return record({
    protocol: path.startsWith('/graphql') ? 'GraphQL' : 'REST',
    direction: 'out',
    title: `${method} ${path}`,
    headers: shownHeaders(headers),
    sent: body === undefined ? undefined : text(redact(body)),
  })
}

function completed(entry: WireEntry | undefined, status: number, body: string, started: number) {
  if (!entry) return
  entry.status = status
  entry.millis = performance.now() - started
  entry.received = text(redact(body))
}

function problem(status: number, text: string): ApiError {
  try {
    const details = JSON.parse(text) as { code?: string; detail?: string }
    return new ApiError(details.code ?? `http_${status}`, details.detail ?? `HTTP ${status}`)
  } catch {
    return new ApiError(`http_${status}`, `HTTP ${status}`)
  }
}
