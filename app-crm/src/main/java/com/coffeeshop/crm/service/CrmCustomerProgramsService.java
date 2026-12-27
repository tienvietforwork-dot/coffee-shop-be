package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CrmReferralProgramRequest;
import com.coffeeshop.crm.dto.request.CrmReferralReviewRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import com.coffeeshop.crm.repository.CustomerPortalRepository;
import com.coffeeshop.crm.security.CrmPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CrmCustomerProgramsService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final JdbcTemplate jdbc;
    private final CustomerPortalRepository customerPortalRepository;
    private final CustomerAuditService auditService;

    @Transactional(readOnly = true)
    public Map<String, Object> referralProgram() {
        return jdbc.queryForMap("select id, name, active, referrer_reward_points as \"referrerRewardPoints\", referred_reward_points as \"referredRewardPoints\", updated_by as \"updatedBy\", updated_at as \"updatedAt\" from crm_referral_program where id = 1");
    }

    @Transactional
    public Map<String, Object> saveReferralProgram(CrmReferralProgramRequest request) {
        jdbc.update("update crm_referral_program set name=?, active=?, referrer_reward_points=?, referred_reward_points=?, updated_by=?, updated_at=current_timestamp where id=1",
                request.name().trim(), request.active(), request.referrerRewardPoints(), request.referredRewardPoints(), actor());
        return referralProgram();
    }

    @Transactional
    public Map<String, Object> myReferralCode(CrmPrincipal principal) {
        long customerId = customerId(principal);
        Map<String, Object> program = referralProgram();
        if (!Boolean.TRUE.equals(program.get("active"))) return Map.of("active", false);
        var existing = jdbc.queryForList("select code from crm_referral_codes where customer_id=?", String.class, customerId);
        if (!existing.isEmpty()) return referralCodeResponse(program, customerId, existing.get(0));
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = "CF" + randomCode(8);
            Boolean aliasCollision = jdbc.queryForObject(
                    "select exists(select 1 from crm_referral_code_aliases where upper(code)=upper(?))",
                    Boolean.class, code);
            if (Boolean.TRUE.equals(aliasCollision)) continue;
            try {
                jdbc.update("insert into crm_referral_codes(customer_id, code) values (?, ?)", customerId, code);
                return referralCodeResponse(program, customerId, code);
            } catch (org.springframework.dao.DuplicateKeyException ignored) {
                var raced = jdbc.queryForList("select code from crm_referral_codes where customer_id=?", String.class, customerId);
                if (!raced.isEmpty()) return referralCodeResponse(program, customerId, raced.get(0));
            }
        }
        throw new IllegalStateException("Không tạo được mã giới thiệu, vui lòng thử lại");
    }

    @Transactional
    public Map<String, Object> claimReferral(CrmPrincipal principal, String rawCode) {
        long referredId = customerId(principal);
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        if (!Boolean.TRUE.equals(referralProgram().get("active"))) throw new IllegalArgumentException("Chương trình giới thiệu hiện đang tạm dừng");
        Map<String, Object> referralCode = jdbc.query("""
                select source_referral_code_id as id, customer_id as "customerId"
                from crm_referral_code_aliases where upper(code)=upper(?)
                """, rs -> rs.next() ? Map.of("id", rs.getLong("id"), "customerId", rs.getLong("customerId")) : null, code);
        if (referralCode == null) {
            referralCode = jdbc.query("select id, customer_id as \"customerId\" from crm_referral_codes where upper(code)=upper(?)",
                    rs -> rs.next() ? Map.of("id", rs.getLong("id"), "customerId", canonicalCustomerId(rs.getLong("customerId"))) : null, code);
        }
        if (referralCode == null) throw new CrmNotFoundException("Mã giới thiệu không hợp lệ");
        long referrerId = ((Number) referralCode.get("customerId")).longValue();
        long codeId = ((Number) referralCode.get("id")).longValue();
        if (referrerId == referredId) throw new IllegalArgumentException("Bạn không thể tự nhập mã giới thiệu của mình");
        Boolean hasCompletedOrder = jdbc.queryForObject("select exists(select 1 from orders where customer_id=? and status='COMPLETED' and del_flag=false)", Boolean.class, referredId);
        if (Boolean.TRUE.equals(hasCompletedOrder)) throw new IllegalArgumentException("Mã giới thiệu chỉ áp dụng trước đơn hàng hoàn tất đầu tiên");
        Boolean alreadyReferred = jdbc.queryForObject("select exists(select 1 from crm_referrals where public.crm_canonical_customer_id(referred_customer_id)=?)", Boolean.class, referredId);
        if (Boolean.TRUE.equals(alreadyReferred)) throw new IllegalArgumentException("Tài khoản này đã được ghi nhận trong chương trình giới thiệu");
        Long id = jdbc.queryForObject("insert into crm_referrals(referral_code_id, referrer_customer_id, referred_customer_id) values (?, ?, ?) returning id",
                Long.class, codeId, referrerId, referredId);
        auditService.recordMany(List.of(referrerId, referredId), "REFERRAL_CLAIMED", "CRM_REFERRAL", Map.of("referralId", id));
        return referralById(id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> referrals() {
        return jdbc.queryForList("""
                select r.id, r.status, r.referrer_reward_points as "referrerRewardPoints",
                       r.referred_reward_points as "referredRewardPoints", r.resolution_note as "resolutionNote",
                       r.reviewed_by as "reviewedBy", r.reviewed_at as "reviewedAt", r.created_at as "createdAt",
                       public.crm_canonical_customer_id(r.referrer_customer_id) as "referrerCustomerId", ref.full_name as "referrerName", ref.phone as "referrerPhone",
                       public.crm_canonical_customer_id(r.referred_customer_id) as "referredCustomerId", rec.full_name as "referredName", rec.phone as "referredPhone",
                       r.referral_code_id as "referralCodeId", code.code,
                       exists(select 1 from orders o where o.customer_id=public.crm_canonical_customer_id(r.referred_customer_id) and o.status='COMPLETED' and o.del_flag=false) as "hasCompletedOrder"
                from crm_referrals r
                join customers ref on ref.id=public.crm_canonical_customer_id(r.referrer_customer_id)
                join customers rec on rec.id=public.crm_canonical_customer_id(r.referred_customer_id)
                join crm_referral_codes code on code.id=r.referral_code_id
                order by r.created_at desc, r.id desc limit 1000
                """);
    }

    @Transactional
    public Map<String, Object> reviewReferral(Long referralId, CrmReferralReviewRequest request) {
        Map<String, Object> referral = jdbc.query("select id, status, referrer_customer_id as \"referrerCustomerId\", referred_customer_id as \"referredCustomerId\" from crm_referrals where id=? for update",
                rs -> rs.next() ? Map.of("id", rs.getLong("id"), "status", rs.getString("status"), "referrerCustomerId", rs.getLong("referrerCustomerId"), "referredCustomerId", rs.getLong("referredCustomerId")) : null, referralId);
        if (referral == null) throw new CrmNotFoundException("Không tìm thấy lượt giới thiệu");
        if (!"PENDING".equals(referral.get("status"))) throw new IllegalArgumentException("Lượt giới thiệu này đã được xử lý");
        String note = trimToNull(request.note());
        if (!Boolean.TRUE.equals(request.approve())) {
            jdbc.update("update crm_referrals set status='REJECTED', resolution_note=?, reviewed_by=?, reviewed_at=current_timestamp where id=?",
                    note, actor(), referralId);
            auditReferral(referral, "REFERRAL_REJECTED", referralId);
            return referralById(referralId);
        }
        long referrerId = canonicalCustomerId(((Number) referral.get("referrerCustomerId")).longValue());
        long referredId = canonicalCustomerId(((Number) referral.get("referredCustomerId")).longValue());
        if (referrerId == referredId) {
            String mergeNote = "Không trao thưởng: hai hồ sơ giới thiệu đã được gộp thành cùng một khách hàng.";
            jdbc.update("update crm_referrals set status='REJECTED', resolution_note=?, reviewed_by=?, reviewed_at=current_timestamp where id=?",
                    mergeNote, actor(), referralId);
            auditService.record(referrerId, "REFERRAL_REJECTED_AFTER_MERGE", "CRM_REFERRAL", Map.of("referralId", referralId));
            return referralById(referralId);
        }
        Boolean completed = jdbc.queryForObject("select exists(select 1 from orders where customer_id=? and status='COMPLETED' and del_flag=false)", Boolean.class, referredId);
        if (!Boolean.TRUE.equals(completed)) throw new IllegalArgumentException("Chưa thể xác nhận: khách được giới thiệu chưa có đơn hàng hoàn tất");
        Map<String, Object> settings = referralProgram();
        int referrerPoints = ((Number) settings.get("referrerRewardPoints")).intValue();
        int referredPoints = ((Number) settings.get("referredRewardPoints")).intValue();
        creditPoints(referrerId, referrerPoints, "Thưởng giới thiệu khách #" + referredId);
        creditPoints(referredId, referredPoints, "Thưởng khách mới được giới thiệu");
        jdbc.update("update crm_referrals set status='REWARDED', referrer_reward_points=?, referred_reward_points=?, resolution_note=?, reviewed_by=?, reviewed_at=current_timestamp where id=?",
                referrerPoints, referredPoints, note, actor(), referralId);
        auditService.recordMany(List.of(referrerId, referredId), "REFERRAL_REWARDED", "CRM_REFERRAL", Map.of("referralId", referralId, "referrerPoints", referrerPoints, "referredPoints", referredPoints));
        return referralById(referralId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> referralReport() {
        Map<String, Object> summary = jdbc.queryForMap("""
                select count(*) as "totalReferrals",
                       count(*) filter (where status='PENDING') as "pendingReferrals",
                       count(*) filter (where status='REWARDED') as "rewardedReferrals",
                       count(*) filter (where status='REJECTED') as "rejectedReferrals",
                       coalesce(sum(referrer_reward_points + referred_reward_points),0) as "totalRewardPoints"
                from crm_referrals
                """);
        List<Map<String, Object>> topReferrers = jdbc.queryForList("""
                select public.crm_canonical_customer_id(r.referrer_customer_id) as "customerId", c.full_name as "customerName", c.phone,
                       count(*) as "referralCount", count(*) filter (where r.status='REWARDED') as "rewardedCount",
                       coalesce(sum(r.referrer_reward_points),0) as "rewardPoints"
                from crm_referrals r join customers c on c.id=public.crm_canonical_customer_id(r.referrer_customer_id)
                group by public.crm_canonical_customer_id(r.referrer_customer_id), c.full_name, c.phone
                order by count(*) filter (where r.status='REWARDED') desc, count(*) desc, public.crm_canonical_customer_id(r.referrer_customer_id)
                limit 20
                """);
        return Map.of("summary", summary, "topReferrers", topReferrers);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myReferrals(CrmPrincipal principal) {
        long customerId = customerId(principal);
        return jdbc.queryForList("""
                select r.id, r.status, r.created_at as "createdAt", r.referrer_reward_points as "referrerRewardPoints",
                       r.referred_reward_points as "referredRewardPoints", ref.full_name as "referrerName"
                from crm_referrals r join customers ref on ref.id=public.crm_canonical_customer_id(r.referrer_customer_id)
                where public.crm_canonical_customer_id(r.referred_customer_id)=?
                   or public.crm_canonical_customer_id(r.referrer_customer_id)=? order by r.created_at desc
                """, customerId, customerId);
    }

    private void creditPoints(long customerId, int points, String reason) {
        if (points <= 0) return;
        int changed = jdbc.update("update customers set loyalty_points=loyalty_points+?, updated_by=?, updated_at=current_timestamp where id=? and del_flag=false",
                points, actor(), customerId);
        if (changed == 0) throw new CrmNotFoundException("Không tìm thấy hồ sơ khách hàng để cộng điểm");
        jdbc.update("insert into loyalty_point_history(customer_id, points_change, reason, created_by) values (?, ?, ?, ?)",
                customerId, points, reason, actor());
    }

    private Map<String, Object> referralById(Long id) {
        return jdbc.queryForMap("""
                select r.id, r.status, public.crm_canonical_customer_id(r.referrer_customer_id) as "referrerCustomerId", ref.full_name as "referrerName", ref.phone as "referrerPhone",
                       public.crm_canonical_customer_id(r.referred_customer_id) as "referredCustomerId", rec.full_name as "referredName", rec.phone as "referredPhone",
                       code.code, r.referrer_reward_points as "referrerRewardPoints", r.referred_reward_points as "referredRewardPoints",
                       r.resolution_note as "resolutionNote", r.reviewed_by as "reviewedBy", r.reviewed_at as "reviewedAt", r.created_at as "createdAt"
                from crm_referrals r join customers ref on ref.id=public.crm_canonical_customer_id(r.referrer_customer_id)
                join customers rec on rec.id=public.crm_canonical_customer_id(r.referred_customer_id)
                join crm_referral_codes code on code.id=r.referral_code_id where r.id=?
                """, id);
    }

    private long customerId(CrmPrincipal principal) {
        if (principal == null || principal.userId() == null) throw new AccessDeniedException("Vui lòng đăng nhập lại bằng tài khoản khách hàng");
        return customerPortalRepository.findActiveCustomerIdByUserId(principal.userId()).filter(id -> id > 0)
                .orElseThrow(() -> new AccessDeniedException("Tài khoản chưa được liên kết với hồ sơ khách hàng"));
    }

    private void auditReferral(Map<String, Object> referral, String action, Long id) {
        auditService.recordMany(List.of(canonicalCustomerId(((Number) referral.get("referrerCustomerId")).longValue()),
                canonicalCustomerId(((Number) referral.get("referredCustomerId")).longValue())), action, "CRM_REFERRAL", Map.of("referralId", id));
    }

    private String randomCode(int length) {
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return code.toString();
    }

    private Map<String, Object> referralCodeResponse(Map<String, Object> program, long customerId, String code) {
        List<String> alternatives = jdbc.queryForList(
                "select code from crm_referral_code_aliases where customer_id=? order by created_at, code",
                String.class, customerId);
        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("active", true);
        response.put("code", code);
        response.put("alternativeCodes", alternatives);
        response.put("programName", program.get("name"));
        response.put("referrerRewardPoints", program.get("referrerRewardPoints"));
        response.put("referredRewardPoints", program.get("referredRewardPoints"));
        return response;
    }

    private long canonicalCustomerId(long customerId) {
        Long canonical = jdbc.queryForObject("select public.crm_canonical_customer_id(?)", Long.class, customerId);
        return canonical == null ? customerId : canonical;
    }

    private String trimToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private String actor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null || auth.getName() == null ? "system" : auth.getName();
    }
}
