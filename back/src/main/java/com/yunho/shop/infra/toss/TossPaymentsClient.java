package com.yunho.shop.infra.toss;

import com.yunho.shop.infra.toss.TossPaymentsException.Type;
import com.yunho.shop.infra.toss.dto.TossCancelRequest;
import com.yunho.shop.infra.toss.dto.TossConfirmRequest;
import com.yunho.shop.infra.toss.dto.TossErrorResponse;
import com.yunho.shop.infra.toss.dto.TossPaymentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.function.Supplier;

@Slf4j
@Component
public class TossPaymentsClient {
    /** 우리 설정·요청이 잘못된 경우. 사용자에게 토스 문구를 보여 주지 않는다 */
    private static final Set<String> OUR_FAULT_CODES =
            Set.of("UNAUTHORIZED_KEY", "INVALID_API_KEY", "INVALID_REQUEST");

    /** 이미 승인된 결제에 승인을 또 요청함 → 실패가 아니라 결과 확인이 필요한 경우 */
    private static final String ALREADY_PROCESSED = "ALREADY_PROCESSED_PAYMENT";

    private final RestClient restClient;

    public TossPaymentsClient(RestClient.Builder builder, TossPaymentsProperties props) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(props.readTimeout());

        // 시크릿 키 뒤에 ':'을 붙여 Base64 인코딩 (Basic 인증, 비밀번호는 빈 값)
        String credentials = Base64.getEncoder()
                .encodeToString((props.secretKey() + ":").getBytes(StandardCharsets.UTF_8));

        this.restClient = builder
                .baseUrl(props.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + credentials)
                .build();

        log.info("토스페이먼츠 클라이언트 준비: {}", props);
    }

    /** 결제 승인 */
    public TossPaymentResponse confirm(String paymentKey, String tossOrderId, int amount) {
        return execute("승인", () -> restClient.post()
                .uri("/v1/payments/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TossConfirmRequest(paymentKey, tossOrderId, amount))
                .retrieve()
                .body(TossPaymentResponse.class));
    }

    /** 결제 전액 취소 */
    public TossPaymentResponse cancel(String paymentKey, String cancelReason) {
        return execute("취소", () -> restClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TossCancelRequest(cancelReason))
                .retrieve()
                .body(TossPaymentResponse.class));
    }

    /** 결제 조회. 승인·취소 결과를 모를 때 실제 상태를 확인한다 */
    public TossPaymentResponse getPayment(String paymentKey) {
        return execute("조회", () -> restClient.get()
                .uri("/v1/payments/{paymentKey}", paymentKey)
                .retrieve()
                .body(TossPaymentResponse.class));
    }

    private TossPaymentResponse execute(String action, Supplier<TossPaymentResponse> call) {
        try {
            TossPaymentResponse response = call.get();
            if (response == null) {
                throw new TossPaymentsException(Type.UNKNOWN, null,
                        "토스 " + action + " 응답 본문이 비어 있음", null);
            }
            return response;

        } catch (RestClientResponseException e) {
            // 토스가 4xx/5xx로 답함
            throw fromErrorResponse(action, e);

        } catch (ResourceAccessException e) {
            // 네트워크 문제: 요청이 토스에 도착했는지가 핵심
            if (isNotSent(e)) {
                throw new TossPaymentsException(Type.NOT_PROCESSED, null,
                        "토스 " + action + " 연결 실패: " + e.getMessage(), e);
            }
            throw new TossPaymentsException(Type.UNKNOWN, null,
                    "토스 " + action + " 응답 대기 중 오류: " + e.getMessage(), e);

        } catch (RestClientException e) {
            // 2xx는 받았는데 본문을 못 읽음 등
            throw new TossPaymentsException(Type.UNKNOWN, null,
                    "토스 " + action + " 응답 처리 실패: " + e.getMessage(), e);
        }
    }

    private TossPaymentsException fromErrorResponse(String action, RestClientResponseException e) {
        TossErrorResponse error = parseError(e);
        String code = error != null ? error.code() : null;
        String message = error != null ? error.message() : e.getStatusText();
        int status = e.getStatusCode().value();

        log.warn("토스 {} 실패: status={}, code={}, message={}", action, status, code, message);

        if (e.getStatusCode().is5xxServerError() || ALREADY_PROCESSED.equals(code)) {
            return new TossPaymentsException(Type.UNKNOWN, code, message, e);
        }
        if (status == 401 || status == 429 || OUR_FAULT_CODES.contains(code)) {
            return new TossPaymentsException(Type.NOT_PROCESSED, code, message, e);
        }
        return new TossPaymentsException(Type.REJECTED, code, message, e);
    }

    private TossErrorResponse parseError(RestClientResponseException e) {
        try {
            return e.getResponseBodyAs(TossErrorResponse.class);
        } catch (RuntimeException parseFailure) {
            return null;   // 토스 앞단(로드밸런서 등)이 HTML 에러 페이지를 줄 수도 있음
        }
    }

    /** 연결 단계에서 실패해 요청이 토스에 도착하지 않은 게 확실한 경우 */
    private boolean isNotSent(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof HttpConnectTimeoutException
                    || t instanceof ConnectException
                    || t instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}