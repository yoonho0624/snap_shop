import client, { tokenStorage } from './client'

export async function login(email, password) {
  const { data } = await client.post('/api/auth/login', { email, password })
  tokenStorage.set(data.accessToken)
  return data
}

export function logout() {
  tokenStorage.clear()
}

export function isLoggedIn() {
  return Boolean(tokenStorage.get())
}
