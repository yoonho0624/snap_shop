package com.yunho.shop.infra.toss.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.OffsetDateTime;

/** 토스 Payment 객체 중 우리가 쓰는 필드만 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TossPaymentResponse(
        String paymentKey,
        String orderId,
        String status,          // READY, IN_PROGRESS, DONE, CANCELED, ABORTED, EXPIRED ...
        int totalAmount,
        String method,          // "카드", "간편결제" ...
        OffsetDateTime approvedAt
) {

    public boolean isDone() {
        return "DONE".equals(status);
    }

    public boolean isCanceled() {
        return "CANCELED".equals(status);
    }
}