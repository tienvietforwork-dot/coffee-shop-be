package com.coffeeshop.controller;

import com.coffeeshop.entity.Category;
import com.coffeeshop.entity.Coffee;
import com.coffeeshop.repository.CategoryRepository;
import com.coffeeshop.repository.CoffeeRepository;
import com.coffeeshop.repository.MaterialBatchRepository;
import com.coffeeshop.repository.MaterialRepository;
import com.coffeeshop.repository.OrderRepository;
import com.coffeeshop.service.StockService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hạn sử dụng nguyên liệu: đơn vị tính dùng chung, quy cách đóng gói, nhập kho theo lô, tiêu hao từ lô đang chọn,
 * hủy đơn trả đúng về lô đã lấy, cảnh báo sắp hết hạn theo số ngày riêng từng nguyên liệu, xuất hủy.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(authorities = {"materials", "materials.edit", "menu", "menu.edit", "pos", "orders"})
class MaterialBatchFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CategoryRepository categoryRepository;
    @Autowired CoffeeRepository coffeeRepository;
    @Autowired MaterialRepository materialRepository;
    @Autowired MaterialBatchRepository batchRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired StockService stockService;
    @Autowired TransactionTemplate tx;

    Coffee latte;
    long milk;
    long box;   // quy cách "Hộp 100ml"

    @BeforeEach
    void setUp() throws Exception {
        Category c = categoryRepository.save(Category.builder().name("Cat " + UUID.randomUUID()).build());
        latte = coffeeRepository.save(Coffee.builder().category(c).name("Latte " + UUID.randomUUID()).price(new BigDecimal("40000")).build());
        String unit = "ml" + UUID.randomUUID().toString().substring(0, 4);
        call(body(post("/api/units"), Map.of("name", unit)));
        milk = call(body(post("/api/materials"), Map.of("name", "Sữa " + UUID.randomUUID(), "unit", unit, "expiryWarningDays", 3)))
                .get("id").asLong();
        box = call(body(post("/api/materials/" + milk + "/packages"), Map.of("name", "Hộp 100ml", "size", 100))).get("id").asLong();
        call(body(post("/api/coffees/" + latte.getId() + "/recipes"), Map.of("brewTimeMin", 3,
                "materials", List.of(Map.of("materialId", milk, "quantity", 150)), "steps", List.of())));
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder b, Object o) throws Exception {
        return b.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(o));
    }

    private JsonNode call(MockHttpServletRequestBuilder r) throws Exception {
        var res = mvc.perform(r).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString(StandardCharsets.UTF_8)).isLessThan(400);
        String s = res.getContentAsString(StandardCharsets.UTF_8);
        return s.isEmpty() ? null : json.readTree(s);
    }

    private Map<String, Object> line(int boxes, LocalDate expiry) {
        return Map.of("materialId", milk, "packageId", box, "packageCount", boxes, "expiryDate", expiry.toString());
    }

    private JsonNode material() throws Exception {
        for (JsonNode m : call(get("/api/materials"))) if (m.get("id").asLong() == milk) return m;
        throw new AssertionError("không thấy nguyên liệu");
    }

    private BigDecimal remaining(long batchId) {
        return batchRepository.findById(batchId).orElseThrow().getRemaining();
    }

    private long counterOrder(int cups) throws Exception {
        var req = new HashMap<String, Object>(Map.of("items", List.of(Map.of("coffeeId", latte.getId(), "quantity", cups)),
                "orderType", "TAKE_AWAY", "paymentMethod", "CASH"));
        return call(body(post("/api/orders"), req)).get("id").asLong();
    }

    @Test
    void receivingCreatesBatchesAndOrdersUseTheChosenBatchFirst() throws Exception {
        LocalDate today = LocalDate.now();
        // nhập 2 lô: lô A 3 hộp hạn 30 ngày, lô B 2 hộp hạn 2 ngày (≤ 3 ngày cảnh báo)
        JsonNode created = call(body(post("/api/material-receipts"), Map.of("note", "NCC sữa",
                "lines", List.of(line(3, today.plusDays(30)), line(2, today.plusDays(2))))));
        long a = created.get(0).get("id").asLong();
        long b = created.get(1).get("id").asLong();
        assertThat(created.get(0).get("quantity").decimalValue()).isEqualByComparingTo("300");
        assertThat(created.get(0).get("receiptCode").asText()).isEqualTo(created.get(1).get("receiptCode").asText());
        assertThat(created.get(1).get("expiryStatus").asText()).isEqualTo("EXPIRING");

        JsonNode m = material();
        assertThat(m.get("quantity").decimalValue()).isEqualByComparingTo("500");
        assertThat(m.get("expiringBatches").asLong()).isEqualTo(1);
        // chưa chọn lô nào → tự chọn lô hạn gần nhất (B)
        assertThat(m.get("consumingBatchId").asLong()).isEqualTo(b);
        assertThat(m.get("packages").get(0).get("name").asText()).isEqualTo("Hộp 100ml");

        // chọn lô A để tiêu hao: 1 ly (150 ml) lấy hết từ A
        call(body(put("/api/materials/" + milk + "/consuming-batch"), Map.of("batchId", a)));
        counterOrder(1);
        assertThat(remaining(a)).isEqualByComparingTo("150");
        assertThat(remaining(b)).isEqualByComparingTo("200");

        // 2 ly (300 ml): A còn 150 → hết A, lấy tiếp 150 từ B; A hết thì lô tiêu hao tự chuyển sang B
        long order = counterOrder(2);
        assertThat(remaining(a)).isEqualByComparingTo("0");
        assertThat(remaining(b)).isEqualByComparingTo("50");
        assertThat(material().get("consumingBatchId").asLong()).isEqualTo(b);
        assertThat(material().get("quantity").decimalValue()).isEqualByComparingTo("50");

        // đơn bị hủy sau khi đã trừ → trả đúng 150 về A và 150 về B
        tx.executeWithoutResult(s -> stockService.restore(orderRepository.findById(order).orElseThrow()));
        assertThat(remaining(a)).isEqualByComparingTo("150");
        assertThat(remaining(b)).isEqualByComparingTo("200");
        assertThat(material().get("quantity").decimalValue()).isEqualByComparingTo("350");
        JsonNode moves = call(get("/api/material-batches/" + a + "/movements"));
        assertThat(moves.get(0).get("kind").asText()).isEqualTo("RESTORE");
    }

    @Test
    void expiringBatchesFollowEachMaterialsOwnWarningDaysAndCanBeDisposed() throws Exception {
        LocalDate today = LocalDate.now();
        JsonNode created = call(body(post("/api/material-receipts"), Map.of(
                "lines", List.of(line(1, today.plusDays(5)), line(1, today), line(1, today.plusDays(3))))));
        long in5 = created.get(0).get("id").asLong();
        long expiresToday = created.get(1).get("id").asLong();
        long in3 = created.get(2).get("id").asLong();

        // cảnh báo 3 ngày: lô còn 0 và 3 ngày cảnh báo, lô còn 5 ngày thì chưa
        List<Long> warned = call(get("/api/material-batches/expiring")).findValues("id").stream().map(JsonNode::asLong).toList();
        assertThat(warned).contains(expiresToday, in3).doesNotContain(in5);
        // nâng số ngày cảnh báo của nguyên liệu lên 7 → cả lô 5 ngày cũng cảnh báo
        call(body(put("/api/materials/" + milk), Map.of("name", material().get("name").asText(),
                "unit", material().get("unit").asText(), "expiryWarningDays", 7)));
        warned = call(get("/api/material-batches/expiring")).findValues("id").stream().map(JsonNode::asLong).toList();
        assertThat(warned).contains(in5, expiresToday, in3);

        // xuất hủy 40 ml lô hết hạn hôm nay, rồi hủy hết phần còn lại; quá số còn lại thì báo lỗi
        call(body(post("/api/material-batches/" + expiresToday + "/dispose"), Map.of("quantity", 40, "reason", "Hỏng")));
        assertThat(remaining(expiresToday)).isEqualByComparingTo("60");
        mvc.perform(body(post("/api/material-batches/" + expiresToday + "/dispose"), Map.of("quantity", 61, "reason", "Hỏng")))
                .andExpect(status().isBadRequest());
        call(body(post("/api/material-batches/" + expiresToday + "/dispose"), Map.of("reason", "Hết hạn")));
        assertThat(remaining(expiresToday)).isEqualByComparingTo("0");
        assertThat(material().get("quantity").decimalValue()).isEqualByComparingTo("200");
        // lô đã hết không chọn tiêu hao được
        mvc.perform(body(put("/api/materials/" + milk + "/consuming-batch"), Map.of("batchId", expiresToday)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void receiptAndUnitRulesAreEnforced() throws Exception {
        LocalDate today = LocalDate.now();
        // hạn trước ngày nhập; quy cách của nguyên liệu khác
        mvc.perform(body(post("/api/material-receipts"), Map.of("lines", List.of(line(1, today.minusDays(1))))))
                .andExpect(status().isBadRequest());
        long other = call(body(post("/api/materials"), Map.of("name", "Đường " + UUID.randomUUID(),
                "unit", material().get("unit").asText()))).get("id").asLong();
        mvc.perform(body(post("/api/material-receipts"), Map.of("lines", List.of(Map.of("materialId", other, "packageId", box,
                "packageCount", 1, "expiryDate", today.plusDays(9).toString()))))).andExpect(status().isBadRequest());
        // đơn vị chưa có trong danh mục
        mvc.perform(body(post("/api/materials"), Map.of("name", "X " + UUID.randomUUID(), "unit", "đơn-vị-lạ")))
                .andExpect(status().isBadRequest());
        // đơn vị đang dùng không xóa được; đổi tên thì nguyên liệu đổi theo
        JsonNode unit = null;
        for (JsonNode u : call(get("/api/units"))) if (u.get("name").asText().equals(material().get("unit").asText())) unit = u;
        assertThat(unit).isNotNull();
        mvc.perform(delete("/api/units/" + unit.get("id").asLong())).andExpect(status().isBadRequest());
        String renamed = "mL" + UUID.randomUUID().toString().substring(0, 4);
        call(body(put("/api/units/" + unit.get("id").asLong()), Map.of("name", renamed)));
        assertThat(material().get("unit").asText()).isEqualTo(renamed);
        // đã có quy cách theo đơn vị cũ → không đổi đơn vị của nguyên liệu được
        String g = "g" + UUID.randomUUID().toString().substring(0, 4);
        call(body(post("/api/units"), Map.of("name", g)));
        mvc.perform(body(put("/api/materials/" + milk), Map.of("name", material().get("name").asText(), "unit", g)))
                .andExpect(status().isBadRequest());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private String cartWith(int cups) throws Exception {
        // bảng combo trong giỏ viết bằng SQL tay (không có entity) → H2 test không tự sinh
        jdbc.execute("CREATE TABLE IF NOT EXISTS cart_bundle_lines(id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, cart_id BIGINT, "
                + "bundle_id BIGINT, quantity INT, optional_item_ids VARCHAR(500))");
        String code = call(post("/api/public/carts")).get("sessionCode").asText();
        call(body(post("/api/public/carts/" + code + "/items"), Map.of("coffeeId", latte.getId(), "quantity", cups)));
        return code;
    }

    private org.springframework.mock.web.MockHttpServletResponse checkout(String cart) throws Exception {
        return mvc.perform(body(post("/api/public/checkout"), Map.of("sessionCode", cart, "orderType", "TAKE_AWAY",
                "customerName", "Khách", "paymentMethod", "CASH"))).andReturn().getResponse();
    }

    private String latteStatus() {
        return coffeeRepository.findById(latte.getId()).orElseThrow().getStatus().name();
    }

    @Test
    void placingAnOrderReservesMaterialsUntilItIsPreparedOrCancelled() throws Exception {
        // 300ml sữa = đủ 2 ly (150ml / ly)
        long lot = call(body(post("/api/material-receipts"), Map.of("lines", List.of(line(3, LocalDate.now().plusDays(30))))))
                .get(0).get("id").asLong();
        String cartB = cartWith(1);   // khách B đã bỏ món vào giỏ từ trước

        // khách A đặt 2 ly → giữ chỗ hết 300ml: chưa trừ lô, nhưng món tự "Hết món"
        var a = checkout(cartWith(2));
        assertThat(a.getStatus()).as(a.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(201);
        JsonNode orderA = json.readTree(a.getContentAsString(StandardCharsets.UTF_8));
        assertThat(remaining(lot)).isEqualByComparingTo("300");
        assertThat(material().get("quantity").decimalValue()).isEqualByComparingTo("300");
        assertThat(latteStatus()).isEqualTo("SOLD_OUT");

        // khách B đặt ngay sau → bị chặn, không phải chờ nhân viên báo hết
        assertThat(checkout(cartB).getStatus()).isEqualTo(400);

        // khách A hủy → nhả giữ chỗ, món tự mở bán lại, B đặt được
        call(body(post("/api/public/orders/" + orderA.get("orderCode").asText() + "/cancel"), Map.of("reason", "Đổi ý")));
        assertThat(latteStatus()).isEqualTo("AVAILABLE");
        var b = checkout(cartWith(1));
        assertThat(b.getStatus()).as(b.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(201);
        long orderB = json.readTree(b.getContentAsString(StandardCharsets.UTF_8)).get("id").asLong();
        assertThat(remaining(lot)).isEqualByComparingTo("300");
        assertThat(latteStatus()).isEqualTo("AVAILABLE");   // còn đặt được 150ml = 1 ly

        // nhân viên xác nhận + bắt đầu pha B → lúc này mới trừ lô thật; phần giữ chỗ chuyển thành đã trừ
        call(post("/api/orders/" + orderB + "/confirm"));
        call(post("/api/orders/" + orderB + "/prepare"));
        assertThat(remaining(lot)).isEqualByComparingTo("150");
        assertThat(latteStatus()).isEqualTo("AVAILABLE");
        assertThat(counterOrder(1)).isPositive();            // ly cuối bán tại quầy
        assertThat(latteStatus()).isEqualTo("SOLD_OUT");
    }
}
