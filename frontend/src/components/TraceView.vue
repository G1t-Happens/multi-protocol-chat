<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { traceSpans, waterfall, type Span } from '@/inspect/trace'
import { describe, errorCode } from '@/transports/model'

const props = defineProps<{ traceId: string; accessToken: string }>()

const POLL_MILLIS = 1000
/** Consumers and webhooks finish after the response, so the view follows until it stays quiet. */
const QUIET_MILLIS = 10_000

type State = 'loading' | 'following' | 'complete' | 'unavailable' | 'failed'

const spans = shallowRef<Span[]>([])
const state = ref<State>('loading')
const failure = ref('')
const selected = shallowRef<Span | null>(null)

let generation = 0
let timer: ReturnType<typeof setTimeout> | undefined
let lastChange = 0

watch(() => props.traceId, follow, { immediate: true })
onBeforeUnmount(stop)

function stop() {
  generation++
  clearTimeout(timer)
}

function follow() {
  stop()
  spans.value = []
  selected.value = null
  state.value = 'loading'
  lastChange = Date.now()
  void poll(generation)
}

async function poll(mine: number) {
  try {
    const found = await traceSpans(props.accessToken, props.traceId)
    if (mine !== generation) return // another trace was chosen in the meantime
    if (found.length !== spans.value.length) {
      spans.value = found
      lastChange = Date.now()
    }
    if (Date.now() - lastChange > QUIET_MILLIS) {
      state.value = 'complete'
      return
    }
    state.value = 'following'
    timer = setTimeout(() => void poll(mine), POLL_MILLIS)
  } catch (error) {
    if (mine !== generation) return
    state.value = errorCode(error) === 'not_found' ? 'unavailable' : 'failed'
    failure.value = describe(error)
  }
}

const rows = computed(() => waterfall(spans.value))
const start = computed(() => Math.min(...spans.value.map((span) => span.startMicros)))
const total = computed(() =>
  Math.max(1, ...spans.value.map((span) => span.startMicros + span.durationMicros - start.value)),
)

/** What a span stands for, which decides its color: HTTP, RabbitMQ, stream delivery or the rest. */
function category(span: Span): string {
  if (span.name === 'room deliver') return 'delivery'
  if (span.kind === 'producer' || span.kind === 'consumer') return 'messaging'
  if (span.kind === 'server' || span.kind === 'client') return 'http'
  return 'internal'
}

function label(span: Span): string {
  const transport = span.attributes['chat.transport']
  return transport ? `${span.name} → ${transport}` : span.name
}

function micros(value: number): string {
  return value < 1000 ? `${value} µs` : `${(value / 1000).toFixed(1)} ms`
}

function bar(span: Span) {
  return {
    left: `${((span.startMicros - start.value) / total.value) * 100}%`,
    width: `${(span.durationMicros / total.value) * 100}%`,
  }
}

function tooltip(span: Span): string {
  return `${label(span)}\n${span.kind}, ${micros(span.durationMicros)}, starts after ${micros(span.startMicros - start.value)}`
}

const legend = [
  { category: 'http', text: 'HTTP' },
  { category: 'delivery', text: 'Stream delivery' },
  { category: 'messaging', text: 'RabbitMQ' },
  { category: 'internal', text: 'Inside the server' },
]
</script>

<template>
  <div class="trace">
    <p v-if="state === 'unavailable'" class="notice">
      The server records no traces: <code>chat.traces.enabled</code> is off. The dev profile turns
      it on.
    </p>
    <p v-else-if="state === 'failed'" class="error" role="alert">{{ failure }}</p>
    <p v-else-if="!spans.length" class="muted">
      {{ state === 'complete' ? 'The server recorded no spans.' : 'Waiting for the first spans…' }}
    </p>

    <template v-if="spans.length">
      <p class="summary">
        {{ spans.length }} spans in {{ micros(total) }}
        <span class="muted">
          · {{ state === 'following' ? 'following the trace…' : 'complete' }} · trace
          <code>{{ traceId.slice(0, 8) }}</code>
        </span>
      </p>
      <ul class="legend">
        <li v-for="entry in legend" :key="entry.category">
          <span class="swatch" :class="entry.category"></span>{{ entry.text }}
        </li>
      </ul>
      <ol class="waterfall">
        <li v-for="{ span, depth } in rows" :key="span.spanId">
          <button
            type="button"
            class="row"
            :class="{ chosen: span === selected }"
            :title="tooltip(span)"
            :aria-pressed="span === selected"
            @click="selected = span === selected ? null : span"
          >
            <span class="name" :style="{ paddingLeft: `${depth * 0.75}rem` }">
              {{ label(span) }}
              <strong v-if="span.status === 'error'" class="failed">error</strong>
            </span>
            <span class="track">
              <span
                class="span-bar"
                :class="[category(span), { failed: span.status === 'error' }]"
                :style="bar(span)"
              ></span>
            </span>
            <span class="duration">{{ micros(span.durationMicros) }}</span>
          </button>
        </li>
      </ol>
      <dl v-if="selected" class="attributes">
        <dt>kind</dt>
        <dd>{{ selected.kind }}</dd>
        <template v-if="selected.error">
          <dt>error</dt>
          <dd class="error">{{ selected.error }}</dd>
        </template>
        <template v-for="(value, name) in selected.attributes" :key="name">
          <dt>{{ name }}</dt>
          <dd>{{ value }}</dd>
        </template>
      </dl>
      <p v-else class="muted hint">Choose a span to see its attributes.</p>
    </template>
  </div>
</template>
