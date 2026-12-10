package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.FeedbackRequest;
import com.coffeeshop.crm.dto.request.FeedbackCloseRequest;
import com.coffeeshop.crm.dto.request.CustomerFeedbackReplyRequest;
import com.coffeeshop.crm.dto.request.FeedbackResponseRequest;
import com.coffeeshop.crm.dto.request.FeedbackApprovalRequest;
import com.coffeeshop.crm.dto.request.FeedbackUpdateRequest;
import com.coffeeshop.crm.dto.request.PublicFeedbackRequest;
import com.coffeeshop.crm.dto.request.FeedbackSlaRequest;
import com.coffeeshop.crm.dto.request.CustomerPortalSurveyRequest;
import com.coffeeshop.crm.entity.Customer;
import com.coffeeshop.crm.entity.Feedback;
import com.coffeeshop.crm.entity.FeedbackResponse;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import com.coffeeshop.crm.repository.CustomerRepository;
import com.coffeeshop.crm.repository.FeedbackRepository;
import com.coffeeshop.crm.repository.FeedbackResponseRepository;
import com.coffeeshop.crm.repository.CustomerPortalRepository;
import com.coffeeshop.crm.security.CrmPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.LinkedHashSet;
import java.util.List;

/** Xử lý góp ý/khiếu nại: tiếp nhận, phân loại, giao nhân viên, chuyển cấp, đóng và lưu câu trả lời. */
@Service
@RequiredArgsConstructor
public class FeedbackService {
    private final FeedbackRepository feedbackRepository;
    private final CustomerRepository customerRepository;
    private final FeedbackResponseRepository responseRepository;
    private final CustomerPortalRepository customerPortalRepository;
    private final FeedbackSentimentAnalyzer sentimentAnalyzer;
    private final JdbcTemplate jdbcTemplate;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    @PersistenceContext private EntityManager entityManager;

    @Transactional(readOnly = true)
    public Page<Feedback> list(Long customerId, int page, int size) {
        if (customerId != null && !customerRepository.existsById(customerId)) {
            throw new CrmNotFoundException("Không tìm thấy khách hàng ID " + customerId);
        }
        PageRequest pageable = PageRequest.of(page, size);
        return customerId == null ? feedbackRepository.findAllByDelFlagFalseOrderByCreatedAtDesc(pageable)
                : feedbackRepository.findAllByCustomerIdAndDelFlagFalseOrderByCreatedAtDesc(customerId, pageable);
    }

    @Transactional(readOnly = true)
    public Feedback get(Long id) { return find(id); }

    @Transactional
    public Feedback create(FeedbackRequest request) {
        requireCustomer(request.getCustomerId());
        requireStaff(request.getStaffId());
        Feedback feedback = new Feedback();
        feedback.setCustomerId(request.getCustomerId());
        feedback.setStaffId(request.getStaffId());
        feedback.setTopic(request.getTopic());
        feedback.setTopics(normalizeTopics(request.getTopics(), request.getTopic()));
        feedback.setIssueType(request.getIssueType());
        feedback.setCategory(request.getCategory());
        feedback.setSentiment(request.getSentiment() == null
                ? sentimentAnalyzer.analyze(request.getContent(), request.getRating()) : request.getSentiment());
        feedback.setContent(request.getContent());
        feedback.setRating(request.getRating() == null ? null : request.getRating().shortValue());
        feedback.setStatus("NEW");
        feedback.setEscalated(false);
        feedback.setApprovalStatus("NOT_REQUIRED");
        feedback = feedbackRepository.save(feedback);
        syncNegativeAlert(feedback);
        return feedback;
    }

    @Transactional
    public Feedback createPublic(PublicFeedbackRequest request) {
        String phone = request.getPhone().trim();
        Customer customer = customerRepository.findByPhoneAndDelFlagFalse(phone).orElseGet(() -> {
            Customer newCustomer = new Customer();
            newCustomer.setFullName(request.getFullName() == null || request.getFullName().isBlank()
                    ? "Khách gửi góp ý" : request.getFullName().trim());
            newCustomer.setPhone(phone);
            return customerRepository.save(newCustomer);
        });

        FeedbackRequest feedbackRequest = new FeedbackRequest();
        feedbackRequest.setCustomerId(customer.getId());
        feedbackRequest.setTopic(request.getTopic() == null ? null : request.getTopic().trim());
        feedbackRequest.setContent(request.getContent().trim());
        if (request.getSatisfactionScore() != null) {
            feedbackRequest.setSentiment(request.getSatisfactionScore() <= 2 ? "NEGATIVE"
                    : request.getSatisfactionScore() == 3 ? "NEUTRAL" : "POSITIVE");
        }
        Feedback feedback = create(feedbackRequest);
        if (request.getSatisfactionScore() != null || request.getRecommendationScore() != null
                || (request.getSurveyChoices() != null && !request.getSurveyChoices().isEmpty())) {
            try {
                jdbcTemplate.update("""
                        insert into customer_surveys (feedback_id, customer_id, question, answer, recommendation_score, satisfaction_score)
                        values (?, ?, ?, ?, ?, ?)
                        """, feedback.getId(), customer.getId(), "Mức độ hài lòng và lý do trải nghiệm",
                        objectMapper.writeValueAsString(request.getSurveyChoices() == null ? List.of() : request.getSurveyChoices()),
                        request.getRecommendationScore(), request.getSatisfactionScore());
            } catch (Exception e) {
                throw new IllegalStateException("Không lưu được câu trả lời khảo sát", e);
            }
        }
        return feedback;
    }

    @Transactional
    public Feedback createCustomerSurvey(CrmPrincipal principal, CustomerPortalSurveyRequest request) {
        Long customerId = resolveCustomerId(principal);
        FeedbackRequest feedbackRequest = new FeedbackRequest();
        feedbackRequest.setCustomerId(customerId);
        feedbackRequest.setTopic("Khảo sát trải nghiệm");
        feedbackRequest.setContent(request.content() == null || request.content().isBlank()
                ? "Khảo sát trải nghiệm: hài lòng " + request.satisfactionScore()
                    + "/5, điểm giới thiệu " + request.recommendationScore() + "/10."
                : request.content().trim());
        feedbackRequest.setSentiment(request.satisfactionScore() <= 2 ? "NEGATIVE"
                : request.satisfactionScore() == 3 ? "NEUTRAL" : "POSITIVE");
        Feedback feedback = create(feedbackRequest);
        try {
            jdbcTemplate.update("""
                    insert into customer_surveys (feedback_id, customer_id, question, answer, recommendation_score, satisfaction_score)
                    values (?, ?, ?, ?, ?, ?)
                    """, feedback.getId(), customerId, "Mức độ hài lòng và lý do trải nghiệm",
                    objectMapper.writeValueAsString(request.surveyChoices() == null ? List.of() : request.surveyChoices()),
                    request.recommendationScore(), request.satisfactionScore());
        } catch (Exception e) {
            throw new IllegalStateException("Không lưu được câu trả lời khảo sát", e);
        }
        return feedback;
    }

    @Transactional
    public Feedback update(Long id, FeedbackUpdateRequest request) {
        Feedback feedback = find(id);
        requireStaff(request.getStaffId());
        if (request.getStaffId() != null) feedback.setStaffId(request.getStaffId());
        if (request.getTopic() != null) feedback.setTopic(request.getTopic());
        if (request.getTopics() != null || request.getTopic() != null) {
            feedback.setTopics(normalizeTopics(request.getTopics(), request.getTopic()));
        }
        if (request.getIssueType() != null) feedback.setIssueType(request.getIssueType());
        if (request.getCategory() != null) feedback.setCategory(request.getCategory());
        if (request.getSentiment() != null) feedback.setSentiment(request.getSentiment());
        else if (request.getContent() != null) feedback.setSentiment(sentimentAnalyzer.analyze(request.getContent(),
                request.getRating() == null ? (feedback.getRating() == null ? null : feedback.getRating().intValue()) : request.getRating()));
        if (request.getContent() != null) feedback.setContent(request.getContent());
        if (request.getRating() != null) feedback.setRating(request.getRating().shortValue());
        if (request.getStatus() != null) {
            if ("ESCALATED".equals(request.getStatus()) && !"ESCALATED".equals(feedback.getStatus())) {
                throw new IllegalArgumentException("Dùng chức năng yêu cầu chuyển cấp để gửi duyệt");
            }
            feedback.setStatus(request.getStatus());
            feedback.setClosedAt("CLOSED".equals(request.getStatus()) || "RESOLVED".equals(request.getStatus())
                    ? java.time.LocalDateTime.now() : null);
        }
        if (request.getEscalated() != null) {
            if (request.getEscalated() && !Boolean.TRUE.equals(feedback.getEscalated())) throw new IllegalArgumentException("Dùng chức năng yêu cầu chuyển cấp để gửi duyệt");
            if ("PENDING".equals(feedback.getApprovalStatus())) throw new IllegalArgumentException("Yêu cầu chuyển cấp đang chờ quản lý duyệt");
            feedback.setEscalated(false);
        }
        if (request.getResolution() != null) feedback.setResolution(request.getResolution());
        if (request.getSatisfaction() != null) feedback.setSatisfaction(request.getSatisfaction());
        feedback = feedbackRepository.save(feedback);
        syncNegativeAlert(feedback);
        return feedback;
    }

    @Transactional
    public Feedback requestEscalation(Long id, Long staffId) {
        Feedback feedback = find(id);
        requireStaff(staffId);
        if ("PENDING".equals(feedback.getApprovalStatus())) {
            throw new IllegalArgumentException("Yêu cầu chuyển cấp đang chờ duyệt");
        }
        if ("APPROVED".equals(feedback.getApprovalStatus())) {
            throw new IllegalArgumentException("Yêu cầu chuyển cấp đã được duyệt trước đó");
        }
        feedback.setStaffId(staffId == null ? feedback.getStaffId() : staffId);
        feedback.setEscalated(true);
        feedback.setStatus("ESCALATED");
        feedback.setApprovalStatus("PENDING");
        feedback.setApprovalNote(null);
        feedback.setApprovedBy(null);
        feedback.setApprovedAt(null);
        return feedbackRepository.save(feedback);
    }

    @Transactional
    public Feedback decideEscalation(Long id, FeedbackApprovalRequest request, String actor) {
        Feedback feedback = find(id);
        if (!"PENDING".equals(feedback.getApprovalStatus())) {
            throw new IllegalArgumentException("Phản hồi này không có yêu cầu chuyển cấp đang chờ duyệt");
        }
        boolean approve = "APPROVE".equals(request.getDecision());
        if (!approve && (request.getNote() == null || request.getNote().isBlank())) {
            throw new IllegalArgumentException("Cần ghi lý do khi từ chối chuyển cấp");
        }
        feedback.setApprovalStatus(approve ? "APPROVED" : "REJECTED");
        feedback.setApprovalNote(request.getNote() == null ? null : request.getNote().trim());
        feedback.setApprovedBy(actor);
        feedback.setApprovedAt(java.time.LocalDateTime.now());
        if (!approve) {
            feedback.setEscalated(false);
            feedback.setStatus("IN_PROGRESS");
        }
        return feedbackRepository.save(feedback);
    }

    @Transactional
    public Feedback close(Long id, FeedbackCloseRequest request) {
        Feedback feedback = find(id);
        if (request != null) {
            if (request.getResolution() != null) feedback.setResolution(request.getResolution());
            if (request.getSatisfaction() != null) feedback.setSatisfaction(request.getSatisfaction());
        }
        feedback.setStatus("CLOSED");
        feedback.setClosedAt(java.time.LocalDateTime.now());
        return feedbackRepository.save(feedback);
    }

    @Transactional
    public FeedbackResponse recordResponse(Long feedbackId, FeedbackResponseRequest request) {
        find(feedbackId);
        requireStaff(request.getStaffId());
        FeedbackResponse response = new FeedbackResponse();
        response.setFeedbackId(feedbackId);
        response.setStaffId(request.getStaffId());
        response.setSenderType("STAFF");
        response.setMessage(request.getMessage().trim());
        response.setSentAt(java.time.LocalDateTime.now());
        return responseRepository.save(response);
    }

    @Transactional(readOnly = true)
    public List<FeedbackResponse> getResponses(Long feedbackId) {
        find(feedbackId);
        return responseRepository.findAllByFeedbackIdAndDelFlagFalseOrderBySentAtAsc(feedbackId);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, Object> satisfactionMetrics() {
        return jdbcTemplate.queryForMap("""
                select count(*) filter (where s.satisfaction_score is not null) as csat_responses,
                       coalesce(round(100.0 * count(*) filter (where s.satisfaction_score >= 4)
                           / nullif(count(*) filter (where s.satisfaction_score is not null), 0), 2), 0) as csat_percent,
                       count(*) filter (where s.recommendation_score is not null) as nps_responses,
                       coalesce(round(100.0 * (
                           count(*) filter (where s.recommendation_score >= 9)::numeric
                           - count(*) filter (where s.recommendation_score <= 6)::numeric)
                           / nullif(count(*) filter (where s.recommendation_score is not null), 0), 2), 0) as nps
                from customer_surveys s join feedbacks f on f.id = s.feedback_id
                where f.del_flag = false
                """);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, Object> surveyForFeedback(Long feedbackId) {
        find(feedbackId);
        var rows = jdbcTemplate.queryForList("""
                select s.question, s.answer, s.satisfaction_score as \"satisfactionScore\",
                       s.recommendation_score as \"recommendationScore\", s.created_at as \"createdAt\"
                from customer_surveys s where s.feedback_id = ?
                """, feedbackId);
        if (rows.isEmpty()) return java.util.Map.of();
        var result = new java.util.LinkedHashMap<String, Object>(rows.get(0));
        try { result.put("choices", objectMapper.readValue((String) result.remove("answer"), List.class)); }
        catch (Exception e) { result.put("choices", List.of()); }
        return result;
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> managerNotifications(boolean unreadOnly) {
        String sql = "select n.id, n.feedback_id as \"feedbackId\", f.customer_id as \"customerId\", c.full_name as \"customerName\", n.notification_type as \"type\", n.message, n.created_at as \"createdAt\", n.read_at as \"readAt\" from crm_manager_notifications n join feedbacks f on f.id=n.feedback_id join customers c on c.id=f.customer_id where n.del_flag = false and f.del_flag = false "
                + (unreadOnly ? "and n.read_at is null " : "") + "order by n.created_at desc limit 200";
        return jdbcTemplate.queryForList(sql);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, Object> feedbackSlaSettings() {
        return jdbcTemplate.queryForMap("select max_resolution_hours as \"maxResolutionHours\" from feedback_sla_settings where issue_type = 'DEFAULT'");
    }

    @Transactional
    public void saveFeedbackSla(FeedbackSlaRequest request) {
        jdbcTemplate.update("""
                insert into feedback_sla_settings (issue_type, max_resolution_hours, updated_at)
                values (?, ?, current_timestamp)
                on conflict (issue_type) do update set max_resolution_hours = excluded.max_resolution_hours, updated_at = current_timestamp
                """, "DEFAULT", request.maxResolutionHours());
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> overdueFeedbacks() {
        return jdbcTemplate.queryForList("""
                select f.id as \"feedbackId\", f.customer_id as \"customerId\", c.full_name as \"customerName\",
                       c.phone as \"customerPhone\", f.issue_type as \"issueType\", f.status,
                       f.created_at as \"createdAt\",
                       ceil(extract(epoch from (current_timestamp - f.created_at)) / 3600)::int as \"elapsedHours\",
                       d.max_resolution_hours as \"maxResolutionHours\"
                from feedbacks f
                join customers c on c.id = f.customer_id
                cross join feedback_sla_settings d
                where f.del_flag = false and c.del_flag = false
                  and f.status not in ('RESOLVED', 'CLOSED')
                  and d.issue_type = 'DEFAULT'
                  and f.created_at + make_interval(hours => d.max_resolution_hours) < current_timestamp
                order by f.created_at asc
                limit 200
                """);
    }

    @Transactional
    public int escalateOverdueBySla() {
        List<Long> ids = jdbcTemplate.queryForList("""
                select f.id from feedbacks f cross join feedback_sla_settings d
                where f.del_flag = false and f.status not in ('RESOLVED', 'CLOSED', 'ESCALATED')
                  and coalesce(f.escalated, false) = false and d.issue_type = 'DEFAULT'
                  and f.created_at + make_interval(hours => d.max_resolution_hours) < current_timestamp
                order by f.created_at asc limit 500
                """, Long.class);
        int escalatedCount = 0;
        for (Long id : ids) {
            List<java.util.Map<String, Object>> updated = jdbcTemplate.queryForList("""
                    update feedbacks f
                    set status = 'ESCALATED', escalated = true, approval_status = 'NOT_REQUIRED',
                        approval_note = 'Tự động chuyển cấp theo thời hạn SLA', approved_by = 'SYSTEM_SLA',
                        approved_at = current_timestamp
                    from feedback_sla_settings d
                    where f.id = ? and f.del_flag = false and f.status not in ('RESOLVED', 'CLOSED', 'ESCALATED')
                      and coalesce(f.escalated, false) = false and d.issue_type = 'DEFAULT'
                      and f.created_at + make_interval(hours => d.max_resolution_hours) < current_timestamp
                    returning f.id, f.customer_id
                    """, id);
            if (updated.isEmpty()) continue;
            var row = updated.get(0);
            jdbcTemplate.update("""
                    insert into crm_manager_notifications(feedback_id, notification_type, message)
                    values (?, 'SLA_OVERDUE', ?)
                    on conflict (feedback_id, notification_type) do nothing
                    """, id, "Phản hồi #" + id + " đã quá thời hạn SLA và được tự động chuyển cấp.");
            escalatedCount++;
        }
        return escalatedCount;
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> feedbackSlaReport() {
        return jdbcTemplate.queryForList("""
                select f.staff_id as \"staffId\", coalesce(st.full_name, 'Chưa phân công') as \"staffName\",
                       coalesce(f.issue_type, 'OTHER') as \"issueType\", count(*) as \"totalCases\",
                       count(*) filter (where f.status in ('RESOLVED', 'CLOSED')) as \"closedCases\",
                       count(*) filter (where
                           (f.closed_at is not null and f.closed_at - f.created_at > make_interval(hours => d.max_resolution_hours))
                           or (f.closed_at is null and f.status not in ('RESOLVED', 'CLOSED')
                               and current_timestamp - f.created_at > make_interval(hours => d.max_resolution_hours))) as \"overdueCases\",
                       round((avg(extract(epoch from (f.closed_at - f.created_at)) / 3600)
                           filter (where f.closed_at is not null))::numeric, 1) as \"avgResolutionHours\"
                from feedbacks f
                cross join feedback_sla_settings d
                left join staff st on st.id = f.staff_id
                where f.del_flag = false and d.issue_type = 'DEFAULT'
                  and f.created_at >= current_timestamp - interval '30 days'
                group by f.staff_id, st.full_name, coalesce(f.issue_type, 'OTHER')
                order by \"overdueCases\" desc, \"totalCases\" desc, \"staffName\"
                """);
    }

    @Transactional
    public void markManagerNotificationRead(Long id) {
        int updated = jdbcTemplate.update("update crm_manager_notifications set read_at = coalesce(read_at, current_timestamp) where id = ? and del_flag = false", id);
        if (updated == 0) throw new CrmNotFoundException("Không tìm thấy thông báo ID " + id);
    }

    private void syncNegativeAlert(Feedback feedback) {
        if (!"NEGATIVE".equals(feedback.getSentiment())) {
            jdbcTemplate.update("update crm_manager_notifications set del_flag = true where feedback_id = ? and notification_type = 'NEGATIVE_FEEDBACK' and del_flag = false",
                    feedback.getId());
            return;
        }
        jdbcTemplate.update("""
                insert into crm_manager_notifications (feedback_id, notification_type, message)
                values (?, 'NEGATIVE_FEEDBACK', ?)
                on conflict (feedback_id, notification_type) do update
                    set message = excluded.message, del_flag = false, read_at = null
                """, feedback.getId(), "Có phản hồi tiêu cực cần theo dõi (phản hồi #" + feedback.getId() + ")");
    }

    @Transactional
    public FeedbackResponse customerRespond(CrmPrincipal principal, Long feedbackId, CustomerFeedbackReplyRequest request) {
        Long customerId = resolveCustomerId(principal);
        Feedback feedback = feedbackRepository.findByIdAndCustomerIdAndDelFlagFalse(feedbackId, customerId)
                .orElseThrow(() -> new CrmNotFoundException("Không tìm thấy khiếu nại hoặc góp ý của bạn"));

        FeedbackResponse response = new FeedbackResponse();
        response.setFeedbackId(feedbackId);
        response.setStaffId(null);
        response.setSenderType("CUSTOMER");
        response.setMessage(request.getMessage().trim());
        response.setSentAt(java.time.LocalDateTime.now());
        response = responseRepository.save(response);

        // A customer reply puts a new or completed case back into the staff work queue.
        if ("NEW".equals(feedback.getStatus()) || "CLOSED".equals(feedback.getStatus())
                || "RESOLVED".equals(feedback.getStatus())) {
            feedback.setStatus("IN_PROGRESS");
            feedback.setClosedAt(null);
            feedbackRepository.save(feedback);
        }
        return response;
    }

    private Long resolveCustomerId(CrmPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new org.springframework.security.access.AccessDeniedException("Không xác định được tài khoản khách hàng; vui lòng đăng nhập lại");
        }
        return customerPortalRepository.findActiveCustomerIdByUserId(principal.userId())
                .filter(id -> id > 0)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Tài khoản chưa được liên kết với hồ sơ khách hàng"));
    }

    @Transactional
    public void delete(Long id) {
        Feedback feedback = find(id);
        feedback.setDelFlag(true);
        feedback.setDelUser(null);
        feedbackRepository.save(feedback);
    }

    private Feedback find(Long id) {
        return feedbackRepository.findById(id).orElseThrow(() -> new CrmNotFoundException("Không tìm thấy phản hồi ID " + id));
    }

    private void requireCustomer(Long id) {
        if (!customerRepository.existsById(id)) throw new CrmNotFoundException("Không tìm thấy khách hàng ID " + id);
    }

    private void requireStaff(Long id) {
        if (id == null) return;
        Number count = (Number) entityManager.createNativeQuery("select count(*) from staff where id = :id and del_flag = false")
                .setParameter("id", id).getSingleResult();
        if (count.longValue() == 0) throw new CrmNotFoundException("Không tìm thấy nhân viên ID " + id);
    }

    private java.util.Set<String> normalizeTopics(List<String> topics, String legacyTopic) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        if (topics != null) {
            for (String value : topics) {
                if (value == null || value.isBlank()) continue;
                String topic = value.trim();
                if (topic.length() > 100) throw new IllegalArgumentException("Mỗi chủ đề tối đa 100 ký tự");
                normalized.add(topic);
            }
        }
        if (legacyTopic != null && !legacyTopic.isBlank()) normalized.add(legacyTopic.trim());
        if (normalized.size() > 10) throw new IllegalArgumentException("Tối đa 10 chủ đề cho mỗi phản hồi");
        return normalized;
    }
}
