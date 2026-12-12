package com.apni.dukaan.service;

import com.apni.dukaan.dto.response.CartItemResponse;
import com.apni.dukaan.dto.response.CartResponse;
import com.apni.dukaan.dto.request.AddCartItemRequest;
import com.apni.dukaan.dto.request.UpdateCartItemRequest;
import com.apni.dukaan.entity.Cart;
import com.apni.dukaan.entity.CartItem;
import com.apni.dukaan.entity.Product;
import com.apni.dukaan.entity.User;
import com.apni.dukaan.exception.InsufficientStockException;
import com.apni.dukaan.exception.ProductNotFoundException;
import com.apni.dukaan.exception.ResourceNotFoundException;
import com.apni.dukaan.repository.CartRepository;
import com.apni.dukaan.repository.ProductRepository;
import com.apni.dukaan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CartServiceImpl implements CartService {

    private final CartRepository cartRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;

    @Override
    @Transactional(readOnly = true)
    public CartResponse getCart(Long userId) {
        return cartRepository.findWithItemsByUser_Id(userId)
                .map(this::toCartResponse)
                .orElseGet(this::emptyCartResponse);
    }

    @Override
    @Transactional
    public CartResponse addItemToCart(Long userId, AddCartItemRequest request) {
        User user = lockUser(userId);
        Cart cart = cartRepository.findWithItemsByUser_Id(userId)
                .orElseGet(() -> newCart(user));
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product not found with id: " + request.getProductId()));

        CartItem item = cart.getItems().stream()
                .filter(existing -> existing.getProduct().getId().equals(product.getId()))
                .findFirst()
                .orElse(null);
        int newQuantity = (item == null ? 0 : item.getQuantity()) + request.getQuantity();
        validateStock(product, newQuantity);

        if (item == null) {
            item = CartItem.builder().cart(cart).product(product).quantity(newQuantity).build();
            cart.getItems().add(item);
        } else {
            item.setQuantity(newQuantity);
        }
        cart.setUpdatedAt(LocalDateTime.now());
        return toCartResponse(cartRepository.save(cart));
    }

    @Override
    @Transactional
    public CartResponse updateCartItemQuantity(
            Long userId, Long itemId, UpdateCartItemRequest request) {
        lockUser(userId);
        Cart cart = findCart(userId);
        CartItem item = findItem(cart, itemId);
        validateStock(item.getProduct(), request.getQuantity());
        item.setQuantity(request.getQuantity());
        cart.setUpdatedAt(LocalDateTime.now());
        return toCartResponse(cartRepository.save(cart));
    }

    @Override
    @Transactional
    public CartResponse removeCartItem(Long userId, Long itemId) {
        lockUser(userId);
        Cart cart = findCart(userId);
        cart.getItems().remove(findItem(cart, itemId));
        cart.setUpdatedAt(LocalDateTime.now());
        return toCartResponse(cartRepository.save(cart));
    }

    @Override
    @Transactional
    public CartResponse clearCart(Long userId) {
        lockUser(userId);
        return cartRepository.findWithItemsByUser_Id(userId)
                .map(cart -> {
                    cart.getItems().clear();
                    cart.setUpdatedAt(LocalDateTime.now());
                    return toCartResponse(cartRepository.save(cart));
                })
                .orElseGet(this::emptyCartResponse);
    }

    private User lockUser(Long userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
    }

    private Cart newCart(User user) {
        LocalDateTime now = LocalDateTime.now();
        return Cart.builder().user(user).createdAt(now).updatedAt(now).build();
    }

    private Cart findCart(Long userId) {
        return cartRepository.findWithItemsByUser_Id(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user: " + userId));
    }

    private CartItem findItem(Cart cart, Long itemId) {
        return cart.getItems().stream()
                .filter(item -> item.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Cart item not found with id: " + itemId));
    }

    private void validateStock(Product product, int quantity) {
        if (quantity > product.getStockQuantity()) {
            throw new InsufficientStockException(
                    "Insufficient stock for product with id: " + product.getId());
        }
    }

    private CartResponse emptyCartResponse() {
        return CartResponse.builder()
                .items(List.of())
                .totalAmount(BigDecimal.ZERO)
                .totalItems(0)
                .build();
    }

    private CartResponse toCartResponse(Cart cart) {
        List<CartItemResponse> items = cart.getItems().stream()
                .map(item -> CartItemResponse.builder()
                        .id(item.getId())
                        .productId(item.getProduct().getId())
                        .productName(item.getProduct().getName())
                        .unitPrice(item.getProduct().getPrice())
                        .quantity(item.getQuantity())
                        .lineTotal(item.getProduct().getPrice()
                                .multiply(BigDecimal.valueOf(item.getQuantity())))
                        .availableStock(item.getProduct().getStockQuantity())
                        .build())
                .toList();
        BigDecimal totalAmount = items.stream()
                .map(CartItemResponse::getLineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int totalItems = items.stream().mapToInt(CartItemResponse::getQuantity).sum();

        return CartResponse.builder()
                .id(cart.getId())
                .items(items)
                .totalAmount(totalAmount)
                .totalItems(totalItems)
                .createdAt(cart.getCreatedAt())
                .updatedAt(cart.getUpdatedAt())
                .build();
    }
}
