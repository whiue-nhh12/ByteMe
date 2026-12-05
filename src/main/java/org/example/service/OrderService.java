package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.common.BusinessException;
import org.example.common.ConcurrencyControl;
import org.example.dto.FoodDto;
import org.example.dto.CreateOrderRequest;
import org.example.dto.OrderDto;
import org.example.dto.OrderPage;
import org.example.entity.*;
import org.example.repository.OrderRepository;
import org.example.shared.api.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OrderService {
    // Default queue excludes finished orders.
    private static final List<OrderStatus> EMPLOYEE_QUEUE =
            List.of(OrderStatus.PENDING, OrderStatus.CONFIRMED, OrderStatus.PROCESSING, OrderStatus.SHIPPING);

    private final OrderRepository orders;
    private final CartService cartService;
    private final FoodService foodService;
    private final CheckoutIdempotencyService idempotency;
    private final ConcurrencyControl concurrency;
    private final Clock clock;

    // Checkout without Idempotency-Key (phase 1 contract).
    @Transactional
    public OrderDto create(long customerId, CreateOrderRequest request) {
        return create(customerId, request, null);
    }

    // Checkout runs atomically. With a key, the order, stock changes, cart clearing and the key record
    // commit together; a retry with the same key and payload replays the first response instead.
    @Transactional
    public OrderDto create(long customerId, CreateOrderRequest request, String idempotencyKey) {
        // Pha 1 (lượt A benchmark) chưa có Idempotency-Key: header bị bỏ qua.
        String key = concurrency.enabled() ? CheckoutIdempotencyService.normalizeKey(idempotencyKey) : null;
        CreateOrderRequest input = applyOrderTypeRules(request);
        String requestHash = null;
        if (key != null) {
            requestHash = CheckoutIdempotencyService.fingerprint(input);
            // Serialize with other checkouts/cart writes of this customer before looking the key up.
            cartService.lockForCheckout(customerId);
            Optional<OrderDto> replay = idempotency.findReplay(customerId, key, requestHash);
            if (replay.isPresent()) return replay.get();
        }
        Map<Long, Integer> cart = cartService.getItemsForCheckout(customerId);
        if (cart.isEmpty()) throw BusinessException.invalid("EMPTY_CART", "Giỏ hàng đang rỗng.");

        Instant now = now();
        Order order = Order.builder()
                .userId(customerId)
                .orderType(input.orderType())
                .status(OrderStatus.PENDING)
                .tableNumber(input.tableNumber())
                .recipientName(input.recipientName())
                .shippingPhone(input.shippingPhone())
                .shippingAddress(input.shippingAddress())
                .paymentMethod(input.paymentMethod())
                .note(input.note())
                .createdAt(now)
                .updatedAt(now)
                .build();
        // Acquire food locks in ID order while preserving the cart order in the response.
        // Pha 1 (lượt A) trừ kho theo thứ tự dòng giỏ, dễ deadlock khi hai giỏ chứa cùng món theo thứ tự ngược nhau.
        Map<Long, FoodDto> snapshots = new HashMap<>();
        var reserveOrder = cart.entrySet().stream();
        if (concurrency.enabled()) reserveOrder = reserveOrder.sorted(Map.Entry.comparingByKey());
        reserveOrder.forEachOrdered(item ->
                snapshots.put(item.getKey(), foodService.reserveStock(item.getKey(), item.getValue())));
        cart.forEach((foodId, quantity) -> {
            FoodDto food = snapshots.get(foodId);
            order.getItems().add(OrderItem.builder()
                    .order(order)
                    .foodId(foodId)
                    .foodName(food.name())
                    .unitPrice(food.price())
                    .quantity(quantity)
                    .build());
        });
        Order saved = orders.save(order);
        // Clear the cart after saving.
        cartService.clearCart(customerId);
        OrderDto result = OrderDto.fromEntity(saved);
        if (key != null) idempotency.remember(customerId, key, requestHash, result);
        return result;
    }

    @Transactional(readOnly = true)
    public OrderPage list(long userId, Role role, OrderStatus status, OrderType type, int page, int size) {
        // Check page bounds and prevent offset overflow.
        if (page < 0 || size < 1 || size > 100 || page > Integer.MAX_VALUE / size) {
            throw BusinessException.invalid("VALIDATION_ERROR", "page >= 0; size từ 1 đến 100.");
        }
        List<OrderStatus> statuses;
        if (status != null) statuses = List.of(status);
        else if (role == Role.EMPLOYEE) statuses = EMPLOYEE_QUEUE;
        else statuses = null;
        // Customers only see their own orders.
        Long ownerId = role == Role.CUSTOMER ? userId : null;

        List<OrderDto> content = orders.findPage(ownerId, statuses, type, page, size).stream()
                .map(OrderDto::fromEntity).toList();
        long totalElements;
        if (page == 0 && content.size() < size) {
            totalElements = content.size();
        } else if (!content.isEmpty() && content.size() < size) {
            totalElements = (long) page * size + content.size();
        } else {
            totalElements = orders.countMatching(ownerId, statuses, type);
        }
        return new OrderPage(content, page, size, totalElements);
    }

    @Transactional(readOnly = true)
    public OrderDto get(long userId, Role role, long orderId) {
        Order order = orders.findByIdWithItems(orderId).orElseThrow(OrderService::orderNotFound);
        if (role == Role.CUSTOMER) requireOwner(order, userId);
        return OrderDto.fromEntity(order);
    }

    @Transactional
    public OrderDto cancel(long customerId, long orderId) {
        Order order = findForTransition(orderId);
        requireOwner(order, customerId);
        if (concurrency.enabled() && order.getStatus() == OrderStatus.CANCELLED) return OrderDto.fromEntity(order);
        // Customers can cancel pending orders only.
        if (order.getStatus() != OrderStatus.PENDING) throw invalidTransition();
        return OrderDto.fromEntity(moveTo(order, OrderStatus.CANCELLED, customerId));
    }

    @Transactional
    public OrderDto confirm(long employeeId, long orderId) {
        return updateStatus(employeeId, orderId, OrderStatus.CONFIRMED);
    }

    @Transactional
    public OrderDto updateStatus(long employeeId, long orderId, OrderStatus next) {
        if (next == OrderStatus.PENDING)
            throw BusinessException.invalid("VALIDATION_ERROR", "Không thể chuyển đơn về PENDING.");
        Order order = findForTransition(orderId);
        if (concurrency.enabled() && next == OrderStatus.CANCELLED && order.getStatus() == next)
            return OrderDto.fromEntity(order);
        if (!canMove(order, next)) throw invalidTransition();
        return OrderDto.fromEntity(moveTo(order, next, employeeId));
    }

    // Pha 2 khóa hàng đơn trước khi kiểm tra trạng thái; Pha 1 (lượt A) đọc không khóa nên hủy đồng thời
    // có thể cùng thấy PENDING và hoàn kho hai lần.
    private Order findForTransition(long orderId) {
        var found = concurrency.enabled() ? orders.findByIdForUpdate(orderId) : orders.findByIdWithItems(orderId);
        return found.orElseThrow(OrderService::orderNotFound);
    }

    // Allowed transitions depend on order type.
    private static boolean canMove(Order order, OrderStatus next) {
        return switch (order.getStatus()) {
            case PENDING -> next == OrderStatus.CONFIRMED || next == OrderStatus.CANCELLED;
            case CONFIRMED -> next == OrderStatus.PROCESSING || next == OrderStatus.CANCELLED;
            case PROCESSING -> next == OrderStatus.CANCELLED
                    || (order.getOrderType() == OrderType.DINE_IN && next == OrderStatus.COMPLETED)
                    || (order.getOrderType() == OrderType.DELIVERY && next == OrderStatus.SHIPPING);
            case SHIPPING -> next == OrderStatus.COMPLETED;
            case COMPLETED, CANCELLED -> false;
        };
    }

    private Order moveTo(Order order, OrderStatus next, long actorId) {
        Instant now = now();
        if (next == OrderStatus.CANCELLED) {
            // Restore reserved stock.
            var items = order.getItems().stream();
            if (concurrency.enabled()) items = items.sorted(Comparator.comparing(OrderItem::getFoodId));
            items.forEachOrdered(item -> foodService.releaseStock(item.getFoodId(), item.getQuantity()));
            order.setCancelledAt(now);
        }
        if (next == OrderStatus.CONFIRMED) {
            // Record who confirmed and when.
            order.setConfirmedBy(actorId);
            order.setConfirmedAt(now);
        }
        if (next == OrderStatus.COMPLETED) order.setCompletedAt(now);
        // JPA persists changes at commit.
        order.setStatus(next);
        order.setUpdatedAt(now);
        return order;
    }

    // Validate fields for each order type.
    private static CreateOrderRequest applyOrderTypeRules(CreateOrderRequest input) {
        String note = trimToNull(input.note());
        if (input.orderType() == OrderType.DINE_IN) {
            if (input.recipientName() != null || input.shippingPhone() != null || input.shippingAddress() != null
                    || input.paymentMethod() == PaymentMethod.COD)
                throw BusinessException.invalid("VALIDATION_ERROR", "DINE_IN không nhận thông tin giao hàng hoặc thanh toán COD.");
            return new CreateOrderRequest(input.orderType(), required(input.tableNumber(), "tableNumber"),
                    null, null, null, input.paymentMethod(), note);
        }
        if (input.tableNumber() != null || input.paymentMethod() == PaymentMethod.CASH)
            throw BusinessException.invalid("VALIDATION_ERROR", "DELIVERY không nhận tableNumber hoặc thanh toán CASH.");
        return new CreateOrderRequest(input.orderType(), null, required(input.recipientName(), "recipientName"),
                required(input.shippingPhone(), "shippingPhone"),
                required(input.shippingAddress(), "shippingAddress"), input.paymentMethod(), note);
    }

    private static String required(String value, String field) {
        String result = trimToNull(value);
        if (result == null) throw BusinessException.invalid("VALIDATION_ERROR", field + " là bắt buộc với loại đơn này.");
        return result;
    }

    // Treat blank text as missing.
    private static String trimToNull(String value) {
        String result = value == null ? null : value.trim();
        return result == null || result.isEmpty() ? null : result;
    }

    private static void requireOwner(Order order, long customerId) {
        if (!order.getUserId().equals(customerId))
            throw BusinessException.forbidden("FORBIDDEN", "Đơn hàng không thuộc khách hàng hiện tại.");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException orderNotFound() {
        return BusinessException.notFound("ORDER_NOT_FOUND", "Không tìm thấy đơn hàng.");
    }

    private static BusinessException invalidTransition() {
        return BusinessException.conflict("INVALID_ORDER_TRANSITION", "Không thể chuyển trạng thái đơn hàng.");
    }
}
