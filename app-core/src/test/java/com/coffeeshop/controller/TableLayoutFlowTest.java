package com.coffeeshop.controller;

import com.coffeeshop.security.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Tầng / khu vực: thêm, sửa, chuyển tầng, xóa (bàn giữ nguyên, về nhóm "chưa xếp"); sơ đồ bàn theo thứ tự tầng. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TableLayoutFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    UsernamePasswordAuthenticationToken admin;
    String tag;

    @BeforeEach
    void setUp() {
        var principal = new UserPrincipal(1L, "admin", "x", true, List.of("ADMIN"),
                Set.of("tables", "tables.edit", "pos"), null, null);
        admin = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        tag = UUID.randomUUID().toString().substring(0, 4);
    }

    private int status(MockHttpServletRequestBuilder r, Object body) throws Exception {
        if (body != null) r = r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(r.with(authentication(admin))).andReturn().getResponse().getStatus();
    }

    private JsonNode call(MockHttpServletRequestBuilder r, Object body) throws Exception {
        if (body != null) r = r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        var res = mvc.perform(r.with(authentication(admin))).andReturn().getResponse();
        String s = res.getContentAsString(StandardCharsets.UTF_8);
        assertThat(res.getStatus()).as(s).isLessThan(400);
        return s.isBlank() ? null : json.readTree(s);
    }

    private JsonNode table(long id) throws Exception {
        for (JsonNode t : call(get("/api/tables"), null)) if (t.get("id").asLong() == id) return t;
        return null;
    }

    private Map<String, Object> tableBody(String no, Long floorId, Long areaId) {
        Map<String, Object> m = new HashMap<>();
        m.put("tableNo", no);
        m.put("floorId", floorId);
        m.put("areaId", areaId);
        m.put("capacity", 4);
        return m;
    }

    @Test
    void floorsAndAreasCrud() throws Exception {
        long f1 = call(post("/api/table-floors"), Map.of("name", "Tầng " + tag, "sortOrder", -2)).get("id").asLong();
        long f2 = call(post("/api/table-floors"), Map.of("name", "Lầu " + tag, "sortOrder", -1)).get("id").asLong();
        // trùng tên (không phân biệt hoa thường)
        assertThat(status(post("/api/table-floors"), Map.of("name", "tầng " + tag))).isEqualTo(400);

        long a1 = call(post("/api/table-areas"), Map.of("floorId", f1, "name", "Sân " + tag)).get("id").asLong();
        assertThat(status(post("/api/table-areas"), Map.of("floorId", f1, "name", "SÂN " + tag))).isEqualTo(400);
        // cùng tên nhưng khác tầng thì được
        call(post("/api/table-areas"), Map.of("floorId", f2, "name", "Sân " + tag));

        // bàn: chỉ chọn khu vực → tầng lấy theo khu vực; khu vực không thuộc tầng → lỗi
        long t1 = call(post("/api/tables"), tableBody("A" + tag, null, a1)).get("id").asLong();
        JsonNode t = table(t1);
        assertThat(t.get("floorId").asLong()).isEqualTo(f1);
        assertThat(t.get("floor").asText()).isEqualTo("Tầng " + tag);
        assertThat(t.get("area").asText()).isEqualTo("Sân " + tag);
        assertThat(status(post("/api/tables"), tableBody("X" + tag, f2, a1))).isEqualTo(400);
        long t2 = call(post("/api/tables"), tableBody("C" + tag, f2, null)).get("id").asLong();

        // tầng trống vẫn hiện, có đếm bàn
        long f3 = call(post("/api/table-floors"), Map.of("name", "Trống " + tag)).get("id").asLong();
        JsonNode floors = call(get("/api/table-floors"), null);
        JsonNode first = null, empty = null;
        for (JsonNode f : floors) {
            if (f.get("id").asLong() == f1) first = f;
            if (f.get("id").asLong() == f3) empty = f;
        }
        assertThat(first.get("tables").asInt()).isEqualTo(1);
        assertThat(first.get("areas").get(0).get("tables").asInt()).isEqualTo(1);
        assertThat(empty.get("tables").asInt()).isZero();

        // sơ đồ bàn: tầng sortOrder nhỏ đứng trước dù số bàn lớn hơn
        List<String> board = new java.util.ArrayList<>();
        call(get("/api/tables/board"), null).forEach(b -> board.add(b.get("tableNo").asText()));
        assertThat(board.indexOf("A" + tag)).isLessThan(board.indexOf("C" + tag));

        // đổi tên tầng → bàn hiện tên mới
        call(put("/api/table-floors/" + f1), Map.of("name", "Tầng trệt " + tag));
        assertThat(table(t1).get("floor").asText()).isEqualTo("Tầng trệt " + tag);

        // chuyển khu vực sang tầng khác → bàn đi theo
        call(put("/api/table-areas/" + a1), Map.of("floorId", f3, "name", "Sân vườn " + tag));
        t = table(t1);
        assertThat(t.get("floorId").asLong()).isEqualTo(f3);
        assertThat(t.get("area").asText()).isEqualTo("Sân vườn " + tag);

        // xóa khu vực → bàn còn, về "chưa xếp khu vực"
        call(delete("/api/table-areas/" + a1), null);
        t = table(t1);
        assertThat(t.path("areaId").asLong(0)).isZero(); // null bị bỏ khỏi JSON
        assertThat(t.get("floorId").asLong()).isEqualTo(f3);

        // xóa tầng → bàn còn, về "chưa xếp tầng"; khu vực của tầng mất theo
        call(delete("/api/table-floors/" + f2), null);
        t = table(t2);
        assertThat(t).isNotNull();
        assertThat(t.path("floorId").asLong(0)).isZero();
        for (JsonNode f : call(get("/api/table-floors"), null)) assertThat(f.get("id").asLong()).isNotEqualTo(f2);
        // tên đã xóa dùng lại được
        call(post("/api/table-floors"), Map.of("name", "Lầu " + tag));
    }
}
