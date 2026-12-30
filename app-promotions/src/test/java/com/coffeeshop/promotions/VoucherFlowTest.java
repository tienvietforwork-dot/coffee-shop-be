package com.coffeeshop.promotions;

import com.coffeeshop.promotions.dto.request.*;
import com.coffeeshop.promotions.dto.response.VoucherAnalyticsResponse;
import com.coffeeshop.promotions.entity.enums.*;
import com.coffeeshop.promotions.exception.BadRequestException;
import com.coffeeshop.promotions.repository.*;
import com.coffeeshop.promotions.service.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** Luồng voucher / gói voucher / thống kê trên H2 trong bộ nhớ (không đụng DB chung). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=",
        "spring.datasource.url=jdbc:h2:mem:promotions;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.jwt.secret=" + VoucherFlowTest.SECRET})
public class VoucherFlowTest {
    static final String SECRET = "test-secret-key-for-junit-tests-only-0123456789";
    private static int seq = 0;

    @Autowired VoucherService voucherService;
    @Autowired VoucherDetailService detailService;
    @Autowired VoucherBundleService bundleService;
    @Autowired VoucherAnalyticsService analyticsService;
    @Autowired VoucherRepository voucherRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestRestTemplate http;

    private final LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final LocalDate today = now.toLocalDate();

    /** H2 has no DATE(timestamp) function; Postgres does. */
    public static java.sql.Date date(java.sql.Timestamp t) {
        return t == null ? null : java.sql.Date.valueOf(t.toLocalDateTime().toLocalDate());
    }

    @BeforeEach
    void setUp() { // phần của DB chung mà entity của app này không khai báo
        jdbc.execute("create alias if not exists \"DATE\" for \"" + VoucherFlowTest.class.getName() + ".date\"");
        jdbc.execute("create table if not exists users(id bigint, username varchar(50), customer_id bigint, del_flag boolean)");
        jdbc.execute("alter table customers add column if not exists del_flag boolean default false");
        jdbc.execute("alter table customer_group_members add column if not exists del_flag boolean default false");
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void autoActivationReleasesAssignedVouchers() {
        VoucherRequest r = request();
        r.setAutoActivationStatus(AutoActivationStatus.ENABLED);
        long v = voucherService.create(r).getId();
        long d = issue(v, customer(), 1);
        assertThat(status(d)).isEqualTo("UNISSUED");
        voucherService.autoActivateAndEnd();
        assertThat(voucherRepository.findById(v).orElseThrow().getStatus()).isEqualTo(PromotionStatus.ACTIVE);
        assertThat(status(d)).isEqualTo("ISSUED");
    }

    @Test
    void endKeepsUsedAndRevokedHistory() {
        long v = activeVoucher(), c = customer();
        long used = issue(v, c, 1), revoked = issue(v, c, 1), open = issue(v, c, 1);
        jdbc.update("update voucher_details set status='USED' where id=?", used);
        detailService.revokeVoucher(revoked);
        voucherService.end(v);
        assertThat(List.of(status(used), status(revoked), status(open))).containsExactly("USED", "REVOKED", "ENDED");
    }

    @Test
    void pauseAndResume() {
        long v = activeVoucher();
        long d = issue(v, customer(), 1);
        voucherService.pause(v);
        assertThat(status(d)).isEqualTo("UNISSUED");
        voucherService.activate(v);
        assertThat(status(d)).isEqualTo("ISSUED");
    }

    @Test
    void revokeDoesNotRaiseIssuedCount() {
        long v = activeVoucher();
        long d = issue(v, customer(), 1);
        detailService.revokeVoucher(d);
        assertThat(voucherRepository.findById(v).orElseThrow().getQuantity()).isEqualTo(1);
    }

    @Test
    void updateCannotChangeStatus() {
        long v = activeVoucher();
        VoucherRequest r = request();
        r.setStatus(PromotionStatus.PAUSED);
        assertThatThrownBy(() -> voucherService.update(v, r)).isInstanceOf(BadRequestException.class);
        r.setStatus(null);
        r.setName("Tên mới");
        assertThat(voucherService.update(v, r).getName()).isEqualTo("Tên mới");
    }

    @Test
    void freeBundleOncePerLinkedCustomer() {
        long c = customer();
        jdbc.update("insert into users values(1,'khach.abc',?,false)", c);
        long v = activeVoucher();
        long b = bundle(v, "0");
        login("khach.abc");
        bundleService.registerBundle(b, null);
        assertThat(jdbc.queryForObject("select customer_id from voucher_details where voucher_id=?", Long.class, v)).isEqualTo(c);
        assertRefused(() -> bundleService.registerBundle(b, null), HttpStatus.CONFLICT);
        login(String.valueOf(c)); // username là số không được hiểu thành id khách
        assertRefused(() -> bundleService.registerBundle(b, null), HttpStatus.NOT_FOUND);
    }

    @Test
    void pricedBundleOnlySoldByStaffAndCountedOnSaleDay() {
        long c = customer();
        String phone = jdbc.queryForObject("select phone from customers where id=?", String.class, c);
        long b = bundle(activeVoucher(), "50000");
        VoucherBundleRegisterRequest forCustomer = new VoucherBundleRegisterRequest();
        forCustomer.setCustomerId(c);

        login(phone);
        assertRefused(() -> bundleService.registerBundle(b, null), HttpStatus.BAD_REQUEST);
        assertRefused(() -> bundleService.registerBundle(b, forCustomer), HttpStatus.FORBIDDEN);
        login("nhanvien", "ROLE_STAFF");
        bundleService.registerBundle(b, forCustomer);

        jdbc.update("update voucher_bundle_registrations set registered_at=? where voucher_bundle_id=?", now.minusDays(200), b);
        bundleService.pause(b); // sửa gói hôm nay không kéo doanh thu cũ sang hôm nay
        assertThat(summary(today.minusDays(1), null).getBundleRevenue()).isEqualByComparingTo("0");
        VoucherAnalyticsResponse old = analyticsService.getAnalytics(today.minusDays(201), today.minusDays(199), null, null, null);
        assertThat(old.getSummary().getBundleRevenue()).isEqualByComparingTo("50000");
        assertThat(old.getSummary().getBundleSoldCount()).isEqualTo(1);
        assertThat(old.getTimeSeries()).extracting(p -> p.getBundleRevenue().intValue()).containsExactly(0, 50000, 0);
    }

    @Test
    void groupBundleChecksTheReceivingCustomer() {
        jdbc.execute("alter table customer_groups add column if not exists del_flag boolean default false");
        long member = customer(), outsider = customer();
        long b = bundle(activeVoucher(), "50000");
        jdbc.execute("SET REFERENTIAL_INTEGRITY FALSE");
        jdbc.update("update voucher_bundles set customer_groups_status='CUSTOMER_GROUP', customer_group_id=77 where id=?", b);
        List<String> cols = jdbc.queryForList("select lower(column_name) from information_schema.columns where lower(table_name)='customer_group_members' and is_nullable='NO' and is_identity='NO'", String.class);
        Map<String, Object> row = new LinkedHashMap<>();
        for (String col : cols) row.put(col, col.endsWith("_at") ? now : col.startsWith("is_") ? Boolean.FALSE : "x");
        row.put("group_id", 77L);
        row.put("customer_id", member);
        row.put("is_excluded", false);
        row.put("del_flag", false);
        jdbc.update("insert into customer_group_members(" + String.join(",", row.keySet()) + ") values("
                + String.join(",", Collections.nCopies(row.size(), "?")) + ")", row.values().toArray());
        login("nhanvien", "ROLE_STAFF");
        VoucherBundleRegisterRequest r = new VoucherBundleRegisterRequest();
        r.setCustomerId(outsider);
        assertRefused(() -> bundleService.registerBundle(b, r), HttpStatus.FORBIDDEN);
        r.setCustomerId(member);
        assertThat(bundleService.registerBundle(b, r).getQuantity()).isEqualTo(1);
    }

    @Test
    void bundleRefusesVoucherThatIsNotRunning() {
        long draft = voucherService.create(request()).getId();
        long b = bundle(draft, "0");
        login(jdbc.queryForObject("select phone from customers where id=?", String.class, customer()));
        assertRefused(() -> bundleService.registerBundle(b, null), HttpStatus.CONFLICT);
    }

    @Test
    void bundleValueIsTheDiscountNotTheRemainder() {
        long b = bundle(activeVoucher(), "0"); // giảm 20%, đơn tối đa 100k
        assertThat(bundleService.getById(b).getBundleValue()).isEqualByComparingTo("20000");
    }

    @Test
    void netRevenueDoesNotSubtractTheDiscountTwice() {
        VoucherRequest r = request();
        r.setVoucherScope(VoucherScope.FREE_SHIP);
        long v = voucherService.create(r).getId();
        voucherService.activate(v);
        long d = issue(v, customer(), 1);
        jdbc.update("insert into orders(order_code,status,subtotal,discount_amount,voucher_discount,total_amount,ordered_at,created_by,created_at,del_flag)"
                + " values('O1','COMPLETED',100000,20000,20000,80000,?,'x',?,false)", now, now);
        jdbc.update("update voucher_details set status='USED', order_id=(select max(id) from orders) where id=?", d);

        VoucherAnalyticsResponse a = analyticsService.getAnalytics(today, today, VoucherScope.FREE_SHIP, null, null);
        assertThat(a.getSummary().getNetRevenueWithVoucher()).isEqualByComparingTo("80000");
        assertThat(a.getSummary().getDiscountCost()).isEqualByComparingTo("20000");
        assertThat(a.getCampaigns().get(0).getNetRevenue()).isEqualByComparingTo("80000");
        assertThat(a.getTimeSeries().get(0).getNetRevenue()).isEqualByComparingTo("80000");
        assertThat(analyticsService.compareVouchersByDay(List.of(v), today, today).getVouchers().get(0).getTotalNetRevenue())
                .isEqualByComparingTo("80000");

        jdbc.update("update voucher_details set issued_at=? where id=?", now.minusDays(60), d);
        assertThat(summary(today, VoucherScope.FREE_SHIP).getIssuedCount()).isZero();
    }

    @Test
    void errorsCarryAMessage() {
        assertThat(call("/api/vouchers/voucher-detail/99999/revoke", "")).containsEntry("status", 404)
                .containsEntry("message", "Không tìm thấy voucher detail");
        assertThat(call("/api/vouchers/99999/end", "")).containsEntry("status", 404)
                .containsEntry("message", "Không tìm thấy voucher: 99999");
        assertThat(call("/api/quests/99999/activate", "")).containsEntry("status", 404)
                .containsEntry("message", "Không tìm thấy mẫu nhiệm vụ: 99999");
        assertThat((String) call("/api/vouchers", "{}").get("message")).contains("Tên voucher không được để trống");
        assertThat(call("/api/vouchers", "{\"discountType\":\"SAI\"}")).containsEntry("status", 400)
                .containsEntry("message", "Dữ liệu gửi lên không đúng định dạng");
    }

    /** Khách chưa đăng nhập xem được chiến dịch đang chạy, nhưng không xem được danh sách quản trị. */
    @Test
    void guestsSeeOnlyRunningCampaigns() {
        campaign("CP_RUN", "ACTIVE", now.minusDays(1), now.plusDays(1));
        campaign("CP_DRAFT", "DRAFT", now.minusDays(1), now.plusDays(1));
        campaign("CP_LATER", "ACTIVE", now.plusDays(1), now.plusDays(2));

        ResponseEntity<List> res = http.getForEntity("/api/campaigns/active", List.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).extracting(c -> ((Map<?, ?>) c).get("code")).containsExactly("CP_RUN");

        assertThat(http.getForEntity("/api/campaigns", String.class).getStatusCode().value()).isEqualTo(401);
        assertThat(http.getForEntity("/api/quests/mini-games/available", String.class).getStatusCode().value()).isEqualTo(401);
    }

    // --- helpers

    private void campaign(String code, String status, LocalDateTime from, LocalDateTime to) {
        jdbc.update("insert into campaigns(code,name,status,start_date,end_date,auto_activation_status,del_flag,created_at,updated_at,created_by,updated_by) "
                + "values(?,?,?,?,?,'DISABLED',false,?,?,'test','test')", code, code, status, from, to, now, now);
    }

    private long customer() {
        jdbc.update("insert into customers(full_name,phone,loyalty_points,registered_at,del_flag) values('Khách',?,0,?,false)",
                "09" + String.format("%08d", ++seq), now);
        return jdbc.queryForObject("select max(id) from customers", Long.class);
    }

    private VoucherRequest request() {
        VoucherRequest r = new VoucherRequest();
        r.setCode("T" + (++seq));
        r.setName("Voucher");
        r.setDiscountType(PromotionType.PERCENTAGE);
        r.setDiscountValue(new BigDecimal("20"));
        r.setMinOrderValue(BigDecimal.ZERO);
        r.setMaxOrderValue(new BigDecimal("100000"));
        r.setMaxQuantity(100);
        r.setValidDays(30);
        r.setCustomerGroupStatus(CustomerGroupStatus.ALL);
        r.setVoucherScope(VoucherScope.ALL);
        r.setStartDate(now.minusDays(1));
        r.setEndDate(now.plusDays(5));
        return r;
    }

    private long activeVoucher() {
        long v = voucherService.create(request()).getId();
        voucherService.activate(v);
        return v;
    }

    private long issue(long voucherId, long customerId, int count) {
        VoucherIssueRequest r = new VoucherIssueRequest();
        r.setRecipientType(VoucherRecipientType.CUSTOMERS);
        r.setCustomerIds(List.of(customerId));
        r.setQuantityPerCustomer(count);
        return voucherService.issueToCustomers(voucherId, r).get(0).getId();
    }

    private long bundle(long voucherId, String price) {
        VoucherBundleItemRequest item = new VoucherBundleItemRequest();
        item.setVoucherId(voucherId);
        item.setQuantityPerBundle(1L);
        VoucherBundleRequest r = VoucherBundleRequest.builder().name("Gói").price(new BigDecimal(price)).validDays(10)
                .maxQuantity(10).customerGroupStatus(CustomerGroupStatus.ALL).items(List.of(item)).build();
        long id = bundleService.create(r).getId();
        bundleService.activate(id);
        return id;
    }

    private String status(long detailId) {
        return jdbc.queryForObject("select status from voucher_details where id=?", String.class, detailId);
    }

    private VoucherAnalyticsResponse.Summary summary(LocalDate from, VoucherScope scope) {
        return analyticsService.getAnalytics(from, today, scope, null, null).getSummary();
    }

    private void login(String username, String... roles) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null, AuthorityUtils.createAuthorityList(roles)));
    }

    private static void assertRefused(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String path, String json) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(Jwts.builder().subject("admin").claim("role", "ADMIN")
                .expiration(new Date(System.currentTimeMillis() + 600_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact());
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(json, h), Map.class).getBody();
    }
}
