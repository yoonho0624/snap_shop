package com.yunho.shop.dto.payment;

import com.yunho.shop.entity.payment.Payment;
import com.yunho.shop.entity.payment.PaymentStatus;

import java.time.LocalDateTime;

/** 승인 결과. 성공 페이지에 보여 주고 주문 상세로 이동할 때 쓴다 */
public record PaymentResultResponse(
        String orderNo,
        PaymentStatus status,
        int amount,
        String method,
        LocalDateTime approvedAt
) {
    public static PaymentResultResponse from(Payment payment) {
        return new PaymentResultResponse(
                payment.getOrder().getOrderNo(),
                payment.getStatus(),
                payment.getAmount(),
                payment.getMethod(),
                payment.getApprovedAt());
    }
}