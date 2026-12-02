package com.yunho.shop.service.payment;

import com.yunho.shop.dto.payment.PaymentConfirmRequest;
import com.yunho.shop.dto.payment.PaymentPrepareResponse;
import com.yunho.shop.dto.payment.PaymentResultResponse;
import com.yunho.shop.entity.order.Order;
import com.yunho.shop.entity.payment.Payment;
import com.yunho.shop.entity.payment.PaymentStatus;
import com.yunho.shop.global.exception.BusinessException;
import com.yunho.shop.global.exception.ErrorCode;
import com.yunho.shop.infra.toss.TossPaymentsClient;
import com.yunho.shop.infra.toss.TossPaymentsException;
import com.yunho.shop.infra.toss.dto.TossPaymentResponse;
import com.yunho.shop.repository.order.OrderRepository;
import com.yunho.shop.repository.payment.PaymentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
public class PaymentService {
    /** 이 상태의 결제가 있으면 새 결제를 시작하거나 승인하면 안 됨: IN_PROGRESS, UNKNOWN, DONE */
    private static final List<PaymentStatus> BLOCKING_STATUSES = Arrays.stream(PaymentStatus.values())
            .filter(PaymentStatus::blocksNewAttempt)
            .toList();

    /** 토스 조회 결과가 이 상태면 승인되지 않은 것으로 확정 */
    private static final Set<String> TOSS_FAILED_STATUSES = Set.of("ABORTED", "EXPIRED", "CANCELED");

    private static final String TOSS_NOT_FOUND_PAYMENT = "NOT_FOUND_PAYMENT";

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final TossPaymentsClient tossClient;
    private final TransactionTemplate tx;

    public PaymentService(PaymentRepository paymentRepository,
                          OrderRepository orderRepository,
                          TossPaymentsClient tossClient,
                          PlatformTransactionManager transactionManager) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.tossClient = tossClient;
        this.tx = new TransactionTemplate(transactionManager);
    }

    // =========================================================
    // ② 결제 준비
    // =========================================================

    @Transactional
    public PaymentPrepareResponse prepare(Long memberId, String orderNo) {
        Order order = orderRepository.findForUpdateByOrderNoAndMember_memberId(orderNo, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        rejectIfBlocked(paymentRepository.findByOrderIdAndStatusIn(order.getOrderId(), BLOCKING_STATUSES));
        if (!order.isPending()) {
            throw new BusinessException(ErrorCode.ORDER_NOT_PAYABLE);
        }

        int attemptNo = (int) paymentRepository.countByOrderId(order.getOrderId()) + 1;
        Payment payment = paymentRepository.save(Payment.ready(order, attemptNo, order.getTotalPrice()));

        return PaymentPrepareResponse.of(payment, order);
    }

    // =========================================================
    // ④ 결제 승인: 트랜잭션 1 → 토스 호출 (트랜잭션 밖) → 트랜잭션 2
    // =========================================================

    /** @Transactional 없음. 트랜잭션은 안에서 직접 나눈다 */
    public PaymentResultResponse confirm(Long memberId, PaymentConfirmRequest request) {
        // 트랜잭션 1: 검증 + IN_PROGRESS
        ConfirmTarget target = tx.execute(status -> beginConfirm(memberId, request));

        // 트랜잭션 밖: 토스 승인
        TossPaymentResponse response;
        try {
            response = tossClient.confirm(target.paymentKey(), target.tossOrderId(), target.amount());
        } catch (TossPaymentsException e) {
            return handleConfirmFailure(target, e);
        }

        // 트랜잭션 2: 결과 반영
        PaymentResultResponse result = tx.execute(status -> finishConfirm(target, response));
        if (result != null) {
            return result;
        }
        // 200은 받았는데 DONE이 아님 → 조회로 한 번 더 확인
        return reconcile(target.paymentId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_RESULT_UNKNOWN));
    }

    private ConfirmTarget beginConfirm(Long memberId, PaymentConfirmRequest request) {
        // 1. 내 결제인지 확인하면서 주문 ID만 꺼냄 (엔티티는 아직 안 읽음)
        Long orderId = paymentRepository
                .findOrderIdByTossOrderIdAndMemberId(request.tossOrderId(), memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));

        // 2. 주문 락 → 그 다음에 결제를 처음 읽음
        Order order = lockOrder(orderId);
        Payment payment = paymentRepository.findByTossOrderId(request.tossOrderId())
                .orElseThrow(() -> new IllegalStateException("결제 없음: " + request.tossOrderId()));

        // 3. 이 결제가 아직 READY인지
        if (!payment.isReady()) {
            throw switch (payment.getStatus()) {
                case DONE -> new BusinessException(ErrorCode.PAYMENT_ALREADY_DONE);
                case IN_PROGRESS, UNKNOWN -> new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
                default -> new BusinessException(ErrorCode.PAYMENT_REJECTED, "이미 처리가 끝난 결제입니다. 다시 결제해 주세요.");
            };
        }

        // 4. 같은 주문의 다른 시도가 진행 중이거나 끝났는지
        rejectIfBlocked(paymentRepository.findByOrderIdAndStatusIn(orderId, BLOCKING_STATUSES));

        // 5. 주문이 아직 결제 대기인지 (만료·취소되지 않았는지)
        if (!order.isPending()) {
            throw new BusinessException(ErrorCode.ORDER_NOT_PAYABLE);
        }

        // 6. 금액 비교
        if (!payment.isAmountMatched(request.amount())) {
            log.warn("결제 금액 불일치: tossOrderId={}, 저장={}, 요청={}",
                    payment.getTossOrderId(), payment.getAmount(), request.amount());
            throw new BusinessException(ErrorCode.PAYMENT_AMOUNT_MISMATCH);
        }

        // 7. 진행 중 표시
        payment.startConfirm(request.paymentKey());

        return new ConfirmTarget(payment.getPaymentId(), orderId,
                request.paymentKey(), payment.getTossOrderId(), payment.getAmount());
    }

    private PaymentResultResponse finishConfirm(ConfirmTarget target, TossPaymentResponse response) {
        Order order = lockOrder(target.orderId());
        Payment payment = getPayment(target.paymentId());

        if (payment.getStatus() != PaymentStatus.IN_PROGRESS) {
            // 정상이라면 일어나지 않음. 그 사이 다른 곳(조회 스케줄러)이 먼저 처리한 경우
            log.warn("승인 결과 반영 시 결제 상태가 IN_PROGRESS가 아님: paymentId={}, status={}",
                    payment.getPaymentId(), payment.getStatus());
            return payment.isDone() ? PaymentResultResponse.from(payment) : null;
        }
        if (!response.isDone()) {
            payment.markUnknown("승인 응답 상태가 DONE이 아님: " + response.status());
            return null;
        }

        applyDone(order, payment, response);
        return PaymentResultResponse.from(payment);
    }

    private PaymentResultResponse handleConfirmFailure(ConfirmTarget target, TossPaymentsException e) {
        return switch (e.getType()) {
            case REJECTED -> {
                tx.executeWithoutResult(status -> markFailed(target, e));
                String message = Objects.requireNonNullElse(e.getMessage(), ErrorCode.PAYMENT_REJECTED.getMessage());
                throw new BusinessException(ErrorCode.PAYMENT_REJECTED, message);
            }
            case NOT_PROCESSED -> {
                tx.executeWithoutResult(status -> markFailed(target, e));
                throw new BusinessException(ErrorCode.PAYMENT_PROVIDER_ERROR, e);
            }
            case UNKNOWN -> {
                tx.executeWithoutResult(status -> markUnknown(target, e.getMessage()));
                // 바로 한 번 조회해 봄. 확인되면 성공으로 응답
                yield reconcile(target.paymentId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_RESULT_UNKNOWN, e));
            }
        };
    }

    private void markFailed(ConfirmTarget target, TossPaymentsException e) {
        lockOrder(target.orderId());
        Payment payment = getPayment(target.paymentId());
        if (payment.getStatus() == PaymentStatus.IN_PROGRESS) {
            payment.fail(Objects.requireNonNullElse(e.getTossErrorCode(), e.getType().name()), e.getMessage());
        }
    }

    private void markUnknown(ConfirmTarget target, String reason) {
        lockOrder(target.orderId());
        Payment payment = getPayment(target.paymentId());
        if (payment.getStatus() == PaymentStatus.IN_PROGRESS) {
            payment.markUnknown(reason);
        }
    }

    // =========================================================
    // 결과를 모르는 결제 확인 (승인 직후 + 11번 스케줄러)
    // =========================================================

    /**
     * IN_PROGRESS·UNKNOWN 결제를 토스 조회 API로 확인해서 DONE 또는 FAILED로 맞춘다.
     * @return DONE으로 확정됐으면 결과, 아니면 empty (실패 확정이거나 아직 모름)
     */
    public Optional<PaymentResultResponse> reconcile(Long paymentId) {
        // 트랜잭션 A: 조회에 필요한 값만 꺼냄
        ReconcileTarget target = tx.execute(status -> paymentRepository.findById(paymentId)
                .filter(p -> p.getStatus() == PaymentStatus.IN_PROGRESS || p.getStatus() == PaymentStatus.UNKNOWN)
                .map(p -> new ReconcileTarget(p.getPaymentId(), p.getOrder().getOrderId(), p.getPaymentKey()))
                .orElse(null));
        if (target == null) {
            return Optional.empty();
        }

        // 트랜잭션 밖: 토스 조회
        TossPaymentResponse toss;
        try {
            toss = tossClient.getPayment(target.paymentKey());
        } catch (TossPaymentsException e) {
            if (!TOSS_NOT_FOUND_PAYMENT.equals(e.getTossErrorCode())) {
                log.warn("결제 상태 조회 실패, 다음에 다시 확인: paymentId={}, {}", paymentId, e.getMessage());
                return Optional.empty();
            }
            toss = null;   // 토스에 이 결제 키가 없음
        }

        // 트랜잭션 B: 결과 반영
        TossPaymentResponse found = toss;
        return Optional.ofNullable(tx.execute(status -> applyReconcile(target, found)));
    }

    private PaymentResultResponse applyReconcile(ReconcileTarget target, TossPaymentResponse toss) {
        Order order = lockOrder(target.orderId());
        Payment payment = getPayment(target.paymentId());

        PaymentStatus current = payment.getStatus();
        if (current != PaymentStatus.IN_PROGRESS && current != PaymentStatus.UNKNOWN) {
            return payment.isDone() ? PaymentResultResponse.from(payment) : null;   // 그 사이 처리됨
        }

        if (toss == null) {
            payment.fail(TOSS_NOT_FOUND_PAYMENT, "토스에 결제 기록이 없음");
            return null;
        }
        if (toss.isDone()) {
            applyDone(order, payment, toss);
            log.info("결과 불명 결제를 DONE으로 확정: paymentId={}", payment.getPaymentId());
            return PaymentResultResponse.from(payment);
        }
        if (TOSS_FAILED_STATUSES.contains(toss.status())) {
            payment.fail(toss.status(), "토스 결제 상태: " + toss.status());
            log.info("결과 불명 결제를 FAILED로 확정: paymentId={}, tossStatus={}", payment.getPaymentId(), toss.status());
            return null;
        }
        return null;   // 토스에서도 아직 진행 중 → 다음 스케줄에 다시
    }

    // =========================================================
    // 환불
    // =========================================================

    private static final String TOSS_ALREADY_CANCELED = "ALREADY_CANCELED_PAYMENT";

    /**
     * 토스 전액 취소. 이미 취소된 결제도 성공으로 본다.
     * 트랜잭션 밖에서 불러야 한다 (토스 응답을 기다리는 동안 락·커넥션을 잡지 않도록).
     */
    public void refundAtToss(String paymentKey, String reason) {
        try {
            tossClient.cancel(paymentKey, reason);
        } catch (TossPaymentsException e) {
            if (TOSS_ALREADY_CANCELED.equals(e.getTossErrorCode())) {
                return;   // 앞선 요청에서 이미 환불됨 → 원하는 결과는 이미 이루어짐
            }
            if (e.getType() == TossPaymentsException.Type.UNKNOWN && isCanceledAtToss(paymentKey)) {
                return;   // 응답은 못 받았지만 조회해 보니 취소됨
            }
            if (e.getType() == TossPaymentsException.Type.REJECTED) {
                String message = Objects.requireNonNullElse(e.getMessage(), ErrorCode.PAYMENT_CANCEL_FAILED.getMessage());
                throw new BusinessException(ErrorCode.PAYMENT_CANCEL_FAILED, message);
            }
            throw new BusinessException(ErrorCode.PAYMENT_CANCEL_FAILED, e);
        }
    }

    private boolean isCanceledAtToss(String paymentKey) {
        try {
            return tossClient.getPayment(paymentKey).isCanceled();
        } catch (TossPaymentsException e) {
            return false;   // 조회도 실패 → 모름 → 실패로 응답하고 사용자가 다시 시도
        }
    }

    // =========================================================
    // 공통
    // =========================================================

    /** 승인 확정. 결제 DONE + 주문 PAID */
    private void applyDone(Order order, Payment payment, TossPaymentResponse toss) {
        if (toss.totalAmount() != payment.getAmount()) {
            log.error("토스 승인 금액이 저장 금액과 다름. 수동 확인 필요: paymentId={}, 저장={}, 토스={}",
                    payment.getPaymentId(), payment.getAmount(), toss.totalAmount());
        }

        payment.complete(toss.method(), toLocalDateTime(toss.approvedAt()));

        if (order.isPending()) {
            order.markPaid();
        } else {
            // 9번·11번이 막아 주므로 정상이라면 일어나지 않음. 돈은 빠졌으니 기록은 남기고 사람이 환불
            log.error("결제는 승인됐지만 주문이 결제 대기 상태가 아님. 수동 환불 필요: orderNo={}, orderStatus={}, paymentId={}",
                    order.getOrderNo(), order.getStatus(), payment.getPaymentId());
        }
    }

    private void rejectIfBlocked(List<Payment> blocking) {
        if (blocking.stream().anyMatch(Payment::isDone)) {
            throw new BusinessException(ErrorCode.PAYMENT_ALREADY_DONE);
        }
        if (!blocking.isEmpty()) {
            throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
        }
    }

    private Order lockOrder(Long orderId) {
        return orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalStateException("주문 없음: orderId=" + orderId));
    }

    private Payment getPayment(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalStateException("결제 없음: paymentId=" + paymentId));
    }

    private static LocalDateTime toLocalDateTime(OffsetDateTime approvedAt) {
        if (approvedAt == null) {
            return LocalDateTime.now();
        }
        return approvedAt.atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
    }

    /** 트랜잭션 1에서 토스 호출과 트랜잭션 2로 넘기는 값. 엔티티 대신 값만 넘긴다 */
    private record ConfirmTarget(Long paymentId, Long orderId, String paymentKey, String tossOrderId, int amount) { }

    private record ReconcileTarget(Long paymentId, Long orderId, String paymentKey) { }
}