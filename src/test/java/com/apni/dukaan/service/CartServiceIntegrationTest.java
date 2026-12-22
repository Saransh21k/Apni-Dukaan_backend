package com.apni.dukaan.service;

import com.apni.dukaan.dto.request.AddCartItemRequest;
import com.apni.dukaan.dto.request.UpdateCartItemRequest;
import com.apni.dukaan.dto.response.CartResponse;
import com.apni.dukaan.entity.Cart;
import com.apni.dukaan.entity.Category;
import com.apni.dukaan.entity.Product;
import com.apni.dukaan.entity.User;
import com.apni.dukaan.exception.InsufficientStockException;
import com.apni.dukaan.exception.ProductNotFoundException;
import com.apni.dukaan.exception.ResourceNotFoundException;
import com.apni.dukaan.repository.CartRepository;
import com.apni.dukaan.repository.CategoryRepository;
import com.apni.dukaan.repository.ProductRepository;
import com.apni.dukaan.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class CartServiceIntegrationTest {
    @Autowired private CartService cartService;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CartRepository cartRepository;

    private final List<Long> userIds = new ArrayList<>();
    private Category category;
    private Product product;

    @BeforeEach
    void setUp() {
        String key = UUID.randomUUID().toString();
        category = categoryRepository.save(Category.builder().name("Cart test " + key).description("Test").build());
        product = createProduct("Cart product " + key, 20, "12.35");
    }

    @AfterEach
    void cleanUp() {
        for (Long id : userIds) {
            cartRepository.findByUser_Id(id).ifPresent(cartRepository::delete);
            userRepository.deleteById(id);
        }
        userIds.clear();
        productRepository.deleteById(product.getId());
        categoryRepository.deleteById(category.getId());
    }

    @Test
    void missingCartIsEmptyAndIsNotPersisted() {
        User user = createUser();
        CartResponse response = cartService.getCart(user.getId());
        assertNull(response.getId());
        assertTrue(response.getItems().isEmpty());
        assertEquals(BigDecimal.ZERO, response.getTotalAmount());
        assertEquals(0, response.getTotalItems());
        assertTrue(cartRepository.findByUser_Id(user.getId()).isEmpty());
    }

    @Test
    void addingSameProductMergesQuantityAndCalculatesAmounts() {
        User user = createUser();
        cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 2));
        CartResponse response = cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 3));
        assertEquals(1, response.getItems().size());
        assertEquals(5, response.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("61.75"), response.getItems().get(0).getLineTotal());
        assertEquals(new BigDecimal("61.75"), response.getTotalAmount());
        assertEquals(1, cartRepository.findWithItemsByUser_Id(user.getId()).orElseThrow().getItems().size());
    }

    @Test
    void stockBoundaryIsAcceptedExcessRejectedAndStockIsNeverReserved() {
        User user = createUser();
        CartResponse response = cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 20));
        Long itemId = response.getItems().get(0).getId();
        assertThrows(InsufficientStockException.class,
                () -> cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 1)));
        assertThrows(InsufficientStockException.class,
                () -> cartService.updateCartItemQuantity(user.getId(), itemId, new UpdateCartItemRequest(21)));
        User secondUser = createUser();
        assertThrows(InsufficientStockException.class,
                () -> cartService.addItemToCart(secondUser.getId(), new AddCartItemRequest(product.getId(), 21)));
        assertEquals(20, cartService.getCart(user.getId()).getItems().get(0).getQuantity());
        assertEquals(20, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());
    }

    @Test
    void anotherUserCannotChangeOrRemoveCartItem() {
        User owner = createUser();
        User other = createUser();
        Long itemId = cartService.addItemToCart(owner.getId(), new AddCartItemRequest(product.getId(), 2))
                .getItems().get(0).getId();
        assertThrows(ResourceNotFoundException.class,
                () -> cartService.updateCartItemQuantity(other.getId(), itemId, new UpdateCartItemRequest(4)));
        assertThrows(ResourceNotFoundException.class, () -> cartService.removeCartItem(other.getId(), itemId));
        assertEquals(2, cartService.getCart(owner.getId()).getItems().get(0).getQuantity());
    }

    @Test
    void clearCartDeletesItemsButRetainsCart() {
        User user = createUser();
        cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 2));
        Long cartId = cartRepository.findByUser_Id(user.getId()).orElseThrow().getId();
        CartResponse cleared = cartService.clearCart(user.getId());
        assertTrue(cleared.getItems().isEmpty());
        Cart stored = cartRepository.findWithItemsByUser_Id(user.getId()).orElseThrow();
        assertEquals(cartId, stored.getId());
        assertTrue(stored.getItems().isEmpty());
    }

    @Test
    void missingProductIsRejected() {
        User user = createUser();
        assertThrows(ProductNotFoundException.class,
                () -> cartService.addItemToCart(user.getId(), new AddCartItemRequest(Long.MAX_VALUE, 1)));
    }

    @Test
    void simultaneousFirstAddsCreateOneCartAndPreserveAllQuantities() throws Exception {
        User user = createUser();
        runTogether(List.of(1, 2, 3, 4).stream()
                .<Runnable>map(quantity -> () -> cartService.addItemToCart(user.getId(),
                        new AddCartItemRequest(product.getId(), quantity))).toList());
        assertEquals(1, cartRepository.findAll().stream().filter(c -> c.getUser().getId().equals(user.getId())).count());
        CartResponse response = cartService.getCart(user.getId());
        assertEquals(1, response.getItems().size());
        assertEquals(10, response.getItems().get(0).getQuantity());
    }

    @Test
    void simultaneousAddsToExistingCartPreserveAllQuantities() throws Exception {
        User user = createUser();
        Long initialItemId = cartService.addItemToCart(user.getId(), new AddCartItemRequest(product.getId(), 1))
                .getItems().get(0).getId();
        cartService.removeCartItem(user.getId(), initialItemId);
        runTogether(List.of(2, 3).stream()
                .<Runnable>map(quantity -> () -> cartService.addItemToCart(user.getId(),
                        new AddCartItemRequest(product.getId(), quantity))).toList());
        CartResponse response = cartService.getCart(user.getId());
        assertEquals(5, response.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("61.75"), response.getTotalAmount());
    }

    private void runTogether(List<Runnable> actions) throws Exception {
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(actions.size());
        try {
            List<? extends Future<?>> futures = actions.stream().map(action -> executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to start.");
                action.run();
                return null;
            })).toList();
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) future.get(30, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private User createUser() {
        String key = UUID.randomUUID().toString();
        User saved = userRepository.save(User.builder().firstName("Cart").lastName("Test")
                .email("cart-" + key + "@example.invalid").password("unused").enabled(true).build());
        userIds.add(saved.getId());
        return saved;
    }

    private Product createProduct(String name, int stock, String price) {
        return productRepository.save(Product.builder().name(name).description("Test")
                .price(new BigDecimal(price)).stockQuantity(stock).category(category).build());
    }
}
