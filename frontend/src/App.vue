<script setup lang="ts">
import { ref, shallowRef } from 'vue'
import { apiUrl } from '@/api/http'
import ChatPlayground from '@/components/ChatPlayground.vue'
import LoginForm from '@/components/LoginForm.vue'
import { clearWireLog } from '@/inspect/wire'
import type { Session } from '@/transports/model'

const session = shallowRef<Session | null>(null)
const notice = ref('')

function signedIn(newSession: Session) {
  session.value = newSession
  notice.value = ''
}

/** Ends the session and clears the wire log with it, since the log shows parts of the token. */
function logOut() {
  session.value = null
  clearWireLog()
}

function expired() {
  session.value = null
  notice.value =
    'The access token is no longer valid; it expires after 15 minutes. Please log in again.'
}
</script>

<template>
  <header class="bar">
    <h1>Chat Showcase <span class="muted">Playground</span></h1>
    <div v-if="session" class="user">
      {{ session.user.displayName }}
      <button type="button" @click="logOut">Log out</button>
    </div>
  </header>
  <LoginForm v-if="!session" :notice="notice" @signed-in="signedIn" />
  <ChatPlayground v-else :session="session" @expired="expired" />
  <footer class="muted">Backend: {{ apiUrl }}</footer>
</template>
