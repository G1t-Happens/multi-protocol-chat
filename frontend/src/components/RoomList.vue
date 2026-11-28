<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { createRoom, listRooms, type Room } from '@/api/rest'

const props = defineProps<{ accessToken: string }>()
const selected = defineModel<Room | null>({ required: true })
const emit = defineEmits<{ failure: [error: unknown] }>()

const rooms = ref<Room[]>([])
const name = ref('')

onMounted(async () => {
  try {
    rooms.value = await listRooms(props.accessToken)
  } catch (error) {
    emit('failure', error)
  }
})

async function create() {
  try {
    const room = await createRoom(props.accessToken, name.value.trim())
    rooms.value.unshift(room)
    selected.value = room
    name.value = ''
  } catch (error) {
    emit('failure', error)
  }
}
</script>

<template>
  <nav class="card rooms">
    <h2>Rooms</h2>
    <form @submit.prevent="create">
      <input v-model="name" placeholder="New room" maxlength="64" required aria-label="Room name" />
      <button type="submit">Create</button>
    </form>
    <ul>
      <li v-for="room in rooms" :key="room.id">
        <button
          type="button"
          :class="{ active: room.id === selected?.id }"
          :aria-current="room.id === selected?.id"
          @click="selected = room"
        >
          {{ room.name }}
        </button>
      </li>
    </ul>
  </nav>
</template>
