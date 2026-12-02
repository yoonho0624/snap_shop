package com.yunho.shop.repository.payment;

import com.yunho.shop.entity.payment.Payment;
import com.yunho.shop.entity.payment.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    /** ① 이 주문의 결제 시도 횟수 → 다음 시도 번호 = 횟수 + 1 */
    @Query("select count(p) from Payment p where p.order.orderId = :orderId")
    long countByOrderId(Long orderId);

    /** ② 이 주문에서 특정 상태인 결제들 (새 결제를 막는 결제가 있는지 등) */
    @Query("select p from Payment p where p.order.orderId = :orderId and p.status in :statuses")
    List<Payment> findByOrderIdAndStatusIn(Long orderId, Collection<PaymentStatus> statuses);

    /** ③ 승인 요청의 tossOrderId가 내 결제인지 확인하고, 락을 걸 주문 ID만 꺼냄 */
    @Query("""
            select p.order.orderId from Payment p
            where p.tossOrderId = :tossOrderId
              and p.order.member.memberId = :memberId
            """)
    Optional<Long> findOrderIdByTossOrderIdAndMemberId(String tossOrderId, Long memberId);

    /** ④ 주문 락을 잡은 뒤 결제를 조회 */
    Optional<Payment> findByTossOrderId(String tossOrderId);

    /** ⑤ 결과 확인이 필요한 결제: 오래된 IN_PROGRESS, UNKNOWN */
    @Query("""
            select p.paymentId from Payment p
            where p.status in :statuses
              and p.updatedAt < :before
            order by p.paymentId
            """)
    List<Long> findIdsToReconcile(Collection<PaymentStatus> statuses, LocalDateTime before);
}