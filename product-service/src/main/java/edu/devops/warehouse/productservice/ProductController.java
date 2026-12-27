package edu.devops.warehouse.productservice;

import edu.devops.warehouse.common.ApiErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api")
public class ProductController {
    private static final Logger log = LoggerFactory.getLogger(ProductController.class);
    private final JdbcTemplate jdbc;

    public ProductController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record CategoryRequest(String code, String name) {}
    public record ProductRequest(String sku, String name, Long categoryId, String unit,
                                 java.math.BigDecimal unitPrice, Boolean active) {}

    @GetMapping("/categories")
    public List<Map<String, Object>> categories() {
        return jdbc.queryForList("SELECT * FROM categories ORDER BY id");
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createCategory(@RequestBody CategoryRequest req) {
        validate(req.code(), req.name());
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO categories (code, name) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, req.code().trim());
            ps.setString(2, req.name().trim());
            return ps;
        }, kh);
        log.info("Created category {}", req.code());
        return Map.of("id", kh.getKey().longValue(), "code", req.code(), "name", req.name());
    }

    @GetMapping("/products")
    public List<Map<String, Object>> products() {
        return jdbc.queryForList("""
                SELECT p.*, c.code AS category_code, c.name AS category_name
                FROM products p LEFT JOIN categories c ON c.id = p.category_id ORDER BY p.id
                """);
    }

    @GetMapping("/products/{id}")
    public Map<String, Object> product(@PathVariable long id) {
        return jdbc.queryForList("SELECT * FROM products WHERE id = ?", id).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Product not found: " + id));
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createProduct(@RequestBody ProductRequest req) {
        validate(req.sku(), req.name());
        if (req.categoryId() != null && jdbc.queryForObject(
                "SELECT count(*) FROM categories WHERE id = ?", Integer.class, req.categoryId()) == 0) {
            throw new ApiErrors.Conflict("Category not found: " + req.categoryId());
        }
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO products (sku, name, category_id, unit, unit_price, active)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, req.sku().trim());
            ps.setString(2, req.name().trim());
            if (req.categoryId() == null) ps.setNull(3, java.sql.Types.BIGINT); else ps.setLong(3, req.categoryId());
            ps.setString(4, req.unit() == null ? "pcs" : req.unit());
            ps.setBigDecimal(5, req.unitPrice() == null ? java.math.BigDecimal.ZERO : req.unitPrice());
            ps.setBoolean(6, req.active() == null || req.active());
            return ps;
        }, kh);
        log.info("Created product {}", req.sku());
        return product(kh.getKey().longValue());
    }

    private static void validate(String a, String b) {
        if (a == null || a.isBlank() || b == null || b.isBlank()) {
            throw new IllegalArgumentException("code/sku and name are required");
        }
    }
}
