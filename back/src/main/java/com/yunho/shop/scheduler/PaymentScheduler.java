package com.yunho.shop.scheduler;

import com.yunho.shop.entity.order.OrderStatus;
import com.yunho.shop.entity.payment.PaymentStatus;
import com.yunho.shop.repository.order.OrderRepository;
import com.yunho.shop.repository.payment.PaymentRepository;
import com.yunho.shop.service.order.OrderService;
import com.yunho.shop.service.payment.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentScheduler {
    /** 결제 대기 주문이 재고를 붙잡고 있을 수 있는 시간 */
    private static final Duration PENDING_TTL = Duration.ofMinutes(30);

    /** 이보다 오래된 IN_PROGRESS는 서버가 중간에 죽은 것으로 보고 확인 (토스 읽기 타임아웃 30초보다 넉넉하게) */
    private static final Duration RECONCILE_AFTER = Duration.ofMinutes(2);

    /** 한 번에 처리할 최대 주문 수 */
    private static final int EXPIRE_BATCH_SIZE = 100;

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final OrderService orderService;
    private final PaymentService paymentService;

    /** 30분 지난 결제 대기 주문을 취소하고 재고를 복구 */
    @Scheduled(initialDelay = 30, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    public void expirePendingOrders() {
        LocalDateTime before = LocalDateTime.now().minus(PENDING_TTL);
        List<Long> orderIds = orderRepository.findIdsByStatusAndCreatedAtBefore(
                OrderStatus.PENDING, before, Limit.of(EXPIRE_BATCH_SIZE));

        int expired = 0;
        for (Long orderId : orderIds) {
            try {
                if (orderService.expire(orderId)) {
                    expired++;
                }
            } catch (Exception e) {
                // 하나가 실패해도 나머지는 계속 처리
                log.error("주문 만료 실패: orderId={}", orderId, e);
            }
        }

        if (expired > 0) {
            log.info("결제 대기 주문 만료: {}건 / 대상 {}건", expired, orderIds.size());
        }
    }

    /** 결과를 모르는 결제(오래된 IN_PROGRESS, UNKNOWN)를 토스 조회로 확정 */
    @Scheduled(initialDelay = 45, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    public void reconcilePayments() {
        LocalDateTime before = LocalDateTime.now().minus(RECONCILE_AFTER);
        List<Long> paymentIds = paymentRepository.findIdsToReconcile(
                List.of(PaymentStatus.IN_PROGRESS, PaymentStatus.UNKNOWN), before);

        for (Long paymentId : paymentIds) {
            try {
                paymentService.reconcile(paymentId);
            } catch (Exception e) {
                log.error("결제 상태 확인 실패: paymentId={}", paymentId, e);
            }
        }
    }
}