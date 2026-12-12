package com.apni.dukaan.controller;

import com.apni.dukaan.dto.request.AddCartItemRequest;
import com.apni.dukaan.dto.request.UpdateCartItemRequest;
import com.apni.dukaan.dto.response.CartResponse;
import com.apni.dukaan.security.CustomUserDetails;
import com.apni.dukaan.service.CartService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cart")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public CartResponse addItemToCart(
            @AuthenticationPrincipal CustomUserDetails user,
            @Valid @RequestBody AddCartItemRequest request) {

        return cartService.addItemToCart(user.getUserId(), request);
    }

    @GetMapping
    public CartResponse getCart(@AuthenticationPrincipal CustomUserDetails user) {
        return cartService.getCart(user.getUserId());
    }

    @PutMapping("/items/{itemId}")
    public CartResponse updateCartItemQuantity(
            @AuthenticationPrincipal CustomUserDetails user,
            @PathVariable Long itemId,
            @Valid @RequestBody UpdateCartItemRequest request) {

        return cartService.updateCartItemQuantity(user.getUserId(), itemId, request);
    }

    @DeleteMapping("/items/{itemId}")
    public CartResponse removeCartItem(
            @AuthenticationPrincipal CustomUserDetails user,
            @PathVariable Long itemId) {

        return cartService.removeCartItem(user.getUserId(), itemId);
    }

    @DeleteMapping
    public CartResponse clearCart(@AuthenticationPrincipal CustomUserDetails user) {
        return cartService.clearCart(user.getUserId());
    }
}
