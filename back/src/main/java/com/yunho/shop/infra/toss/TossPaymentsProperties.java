package com.yunho.shop.infra.toss;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "toss.payments")
public record TossPaymentsProperties(

        /* 결제위젯 연동 시크릿 키 (test_gsk_... / live_gsk_...) */
        @NotBlank
        String secretKey,

        @NotBlank
        @DefaultValue("https://api.tosspayments.com")
        String baseUrl,

        /* 토스 서버에 연결될 때까지 기다리는 시간 */
        @NotNull
        @DefaultValue("3s")
        Duration connectTimeout,

        /* 연결 후 응답을 기다리는 시간 */
        @NotNull
        @DefaultValue("30s")
        Duration readTimeout
) {

    public boolean isTestMode() {
        return secretKey.startsWith("test_");
    }

    /** record 기본 toString()은 모든 필드를 찍어서 시크릿 키가 로그에 나갈 수 있다 */
    @Override
    public String toString() {
        return "TossPaymentsProperties[mode=" + (isTestMode() ? "test" : "live")
                + ", baseUrl=" + baseUrl
                + ", connectTimeout=" + connectTimeout
                + ", readTimeout=" + readTimeout + "]";
    }
}