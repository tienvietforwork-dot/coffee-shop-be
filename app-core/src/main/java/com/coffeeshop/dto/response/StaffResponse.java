package com.coffeeshop.dto.response;

import com.coffeeshop.entity.Staff;
import com.coffeeshop.entity.enums.WorkStatus;

import java.time.LocalDate;
import java.util.List;

/**
 * Nhân viên; phần tổng hợp chỉ có ở danh sách (màn Nhân viên), null ở chỗ khác:
 * tài khoản đăng nhập liên kết + role, ca tháng này (đã xếp / đã chấm vào / đi muộn) và số đơn đã xử lý trong tháng.
 */
public record StaffResponse(Long id, String fullName, String position, String phone, String email,
                            LocalDate hireDate, WorkStatus workStatus,
                            String username, List<String> roles, Boolean accountActive,
                            Integer monthShifts, Integer monthWorked, Integer monthLate, Long monthOrders) {

    public record Summary(String username, List<String> roles, Boolean accountActive,
                          int monthShifts, int monthWorked, int monthLate, long monthOrders) {
    }

    public static StaffResponse from(Staff s) {
        return new StaffResponse(s.getId(), s.getFullName(), s.getPosition(), s.getPhone(), s.getEmail(),
                s.getHireDate(), s.getWorkStatus(), null, null, null, null, null, null, null);
    }

    public static StaffResponse from(Staff s, Summary m) {
        return new StaffResponse(s.getId(), s.getFullName(), s.getPosition(), s.getPhone(), s.getEmail(),
                s.getHireDate(), s.getWorkStatus(), m.username(), m.roles(), m.accountActive(),
                m.monthShifts(), m.monthWorked(), m.monthLate(), m.monthOrders());
    }
}
