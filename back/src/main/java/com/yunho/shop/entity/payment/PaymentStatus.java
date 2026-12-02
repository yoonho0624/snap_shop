package com.yunho.shop.entity.payment;

public enum PaymentStatus {
    READY,        // 결제 준비됨
    IN_PROGRESS,  // 토스 승인 호출 중
    DONE,         // 승인 완료
    FAILED,       // 토스가 거절 (확실한 실패)
    UNKNOWN,      // 타임아웃 등으로 결과 모름
    CANCELED;     // 환불 완료

    /** DDL의 상태 표를 그대로 옮긴 전환 규칙 */
    public boolean canChangeTo(PaymentStatus next) {
        return switch (this) {
            case READY       -> next == IN_PROGRESS;
            case IN_PROGRESS -> next == DONE || next == FAILED || next == UNKNOWN;
            case UNKNOWN     -> next == DONE || next == FAILED;
            case DONE        -> next == CANCELED;
            case FAILED, CANCELED -> false;
        };
    }

    /** 이 상태의 결제가 있으면 같은 주문에 새 결제를 시작하면 안 된다 */
    public boolean blocksNewAttempt() {
        return this == IN_PROGRESS || this == UNKNOWN || this == DONE;
    }
}