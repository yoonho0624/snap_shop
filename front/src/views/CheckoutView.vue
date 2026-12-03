<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ANONYMOUS, loadTossPayments } from '@tosspayments/tosspayments-sdk'
import { getOrder } from '../api/order'
import { preparePayment, rememberPendingPayment } from '../api/payment'
import { errorMessage } from '../api/client'

const CLIENT_KEY = import.meta.env.VITE_TOSS_CLIENT_KEY

const route = useRoute()
const orderNo = route.params.orderNo

const order = ref(null)
const loadError = ref('')
const payError = ref('')
const widgetReady = ref(false)
const paying = ref(false)

let widgets = null

const payable = computed(() => order.value?.status === 'PENDING')

onMounted(async () => {
  try {
    order.value = await getOrder(orderNo)
  } catch (e) {
    loadError.value = errorMessage(e)
    return
  }
  if (!payable.value) return

  // 위젯을 그릴 #payment-method, #agreement 요소가 DOM에 생긴 뒤에 렌더링한다
  await nextTick()
  try {
    if (!CLIENT_KEY?.startsWith('test_')) {
      throw new Error('VITE_TOSS_CLIENT_KEY에 토스 테스트 클라이언트 키(test_로 시작)를 넣어 주세요.')
    }
    const tossPayments = await loadTossPayments(CLIENT_KEY)
    // 비회원 결제. 회원 식별값을 customerKey로 쓰려면 추측 불가능한 값이어야 해서 지금은 쓰지 않는다
    widgets = tossPayments.widgets({ customerKey: ANONYMOUS })
    // 처음 그릴 때는 주문 금액으로, 실제 요청 직전에 결제 준비 응답의 금액으로 다시 맞춘다
    await widgets.setAmount({ currency: 'KRW', value: order.value.totalPrice })
    await Promise.all([
      widgets.renderPaymentMethods({ selector: '#payment-method', variantKey: 'DEFAULT' }),
      widgets.renderAgreement({ selector: '#agreement', variantKey: 'AGREEMENT' }),
    ])
    widgetReady.value = true
  } catch (e) {
    loadError.value = e.message ?? '결제위젯을 불러오지 못했습니다.'
  }
})

async function onPay() {
  payError.value = ''
  paying.value = true
  try {
    const prepared = await preparePayment(orderNo)
    await widgets.setAmount({ currency: 'KRW', value: prepared.amount })
    rememberPendingPayment(prepared.tossOrderId, orderNo)

    // 성공하면 이 페이지를 떠나 successUrl로 이동하므로 아래 finally 이후 코드는 실패·취소 때만 의미가 있다
    await widgets.requestPayment({
      orderId: prepared.tossOrderId,
      orderName: prepared.orderName,
      successUrl: `${window.location.origin}/payments/success`,
      failUrl: `${window.location.origin}/payments/fail`,
    })
  } catch (e) {
    // 백엔드 오류는 { code, message }, 토스 SDK 오류는 { code, message } 형태의 Error
    payError.value = e.response ? errorMessage(e) : (e.message ?? '결제를 요청하지 못했습니다.')
  } finally {
    paying.value = false
  }
}

const won = (n) => `${n.toLocaleString('ko-KR')}원`
</script>

<template>
  <section class="card">
    <h1>결제</h1>

    <p v-if="loadError" class="error">{{ loadError }}</p>

    <template v-if="order">
      <p class="muted">주문번호 {{ order.orderNo }}</p>

      <ul class="items">
        <li v-for="(item, i) in order.items" :key="i">
          <img v-if="item.imageUrl" :src="item.imageUrl" alt="" />
          <div class="item-info">
            <strong>{{ item.productName }}</strong>
            <span class="muted">{{ item.optionName }} · {{ item.quantity }}개</span>
          </div>
          <span>{{ won(item.totalPrice) }}</span>
        </li>
      </ul>

      <div class="address">
        <strong>배송지</strong>
        <p>
          {{ order.deliveryAddress.recipient }} · {{ order.deliveryAddress.phone }}<br />
          ({{ order.deliveryAddress.zipcode }}) {{ order.deliveryAddress.address1 }}
          {{ order.deliveryAddress.address2 }}
        </p>
      </div>

      <p class="total">총 결제 금액 <strong>{{ won(order.totalPrice) }}</strong></p>

      <p v-if="!payable" class="error">결제할 수 없는 주문입니다. (현재 상태: {{ order.status }})</p>

      <template v-else>
        <div id="payment-method"></div>
        <div id="agreement"></div>
        <p v-if="payError" class="error">{{ payError }}</p>
        <button :disabled="!widgetReady || paying" @click="onPay">
          {{ paying ? '결제 진행 중…' : `${won(order.totalPrice)} 결제하기` }}
        </button>
      </template>
    </template>
  </section>
</template>

<style scoped>
.items {
  list-style: none;
  padding: 0;
}
.items li {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}
.items img {
  width: 56px;
  height: 56px;
  object-fit: cover;
  border-radius: 6px;
}
.item-info {
  flex: 1;
  display: flex;
  flex-direction: column;
}
.address p {
  margin: 4px 0 0;
}
.total {
  text-align: right;
  font-size: 1.1rem;
}
</style>
