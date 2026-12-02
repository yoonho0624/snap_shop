package com.yunho.shop.infra.toss.dto;

/** POST /v1/payments/confirm 요청 본문. orderId는 우리 쪽 tossOrderId */
public record TossConfirmRequest(String paymentKey, String orderId, int amount) {
}