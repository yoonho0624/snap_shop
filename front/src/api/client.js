import axios from 'axios'
import router from '../router'

const TOKEN_KEY = 'accessToken'

export const tokenStorage = {
  get: () => localStorage.getItem(TOKEN_KEY),
  set: (token) => localStorage.setItem(TOKEN_KEY, token),
  clear: () => localStorage.removeItem(TOKEN_KEY),
}

// baseURL 없이 '/api/...'로 부르면 Vite proxy가 백엔드로 넘긴다
const client = axios.create({ timeout: 10000 })

client.interceptors.request.use((config) => {
  const token = tokenStorage.get()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

client.interceptors.response.use(
  (response) => response,
  (error) => {
    // 토큰이 없거나 만료(1시간)되면 로그인으로 보내고, 끝나면 원래 화면으로 돌아오게 한다
    if (error.response?.status === 401) {
      tokenStorage.clear()
      const current = router.currentRoute.value
      if (current.name !== 'login') {
        router.push({ name: 'login', query: { redirect: current.fullPath } })
      }
    }
    return Promise.reject(error)
  },
)

/** 백엔드 오류 응답 { code, message }에서 화면 표시용 메시지를 꺼낸다 */
export function errorMessage(error) {
  return error.response?.data?.message ?? '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
}

/** 분기용 오류 코드. 응답이 없으면(네트워크 오류·타임아웃) null */
export function errorCode(error) {
  return error.response?.data?.code ?? null
}

export default client
