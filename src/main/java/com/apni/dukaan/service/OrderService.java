package com.apni.dukaan.service;

import com.apni.dukaan.dto.request.CreateOrderRequest;
import com.apni.dukaan.dto.response.OrderResponse;
import com.apni.dukaan.dto.response.OrderSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrderService {

    OrderResponse placeOrder(Long userId, CreateOrderRequest request);

    OrderResponse getOrder(Long userId, Long orderId);

    Page<OrderSummaryResponse> getOrders(Long userId, Pageable pageable);

    OrderResponse cancelOrder(Long userId, Long orderId);
}
