package com.apni.dukaan;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DukaanApplicationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Test
	void contextLoads() {
	}

	@Test
	void publicAuthRouteDoesNotRequireBasicOrBearerAuthentication() throws Exception {
		mockMvc.perform(get("/api/v1/auth/test")
						.header("Authorization", "Basic bm90OnZhbGlk"))
				.andExpect(status().isOk())
				.andExpect(content().string("Working"));

		mockMvc.perform(get("/api/v1/auth/test")
						.header("Authorization", "Bearer invalid-token"))
				.andExpect(status().isOk())
				.andExpect(content().string("Working"));

		mockMvc.perform(post("/api/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{"))
				.andExpect(status().isBadRequest());
	}

	@Test
	@Transactional
	void registrationLoginAndProtectedRouteUseJwtAuthentication() throws Exception {
		String email = "validation-" + UUID.randomUUID() + "@example.invalid";
		String password = "Validation-password-123";
		String registration = """
				{"firstName":"Validation","lastName":"User","email":"%s","password":"%s"}
				""".formatted(email, password);

		mockMvc.perform(post("/api/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(registration))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value("User Registered Successfully"));

		mockMvc.perform(post("/api/v1/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(registration))
				.andExpect(status().isConflict());

		String login = """
				{"email":"%s","password":"%s"}
				""".formatted(email, password);
		String response = mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(login))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.token").isNotEmpty())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String token = objectMapper.readTree(response).get("token").asText();

		mockMvc.perform(get("/api/v1/product"))
				.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/v1/product")
						.header("Authorization", "Bearer invalid-token"))
				.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/v1/product")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
	}

	@Test
	@Transactional
	@WithMockUser
	void productRequestsReturnFieldLevelValidationErrors() throws Exception {
		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"price":10.00,"stockQuantity":1,"categoryId":1}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.name").value("Product name is required."));

		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload("Invalid price", BigDecimal.ZERO, 1, 1L)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.price").value("Price must be greater than zero."));

		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload("Invalid stock", BigDecimal.ONE, -1, 1L)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.stockQuantity")
						.value("Stock quantity must be zero or greater."));

		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Missing category","price":10.00,"stockQuantity":1}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.categoryId").value("Category ID is required."));

		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload("Invalid category", BigDecimal.ONE, 1, 0L)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.categoryId").value("Category ID must be positive."));

		mockMvc.perform(put("/api/v1/product/{id}", 1L)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"price":10.00,"stockQuantity":1,"categoryId":1}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.name").value("Product name is required."));

		mockMvc.perform(post("/api/v1/category")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"   "}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.name").value("Category name is required."));

		mockMvc.perform(put("/api/v1/category/{id}", 1L)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.name").value("Category name is required."));
	}

	@Test
	@Transactional
	@WithMockUser
	void productCrudPaginationSearchAndCategoryErrorsWork() throws Exception {
		String suffix = UUID.randomUUID().toString();
		String namePrefix = "Validation product " + suffix + " ";
		String categoryJson = mockMvc.perform(post("/api/v1/category")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"Validation category %s","description":"Test category"}
								""".formatted(suffix)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		long categoryId = objectMapper.readTree(categoryJson).get("id").asLong();

		mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload(namePrefix + "Missing category",
								BigDecimal.ONE, 1, Long.MAX_VALUE)))
				.andExpect(status().isNotFound())
				.andExpect(content().string("Category not found with id: " + Long.MAX_VALUE));

		String firstJson = mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload(namePrefix + "Alpha",
								new BigDecimal("12.50"), 0, categoryId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value(namePrefix + "Alpha"))
				.andExpect(jsonPath("$.stockQuantity").value(0))
				.andReturn()
				.getResponse()
				.getContentAsString();
		long firstId = objectMapper.readTree(firstJson).get("id").asLong();

		String secondJson = mockMvc.perform(post("/api/v1/product")
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload(namePrefix + "Beta",
								new BigDecimal("24.00"), 5, categoryId)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		long secondId = objectMapper.readTree(secondJson).get("id").asLong();

		mockMvc.perform(get("/api/v1/product/{id}", firstId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(firstId))
				.andExpect(jsonPath("$.categoryId").value(categoryId));

		mockMvc.perform(get("/api/v1/product")
						.param("page", "0")
						.param("size", "1")
						.param("sort", "name,asc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.pageable.pageSize").value(1))
				.andExpect(jsonPath("$.sort.sorted").value(true));

		mockMvc.perform(get("/api/v1/product/search")
						.param("name", namePrefix)
						.param("page", "0")
						.param("size", "1")
						.param("sort", "name,desc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].name").value(namePrefix + "Beta"));

		mockMvc.perform(get("/api/v1/product/search")
						.param("name", namePrefix)
						.param("page", "1")
						.param("size", "1")
						.param("sort", "name,desc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].name").value(namePrefix + "Alpha"));

		mockMvc.perform(put("/api/v1/product/{id}", secondId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload(namePrefix + "Alpha",
								BigDecimal.ONE, 2, categoryId)))
				.andExpect(status().isConflict())
				.andExpect(content().string("Product already exists"));

		mockMvc.perform(put("/api/v1/product/{id}", secondId)
						.contentType(MediaType.APPLICATION_JSON)
						.content(productPayload(namePrefix + "Gamma",
								new BigDecimal("30.00"), 8, categoryId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value(namePrefix + "Gamma"))
				.andExpect(jsonPath("$.stockQuantity").value(8));

		mockMvc.perform(delete("/api/v1/product/{id}", secondId))
				.andExpect(status().isOk())
				.andExpect(content().string("Product deleted successfully"));

		mockMvc.perform(get("/api/v1/product/{id}", secondId))
				.andExpect(status().isNotFound())
				.andExpect(content().string("Product not found with id: " + secondId));
	}

	private String productPayload(
			String name,
			BigDecimal price,
			int stockQuantity,
			Long categoryId) {

		return """
				{"name":"%s","price":%s,"stockQuantity":%d,"categoryId":%s}
				""".formatted(
				name,
				price.toPlainString(),
				stockQuantity,
				categoryId == null ? "null" : categoryId.toString());
	}

}
