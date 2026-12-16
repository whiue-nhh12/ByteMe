package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.dto.AddToCartRequest;
import org.example.dto.CartDto;
import org.example.dto.CartItemDto;
import org.example.dto.UpdateCartItemRequest;
import org.example.entity.Cart;
import org.example.entity.CartItem;
import org.example.repository.CartRepository;
import org.example.repository.UserRepository;
import org.example.common.BusinessException;
import org.example.common.ConcurrencyControl;
import org.example.dto.FoodDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CartService {

    private final CartRepository cartRepository;
    private final FoodService foodService;
    private final UserRepository users;
    private final ConcurrencyControl concurrency;

    @Transactional(readOnly = true)
    public CartDto getCart(long userId) {
        return cartRepository.findByUserId(userId)
                .map(this::toCartDto)
                .orElseGet(() -> new CartDto(null, userId, List.of()));
    }

    @Transactional
    public CartDto addToCart(long userId, AddToCartRequest request) {
        lockCustomer(userId);
        // Acquire the food lock before touching cart_items. Checkout reserves the same food row
        // before inserting order_items/clearing the cart, so this avoids an FK lock upgrade cycle.
        FoodDto food = foodService.lockAvailableFoodForCart(request.foodId());
        Cart cart = cartRepository.findByUserId(userId)
                .orElseGet(() -> cartRepository.save(Cart.builder().userId(userId).build()));

        Optional<CartItem> existingItem = cart.getItems().stream()
                .filter(item -> item.getFoodId().equals(food.id()))
                .findFirst();

        if (existingItem.isPresent()) {
            CartItem item = existingItem.get();
            try {
                item.setQuantity(Math.addExact(item.getQuantity(), request.quantity()));
            } catch (ArithmeticException error) {
                throw BusinessException.invalid("VALIDATION_ERROR", "Số lượng quá lớn.");
            }
        } else {
            CartItem newItem = CartItem.builder()
                    .cart(cart)
                    .foodId(food.id())
                    .quantity(request.quantity())
                    .build();
            cart.getItems().add(newItem);
        }

        cartRepository.saveChanges(cart);
        return toCartDto(cart);
    }

    @Transactional
    public CartDto updateCartItem(long userId, Long cartItemId, UpdateCartItemRequest request) {
        lockCustomer(userId);
        Cart cart = cartRepository.findByUserId(userId).orElseThrow(CartService::cartItemNotFound);

        CartItem cartItem = cart.getItems().stream()
                .filter(item -> item.getId().equals(cartItemId))
                .findFirst()
                .orElseThrow(CartService::cartItemNotFound);

        cartItem.setQuantity(request.quantity());
        cartRepository.saveChanges(cart);
        return toCartDto(cart);
    }

    @Transactional
    public CartDto removeCartItem(long userId, Long cartItemId) {
        lockCustomer(userId);
        Cart cart = cartRepository.findByUserId(userId).orElseThrow(CartService::cartItemNotFound);

        boolean removed = cart.getItems().removeIf(item -> item.getId().equals(cartItemId));
        if (!removed) {
            throw cartItemNotFound();
        }

        cartRepository.saveChanges(cart);
        return toCartDto(cart);
    }


    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Integer> getItemsForCheckout(long userId) {
        lockCustomer(userId);
        Map<Long, Integer> items = new LinkedHashMap<>();
        cartRepository.findByUserId(userId).ifPresent(cart ->
                cart.getItems().forEach(item -> items.put(item.getFoodId(), item.getQuantity())));
        return items;
    }

    @Transactional
    public void clearCart(long userId) {
        lockCustomer(userId);
        cartRepository.findByUserId(userId).ifPresent(cart -> {
            cart.getItems().clear();
            cartRepository.saveChanges(cart);
        });
    }

    // Checkout takes the same per-customer lock before reading its idempotency record.
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForCheckout(long userId) {
        lockCustomer(userId);
    }

    private void lockCustomer(long userId) {
        // Pha 1 (lượt A benchmark): không tuần tự hóa giỏ/checkout theo khách.
        if (!concurrency.enabled()) return;
        // The user row exists even when the customer has no cart yet.
        users.lockById(userId).orElseThrow(() -> BusinessException.forbidden("FORBIDDEN", "Không tìm thấy tài khoản."));
    }

    private CartDto toCartDto(Cart cart) {
        Map<Long, FoodDto> foods = foodService.findByIds(
                cart.getItems().stream().map(CartItem::getFoodId).toList());
        List<CartItemDto> items = cart.getItems().stream()
                .map(item -> new CartItemDto(item.getId(), foods.get(item.getFoodId()), item.getQuantity()))
                .toList();
        return new CartDto(cart.getId(), cart.getUserId(), items);
    }

    private static BusinessException cartItemNotFound() {
        return BusinessException.notFound("CART_ITEM_NOT_FOUND", "Không tìm thấy món trong giỏ hàng.");
    }
}
