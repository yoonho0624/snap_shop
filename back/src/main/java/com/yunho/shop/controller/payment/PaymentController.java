package com.yunho.shop.controller.payment;

import com.yunho.shop.dto.payment.PaymentConfirmRequest;
import com.yunho.shop.dto.payment.PaymentPrepareResponse;
import com.yunho.shop.dto.payment.PaymentResultResponse;
import com.yunho.shop.service.payment.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 결제 (SecurityConfig의 anyRequest().authenticated()에 해당) */
@RestController
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    /** 결제 준비: 결제 시도를 만들고 위젯에 넘길 값을 돌려줌 */
    @PostMapping("/api/orders/{orderNo}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentPrepareResponse prepare(@AuthenticationPrincipal Long memberId,
                                          @PathVariable String orderNo) {
        return paymentService.prepare(memberId, orderNo);
    }

    /** 결제 승인: 성공 페이지에서 successUrl 쿼리 값으로 호출 */
    @PostMapping("/api/payments/confirm")
    public PaymentResultResponse confirm(@AuthenticationPrincipal Long memberId,
                                         @Valid @RequestBody PaymentConfirmRequest request) {
        return paymentService.confirm(memberId, request);
    }
}