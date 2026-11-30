package com.coffeeshop.service;

import com.coffeeshop.dto.request.StaffRequest;
import com.coffeeshop.dto.response.StaffResponse;
import com.coffeeshop.entity.ShiftAssignment;
import com.coffeeshop.entity.Staff;
import com.coffeeshop.entity.User;
import com.coffeeshop.entity.enums.WorkStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.OrderRepository;
import com.coffeeshop.repository.ShiftAssignmentRepository;
import com.coffeeshop.repository.StaffRepository;
import com.coffeeshop.repository.UserRepository;
import com.coffeeshop.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class StaffService {

    private final StaffRepository staffRepository;
    private final UserRepository userRepository;
    private final ShiftAssignmentRepository assignmentRepository;
    private final OrderRepository orderRepository;

    /** danh sách nhân viên kèm tài khoản + role, ca tháng này và số đơn đã xử lý trong tháng */
    @Transactional(readOnly = true)
    public List<StaffResponse> findAll() {
        Map<Long, User> accounts = new HashMap<>();
        for (User u : userRepository.findAllWithRoles()) {
            if (u.getStaff() != null) accounts.put(u.getStaff().getId(), u);
        }
        LocalDate first = LocalDate.now().withDayOfMonth(1);
        LocalDate last = first.plusMonths(1).minusDays(1);
        Map<Long, List<ShiftAssignment>> shifts = new HashMap<>();
        for (ShiftAssignment a : assignmentRepository.findBetween(first, last, null)) {
            shifts.computeIfAbsent(a.getStaff().getId(), k -> new ArrayList<>()).add(a);
        }
        Map<Long, Long> orders = new HashMap<>();
        for (Object[] row : orderRepository.countByStaffBetween(first.atStartOfDay(), last.plusDays(1).atStartOfDay())) {
            orders.put((Long) row[0], ((Number) row[1]).longValue());
        }
        return staffRepository.findAllByOrderByFullNameAsc().stream().map(s -> {
            User u = accounts.get(s.getId());
            List<ShiftAssignment> list = shifts.getOrDefault(s.getId(), List.of());
            return StaffResponse.from(s, new StaffResponse.Summary(
                    u == null ? null : u.getUsername(),
                    u == null ? List.of() : u.getUserRoles().stream().map(ur -> ur.getRole().getCode()).toList(),
                    u == null ? null : u.isActive(),
                    (int) list.stream().filter(a -> a.getLeaveType() == null).count(),
                    (int) list.stream().filter(a -> a.getCheckInAt() != null).count(),
                    (int) list.stream().filter(a -> a.lateMinutes() > 0).count(),
                    orders.getOrDefault(s.getId(), 0L)));
        }).toList();
    }

    @Transactional
    public StaffResponse create(StaffRequest request) {
        if (staffRepository.existsByPhone(request.phone())) {
            throw new BadRequestException("Số điện thoại đã được dùng: " + request.phone());
        }
        Staff staff = Staff.builder().build();
        apply(staff, request);
        return StaffResponse.from(staffRepository.save(staff));
    }

    @Transactional
    public StaffResponse update(Long id, StaffRequest request) {
        Staff staff = get(id);
        if (!staff.getPhone().equals(request.phone()) && staffRepository.existsByPhone(request.phone())) {
            throw new BadRequestException("Số điện thoại đã được dùng: " + request.phone());
        }
        apply(staff, request);
        return StaffResponse.from(staff);
    }

    /** Staff referenced by orders / history are kept; mark them RESIGNED instead of deleting. */
    @Transactional
    public void delete(Long id) {
        get(id).setWorkStatus(WorkStatus.RESIGNED);
    }

    /** Employee record of the logged-in account – recorded on orders, incidents (null if none). */
    Staff current() {
        Long id = CurrentUser.staffId();
        return id == null ? null : staffRepository.findById(id).orElse(null);
    }

    Staff get(Long id) {
        return staffRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên: " + id));
    }

    private void apply(Staff staff, StaffRequest request) {
        staff.setFullName(request.fullName().trim());
        staff.setPosition(request.position());
        staff.setPhone(request.phone().trim());
        staff.setEmail(request.email() == null || request.email().isBlank() ? null : request.email().trim());
        staff.setHireDate(request.hireDate());
        if (request.workStatus() != null) staff.setWorkStatus(request.workStatus());
    }
}
