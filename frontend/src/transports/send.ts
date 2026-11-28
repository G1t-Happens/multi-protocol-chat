import { ApiError, requestJson } from '@/api/http'
import type { MessageJson } from '@/api/rest'
import { ChatServiceClient } from '@/gen/chat/v1/chat.client'
import type { HrpcSizeListener, HrpcTransport } from '@/hrpc/HrpcTransport'
import type { Sent, SendTransport, Session } from './model'

/**
 * Sends a message to a room over one protocol. The `traceparent` (W3C Trace Context) starts the
 * trace the server records for the message.
 */
export interface Sender {
  send(roomId: string, text: string, clientMessageId: string, traceparent: string): Promise<Sent>
}

const POST_MESSAGE = `mutation ($input: PostMessageInput!) {
  postMessage(input: $input) { seq }
}`

interface GraphQlResponse<T> {
  data?: T | null
  errors?: { message: string; extensions?: { code?: string; classification?: string } }[]
}

export function senders(session: Session, hrpc: HrpcTransport): Record<SendTransport, Sender> {
  const { accessToken } = session
  const rpc = new ChatServiceClient(hrpc)

  return {
    REST: {
      async send(roomId, text, clientMessageId, traceparent) {
        const { value, requestBytes, responseBytes } = await requestJson<MessageJson>(
          `/api/v1/rooms/${roomId}/messages`,
          { accessToken, body: { text, clientMessageId }, headers: { traceparent } },
        )
        return { seq: value.seq, requestBytes, responseBytes }
      },
    },

    GraphQL: {
      async send(roomId, text, clientMessageId, traceparent) {
        const { value, requestBytes, responseBytes } = await requestJson<
          GraphQlResponse<{ postMessage: { seq: number } }>
        >('/graphql', {
          accessToken,
          headers: { traceparent },
          body: { query: POST_MESSAGE, variables: { input: { roomId, text, clientMessageId } } },
        })
        // GraphQL reports failures with status 200, in the errors list
        const [error] = value.errors ?? []
        if (error || !value.data) {
          const code = error?.extensions?.code ?? error?.extensions?.classification ?? 'internal'
          throw new ApiError(code, error?.message ?? 'No data')
        }
        return { seq: value.data.postMessage.seq, requestBytes, responseBytes }
      },
    },

    hRPC: {
      async send(roomId, text, clientMessageId, traceparent) {
        let requestBytes = 0
        let responseBytes = 0
        const sizes: HrpcSizeListener = {
          onRequestBytes: (bytes) => (requestBytes = bytes),
          onResponseBytes: (bytes) => (responseBytes = bytes),
        }
        const { response } = await rpc.postMessage(
          { roomId, text, clientMessageId },
          { sizes, meta: { traceparent } },
        )
        return { seq: Number(response.seq), requestBytes, responseBytes }
      },
    },
  }
}
