package com.yunho.shop.service.order;

import com.yunho.shop.dto.order.OrderCreateRequest;
import com.yunho.shop.dto.order.OrderResponse;
import com.yunho.shop.dto.order.OrderSummaryResponse;
import com.yunho.shop.entity.common.DeliveryAddress;
import com.yunho.shop.entity.order.CartItem;
import com.yunho.shop.entity.order.Order;
import com.yunho.shop.entity.order.OrderItem;
import com.yunho.shop.entity.payment.Payment;
import com.yunho.shop.entity.payment.PaymentStatus;
import com.yunho.shop.entity.product.Product;
import com.yunho.shop.entity.product.ProductOption;
import com.yunho.shop.entity.product.SaleStatus;
import com.yunho.shop.global.exception.BusinessException;
import com.yunho.shop.global.exception.ErrorCode;
import com.yunho.shop.repository.cart.CartItemRepository;
import com.yunho.shop.repository.member.MemberRepository;
import com.yunho.shop.repository.order.OrderRepository;
import com.yunho.shop.repository.payment.PaymentRepository;
import com.yunho.shop.repository.product.ProductOptionRepository;
import com.yunho.shop.service.payment.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderService {
    private final OrderRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductOptionRepository productOptionRepository;
    private final MemberRepository memberRepository;
    private final OrderNoGenerator orderNoGenerator;
    private final PaymentService paymentService;
    private final PaymentRepository paymentRepository;
    private final TransactionTemplate tx;

    // ==== 주문 생성 ====

    // 장바구니에서 선택한 상품 주문
    @Transactional
    public OrderResponse createFromCart(Long memberId, OrderCreateRequest request) {
        Set<Long> cartItemIds = new HashSet<>(request.cartItemIds());

        List<CartItem> cartItems = cartItemRepository.findAllWithProductByCartItemIdInAndMember_MemberId(cartItemIds, memberId);
        if (cartItems.size() != cartItemIds.size()) {
            throw new BusinessException(ErrorCode.CART_ITEM_NOT_FOUND);
        }

        List<OrderLine> lines = cartItems.stream()
                .map(ci -> new OrderLine(ci.getProductOption(), ci.getQuantity()))
                .toList();

        Order order = placeOrder(memberId, lines, request.deliveryAddress().toEntity());

        cartItemRepository.deleteAllByCartItemIdAndMember_MemberId(cartItemIds, memberId);

        return OrderResponse.from(order);
    }

    // ==== 조회 ====

    // 내 주문 목록
    public Page<OrderSummaryResponse> getMyOrders(Long memberId, Pageable pageable) {
        return orderRepository.findByMember_memberId(memberId, pageable)
                .map(OrderSummaryResponse::from);
    }

    // 내 주문 상세
    public OrderResponse getMyOrder(Long memberId, String orderNo) {
        Order order = orderRepository.findWithItemsByOrderNoAndMember_memberId(orderNo, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        return OrderResponse.from(order);
    }

    // ==== 취소 ====

    /**
     * 주문 취소.
     * PENDING: 트랜잭션 하나로 취소 + 재고 복구.
     * PAID:    [트랜잭션 1] 검증 → [밖] 토스 환불 → [트랜잭션 2] 취소 + 재고 복구.
     * 클래스의 readOnly 트랜잭션을 쓰지 않도록 NOT_SUPPORTED. 트랜잭션은 안에서 직접 나눈다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public OrderResponse cancel(Long memberId, String orderNo) {
        Optional<PaidCancelTarget> paid = tx.execute(status -> beginCancel(memberId, orderNo));

        if (paid.isPresent()) {
            PaidCancelTarget target = paid.get();
            paymentService.refundAtToss(target.paymentKey(), "고객 요청 취소");
            tx.executeWithoutResult(status -> finishPaidCancel(target));
        }

        // 취소된 주문을 새 트랜잭션에서 다시 읽어 응답으로
        return tx.execute(status -> getMyOrder(memberId, orderNo));
    }

    private Optional<PaidCancelTarget> beginCancel(Long memberId, String orderNo) {
        Order order = orderRepository.findForUpdateByOrderNoAndMember_memberId(orderNo, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        if (order.isCanceled()) {
            throw new BusinessException(ErrorCode.ORDER_ALREADY_CANCELED);
        }
        if (!order.isCancelable()) {
            throw new BusinessException(ErrorCode.ORDER_CANNOT_CANCEL);
        }

        // 승인 중이거나 결과를 모르는 결제가 있으면 취소 금지
        List<Payment> inFlight = paymentRepository.findByOrderIdAndStatusIn(
                order.getOrderId(), List.of(PaymentStatus.IN_PROGRESS, PaymentStatus.UNKNOWN));
        if (!inFlight.isEmpty()) {
            throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
        }

        if (order.isPending()) {
            cancelAndRestoreStock(order);
            return Optional.empty();
        }

        // PAID: 환불할 결제를 찾아서 값만 넘김
        Payment done = paymentRepository.findByOrderIdAndStatusIn(order.getOrderId(), List.of(PaymentStatus.DONE))
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("결제 완료 주문에 DONE 결제가 없음: " + orderNo));

        return Optional.of(new PaidCancelTarget(order.getOrderId(), done.getPaymentId(), done.getPaymentKey()));
    }

    private void finishPaidCancel(PaidCancelTarget target) {
        Order order = orderRepository.findByIdForUpdate(target.orderId())
                .orElseThrow(() -> new IllegalStateException("주문 없음: orderId=" + target.orderId()));
        Payment payment = paymentRepository.findById(target.paymentId())
                .orElseThrow(() -> new IllegalStateException("결제 없음: paymentId=" + target.paymentId()));

        // 토스 환불은 이미 끝났으니 결제 기록부터 사실대로 맞춤
        if (payment.isDone()) {
            payment.cancel(LocalDateTime.now());
        }

        if (order.isCanceled()) {
            return;   // 따닥 클릭: 앞 요청이 이미 취소함
        }
        if (!order.isCancelable()) {
            // 환불하는 사이 주문이 배송 중 등으로 바뀜. 돈은 이미 돌려줬으니 사람이 확인
            log.error("토스 환불은 끝났지만 주문을 취소할 수 없는 상태. 수동 확인 필요: orderId={}, status={}",
                    order.getOrderId(), order.getStatus());
            return;
        }

        cancelAndRestoreStock(order);
    }

    /** 트랜잭션 1 → 환불 → 트랜잭션 2로 넘기는 값 */
    private record PaidCancelTarget(Long orderId, Long paymentId, String paymentKey) { }

    // ===== 만료 =====

    /**
     * 결제 대기 주문 만료. 스케줄러가 주문 하나마다 호출한다.
     * @return 만료했으면 true, 건너뛰었으면 false
     */
    @Transactional
    public boolean expire(Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalStateException("주문 없음: orderId=" + orderId));

        if (!order.isPending()) {
            return false;   // 목록을 뽑은 뒤 그 사이 결제됐거나 취소됨
        }

        boolean hasActivePayment = !paymentRepository.findByOrderIdAndStatusIn(orderId,
                List.of(PaymentStatus.IN_PROGRESS, PaymentStatus.UNKNOWN, PaymentStatus.DONE)).isEmpty();
        if (hasActivePayment) {
            return false;   // 승인 중이거나 결과 확인 중 → 결과가 정해질 때까지 기다림
        }

        cancelAndRestoreStock(order);
        return true;
    }

    // ==== 내부 메서드 ====

    // 장바구니 주문과 바로 구매가 함께 쓰는 로직
    private Order placeOrder(Long memberId, List<OrderLine> lines, DeliveryAddress address) {
        // 1. 판매 중인지 확인(락을 잡기 전에 싼 검사부터)
        for (OrderLine line : lines) {
            validateOnSale(line.option().getProduct());
        }

        // 2, 재고 차감 : 옵션 ID 순서로(데드락 방지)
        lines.stream()
                .sorted(Comparator.comparing(line -> line.option().getProductOptionId()))
                .forEach(line -> {
                    int updated = productOptionRepository.decreaseStock(line.option().getProductOptionId(), line.quantity());
                    if (updated == 0) {
                        throw new BusinessException(ErrorCode.OUT_OF_STOCK);
                    }
                });

        // 3. 주문 + 주문 상품 저장(이름, 가격 스냅샷)
        Order order = Order.builder()
                .orderNo(orderNoGenerator.generate())
                .member(memberRepository.findById(memberId).filter(m -> !m.isWithdrawn()).orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND)))
                .deliveryAddress(address)
                .build();
        lines.forEach(line -> order.addOrderItem(OrderItem.create(line.option(), line.quantity())));

        return orderRepository.save(order);
    }

    // 취소 + 재고 복구. 주문 행에 락이 걸린 상태에서 호출해야 한다
    private void cancelAndRestoreStock(Order order) {
        if (order.isCanceled()) {
            throw new BusinessException(ErrorCode.ORDER_ALREADY_CANCELED);
        }
        if (!order.isCancelable()) {
            throw new BusinessException(ErrorCode.ORDER_CANNOT_CANCEL);
        }

        order.getOrderItems().stream()
                .sorted(Comparator.comparing(item -> item.getProductOption().getProductOptionId()))
                .forEach(item -> {
                    int updated = productOptionRepository.increaseStock(
                            item.getProductOption().getProductOptionId(), item.getQuantity());
                    if (updated == 0) {
                        // 정상이라면 일어날 수 없음 : 주문한 옵션이 DB에서 사라짐
                        throw new IllegalStateException("재고 복구 실패 : product_option_id=" + item.getProductOption().getProductOptionId());
                    }
                });
    }

    private void validateOnSale(Product product) {
        if (product.isDeleted() || product.getSaleStatus() != SaleStatus.ON_SALE) {
            throw new BusinessException(ErrorCode.PRODUCT_NOT_ON_SALE);
        }
    }

    // 주문 한 줄 : 어떤 옵션을 몇 개
    private record OrderLine(ProductOption option, int quantity) { }
}
