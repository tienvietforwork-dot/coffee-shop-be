package com.coffeeshop.stats.service;

import com.coffeeshop.stats.dto.request.StatsSavedViewRequest;
import com.coffeeshop.stats.util.ShopTime;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class StatsSavedViewService {
    private static final Set<String> GRANULARITIES = Set.of("day", "week", "month");
    private static final Set<String> CHANNELS = Set.of("COUNTER", "QR", "ONLINE");
    private static final Set<String> ORDER_TYPES = Set.of("DINE_IN", "TAKE_AWAY", "DELIVERY");
    private static final Set<Integer> TOP_OPTIONS = Set.of(10, 20, 50, 100);

    private final NamedParameterJdbcTemplate jdbc;

    public List<Map<String, Object>> list(String query) {
        String search = query == null || query.isBlank() ? null : query.trim();
        return jdbc.queryForList("""
                SELECT id, name, from_date AS "from", to_date AS "to", granularity,
                       channel, order_type AS "orderType", category_id AS "categoryId",
                       top_n AS "topN", created_at AS "createdAt", updated_at AS "updatedAt"
                FROM public.stats_saved_views
                WHERE del_flag = false AND created_by = :actor
                  AND (CAST(:search AS text) IS NULL OR name ILIKE '%' || CAST(:search AS text) || '%')
                ORDER BY updated_at DESC, id DESC
                """, new MapSqlParameterSource().addValue("actor", actor()).addValue("search", search));
    }

    public Map<String, Object> create(StatsSavedViewRequest request) {
        validate(request, null);
        try {
            return jdbc.queryForMap("""
                    INSERT INTO public.stats_saved_views
                        (name, from_date, to_date, granularity, channel, order_type,
                         category_id, top_n, created_by, updated_by, updated_at)
                    VALUES (:name, :from, :to, :granularity, :channel, :orderType,
                            :categoryId, :topN, :actor, :actor, :now)
                    RETURNING id, name, from_date AS "from", to_date AS "to", granularity,
                              channel, order_type AS "orderType", category_id AS "categoryId",
                              top_n AS "topN", created_at AS "createdAt", updated_at AS "updatedAt"
                    """, params(request).addValue("actor", actor()).addValue("now", ShopTime.now()));
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName();
        }
    }

    public Map<String, Object> update(long id, StatsSavedViewRequest request) {
        validate(request, id);
        try {
            int changed = jdbc.update("""
                    UPDATE public.stats_saved_views
                    SET name = :name, from_date = :from, to_date = :to,
                        granularity = :granularity, channel = :channel, order_type = :orderType,
                        category_id = :categoryId, top_n = :topN,
                        updated_by = :actor, updated_at = :now
                    WHERE id = :id AND created_by = :actor AND del_flag = false
                    """, params(request).addValue("actor", actor()).addValue("id", id)
                    .addValue("now", ShopTime.now()));
            if (changed == 0) throw notFound();
            return find(id);
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName();
        }
    }

    public void delete(long id) {
        int changed = jdbc.update("""
                UPDATE public.stats_saved_views
                SET del_flag = true, updated_by = :actor, updated_at = :now
                WHERE id = :id AND created_by = :actor AND del_flag = false
                """, new MapSqlParameterSource().addValue("id", id).addValue("actor", actor())
                .addValue("now", ShopTime.now()));
        if (changed == 0) throw notFound();
    }

    private Map<String, Object> find(long id) {
        try {
            return jdbc.queryForMap("""
                    SELECT id, name, from_date AS "from", to_date AS "to", granularity,
                           channel, order_type AS "orderType", category_id AS "categoryId",
                           top_n AS "topN", created_at AS "createdAt", updated_at AS "updatedAt"
                    FROM public.stats_saved_views
                    WHERE id = :id AND created_by = :actor AND del_flag = false
                    """, new MapSqlParameterSource().addValue("id", id).addValue("actor", actor()));
        } catch (org.springframework.dao.EmptyResultDataAccessException missing) {
            throw notFound();
        }
    }

    private void validate(StatsSavedViewRequest request, Long exceptId) {
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty() || name.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên báo cáo phải có từ 1 đến 100 ký tự");
        }
        if (request.from() == null || request.to() == null || request.from().isAfter(request.to())
                || request.to().isAfter(ShopTime.today()) || request.from().plusYears(3).isBefore(request.to())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ (tối đa 3 năm)");
        }
        if (!GRANULARITIES.contains(request.granularity())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kiểu gộp doanh thu không hợp lệ");
        }
        if (request.channel() != null && !CHANNELS.contains(request.channel())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kênh đặt hàng không hợp lệ");
        }
        if (request.orderType() != null && !ORDER_TYPES.contains(request.orderType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loại đơn hàng không hợp lệ");
        }
        if (request.topN() == null || !TOP_OPTIONS.contains(request.topN())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số món Top phải là 10, 20, 50 hoặc 100");
        }
        if (request.categoryId() != null) {
            Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM public.categories
                    WHERE id = :id AND del_flag = false AND product_type = 'DRINK'
                    """, new MapSqlParameterSource("id", request.categoryId()), Integer.class);
            if (count == null || count == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh mục cà phê không còn hợp lệ");
            }
        }
        String duplicateSql = """
                SELECT COUNT(*) FROM public.stats_saved_views
                WHERE created_by = :actor AND lower(name) = lower(:name) AND del_flag = false
                  AND id <> :exceptId
                """;
        Integer duplicate = jdbc.queryForObject(duplicateSql,
                new MapSqlParameterSource().addValue("actor", actor()).addValue("name", name)
                        .addValue("exceptId", exceptId == null ? 0L : exceptId), Integer.class);
        if (duplicate != null && duplicate > 0) throw duplicateName();
    }

    private MapSqlParameterSource params(StatsSavedViewRequest request) {
        return new MapSqlParameterSource()
                .addValue("name", request.name().trim())
                .addValue("from", request.from())
                .addValue("to", request.to())
                .addValue("granularity", request.granularity())
                .addValue("channel", request.channel())
                .addValue("orderType", request.orderType())
                .addValue("categoryId", request.categoryId())
                .addValue("topN", request.topN());
    }

    private String actor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Cần đăng nhập để quản lý báo cáo đã lưu");
        }
        return auth.getName();
    }

    private ResponseStatusException duplicateName() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Bạn đã có báo cáo lưu trùng tên này");
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy báo cáo đã lưu");
    }
}
