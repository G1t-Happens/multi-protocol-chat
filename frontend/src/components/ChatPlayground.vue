<script setup lang="ts">
import { nextTick, onBeforeUnmount, reactive, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { apiUrl } from '@/api/http'
import { displayName, latestMessages, streamTicket, type Room } from '@/api/rest'
import { HrpcTransport } from '@/hrpc/HrpcTransport'
import { newTrace } from '@/inspect/trace'
import { hrpcInspector } from '@/inspect/wire'
import {
  describe,
  errorCode,
  fromJson,
  receiveTransports,
  sendTransports,
  type ChatMessage,
  type ReceiveTransport,
  type Received,
  type SendTransport,
  type Session,
  type StreamState,
} from '@/transports/model'
import { receivers } from '@/transports/receive'
import { senders } from '@/transports/send'
import InspectorPanel from './InspectorPanel.vue'
import RoomList from './RoomList.vue'

const props = defineProps<{ session: Session }>()
const emit = defineEmits<{ expired: [] }>()

const hrpc = new HrpcTransport({
  baseUrl: apiUrl,
  accessToken: () => props.session.accessToken,
  streamTicket: () => streamTicket(props.session.accessToken),
  inspector: hrpcInspector,
})
const send = senders(props.session, hrpc)
const receive = receivers(props.session, hrpc)

/** What the playground measured for a message it sent itself. */
interface Sending {
  via: SendTransport
  /** The trace the server records for this message. */
  traceId: string
  started: number
  sendMillis?: number
  deliveryMillis?: number
  requestBytes?: number
  responseBytes?: number
}

interface Entry {
  message: ChatMessage
  received?: { via: ReceiveTransport; bytes: number }
  sending?: Sending
}

const room = shallowRef<Room | null>(null)
const sendVia = ref<SendTransport>('REST')
const receiveVia = ref<ReceiveTransport>('SSE')
const entries = ref<Entry[]>([])
const state = ref<StreamState>({ kind: 'connecting' })
const authors = reactive(new Map<string, string>())
const text = ref('')
const error = ref('')
const list = useTemplateRef('list')

/** The message that the inspector follows. */
interface Selection {
  ids: string[]
  traceId?: string
  title: string
}
const selection = shallowRef<Selection | null>(null)

/** Own messages by clientMessageId, until the feed delivers them. */
const inFlight = new Map<string, Sending>()
let closeFeed: (() => void) | undefined
let historyLoaded = false

function fail(failure: unknown) {
  if (errorCode(failure) === 'unauthenticated') emit('expired')
  else error.value = describe(failure)
}

function append(message: ChatMessage, received?: Entry['received']) {
  const last = entries.value.at(-1)
  if (last && message.seq <= last.message.seq) return
  const { clientMessageId } = message
  const sending = clientMessageId ? inFlight.get(clientMessageId) : undefined
  if (clientMessageId && sending) {
    sending.deliveryMillis = performance.now() - sending.started
    inFlight.delete(clientMessageId)
  }
  const entry: Entry = { message, received, sending }
  entries.value.push(entry)
  // the inspector follows an own message from sending on, now with its ID and seq
  if (clientMessageId && selection.value?.ids.includes(clientMessageId)) select(entry)
  if (!authors.has(message.authorId)) {
    authors.set(message.authorId, '…')
    void displayName(props.session.accessToken, message.authorId).then((name) =>
      authors.set(message.authorId, name),
    )
  }
}

/**
 * Opens the feed over the chosen protocol and resumes after the last message shown. Until the
 * history of the room is loaded there is no such message, so the feed waits for it.
 */
function openFeed() {
  closeFeed?.()
  if (!room.value || !historyLoaded) return
  const via = receiveVia.value
  const afterSeq = entries.value.at(-1)?.message.seq ?? 0
  closeFeed = receive[via].open(room.value.id, afterSeq, {
    onMessage: ({ message, bytes }: Received) => append(message, { via, bytes }),
    onState: (newState) => {
      state.value = newState
      if (newState.kind === 'stopped') emit('expired')
    },
  })
}

watch(room, async (selected) => {
  closeFeed?.()
  historyLoaded = false
  entries.value = []
  inFlight.clear()
  selection.value = null
  if (!selected) return
  try {
    const history = await latestMessages(props.session.accessToken, selected.id)
    if (room.value !== selected) return // another room was chosen in the meantime
    history.forEach((message) => append(fromJson(message)))
    historyLoaded = true
    openFeed()
  } catch (failure) {
    fail(failure)
  }
})

watch(receiveVia, openFeed)

watch(
  () => entries.value.length,
  () => nextTick(() => list.value?.scrollTo({ top: list.value.scrollHeight })),
)

onBeforeUnmount(() => closeFeed?.())

async function submit() {
  const value = text.value.trim()
  if (!value || !room.value) return
  const clientMessageId = crypto.randomUUID()
  const { traceId, traceparent } = newTrace()
  const sending = reactive<Sending>({ via: sendVia.value, traceId, started: performance.now() })
  inFlight.set(clientMessageId, sending)
  selection.value = { ids: [clientMessageId], traceId, title: '(sending)' }
  text.value = ''
  error.value = ''
  try {
    const sent = await send[sending.via].send(room.value.id, value, clientMessageId, traceparent)
    sending.sendMillis = performance.now() - sending.started
    sending.requestBytes = sent.requestBytes
    sending.responseBytes = sent.responseBytes
  } catch (failure) {
    inFlight.delete(clientMessageId)
    if (selection.value?.ids.includes(clientMessageId)) {
      selection.value = { ...selection.value, title: '(not sent)' }
    }
    fail(failure)
  }
}

/** Follows a message in the inspector, or stops following it. */
function select({ message, sending }: Entry) {
  const { id, seq, clientMessageId } = message
  selection.value = {
    ids: clientMessageId ? [id, clientMessageId] : [id],
    traceId: sending?.traceId,
    title: `#${seq}`,
  }
}

function toggle(entry: Entry) {
  if (selection.value?.ids.includes(entry.message.id)) selection.value = null
  else select(entry)
}

const time = (iso: string) => new Date(iso).toLocaleTimeString()
const millis = (value?: number) => (value === undefined ? '…' : `${Math.round(value)} ms`)
const bytes = (value?: number) => (value === undefined ? '…' : `${value} B`)

const stateText = (feed: StreamState) =>
  'reason' in feed && feed.reason ? `${feed.kind}: ${feed.reason}` : feed.kind

const sentText = ({ via, sendMillis, requestBytes, responseBytes }: Sending) =>
  `sent via ${via} in ${millis(sendMillis)}, ` +
  `${bytes(requestBytes)} request, ${bytes(responseBytes)} response`

const receivedText = (received: NonNullable<Entry['received']>, sending?: Sending) =>
  `received via ${received.via}, ${bytes(received.bytes)}` +
  (sending ? `, ${millis(sending.deliveryMillis)} after sending` : '')
</script>

<template>
  <div class="playground">
    <RoomList v-model="room" :access-token="session.accessToken" @failure="fail" />

    <section class="card chat">
      <div class="controls">
        <fieldset>
          <legend>Send via</legend>
          <label v-for="transport in sendTransports" :key="transport">
            <input v-model="sendVia" type="radio" name="send" :value="transport" />
            {{ transport }}
          </label>
        </fieldset>
        <fieldset>
          <legend>Receive via</legend>
          <label v-for="transport in receiveTransports" :key="transport">
            <input v-model="receiveVia" type="radio" name="receive" :value="transport" />
            {{ transport }}
          </label>
        </fieldset>
        <p v-if="room" class="state" :class="state.kind" role="status">{{ stateText(state) }}</p>
      </div>

      <p v-if="!room" class="muted">Choose or create a room.</p>
      <ol v-else ref="list" class="messages">
        <li
          v-for="entry in entries"
          :key="entry.message.id"
          :class="{ selected: selection?.ids.includes(entry.message.id) }"
          title="Follow this message in the inspector"
          @click="toggle(entry)"
        >
          <div class="line">
            <button
              type="button"
              class="seq"
              :aria-pressed="selection?.ids.includes(entry.message.id)"
              @click.stop="toggle(entry)"
            >
              #{{ entry.message.seq }}
            </button>
            <strong>{{ authors.get(entry.message.authorId) }}</strong>
            <span class="muted">{{ time(entry.message.createdAt) }}</span>
            <span class="text">{{ entry.message.text }}</span>
          </div>
          <div class="metrics">
            <span v-if="entry.sending">{{ sentText(entry.sending) }}</span>
            <span>{{
              entry.received ? receivedText(entry.received, entry.sending) : 'loaded via REST'
            }}</span>
          </div>
        </li>
      </ol>

      <form v-if="room" class="composer" @submit.prevent="submit">
        <input
          v-model="text"
          maxlength="4000"
          placeholder="Message"
          aria-label="Message"
          required
        />
        <button type="submit">Send via {{ sendVia }}</button>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>

    <InspectorPanel
      :selection="selection"
      :access-token="session.accessToken"
      @clear="selection = null"
    />
  </div>
</template>
