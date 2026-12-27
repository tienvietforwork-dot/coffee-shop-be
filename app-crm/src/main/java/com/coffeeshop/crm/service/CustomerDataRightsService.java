package com.coffeeshop.crm.service;

import com.coffeeshop.crm.dto.request.CustomerDataRightsRequest;
import com.coffeeshop.crm.dto.request.CustomerDataRightsReviewRequest;
import com.coffeeshop.crm.exception.CrmNotFoundException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC-122: customer requests to access, correct, or delete personal CRM data. */
@Service
@RequiredArgsConstructor
public class CustomerDataRightsService {
    private static final Set<String> CORRECTABLE_FIELDS = Set.of("DATE_OF_BIRTH", "GENDER", "DESCRIPTION");
    private static final Set<String> GENDERS = Set.of("MALE", "FEMALE", "OTHER");

    private final JdbcTemplate jdbc;
    private final CustomerRetentionService retentionService;
    private final CustomerAuditService auditService;

    public List<Map<String, Object>> mine(String username) {
        long customerId = customerId(username);
        return jdbc.queryForList(requestSelect(false) + " where r.customer_id=? order by " +
                "case r.status when 'NEED_INFO' then 0 when 'IN_REVIEW' then 1 when 'SUBMITTED' then 2 " +
                "when 'WAITING_ACCOUNT_CLOSURE' then 3 else 4 end,r.requested_at desc,r.id desc", customerId);
    }

    @Transactional
    public Map<String, Object> submit(String username, CustomerDataRightsRequest request) {
        long customerId = customerId(username);
        String scopes = validateAndEncodeRequest(request, customerId);
        Boolean pending = jdbc.queryForObject("""
                select exists(select 1 from crm_customer_data_rights_requests
                where customer_id=? and request_type=? and status in
                ('SUBMITTED','IN_REVIEW','NEED_INFO','WAITING_ACCOUNT_CLOSURE'))
                """, Boolean.class, customerId, request.requestType());
        if (Boolean.TRUE.equals(pending))
            throw new IllegalArgumentException("Bạn đã có yêu cầu cùng loại đang được xử lý; hãy trả lời trong yêu cầu đó");

        String requestedValue = clean(request.requestedValue());
        if ("GENDER".equals(request.requestField()) && requestedValue != null) requestedValue = requestedValue.toUpperCase();
        Long id = jdbc.queryForObject("""
                insert into crm_customer_data_rights_requests
                    (customer_id,request_type,details,scope_codes,request_field,current_value,requested_value,
                     delete_confirmed)
                values (?,?,?,?,?,?,?,?) returning id
                """, Long.class, customerId, request.requestType(), clean(request.details()), scopes,
                request.requestField(), currentValue(customerId, request.requestField()), requestedValue,
                Boolean.TRUE.equals(request.deleteConfirmed()));
        auditService.record(customerId, "DATA_RIGHTS_REQUESTED", "CRM_DATA_RIGHTS",
                Map.of("requestId", id, "requestType", request.requestType()));
        return request(id, false);
    }

    public List<Map<String, Object>> messagesMine(long id, String username) {
        ensureOwned(id, username);
        return messages(id);
    }

    @Transactional
    public void markMessagesReadByCustomer(long id, String username) {
        ensureOwned(id, username);
        jdbc.update("""
                update crm_customer_data_rights_messages set read_at=current_timestamp
                where request_id=? and sender_type='STAFF' and read_at is null
                """, id);
    }

    @Transactional
    public List<Map<String, Object>> reply(long id, String username, String text) {
        Map<String, Object> row = ensureOwned(id, username);
        if (isTerminal(String.valueOf(row.get("status")))) throw new IllegalArgumentException("Yêu cầu này đã được kết thúc");
        addMessage(id, "CUSTOMER", username, text);
        String oldStatus = String.valueOf(row.get("status"));
        if ("NEED_INFO".equals(oldStatus)) moveStatus(id, "IN_REVIEW");
        auditService.record(((Number) row.get("customerId")).longValue(), "DATA_RIGHTS_CUSTOMER_REPLIED",
                "CRM_DATA_RIGHTS", Map.of("requestId", id));
        return messages(id);
    }

    public List<Map<String, Object>> list(String status) {
        String base = requestSelect(true);
        if ("OPEN".equalsIgnoreCase(status)) {
            return jdbc.queryForList(base + " where r.status in ('SUBMITTED','IN_REVIEW','NEED_INFO','WAITING_ACCOUNT_CLOSURE') " +
                    "order by case r.status when 'NEED_INFO' then 0 when 'SUBMITTED' then 1 when 'IN_REVIEW' then 2 " +
                    "when 'WAITING_ACCOUNT_CLOSURE' then 3 else 4 end,r.requested_at desc,r.id desc limit 500");
        }
        if (status == null || status.isBlank()) {
            return jdbc.queryForList(base + " order by case r.status when 'NEED_INFO' then 0 when 'SUBMITTED' then 1 " +
                    "when 'IN_REVIEW' then 2 when 'WAITING_ACCOUNT_CLOSURE' then 3 else 4 end,r.requested_at desc,r.id desc limit 500");
        }
        return jdbc.queryForList(base + " where r.status=? order by r.requested_at desc,r.id desc limit 500", status);
    }

    @Transactional
    public Map<String, Object> review(long id, CustomerDataRightsReviewRequest request, String actor) {
        Map<String, Object> current = request(id, true);
        String oldStatus = String.valueOf(current.get("status"));
        String newStatus = request.status();
        if (isTerminal(oldStatus)) throw new IllegalArgumentException("Yêu cầu này đã được xử lý xong");
        String type = String.valueOf(current.get("requestType"));
        boolean activeAccount = Boolean.TRUE.equals(current.get("activeLoginAccount"));

        if ("WAITING_ACCOUNT_CLOSURE".equals(newStatus) && (!"DELETE".equals(type) || !activeAccount))
            throw new IllegalArgumentException("Chỉ chuyển sang chờ xử lý tài khoản khi yêu cầu xóa có tài khoản đăng nhập còn hoạt động");
        if ("COMPLETED".equals(newStatus) && "DELETE".equals(type)) {
            if (activeAccount) throw new IllegalArgumentException("Tài khoản còn hoạt động; chưa thể ẩn danh hồ sơ");
            Boolean anonymized = jdbc.queryForObject("select crm_anonymized_at is not null from customers where id=?",
                    Boolean.class, current.get("customerId"));
            if (!Boolean.TRUE.equals(anonymized))
                throw new IllegalArgumentException("Hãy ẩn danh hồ sơ bằng thao tác riêng trước khi hoàn tất yêu cầu xóa dữ liệu");
        }
        if (List.of("REJECTED", "PARTIALLY_REJECTED").contains(newStatus) && blank(request.resolutionNote()))
            throw new IllegalArgumentException("Ghi rõ kết luận và lý do gửi khách");
        if ("NEED_INFO".equals(newStatus) && blank(request.resolutionNote()))
            throw new IllegalArgumentException("Ghi rõ câu hỏi gửi khách hoặc dùng phần Trao đổi với khách");

        String conclusion = List.of("COMPLETED", "PARTIALLY_REJECTED", "REJECTED").contains(newStatus)
                ? clean(request.resolutionNote()) : null;
        jdbc.update("""
                update crm_customer_data_rights_requests
                set resolution_note=?,reviewed_by=?,reviewed_at=current_timestamp where id=?
                """, conclusion, safeActor(actor), id);
        moveStatus(id, newStatus);
        if (("NEED_INFO".equals(newStatus) || "WAITING_ACCOUNT_CLOSURE".equals(newStatus)) && !blank(request.resolutionNote()))
            addMessage(id, "STAFF", actor, request.resolutionNote().trim());
        auditService.record(((Number) current.get("customerId")).longValue(), "DATA_RIGHTS_STATUS_CHANGED",
                "CRM_DATA_RIGHTS", Map.of("requestId", id, "from", oldStatus, "to", newStatus));
        return request(id, true);
    }

    public List<Map<String, Object>> messagesForStaff(long id) {
        request(id, true);
        return messages(id);
    }

    @Transactional
    public void markMessagesReadByStaff(long id, String actor) {
        Map<String, Object> current = request(id, true);
        jdbc.update("""
                update crm_customer_data_rights_messages set read_at=current_timestamp
                where request_id=? and sender_type='CUSTOMER' and read_at is null
                """, id);
        auditService.record(((Number) current.get("customerId")).longValue(), "DATA_RIGHTS_MESSAGES_READ",
                "CRM_DATA_RIGHTS", Map.of("requestId", id));
    }

    @Transactional
    public List<Map<String, Object>> replyAsStaff(long id, String actor, String text, boolean needsCustomerReply) {
        Map<String, Object> current = request(id, true);
        String oldStatus = String.valueOf(current.get("status"));
        if (isTerminal(oldStatus)) throw new IllegalArgumentException("Yêu cầu này đã được kết thúc");
        addMessage(id, "STAFF", actor, text);
        if (needsCustomerReply && !"WAITING_ACCOUNT_CLOSURE".equals(oldStatus)) moveStatus(id, "NEED_INFO");
        else if (!needsCustomerReply && "NEED_INFO".equals(oldStatus)) moveStatus(id, "IN_REVIEW");
        auditService.record(((Number) current.get("customerId")).longValue(), "DATA_RIGHTS_STAFF_REPLIED",
                "CRM_DATA_RIGHTS", Map.of("requestId", id, "needsCustomerReply", needsCustomerReply));
        return messages(id);
    }

    @Transactional
    public Map<String, Object> anonymizeDeleteRequest(long id, String actor) {
        Map<String, Object> current = request(id, true);
        if (!"DELETE".equals(current.get("requestType"))) throw new IllegalArgumentException("Chỉ yêu cầu xóa dữ liệu mới có thao tác ẩn danh");
        if (isTerminal(String.valueOf(current.get("status")))) throw new IllegalArgumentException("Yêu cầu này đã được kết thúc");
        long customerId = ((Number) current.get("customerId")).longValue();
        if (Boolean.TRUE.equals(current.get("activeLoginAccount"))) {
            moveStatus(id, "WAITING_ACCOUNT_CLOSURE");
            addMessage(id, "STAFF", actor,
                    "Tài khoản đăng nhập còn hoạt động. CRM chưa ẩn danh hồ sơ; vui lòng xử lý tài khoản theo luồng tài khoản hiện có.");
            auditService.record(customerId, "DATA_RIGHTS_WAITING_FOR_ACCOUNT", "CRM_DATA_RIGHTS", Map.of("requestId", id));
            return request(id, true);
        }
        Map<String, Object> result = retentionService.anonymizeForDataRights(customerId, actor);
        String note = Boolean.TRUE.equals(result.get("alreadyAnonymized"))
                ? "Hồ sơ đã được ẩn danh từ trước. Mã hồ sơ và liên kết đơn hàng được giữ lại."
                : "Đã ẩn danh thông tin CRM. Điểm tích lũy đã được đưa về 0; mã hồ sơ và liên kết đơn hàng được giữ lại.";
        jdbc.update("""
                update crm_customer_data_rights_requests set status='COMPLETED',resolution_note=?,
                    reviewed_by=?,reviewed_at=current_timestamp where id=?
                """, note, safeActor(actor), id);
        addMessage(id, "STAFF", actor, note);
        auditService.record(customerId, "DATA_RIGHTS_ANONYMIZED", "CRM_DATA_RIGHTS", Map.of("requestId", id));
        return request(id, true);
    }

    private String validateAndEncodeRequest(CustomerDataRightsRequest request, long customerId) {
        List<String> scopes = request.scopeCodes() == null ? List.of() : request.scopeCodes().stream().distinct().toList();
        if (!scopes.isEmpty()) throw new IllegalArgumentException("Phạm vi xem dữ liệu không còn nhận yêu cầu mới; khách có thể xem trong tài khoản");
        if ("CORRECT".equals(request.requestType())) {
            if (!CORRECTABLE_FIELDS.contains(request.requestField()))
                throw new IllegalArgumentException("Trường này không thuộc danh sách dữ liệu CRM có thể yêu cầu sửa");
            if (blank(request.requestedValue())) throw new IllegalArgumentException("Nhập giá trị mới cần sửa");
            validateRequestedValue(request.requestField(), request.requestedValue().trim());
            return null;
        }
        if (!blank(request.requestField()) || !blank(request.requestedValue()))
            throw new IllegalArgumentException("Yêu cầu xóa không nhận trường cần sửa");
        if (!Boolean.TRUE.equals(request.deleteConfirmed()))
            throw new IllegalArgumentException("Xác nhận bạn đã hiểu dữ liệu CRM sau khi ẩn danh không thể khôi phục");
        if ("DELETE".equals(request.requestType())) return null;
        throw new IllegalArgumentException("Loại yêu cầu không được hỗ trợ");
    }

    private void validateRequestedValue(String field, String value) {
        if ("DATE_OF_BIRTH".equals(field)) {
            try {
                if (LocalDate.parse(value).isAfter(LocalDate.now())) throw new IllegalArgumentException("Ngày sinh không thể nằm trong tương lai");
            } catch (java.time.format.DateTimeParseException ex) {
                throw new IllegalArgumentException("Ngày sinh phải có định dạng YYYY-MM-DD");
            }
        } else if ("GENDER".equals(field) && !GENDERS.contains(value.toUpperCase())) {
            throw new IllegalArgumentException("Chọn giới tính hợp lệ");
        } else if ("DESCRIPTION".equals(field) && value.length() > 10000) {
            throw new IllegalArgumentException("Mô tả không được vượt quá 10000 ký tự");
        }
    }

    private String currentValue(long customerId, String field) {
        if (blank(field)) return null;
        String column = switch (field) {
            case "DATE_OF_BIRTH" -> "date_of_birth::text";
            case "GENDER" -> "gender";
            case "DESCRIPTION" -> "description";
            default -> throw new IllegalArgumentException("Trường cần sửa không hợp lệ");
        };
        List<String> values = jdbc.query("select " + column + " from customers where id=?",
                (rs, row) -> rs.getString(1), customerId);
        if (values.isEmpty()) throw new CrmNotFoundException("Không tìm thấy hồ sơ khách hàng");
        return values.get(0);
    }

    private String requestSelect(boolean includeCustomer) {
        String customerFields = includeCustomer
                ? "r.customer_id as \"customerId\",c.full_name as \"customerName\",c.phone,c.email, " +
                  "exists(select 1 from users u where u.customer_id=r.customer_id and u.active=true and u.del_flag=false) as \"activeLoginAccount\", "
                : "";
        String customerJoin = includeCustomer ? "join customers c on c.id=r.customer_id" : "";
        return """
                select r.id,%s r.request_type as "requestType",r.details,r.scope_codes as "scopeCodes",
                       r.request_field as "requestField",r.current_value as "currentValue",
                       r.requested_value as "requestedValue",r.delete_confirmed as "deleteConfirmed",
                       r.status,r.resolution_note as "resolutionNote",r.requested_at as "requestedAt",
                       r.reviewed_by as "reviewedBy",r.reviewed_at as "reviewedAt",
                       (select count(*) from crm_customer_data_rights_messages m where m.request_id=r.id and m.sender_type='STAFF' and m.read_at is null) as "customerUnreadCount",
                       (select count(*) from crm_customer_data_rights_messages m where m.request_id=r.id and m.sender_type='CUSTOMER' and m.read_at is null) as "staffUnreadCount",
                       (select m.message from crm_customer_data_rights_messages m where m.request_id=r.id and m.sender_type='STAFF' order by m.sent_at desc,m.id desc limit 1) as "latestStaffMessage"
                from crm_customer_data_rights_requests r %s
                """.formatted(customerFields, customerJoin);
    }

    private long customerId(String username) {
        List<Long> ids = jdbc.query("select customer_id from users where username=? and active=true and del_flag=false and customer_id is not null",
                (rs, row) -> rs.getLong(1), username);
        if (ids.isEmpty()) throw new CrmNotFoundException("Tài khoản chưa liên kết hồ sơ khách hàng");
        return ids.get(0);
    }

    private Map<String, Object> ensureOwned(long id, String username) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select r.id,r.status,r.request_type as "requestType",r.customer_id as "customerId"
                from crm_customer_data_rights_requests r
                where r.id=? and r.customer_id=?
                """, id, customerId(username));
        if (rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy yêu cầu quyền dữ liệu");
        return rows.get(0);
    }

    private Map<String, Object> request(long id, boolean includeCustomer) {
        String customerFields = includeCustomer
                ? "r.customer_id as \"customerId\",c.full_name as \"customerName\",c.phone,c.email, " +
                  "exists(select 1 from users u where u.customer_id=r.customer_id and u.active=true and u.del_flag=false) as \"activeLoginAccount\", "
                : "";
        String customerJoin = includeCustomer ? "join customers c on c.id=r.customer_id" : "";
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select r.id,%s r.request_type as "requestType",r.details,r.scope_codes as "scopeCodes",
                       r.request_field as "requestField",r.current_value as "currentValue",
                       r.requested_value as "requestedValue",r.delete_confirmed as "deleteConfirmed",
                       r.status,r.resolution_note as "resolutionNote",r.requested_at as "requestedAt",
                       r.reviewed_by as "reviewedBy",r.reviewed_at as "reviewedAt"
                from crm_customer_data_rights_requests r %s where r.id=?
                """.formatted(customerFields, customerJoin), id);
        if (rows.isEmpty()) throw new CrmNotFoundException("Không tìm thấy yêu cầu quyền dữ liệu");
        return rows.get(0);
    }

    private List<Map<String, Object>> messages(long id) {
        return jdbc.queryForList("""
                select id,sender_type as "senderType",sender_name as "senderName",message,
                       sent_at as "sentAt",read_at as "readAt"
                from crm_customer_data_rights_messages where request_id=? order by sent_at,id
                """, id);
    }

    private void addMessage(long id, String senderType, String sender, String text) {
        if (blank(text)) throw new IllegalArgumentException("Nhập nội dung trao đổi");
        String safeSender = sender == null || sender.isBlank() ? "system" : sender.substring(0, Math.min(sender.length(), 100));
        jdbc.update("insert into crm_customer_data_rights_messages(request_id,sender_type,sender_name,message) values (?,?,?,?)",
                id, senderType, safeSender, text.trim());
    }

    private void moveStatus(long id, String newStatus) {
        jdbc.update("update crm_customer_data_rights_requests set status=? where id=?", newStatus, id);
    }

    private boolean isTerminal(String status) {
        return List.of("COMPLETED", "REJECTED", "PARTIALLY_REJECTED").contains(status);
    }

    private String clean(String value) { return blank(value) ? null : value.trim(); }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private String safeActor(String actor) {
        if (actor == null || actor.isBlank()) return "system";
        return actor.length() <= 100 ? actor : actor.substring(0, 100);
    }
}
