package com.coffeeshop.crm.repository;

import com.coffeeshop.crm.dto.response.CustomerQualityResponse.CustomerQualityItem;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Repository
public class CustomerQualityRepository {
    private static final String EMAIL_ISSUE = "(c.email is null or trim(c.email) = '' or c.email !~* '^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$')";
    private static final String BIRTH_ISSUE = "(c.date_of_birth is null or c.date_of_birth > current_date)";
    private static final String GENDER_ISSUE = "(c.gender is null or trim(c.gender) = '' or upper(trim(c.gender)) not in ('MALE', 'FEMALE', 'OTHER'))";
    private static final String ALL_ISSUES = "(" + EMAIL_ISSUE + " or " + BIRTH_ISSUE + " or " + GENDER_ISSUE + ")";

    @PersistenceContext private EntityManager entityManager;

    public List<CustomerQualityItem> findCustomers(String field, int page, int size) {
        String sql = "select c.id, c.full_name, c.phone, c.email, c.date_of_birth, c.gender "
                + "from customers c where c.del_flag = false and " + condition(field)
                + " order by c.id desc limit :size offset :offset";
        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("size", size);
        query.setParameter("offset", (long) page * size);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows.stream().map(this::toItem).toList();
    }

    public long countCustomers(String field) {
        Query query = entityManager.createNativeQuery("select count(*) from customers c where c.del_flag = false and " + condition(field));
        return ((Number) query.getSingleResult()).longValue();
    }

    private CustomerQualityItem toItem(Object[] row) {
        Long id = ((Number) row[0]).longValue();
        String fullName = (String) row[1];
        String phone = (String) row[2];
        String email = (String) row[3];
        LocalDate dateOfBirth = row[4] == null ? null
                : row[4] instanceof Date sqlDate ? sqlDate.toLocalDate() : (LocalDate) row[4];
        String gender = (String) row[5];
        List<String> issues = new ArrayList<>();
        if (email == null || email.isBlank()) issues.add("Thiếu email");
        else if (!email.trim().matches("(?i)^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$")) issues.add("Email chưa đúng định dạng");
        if (dateOfBirth == null) issues.add("Thiếu ngày sinh");
        else if (dateOfBirth.isAfter(java.time.LocalDate.now())) issues.add("Ngày sinh nằm trong tương lai");
        if (gender == null || gender.isBlank()) issues.add("Thiếu giới tính");
        else if (!List.of("MALE", "FEMALE", "OTHER").contains(gender.trim().toUpperCase())) issues.add("Giới tính chưa chuẩn hóa");
        int qualityScore = Math.max(0, (int) Math.round(100.0 * (3 - issues.size()) / 3));
        return new CustomerQualityItem(id, fullName, phone, email, dateOfBirth, gender, qualityScore, List.copyOf(issues));
    }

    private static String condition(String field) {
        return switch (field) {
            case "EMAIL" -> EMAIL_ISSUE;
            case "DATE_OF_BIRTH" -> BIRTH_ISSUE;
            case "GENDER" -> GENDER_ISSUE;
            default -> ALL_ISSUES;
        };
    }
}
