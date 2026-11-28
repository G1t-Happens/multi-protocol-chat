import { RpcError } from '@protobuf-ts/runtime-rpc'
import { ApiError } from '@/api/http'
import type { MessageJson, User } from '@/api/rest'

export const sendTransports = ['REST', 'GraphQL', 'hRPC'] as const
export const receiveTransports = ['SSE', 'WebSocket', 'GraphQL', 'hRPC'] as const

export type SendTransport = (typeof sendTransports)[number]
export type ReceiveTransport = (typeof receiveTransports)[number]

export interface Session {
  accessToken: string
  user: User
}

/** A message as the playground shows it, whatever transport carried it. */
export interface ChatMessage {
  id: string
  seq: number
  authorId: string
  text: string
  clientMessageId: string | null
  createdAt: string
}

/** The answer to a sent message, plus the size of request and response body. */
export interface Sent {
  seq: number
  requestBytes: number
  responseBytes: number
}

/** A message from a stream, plus the size of the event or frame that carried it. */
export interface Received {
  message: ChatMessage
  bytes: number
}

export type StreamState =
  | { kind: 'connecting' }
  | { kind: 'live' }
  | { kind: 'reconnecting'; reason: string }
  | { kind: 'stopped'; reason: string }

export function fromJson(message: MessageJson): ChatMessage {
  const { id, seq, authorId, text, clientMessageId, createdAt } = message
  return { id, seq, authorId, text, clientMessageId, createdAt }
}

/** The error code shared by all protocols, if the failure came from the backend. */
export function errorCode(error: unknown): string | undefined {
  return error instanceof ApiError || error instanceof RpcError ? error.code : undefined
}

export function describe(error: unknown): string {
  const code = errorCode(error)
  const message = error instanceof Error ? error.message : String(error)
  return code ? `${code}: ${message}` : message
}
