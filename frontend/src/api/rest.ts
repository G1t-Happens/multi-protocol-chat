import { requestJson } from './http'

/** A message in the JSON form of REST, SSE and the WebSocket chat. */
export interface MessageJson {
  id: string
  roomId: string
  seq: number
  authorId: string
  text: string
  clientMessageId: string | null
  createdAt: string
}

export interface User {
  id: string
  username: string
  displayName: string
}

export interface Room {
  id: string
  name: string
}

interface Page<T> {
  items: T[]
  nextCursor: string | null
}

export async function register(username: string, displayName: string, password: string) {
  await requestJson('/api/v1/auth/register', { body: { username, displayName, password } })
}

/** Logs in and returns the access token, valid for 15 minutes. */
export async function login(username: string, password: string): Promise<string> {
  const { value } = await requestJson<{ accessToken: string }>('/api/v1/auth/login', {
    body: { username, password },
  })
  return value.accessToken
}

export async function me(accessToken: string): Promise<User> {
  return (await requestJson<User>('/api/v1/users/me', { accessToken })).value
}

/**
 * A one-time ticket for a stream: browsers can't send headers with EventSource and WebSocket, so
 * the ticket goes into the URL instead of the access token. Valid for 30 seconds.
 */
export async function streamTicket(accessToken: string): Promise<string> {
  const { value } = await requestJson<{ ticket: string }>('/api/v1/auth/stream-tickets', {
    method: 'POST',
    accessToken,
  })
  return value.ticket
}

export async function listRooms(accessToken: string): Promise<Room[]> {
  return (await requestJson<Page<Room>>('/api/v1/rooms?limit=100', { accessToken })).value.items
}

export async function createRoom(accessToken: string, name: string): Promise<Room> {
  return (await requestJson<Room>('/api/v1/rooms', { accessToken, body: { name } })).value
}

/** The latest messages of a room, oldest first. */
export async function latestMessages(accessToken: string, roomId: string): Promise<MessageJson[]> {
  const path = `/api/v1/rooms/${roomId}/messages?limit=50`
  return (await requestJson<Page<MessageJson>>(path, { accessToken })).value.items.reverse()
}

const displayNames = new Map<string, Promise<string>>()

/**
 * The display name of a user, fetched once per user. A failed lookup shows the start of the ID and
 * isn't cached, so the next call tries again.
 */
export function displayName(accessToken: string, userId: string): Promise<string> {
  let name = displayNames.get(userId)
  if (!name) {
    name = requestJson<User>(`/api/v1/users/${userId}`, { accessToken }).then(
      ({ value }) => value.displayName,
      () => {
        displayNames.delete(userId)
        return userId.slice(0, 8)
      },
    )
    displayNames.set(userId, name)
  }
  return name
}
