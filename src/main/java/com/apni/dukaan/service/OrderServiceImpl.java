package com.apni.dukaan.service;

import com.apni.dukaan.dto.request.CreateOrderRequest;
import com.apni.dukaan.dto.request.OrderItemRequest;
import com.apni.dukaan.dto.response.OrderItemResponse;
import com.apni.dukaan.dto.response.OrderResponse;
import com.apni.dukaan.dto.response.OrderSummaryResponse;
import com.apni.dukaan.entity.CustomerOrder;
import com.apni.dukaan.entity.OrderItem;
import com.apni.dukaan.entity.OrderStatus;
import com.apni.dukaan.entity.Product;
import com.apni.dukaan.exception.DuplicateOrderProductException;
import com.apni.dukaan.exception.InsufficientStockException;
import com.apni.dukaan.exception.OrderCancellationNotAllowedException;
import com.apni.dukaan.exception.OrderNotFoundException;
import com.apni.dukaan.exception.ProductNotFoundException;
import com.apni.dukaan.repository.CustomerOrderRepository;
import com.apni.dukaan.repository.ProductRepository;
import com.apni.dukaan.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final CustomerOrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional
    public OrderResponse placeOrder(Long userId, CreateOrderRequest request) {
        List<OrderItemRequest> requestedItems = request.getItems();
        HashSet<Long> requestedProductIds = new HashSet<>();

        for (OrderItemRequest item : requestedItems) {
            if (!requestedProductIds.add(item.getProductId())) {
                throw new DuplicateOrderProductException(
                        "Product IDs must not be repeated in an order: " + item.getProductId());
            }
        }

        Map<Long, Product> lockedProducts = new HashMap<>();
        for (Long productId : requestedProductIds.stream().sorted().toList()) {
            Product product = productRepository.findByIdForUpdate(productId)
                    .orElseThrow(() ->
                            new ProductNotFoundException("Product not found with id: " + productId));
            lockedProducts.put(productId, product);
        }

        for (OrderItemRequest item : requestedItems) {
            Product product = lockedProducts.get(item.getProductId());
            if (product.getStockQuantity() < item.getQuantity()) {
                throw new InsufficientStockException(
                        "Insufficient stock for product with id: " + product.getId());
            }
        }
        
        
        CustomerOrder order = CustomerOrder.builder()
                .user(userRepository.getReferenceById(userId))
                .status(OrderStatus.PLACED)
                .createdAt(LocalDateTime.now())
                .totalAmount(BigDecimal.ZERO)
                .build();

        BigDecimal totalAmount = BigDecimal.ZERO;
        for (OrderItemRequest item : requestedItems) {
            Product product = lockedProducts.get(item.getProductId());
            BigDecimal unitPrice = product.getPrice();
            totalAmount = totalAmount.add(
                    unitPrice.multiply(BigDecimal.valueOf(item.getQuantity())));

            product.setStockQuantity(product.getStockQuantity() - item.getQuantity());
            order.addItem(OrderItem.builder()
                    .product(product)
                    .quantity(item.getQuantity())
                    .unitPrice(unitPrice)
                    .build());
        }

        order.setTotalAmount(totalAmount);
        CustomerOrder savedOrder = orderRepository.save(order);
        return toOrderResponse(savedOrder);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrder(Long userId, Long orderId) {
        CustomerOrder order = orderRepository.findWithItemsByIdAndUser_Id(orderId, userId)
                .orElseThrow(() -> orderNotFound(orderId));
        return toOrderResponse(order);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderSummaryResponse> getOrders(Long userId, Pageable pageable) {
        return orderRepository.findByUser_Id(userId, pageable)
                .map(this::toOrderSummary);
    }

    @Override
    @Transactional
    public OrderResponse cancelOrder(Long userId, Long orderId) {
        CustomerOrder order = orderRepository
                .findForCancellationByIdAndUser_Id(orderId, userId)
                .orElseThrow(() -> orderNotFound(orderId));

        if (order.getStatus() != OrderStatus.PLACED) {
            throw new OrderCancellationNotAllowedException(
                    "Only orders with status PLACED can be cancelled.");
        }

        Map<Long, Product> lockedProducts = new HashMap<>();
        for (Long productId : order.getItems().stream()
                .map(item -> item.getProduct().getId())
                .sorted()
                .toList()) {
            Product product = productRepository.findByIdForUpdate(productId)
                    .orElseThrow(() ->
                            new ProductNotFoundException(
                                    "Product not found with id: " + productId));
            lockedProducts.put(productId, product);
        }

        for (OrderItem item : order.getItems()) {
            Product product = lockedProducts.get(item.getProduct().getId());
            product.setStockQuantity(product.getStockQuantity() + item.getQuantity());
        }

        order.setStatus(OrderStatus.CANCELLED);
        return toOrderResponse(orderRepository.save(order));
    }

    private OrderNotFoundException orderNotFound(Long orderId) {
        return new OrderNotFoundException("Order not found with id: " + orderId);
    }

    private OrderResponse toOrderResponse(CustomerOrder order) {
        List<OrderItemResponse> items = order.getItems().stream()
                .map(item -> OrderItemResponse.builder()
                        .productId(item.getProduct().getId())
                        .productName(item.getProduct().getName())
                        .quantity(item.getQuantity())
                        .unitPrice(item.getUnitPrice())
                        .lineTotal(item.getUnitPrice()
                                .multiply(BigDecimal.valueOf(item.getQuantity())))
                        .build())
                .toList();

        return OrderResponse.builder()
                .id(order.getId())
                .status(order.getStatus())
                .totalAmount(order.getTotalAmount())
                .createdAt(order.getCreatedAt())
                .items(items)
                .build();
    }

    private OrderSummaryResponse toOrderSummary(CustomerOrder order) {
        return OrderSummaryResponse.builder()
                .id(order.getId())
                .status(order.getStatus())
                .totalAmount(order.getTotalAmount())
                .createdAt(order.getCreatedAt())
                .build();
    }
}
