import client from './client'

/** 주문 상세 (OrderResponse) */
export async function getOrder(orderNo) {
  const { data } = await client.get(`/api/orders/${encodeURIComponent(orderNo)}`)
  return data
}
