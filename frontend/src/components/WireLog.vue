<script setup lang="ts">
import { computed, nextTick, reactive, useTemplateRef, watch } from 'vue'
import {
  clearWireLog,
  hexDump,
  searchable,
  wireLog,
  type Payload,
  type WireEntry,
} from '@/inspect/wire'

/** IDs of the selected message; only entries that contain one of them are shown. */
const props = defineProps<{ ids: string[] }>()

const expanded = reactive(new Set<number>())
const list = useTemplateRef('list')
let following = true // whether the list keeps scrolling to the newest entry

const entries = computed(() =>
  props.ids.length
    ? wireLog.filter((entry) => props.ids.some((id) => searchable(entry).includes(id)))
    : wireLog,
)

watch(
  () => entries.value.length,
  () =>
    nextTick(() => {
      if (following) list.value?.scrollTo({ top: list.value.scrollHeight })
    }),
)

function scrolled() {
  const element = list.value
  if (element) following = element.scrollHeight - element.scrollTop - element.clientHeight < 40
}

function toggle(entry: WireEntry) {
  if (!expanded.delete(entry.id)) expanded.add(entry.id)
}

const ARROWS = { out: '↑', in: '↓', note: '·' } as const

function time(at: number): string {
  const date = new Date(at)
  return `${date.toLocaleTimeString(undefined, { hour12: false })}.${String(date.getMilliseconds()).padStart(3, '0')}`
}

function size(entry: WireEntry): string {
  const parts = [entry.sent, entry.received].filter((part) => part !== undefined)
  return parts.map((part) => `${part.bytes} B`).join(' / ')
}

/** JSON indented for reading, anything else as it went over the wire. */
function readable(payload: Extract<Payload, { kind: 'text' }>): string {
  try {
    return JSON.stringify(JSON.parse(payload.text), null, 2)
  } catch {
    return payload.text
  }
}
</script>

<template>
  <div class="wire">
    <div class="wire-bar">
      <span class="muted">
        {{ ids.length ? `${entries.length} entries of this message` : `${entries.length} entries` }}
      </span>
      <button type="button" class="link" @click="clearWireLog">Clear</button>
    </div>
    <p v-if="!entries.length" class="muted">Nothing on the wire yet.</p>
    <ol ref="list" class="entries" @scroll="scrolled">
      <li v-for="entry in entries" :key="entry.id" :class="entry.direction">
        <button
          type="button"
          class="entry"
          :aria-expanded="expanded.has(entry.id)"
          @click="toggle(entry)"
        >
          <span class="muted">{{ time(entry.at) }}</span>
          <span class="protocol">{{ entry.protocol }}</span>
          <span class="arrow" aria-hidden="true">{{ ARROWS[entry.direction] }}</span>
          <span class="title">{{ entry.title }}</span>
          <span v-if="entry.error" class="error">failed</span>
          <span v-else-if="entry.status !== undefined" class="status">{{ entry.status }}</span>
          <span v-else-if="entry.headers" class="muted">…</span>
          <span class="muted">{{ size(entry) }}</span>
          <span v-if="entry.millis !== undefined" class="muted"
            >{{ Math.round(entry.millis) }} ms</span
          >
        </button>
        <div v-if="expanded.has(entry.id)" class="details">
          <p v-if="entry.error" class="error">{{ entry.error }}</p>
          <template v-if="entry.headers">
            <h3>Request headers</h3>
            <pre>{{
              Object.entries(entry.headers)
                .map(([name, value]) => `${name}: ${value}`)
                .join('\n')
            }}</pre>
          </template>
          <template
            v-for="[heading, payload] in [
              ['Sent', entry.sent],
              ['Received', entry.received],
            ] as const"
            :key="heading"
          >
            <template v-if="payload">
              <h3>{{ heading }} · {{ payload.bytes }} B</h3>
              <pre v-if="payload.kind === 'text'">{{ readable(payload) }}</pre>
              <template v-else>
                <pre class="hex">{{ hexDump(payload.data) }}</pre>
                <h3>Decoded as {{ payload.type }}</h3>
                <pre>{{ payload.decoded }}</pre>
              </template>
            </template>
          </template>
        </div>
      </li>
    </ol>
  </div>
</template>
