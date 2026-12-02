package com.yunho.shop.dto.payment;

import com.yunho.shop.entity.order.Order;
import com.yunho.shop.entity.order.OrderItem;
import com.yunho.shop.entity.payment.Payment;

import java.util.List;

/** 결제 준비 응답. Vue는 이 값 그대로 결제위젯을 띄운다 */
public record PaymentPrepareResponse(
        String tossOrderId,   // requestPayment의 orderId
        int amount,           // 위젯 setAmount의 value
        String orderName      // requestPayment의 orderName ("셔츠 외 2건")
) {
    private static final int ORDER_NAME_MAX_LENGTH = 100;

    public static PaymentPrepareResponse of(Payment payment, Order order) {
        return new PaymentPrepareResponse(
                payment.getTossOrderId(),
                payment.getAmount(),
                orderNameOf(order));
    }

    private static String orderNameOf(Order order) {
        List<OrderItem> items = order.getOrderItems();
        String first = items.getFirst().getProductName();
        String name = items.size() == 1 ? first : first + " 외 " + (items.size() - 1) + "건";
        return name.length() <= ORDER_NAME_MAX_LENGTH ? name : name.substring(0, ORDER_NAME_MAX_LENGTH);
    }
}