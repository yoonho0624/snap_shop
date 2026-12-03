<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/auth'
import { errorMessage } from '../api/client'

const route = useRoute()
const router = useRouter()

const email = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)

async function onSubmit() {
  error.value = ''
  submitting.value = true
  try {
    await login(email.value, password.value)
    // 외부 주소로 튕기지 않게 우리 앱 경로('/'로 시작, '//' 제외)만 허용
    const redirect = route.query.redirect
    const safe = typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')
    router.replace(safe ? redirect : '/')
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="card narrow">
    <h1>로그인</h1>
    <form @submit.prevent="onSubmit">
      <label>
        이메일
        <input v-model="email" type="email" autocomplete="email" required />
      </label>
      <label>
        비밀번호
        <input v-model="password" type="password" autocomplete="current-password" required />
      </label>
      <p v-if="error" class="error">{{ error }}</p>
      <button type="submit" :disabled="submitting">
        {{ submitting ? '로그인 중…' : '로그인' }}
      </button>
    </form>
  </section>
</template>
