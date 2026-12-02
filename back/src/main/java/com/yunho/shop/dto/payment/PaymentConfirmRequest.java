package com.yunho.shop.dto.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 성공 페이지에서 보내는 승인 요청.
 * 값은 successUrl 쿼리 파라미터(paymentKey, orderId, amount)에서 꺼낸다.
 */
public record PaymentConfirmRequest(
        @NotBlank
        @Size(max = 200)
        String paymentKey,

        /* 토스 쿼리 파라미터 이름은 orderId지만, 우리 orders.order_id와 헷갈리지 않게 이름을 바꿈 */
        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9_=-]{6,64}$", message = "주문 ID 형식이 올바르지 않습니다.")
        String tossOrderId,

        @NotNull
        @Positive
        Integer amount
) {
}