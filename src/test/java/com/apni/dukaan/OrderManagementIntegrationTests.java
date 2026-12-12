package com.apni.dukaan;

import com.apni.dukaan.dto.request.CreateOrderRequest;
import com.apni.dukaan.dto.request.OrderItemRequest;
import com.apni.dukaan.dto.response.OrderResponse;
import com.apni.dukaan.entity.Category;
import com.apni.dukaan.entity.OrderStatus;
import com.apni.dukaan.entity.Product;
import com.apni.dukaan.entity.User;
import com.apni.dukaan.repository.CategoryRepository;
import com.apni.dukaan.repository.CustomerOrderRepository;
import com.apni.dukaan.repository.ProductRepository;
import com.apni.dukaan.repository.UserRepository;
import com.apni.dukaan.security.JwtService;
import com.apni.dukaan.service.OrderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OrderManagementIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private OrderService orderService;

    @Autowired
    private CustomerOrderRepository orderRepository;

    @Autowired
    private JwtService jwtService;

    private final List<Long> testUserIds = new ArrayList<>();
    private User user;
    private Category category;
    private Product product;
    private String bearerToken;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString();
        user = userRepository.save(User.builder()
                .firstName("Order")
                .lastName("Test")
                .email("order-test-" + suffix + "@example.invalid")
                .password("not-used-by-these-tests")
                .enabled(true)
                .build());
        testUserIds.add(user.getId());
        bearerToken = "Bearer " + jwtService.generateToken(user.getEmail());

        category = categoryRepository.save(Category.builder()
                .name("Order test category " + suffix)
                .description("Order integration tests")
                .build());

        product = productRepository.save(Product.builder()
                .name("Order test product " + suffix)
                .description("Order integration tests")
                .price(new BigDecimal("19.99"))
                .stockQuantity(10)
                .category(category)
                .build());
    }

    @AfterEach
    void cleanUp() {
        for (Long userId : testUserIds) {
            orderRepository.findByUser_Id(userId, PageRequest.of(0, 100))
                    .forEach(orderRepository::delete);
            userRepository.deleteById(userId);
        }
        testUserIds.clear();
        productRepository.deleteById(product.getId());
        categoryRepository.deleteById(category.getId());
    }

    @Test
    void placingOrderUsesDatabasePriceAndDecreasesStock() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(product.getId(), 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.items[0].productId").value(product.getId()))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].unitPrice").value(19.99))
                .andExpect(jsonPath("$.items[0].lineTotal").value(39.98))
                .andExpect(jsonPath("$.totalAmount").value(39.98))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode order = objectMapper.readTree(response);
        Product updatedProduct = productRepository.findById(product.getId()).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(8, updatedProduct.getStockQuantity());
        org.junit.jupiter.api.Assertions.assertEquals(
                OrderStatus.PLACED, OrderStatus.valueOf(order.get("status").asText()));

        updatedProduct.setPrice(new BigDecimal("99.99"));
        productRepository.save(updatedProduct);
        mockMvc.perform(get("/api/v1/orders/{id}", order.get("id").asLong())
                        .header("Authorization", bearerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitPrice").value(19.99))
                .andExpect(jsonPath("$.totalAmount").value(39.98));
    }

    @Test
    void rejectsEmptyInvalidDuplicateAndUnavailableOrderItems() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.items").exists());

        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(product.getId(), 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['items[0].quantity']")
                        .value("Quantity must be greater than zero."));

        String duplicateItems = """
                {"items":[{"productId":%d,"quantity":1},{"productId":%d,"quantity":1}]}
                """.formatted(product.getId(), product.getId());
        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateItems))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(product.getId(), 11)))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(Long.MAX_VALUE, 1)))
                .andExpect(status().isNotFound());

        org.junit.jupiter.api.Assertions.assertEquals(
                10, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());
        org.junit.jupiter.api.Assertions.assertEquals(
                0, orderRepository.findByUser_Id(user.getId(), PageRequest.of(0, 10)).getTotalElements());
    }

    @Test
    void usersCanOnlyRetrieveTheirOwnOrdersAndCanPageTheirOrderList() throws Exception {
        long firstOrderId = createOrderAndGetId(1);
        long secondOrderId = createOrderAndGetId(2);

        mockMvc.perform(get("/api/v1/orders/{id}", firstOrderId)
                        .header("Authorization", bearerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstOrderId));

        mockMvc.perform(get("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .param("page", "0")
                        .param("size", "1")
                        .param("sort", "createdAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));

        User otherUser = userRepository.save(User.builder()
                .firstName("Other")
                .lastName("User")
                .email("other-" + UUID.randomUUID() + "@example.invalid")
                .password("not-used-by-these-tests")
                .enabled(true)
                .build());
        testUserIds.add(otherUser.getId());
        String otherToken = "Bearer " + jwtService.generateToken(otherUser.getEmail());

        mockMvc.perform(get("/api/v1/orders/{id}", firstOrderId)
                        .header("Authorization", otherToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/orders/{id}", secondOrderId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cancellationRestoresInventoryOnceAndRejectsRepeatCancellation() throws Exception {
        long orderId = createOrderAndGetId(3);
        org.junit.jupiter.api.Assertions.assertEquals(
                7, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());

        mockMvc.perform(patch("/api/v1/orders/{id}/cancel", orderId)
                        .header("Authorization", bearerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        org.junit.jupiter.api.Assertions.assertEquals(
                10, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());

        mockMvc.perform(patch("/api/v1/orders/{id}/cancel", orderId)
                        .header("Authorization", bearerToken))
                .andExpect(status().isConflict());

        org.junit.jupiter.api.Assertions.assertEquals(
                10, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());
    }

    @Test
    void orderEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(product.getId(), 1)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentOrdersCannotOversellTheLastUnit() throws Exception {
        product.setStockQuantity(1);
        productRepository.save(product);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Callable<Boolean> placeOneItemOrder = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to start concurrent orders.");
            }

            try {
                orderService.placeOrder(user.getId(),
                        new CreateOrderRequest(List.of(
                                new OrderItemRequest(product.getId(), 1))));
                return true;
            } catch (com.apni.dukaan.exception.InsufficientStockException exception) {
                return false;
            }
        };

        try {
            Future<Boolean> first = executor.submit(placeOneItemOrder);
            Future<Boolean> second = executor.submit(placeOneItemOrder);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            boolean firstPlaced = first.get(20, TimeUnit.SECONDS);
            boolean secondPlaced = second.get(20, TimeUnit.SECONDS);

            org.junit.jupiter.api.Assertions.assertNotEquals(firstPlaced, secondPlaced);
            org.junit.jupiter.api.Assertions.assertEquals(
                    0, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());
            org.junit.jupiter.api.Assertions.assertEquals(
                    1, orderRepository.findByUser_Id(user.getId(), PageRequest.of(0, 10))
                            .getTotalElements());
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCancellationRestoresStockOnlyOnce() throws Exception {
        OrderResponse placedOrder = orderService.placeOrder(user.getId(),
                new CreateOrderRequest(List.of(new OrderItemRequest(product.getId(), 1))));
        org.junit.jupiter.api.Assertions.assertEquals(
                9, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Callable<Boolean> cancelOrder = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to cancel concurrently.");
            }

            try {
                orderService.cancelOrder(user.getId(), placedOrder.getId());
                return true;
            } catch (com.apni.dukaan.exception.OrderCancellationNotAllowedException exception) {
                return false;
            }
        };

        try {
            Future<Boolean> first = executor.submit(cancelOrder);
            Future<Boolean> second = executor.submit(cancelOrder);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            boolean firstCancelled = first.get(20, TimeUnit.SECONDS);
            boolean secondCancelled = second.get(20, TimeUnit.SECONDS);

            org.junit.jupiter.api.Assertions.assertNotEquals(firstCancelled, secondCancelled);
            org.junit.jupiter.api.Assertions.assertEquals(
                    10, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private long createOrderAndGetId(int quantity) throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(product.getId(), quantity)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response).get("id").asLong();
    }

    private String orderRequest(Long productId, int quantity) throws Exception {
        return objectMapper.writeValueAsString(new CreateOrderRequest(
                List.of(new OrderItemRequest(productId, quantity))));
    }
}
