<script setup>
import { RouterLink, useRoute } from 'vue-router'
import { findPendingOrderNo } from '../api/payment'

// failUrl 쿼리: code, message, orderId(= tossOrderId)
const route = useRoute()
const { code, message, orderId } = route.query

// 결제창을 닫은 경우. 오류가 아니라 사용자가 그만둔 것이라 문구를 다르게 보여 준다
const userCanceled = code === 'PAY_PROCESS_CANCELED'

// 결제는 승인 전에 끝났으므로 주문은 PENDING 그대로다. 결제 화면에서 다시 시도할 수 있다
const orderNo = findPendingOrderNo(orderId)
</script>

<template>
  <section class="card narrow">
    <h1>{{ userCanceled ? '결제를 취소했습니다' : '결제에 실패했습니다' }}</h1>
    <p v-if="!userCanceled" class="error">{{ message }}</p>
    <p v-if="code" class="muted">오류 코드: {{ code }}</p>
    <RouterLink v-if="orderNo" :to="{ name: 'checkout', params: { orderNo } }" class="button">
      다시 결제하기
    </RouterLink>
  </section>
</template>
