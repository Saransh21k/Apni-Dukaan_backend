package com.apni.dukaan.controller;

import com.apni.dukaan.dto.request.CreateOrderRequest;
import com.apni.dukaan.dto.response.OrderResponse;
import com.apni.dukaan.dto.response.OrderSummaryResponse;
import com.apni.dukaan.security.CustomUserDetails;
import com.apni.dukaan.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse placeOrder(
            @AuthenticationPrincipal CustomUserDetails user,
            @Valid @RequestBody CreateOrderRequest request) {

        return orderService.placeOrder(user.getUserId(), request);
    }

    @GetMapping("/{id}")
    public OrderResponse getOrder(
            @AuthenticationPrincipal CustomUserDetails user,
            @PathVariable Long id) {

        return orderService.getOrder(user.getUserId(), id);
    }

    @GetMapping
    public Page<OrderSummaryResponse> getOrders(
            @AuthenticationPrincipal CustomUserDetails user,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable) {

        return orderService.getOrders(user.getUserId(), pageable);
    }

    @PatchMapping("/{id}/cancel")
    public OrderResponse cancelOrder(
            @AuthenticationPrincipal CustomUserDetails user,
            @PathVariable Long id) {

        return orderService.cancelOrder(user.getUserId(), id);
    }
}
