import {
  Deferred,
  RpcError,
  RpcOutputStreamController,
  ServerStreamingCall,
  UnaryCall,
  mergeRpcOptions,
  type ClientStreamingCall,
  type DuplexStreamingCall,
  type MethodInfo,
  type RpcMetadata,
  type RpcOptions,
  type RpcStatus,
  type RpcTransport,
} from '@protobuf-ts/runtime-rpc'
import type { JsonValue } from '@protobuf-ts/runtime'
import { Error as HrpcError } from '@/gen/hrpc/v1/hrpc'

const CONTENT_TYPE = 'application/hrpc'
const SUBPROTOCOL = 'hrpc1'
const OPCODE_RESPONSE = 0
const OPCODE_ERROR = 1
const OK: RpcStatus = { code: 'OK', detail: '' }

/** Where a call learns the size of what it sent and received, i.e. the bytes of bodies and frames. */
export interface HrpcSizeListener {
  onRequestBytes?(bytes: number): void
  onResponseBytes?(bytes: number): void
}

export interface HrpcTransportOptions {
  /** Base URL of the server, such as `http://localhost:8080`. */
  baseUrl: string
  /** The access token, sent as a bearer token with every unary call. */
  accessToken: () => string
  /** A one-time stream ticket, since browsers can't send headers with a WebSocket. */
  streamTicket: () => Promise<string>
  /** Sees every body and frame, e.g. to show them; the transport works the same without it. */
  inspector?: HrpcInspector
}

/** A body or frame as it travels, and its message decoded as protobuf JSON. */
export interface HrpcWire {
  data: Uint8Array
  /** The full name of the message type, e.g. `chat.v1.Message`. */
  type: string
  json: JsonValue
}

/** The answer to a unary call: an hRPC body with its HTTP status, or why there was none. */
export type HrpcAnswer = { status: number; response: HrpcWire } | { failure: string }

/**
 * Watches what goes over the wire. Each call reports its start and gets back the functions for the
 * rest of its traffic, so a request and its answer stay together.
 */
export interface HrpcInspector {
  unary(
    path: string,
    headers: Record<string, string>,
    request: HrpcWire,
  ): (answer: HrpcAnswer) => void
  stream(url: string): {
    sent(request: HrpcWire): void
    received(frame: HrpcWire): void
    closed(code: number, reason: string): void
  }
}

/**
 * A protobuf-ts transport for version 1 of the hRPC specification: a unary call is a `POST` with the
 * binary request as body, a server stream a WebSocket with the subprotocol `hrpc1` whose server
 * frames start with an opcode, 0 for a response and 1 for an `hrpc.v1.Error`. Errors become an
 * {@link RpcError} with the error identifier as code, e.g. `not_found`. The metadata of a unary call
 * go as HTTP headers, e.g. a `traceparent`.
 *
 * Written from the specification alone, it's a second implementation next to the server and checks
 * it from the browser. Client and bidirectional streams aren't needed here.
 */
export class HrpcTransport implements RpcTransport {
  private readonly options: HrpcTransportOptions

  constructor(options: HrpcTransportOptions) {
    this.options = options
  }

  mergeOptions(options?: Partial<RpcOptions>): RpcOptions {
    return mergeRpcOptions({}, options)
  }

  unary<I extends object, O extends object>(
    method: MethodInfo<I, O>,
    input: I,
    options: RpcOptions,
  ): UnaryCall<I, O> {
    const response = this.post(method, input, options)
    return new UnaryCall(
      method,
      options.meta ?? {},
      input,
      response.then(() => ({})),
      response,
      response.then(() => OK),
      response.then(() => ({})),
    )
  }

  serverStreaming<I extends object, O extends object>(
    method: MethodInfo<I, O>,
    input: I,
    options: RpcOptions,
  ): ServerStreamingCall<I, O> {
    const headers = new Deferred<RpcMetadata>()
    const status = new Deferred<RpcStatus>()
    const trailers = new Deferred<RpcMetadata>()
    const output = new RpcOutputStreamController<O>()
    const fail = (error: Error) => {
      for (const pending of [headers, status, trailers]) pending.rejectPending(error)
      if (!output.closed) output.notifyError(error)
    }

    const complete = () => {
      headers.resolvePending({})
      status.resolvePending(OK)
      trailers.resolvePending({})
      output.notifyComplete()
    }

    this.options.streamTicket().then((ticket) => {
      if (options.abort?.aborted) {
        complete() // closed while the ticket was on its way, so no connection at all
        return
      }
      const url = `${this.url(method).replace(/^http/, 'ws')}?ticket=${encodeURIComponent(ticket)}`
      const socket = new WebSocket(url, SUBPROTOCOL)
      socket.binaryType = 'arraybuffer'
      // the signal may outlive this socket, e.g. across the reconnects of a feed
      const closeOnAbort = () => socket.close(1000)
      options.abort?.addEventListener('abort', closeOnAbort, { once: true })
      const inspected = this.options.inspector?.stream(url)

      socket.onopen = () => {
        headers.resolvePending({})
        const request = encode(method, input, options)
        inspected?.sent({ data: request, type: method.I.typeName, json: method.I.toJson(input) })
        socket.send(request) // client frames carry no opcode
      }
      socket.onmessage = ({ data }: MessageEvent<ArrayBuffer>) => {
        const frame = new Uint8Array(data)
        const body = frame.subarray(1)
        if (frame[0] === OPCODE_RESPONSE) {
          sizes(options).onResponseBytes?.(frame.length)
          const message = method.O.fromBinary(body, options.binaryOptions)
          inspected?.received({
            data: frame,
            type: method.O.typeName,
            json: method.O.toJson(message),
          })
          output.notifyMessage(message)
        } else if (frame[0] === OPCODE_ERROR) {
          const error = HrpcError.fromBinary(body)
          inspected?.received({
            data: frame,
            type: HrpcError.typeName,
            json: HrpcError.toJson(error),
          })
          fail(toRpcError(error)) // the server closes with 1000 next
        } else {
          fail(new RpcError(`Unknown opcode ${frame[0]}`, 'hrpc.bad-frame'))
          socket.close(1002)
        }
      }
      socket.onclose = ({ code, reason }) => {
        options.abort?.removeEventListener('abort', closeOnAbort)
        inspected?.closed(code, reason)
        if (output.closed) return
        if (options.abort?.aborted || code === 1000) {
          complete()
        } else {
          // 1001 is a shutdown, a failed handshake shows up as 1006 without details in a browser
          fail(
            new RpcError(`Stream closed with ${code}${reason ? `: ${reason}` : ''}`, 'unavailable'),
          )
        }
      }
    }, fail)

    return new ServerStreamingCall(
      method,
      options.meta ?? {},
      input,
      headers.promise,
      output,
      status.promise,
      trailers.promise,
    )
  }

  clientStreaming<I extends object, O extends object>(): ClientStreamingCall<I, O> {
    throw new RpcError('Client streaming is not used by the playground', 'unimplemented')
  }

  duplex<I extends object, O extends object>(): DuplexStreamingCall<I, O> {
    throw new RpcError('Bidirectional streaming is not used by the playground', 'unimplemented')
  }

  private async post<I extends object, O extends object>(
    method: MethodInfo<I, O>,
    input: I,
    options: RpcOptions,
  ): Promise<O> {
    const request = encode(method, input, options)
    const headers = {
      ...toHeaders(options.meta),
      'Content-Type': CONTENT_TYPE,
      'Hrpc-Version': '1',
      Authorization: `Bearer ${this.options.accessToken()}`,
    }
    const url = this.url(method)
    const answered = this.options.inspector?.unary(new URL(url).pathname, headers, {
      data: request,
      type: method.I.typeName,
      json: method.I.toJson(input),
    })
    let response: Response
    let body: Uint8Array
    try {
      response = await fetch(url, { method: 'POST', headers, body: request, signal: options.abort })
      body = new Uint8Array(await response.arrayBuffer())
    } catch (failure) {
      answered?.({ failure: String(failure) })
      throw failure
    }
    const { status } = response
    if (response.headers.get('Content-Type') !== CONTENT_TYPE) {
      answered?.({ status, response: { data: body, type: 'not hRPC', json: null } })
      throw new RpcError(`Not an hRPC response: HTTP ${status}`, 'hrpc.bad-response')
    }
    if (!response.ok) {
      const error = HrpcError.fromBinary(body)
      answered?.({
        status,
        response: { data: body, type: HrpcError.typeName, json: HrpcError.toJson(error) },
      })
      throw toRpcError(error)
    }
    sizes(options).onResponseBytes?.(body.length)
    const output = method.O.fromBinary(body, options.binaryOptions)
    answered?.({
      status,
      response: { data: body, type: method.O.typeName, json: method.O.toJson(output) },
    })
    return output
  }

  /** hRPC uses the paths of gRPC: `/<package>.<Service>/<Method>`. */
  private url(method: MethodInfo): string {
    return `${this.options.baseUrl}/${method.service.typeName}/${method.name}`
  }
}

function toRpcError(error: HrpcError): RpcError {
  return new RpcError(error.humanMessage, error.identifier)
}

/** The metadata of a unary call as HTTP headers, e.g. a `traceparent`. */
function toHeaders(meta: RpcMetadata | undefined): Record<string, string> {
  return Object.fromEntries(
    Object.entries(meta ?? {}).map(([name, value]) => [
      name,
      Array.isArray(value) ? value.join(', ') : value,
    ]),
  )
}

function sizes(options: RpcOptions): HrpcSizeListener {
  return (options.sizes as HrpcSizeListener | undefined) ?? {}
}

/**
 * The binary request, reported to the size listener. protobuf-ts types it as
 * `Uint8Array<ArrayBufferLike>`, which `fetch` and `WebSocket` don't accept, so it's copied once.
 */
function encode<I extends object>(method: MethodInfo<I>, input: I, options: RpcOptions) {
  const request = method.I.toBinary(input, options.binaryOptions).slice()
  sizes(options).onRequestBytes?.(request.length)
  return request
}
