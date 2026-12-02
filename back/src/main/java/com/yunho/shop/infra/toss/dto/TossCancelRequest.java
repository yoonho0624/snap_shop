package com.yunho.shop.infra.toss.dto;

/** POST /v1/payments/{paymentKey}/cancel 요청 본문. cancelAmount가 없으면 전액 취소 */
public record TossCancelRequest(String cancelReason) {
}