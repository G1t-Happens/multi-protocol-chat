<script setup lang="ts">
import { ref, useTemplateRef } from 'vue'
import TraceView from './TraceView.vue'
import WireLog from './WireLog.vue'

defineProps<{
  /** The selected message: the IDs that find its wire entries, and its trace if it has one. */
  selection: { ids: string[]; traceId?: string; title: string } | null
  accessToken: string
}>()
const emit = defineEmits<{ clear: [] }>()

const tabs = ['wire', 'server'] as const
type Tab = (typeof tabs)[number]
const labels: Record<Tab, string> = { wire: 'Wire', server: 'Server' }

const tab = ref<Tab>('wire')
const buttons = useTemplateRef<HTMLButtonElement[]>('buttons')

/** The tab a key moves to, following the WAI-ARIA tabs pattern; none for other keys. */
function tabFor(key: string): Tab | undefined {
  const current = tabs.indexOf(tab.value)
  switch (key) {
    case 'ArrowLeft':
      return tabs[(current + tabs.length - 1) % tabs.length]
    case 'ArrowRight':
      return tabs[(current + 1) % tabs.length]
    case 'Home':
      return tabs[0]
    case 'End':
      return tabs[tabs.length - 1]
    default:
      return undefined
  }
}

/** Selects the tab that the key leads to and moves the focus there. */
function moveWithKey(event: KeyboardEvent) {
  const next = tabFor(event.key)
  if (!next) return
  event.preventDefault()
  tab.value = next
  buttons.value?.find((button) => button.id === `inspector-tab-${next}`)?.focus()
}
</script>

<template>
  <section class="card inspector">
    <div class="inspector-bar">
      <h2 id="inspector-heading">Inspector</h2>
      <div class="tabs" role="tablist" aria-labelledby="inspector-heading" @keydown="moveWithKey">
        <button
          v-for="id in tabs"
          :id="`inspector-tab-${id}`"
          ref="buttons"
          :key="id"
          type="button"
          role="tab"
          :aria-selected="tab === id"
          :aria-controls="`inspector-panel-${id}`"
          :tabindex="tab === id ? 0 : -1"
          @click="tab = id"
        >
          {{ labels[id] }}
        </button>
      </div>
    </div>
    <p v-if="selection" class="selection">
      Message {{ selection.title }}
      <button type="button" class="link" @click="emit('clear')">Show everything</button>
    </p>
    <p v-else class="muted selection">Select a message to follow it.</p>

    <div
      v-show="tab === 'wire'"
      id="inspector-panel-wire"
      class="tab-panel"
      role="tabpanel"
      aria-labelledby="inspector-tab-wire"
      tabindex="0"
    >
      <WireLog :ids="selection?.ids ?? []" />
    </div>
    <div
      v-show="tab === 'server'"
      id="inspector-panel-server"
      class="tab-panel"
      role="tabpanel"
      aria-labelledby="inspector-tab-server"
      tabindex="0"
    >
      <!-- only mounted while visible, the trace view polls the server -->
      <template v-if="tab === 'server'">
        <TraceView
          v-if="selection?.traceId"
          :trace-id="selection.traceId"
          :access-token="accessToken"
        />
        <p v-else class="muted">
          Send a message: the server records its trace, from the request to every open stream and
          through RabbitMQ. Only messages sent from this page have one.
        </p>
      </template>
    </div>
  </section>
</template>
