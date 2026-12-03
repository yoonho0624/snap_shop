<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { isLoggedIn, logout } from '../api/auth'

// 주문 화면이 생기기 전까지 결제 흐름을 시험하는 임시 진입점
const router = useRouter()
const orderNo = ref('')
const loggedIn = ref(isLoggedIn())

function goCheckout() {
  router.push({ name: 'checkout', params: { orderNo: orderNo.value.trim() } })
}

function onLogout() {
  logout()
  loggedIn.value = false
}
</script>

<template>
  <section class="card narrow">
    <h1>snap_shop</h1>
    <form @submit.prevent="goCheckout">
      <label>
        주문번호
        <input v-model="orderNo" required placeholder="결제할 주문번호" />
      </label>
      <button type="submit">결제 화면으로</button>
    </form>
    <p class="muted">
      <RouterLink v-if="!loggedIn" :to="{ name: 'login' }">로그인</RouterLink>
      <a v-else href="#" @click.prevent="onLogout">로그아웃</a>
    </p>
  </section>
</template>
