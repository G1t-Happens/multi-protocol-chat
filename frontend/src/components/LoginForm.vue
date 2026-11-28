<script setup lang="ts">
import { ref } from 'vue'
import { login, me, register } from '@/api/rest'
import { describe, type Session } from '@/transports/model'

defineProps<{ notice: string }>()
const emit = defineEmits<{ signedIn: [session: Session] }>()

const registering = ref(false)
const username = ref('')
const displayName = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  busy.value = true
  error.value = ''
  try {
    if (registering.value) await register(username.value, displayName.value, password.value)
    const accessToken = await login(username.value, password.value)
    emit('signedIn', { accessToken, user: await me(accessToken) })
  } catch (failure) {
    error.value = describe(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="card login" @submit.prevent="submit">
    <h2>{{ registering ? 'Register' : 'Log in' }}</h2>
    <p v-if="notice" class="notice">{{ notice }}</p>
    <label>
      Username
      <input v-model="username" autocomplete="username" pattern="[a-z0-9_]{3,32}" required />
    </label>
    <label v-if="registering">
      Display name
      <input v-model="displayName" maxlength="64" required />
    </label>
    <label>
      Password
      <input
        v-model="password"
        type="password"
        :autocomplete="registering ? 'new-password' : 'current-password'"
        minlength="12"
        required
      />
    </label>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button type="submit" :disabled="busy">{{ registering ? 'Register' : 'Log in' }}</button>
    <button type="button" class="link" @click="registering = !registering">
      {{ registering ? 'I have an account' : 'Create an account' }}
    </button>
  </form>
</template>
