package com.apni.dukaan.service;

import com.apni.dukaan.dto.request.AddCartItemRequest;
import com.apni.dukaan.dto.request.UpdateCartItemRequest;
import com.apni.dukaan.dto.response.CartResponse;

public interface CartService {

    CartResponse getCart(Long userId);

    CartResponse addItemToCart(Long userId, AddCartItemRequest request);

    CartResponse updateCartItemQuantity(Long userId, Long itemId, UpdateCartItemRequest request);

    CartResponse removeCartItem(Long userId, Long itemId);

    CartResponse clearCart(Long userId);
}
