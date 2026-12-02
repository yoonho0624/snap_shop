package com.yunho.shop.entity.payment;

import com.yunho.shop.entity.common.BaseTimeEntity;
import com.yunho.shop.entity.order.Order;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment extends BaseTimeEntity {
    private static final int FAIL_MESSAGE_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id")
    private Long paymentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private Order order;

    @Column(nullable = false, length = 64, updatable = false)
    private String tossOrderId;

    @Column(length = 200)
    private String paymentKey;

    @Column(nullable = false, updatable = false)
    private int amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(length = 30)
    private String method;

    private LocalDateTime approvedAt;

    private LocalDateTime canceledAt;

    @Column(length = 100)
    private String failCode;

    @Column(length = FAIL_MESSAGE_MAX_LENGTH)
    private String failMessage;

    private Payment(Order order, String tossOrderId, int amount) {
        this.order = order;
        this.tossOrderId = tossOrderId;
        this.amount = amount;
        this.status = PaymentStatus.READY;
    }

    /**
     * 결제 준비. attemptNo는 이 주문의 몇 번째 결제 시도인지 (1부터).
     * 같은 주문에서 번호가 겹치지 않게 Service가 주문 락을 잡은 상태에서 호출한다.
     */
    public static Payment ready(Order order, int attemptNo, int amount) {
        if (attemptNo < 1) {
            throw new IllegalArgumentException("attemptNo는 1 이상이어야 합니다: " + attemptNo);
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("결제 금액은 0보다 커야 합니다: " + amount);
        }
        String tossOrderId = order.getOrderNo() + "-" + attemptNo;
        return new Payment(order, tossOrderId, amount);
    }

    // ===== 판단 =====

    public boolean isAmountMatched(int requestedAmount) {
        return this.amount == requestedAmount;
    }

    public boolean isReady() {
        return status == PaymentStatus.READY;
    }

    public boolean isDone() {
        return status == PaymentStatus.DONE;
    }

    // ===== 상태 변경 =====

    /** READY → IN_PROGRESS. 승인 호출 직전에 토스가 준 결제 키를 기록한다 */
    public void startConfirm(String paymentKey) {
        changeStatus(PaymentStatus.IN_PROGRESS);
        this.paymentKey = paymentKey;
    }

    /** IN_PROGRESS·UNKNOWN → DONE */
    public void complete(String method, LocalDateTime approvedAt) {
        changeStatus(PaymentStatus.DONE);
        this.method = method;
        this.approvedAt = approvedAt;
        this.failCode = null;
        this.failMessage = null;
    }

    /** IN_PROGRESS·UNKNOWN → FAILED */
    public void fail(String failCode, String failMessage) {
        changeStatus(PaymentStatus.FAILED);
        this.failCode = failCode;
        this.failMessage = truncate(failMessage);
    }

    /** IN_PROGRESS → UNKNOWN. 타임아웃처럼 승인 결과를 모를 때 */
    public void markUnknown(String reason) {
        changeStatus(PaymentStatus.UNKNOWN);
        this.failCode = "UNKNOWN";
        this.failMessage = truncate(reason);
    }

    /** DONE → CANCELED. 토스 환불이 끝난 뒤 호출한다 */
    public void cancel(LocalDateTime canceledAt) {
        changeStatus(PaymentStatus.CANCELED);
        this.canceledAt = canceledAt;
    }

    private void changeStatus(PaymentStatus next) {
        if (!status.canChangeTo(next)) {
            throw new IllegalStateException(
                    "결제 상태를 바꿀 수 없습니다: " + status + " → " + next + " (paymentId=" + paymentId + ")");
        }
        this.status = next;
    }

    private static String truncate(String message) {
        if (message == null || message.length() <= FAIL_MESSAGE_MAX_LENGTH) {
            return message;
        }
        return message.substring(0, FAIL_MESSAGE_MAX_LENGTH);
    }
}