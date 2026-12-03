import client from './client'

/** 결제 준비. 응답 { tossOrderId, amount, orderName }을 그대로 결제위젯에 넘긴다 */
export async function preparePayment(orderNo) {
  const { data } = await client.post(`/api/orders/${encodeURIComponent(orderNo)}/payments`)
  return data
}

/**
 * 결제 승인. successUrl 쿼리 값(paymentKey, orderId, amount)을 넘긴다.
 * 토스의 orderId는 백엔드에서 tossOrderId라는 이름으로 받는다.
 * 토스 승인 API를 기다리므로 기본 타임아웃보다 길게 둔다.
 */
export async function confirmPayment({ paymentKey, tossOrderId, amount }) {
  const { data } = await client.post(
    '/api/payments/confirm',
    { paymentKey, tossOrderId, amount },
    { timeout: 30000 },
  )
  return data
}

// 실패 redirect에는 tossOrderId만 오므로, 주문으로 돌아갈 수 있게 주문번호를 잠시 기억해 둔다
const PENDING_KEY_PREFIX = 'pendingPayment:'

export function rememberPendingPayment(tossOrderId, orderNo) {
  sessionStorage.setItem(PENDING_KEY_PREFIX + tossOrderId, orderNo)
}

export function findPendingOrderNo(tossOrderId) {
  return tossOrderId ? sessionStorage.getItem(PENDING_KEY_PREFIX + tossOrderId) : null
}

export function forgetPendingPayment(tossOrderId) {
  if (tossOrderId) sessionStorage.removeItem(PENDING_KEY_PREFIX + tossOrderId)
}
