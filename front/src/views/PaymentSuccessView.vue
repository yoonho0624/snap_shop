<script setup>
import { onMounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { confirmPayment, findPendingOrderNo, forgetPendingPayment } from '../api/payment'
import { errorCode, errorMessage } from '../api/client'

// successUrl 쿼리: paymentKey, orderId(= tossOrderId), amount, paymentType
// 이 페이지에 왔다고 결제가 끝난 게 아니다. 승인 API가 성공해야 결제가 완료된다.
const route = useRoute()
const { paymentKey, orderId: tossOrderId, amount } = route.query

/** 'confirming' | 'done' | 'pending' | 'failed' */
const state = ref('confirming')
const result = ref(null)
const message = ref('')
const orderNo = ref(findPendingOrderNo(tossOrderId))

onMounted(async () => {
  try {
    // amount는 쿼리라 사용자가 바꿀 수 있다. 백엔드가 Payment의 금액과 비교해 막는다
    result.value = await confirmPayment({ paymentKey, tossOrderId, amount: Number(amount) })
    orderNo.value = result.value.orderNo
    state.value = 'done'
    forgetPendingPayment(tossOrderId)
  } catch (e) {
    handleConfirmError(e)
  }
})

/**
 * 승인 실패를 화면 상태로 바꾼다. state.value와 message.value를 정한다.
 * - 'done'    : 결제가 이미 끝났다 (예: 성공 페이지 새로고침으로 승인을 다시 부른 경우)
 * - 'pending' : 결과를 아직 모른다. 스케줄러(reconcile)가 나중에 확정한다
 * - 'failed'  : 결제가 승인되지 않았다. 다시 결제할 수 있다
 * 쓸 수 있는 값: errorCode(e) — 응답이 없으면 null, errorMessage(e)
 */
function handleConfirmError(e) {
  // 401이면 client.js가 로그인으로 보낸다. 로그인 후 이 주소로 돌아와 승인을 다시 시도한다
  if (e.response?.status === 401) return

  const code = errorCode(e)

  // 새로고침 등으로 승인을 다시 부른 경우. 이미 결제된 사람에게 실패를 보여 주면 안 된다
  if (code === 'PAYMENT_ALREADY_DONE') {
    state.value = 'done'
    message.value = '이미 결제가 완료된 주문입니다.'
    forgetPendingPayment(tossOrderId)
    return
  }

  // 토스에서 처리되지 않았다고 확인된 실패(거절·금액 불일치·토스 미처리 등)만 재결제를 권한다.
  // PAYMENT_PROVIDER_ERROR는 백엔드가 NOT_PROCESSED(토스가 처리 안 함)로 판단해 FAILED로 바꾼 경우다
  const definitelyFailed =
    code === 'PAYMENT_PROVIDER_ERROR' || (e.response && e.response.status < 500)

  if (definitelyFailed && code !== 'PAYMENT_IN_PROGRESS') {
    state.value = 'failed'
    message.value = errorMessage(e)
    return
  }

  // 나머지는 결과를 모른다: 응답 없음(타임아웃), PAYMENT_RESULT_UNKNOWN, PAYMENT_IN_PROGRESS,
  // 그리고 500(토스 승인 뒤 DB 반영 중 오류일 수 있음). 재결제 버튼을 주면 이중 결제가 될 수 있어 막는다
  state.value = 'pending'
  message.value = e.response
    ? errorMessage(e)
    : '응답이 늦어 결제 결과를 아직 확인하지 못했습니다. 잠시 후 주문 내역을 확인해 주세요.'
}

const won = (n) => `${n.toLocaleString('ko-KR')}원`
</script>

<template>
  <section class="card narrow">
    <template v-if="state === 'confirming'">
      <h1>결제 승인 중…</h1>
      <p class="muted">창을 닫거나 새로고침하지 말고 잠시 기다려 주세요.</p>
    </template>

    <template v-else-if="state === 'done'">
      <h1>결제가 완료되었습니다</h1>
      <dl v-if="result">
        <dt>주문번호</dt>
        <dd>{{ result.orderNo }}</dd>
        <dt>결제 금액</dt>
        <dd>{{ won(result.amount) }}</dd>
        <dt>결제 수단</dt>
        <dd>{{ result.method }}</dd>
      </dl>
      <p v-else class="muted">{{ message }}</p>
    </template>

    <template v-else-if="state === 'pending'">
      <h1>결제 결과를 확인하고 있습니다</h1>
      <p>{{ message }}</p>
      <p class="muted">결제가 확인되지 않으면 자동으로 취소되고 재고가 복구됩니다.</p>
    </template>

    <template v-else>
      <h1>결제에 실패했습니다</h1>
      <p class="error">{{ message }}</p>
      <RouterLink v-if="orderNo" :to="{ name: 'checkout', params: { orderNo } }" class="button">
        다시 결제하기
      </RouterLink>
    </template>
  </section>
</template>

<style scoped>
dl {
  display: grid;
  grid-template-columns: max-content 1fr;
  gap: 6px 16px;
}
dt {
  color: var(--muted);
}
dd {
  margin: 0;
}
</style>
