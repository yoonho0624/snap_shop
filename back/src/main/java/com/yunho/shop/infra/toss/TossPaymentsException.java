package com.yunho.shop.infra.toss;

import lombok.Getter;

@Getter
public class TossPaymentsException extends RuntimeException {
    public enum Type {
        /** 토스가 거절함. 확실히 처리 안 됨. message는 사용자에게 보여 줘도 되는 토스 문구 */
        REJECTED,
        /** 연결 실패, 키 오류 등. 확실히 처리 안 됨. message는 내부용 */
        NOT_PROCESSED,
        /** 처리됐는지 모름. 조회 API로 확인해야 함 */
        UNKNOWN
    }

    private final Type type;
    private final String tossErrorCode;   // 토스 에러 코드. 응답을 못 받았으면 null

    public TossPaymentsException(Type type, String tossErrorCode, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
        this.tossErrorCode = tossErrorCode;
    }
}