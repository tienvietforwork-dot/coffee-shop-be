package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.request.VoucherTemplateRequest;
import com.coffeeshop.promotions.dto.response.VoucherDetailResponse;
import com.coffeeshop.promotions.dto.response.VoucherTemplateResponse;
import com.coffeeshop.promotions.entity.Customer;
import com.coffeeshop.promotions.entity.CustomerGroup;
import com.coffeeshop.promotions.entity.Order;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.VoucherDetail;
import com.coffeeshop.promotions.entity.VoucherTemplates;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import com.coffeeshop.promotions.entity.enums.VoucherTemplateCustomerType;
import com.coffeeshop.promotions.entity.enums.VoucherTemplateOrderType;
import com.coffeeshop.promotions.entity.enums.VoucherTemplatesStatus;
import com.coffeeshop.promotions.repository.CustomerGroupMemberRepository;
import com.coffeeshop.promotions.repository.CustomerGroupRepository;
import com.coffeeshop.promotions.repository.CustomerRepository;
import com.coffeeshop.promotions.repository.OrderRepository;
import com.coffeeshop.promotions.repository.VoucherDetailRepository;
import com.coffeeshop.promotions.repository.VoucherRepository;
import com.coffeeshop.promotions.repository.VoucherTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class VoucherTemplateService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String CODE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private final VoucherTemplateRepository voucherTemplateRepository;
    private final VoucherRepository voucherRepository;
    private final CustomerGroupRepository customerGroupRepository;
    private final CustomerGroupMemberRepository customerGroupMemberRepository;
    private final CustomerRepository customerRepository;
    private final OrderRepository orderRepository;
    private final VoucherDetailRepository voucherDetailRepository;

    @Transactional(readOnly = true)
    public List<VoucherTemplateResponse> getAll() {
        return voucherTemplateRepository.findAll().stream()
                .sorted(Comparator.comparing((VoucherTemplates v) -> getStatusPriority(v.getStatus())))
                .map(VoucherTemplateResponse::new)
                .collect(Collectors.toList());
    }

    @Transactional
    public VoucherTemplateResponse createVoucherTemplate(VoucherTemplateRequest request) {
        Voucher voucher = findVoucherById(request.getVoucherId());
        CustomerGroup customerGroup = resolveCustomerGroup(request);
        validateTemplateRequest(request, customerGroup);

        VoucherTemplates voucherTemplate = VoucherTemplates.builder()
                .name(request.getName().trim())
                .voucher(voucher)
                .customerType(request.getCustomerType())
                .customerGroup(customerGroup)
                .orderType(request.getOrderType())
                .completedOrderCount(request.getCompletedOrderCount())
                .minOrderAmount(request.getMinOrderAmount())
                .requiredPoints(request.getRequiredPoints())
                .maxQuantity(request.getMaxQuantity())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .status(VoucherTemplatesStatus.DRAFT)
                .build();

        VoucherTemplates saved = voucherTemplateRepository.save(voucherTemplate);
        return new VoucherTemplateResponse(saved);
    }

    @Transactional
    public VoucherTemplateResponse updateVoucherTemplate(Long id, VoucherTemplateRequest request) {
        VoucherTemplates template = findVoucherTemplateById(id);
        if (template.getStatus() == VoucherTemplatesStatus.ENDED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể sửa mẫu nhiệm vụ đã kết thúc");
        }

        Voucher voucher = findVoucherById(request.getVoucherId());
        CustomerGroup customerGroup = resolveCustomerGroup(request);
        validateTemplateRequest(request, customerGroup);

        template.setName(request.getName().trim());
        template.setVoucher(voucher);
        template.setCustomerType(request.getCustomerType());
        template.setCustomerGroup(customerGroup);
        template.setOrderType(request.getOrderType());
        template.setCompletedOrderCount(request.getCompletedOrderCount());
        template.setMinOrderAmount(request.getMinOrderAmount());
        template.setRequiredPoints(request.getRequiredPoints());
        template.setMaxQuantity(request.getMaxQuantity());
        template.setStartDate(request.getStartDate());
        template.setEndDate(request.getEndDate());

        VoucherTemplates updated = voucherTemplateRepository.save(template);
        return new VoucherTemplateResponse(updated);
    }

    @Transactional
    public void activeVoucherTemplate(Long id) {
        VoucherTemplates template = findVoucherTemplateById(id);
        if (template.getStatus() != VoucherTemplatesStatus.DRAFT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể kích hoạt khi nhiệm vụ voucher đang ở trạng thái DRAFT"
            );
        }

        LocalDateTime now = LocalDateTime.now();
        if (template.getStartDate() != null && template.getEndDate() != null
                && !template.getEndDate().isAfter(template.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate phải sau startDate");
        }
        if (template.getEndDate() != null && now.isAfter(template.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhiệm vụ voucher đã hết hạn, không thể kích hoạt");
        }

        Voucher voucher = template.getVoucher();
        if (voucher == null || voucher.getStatus() != PromotionStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ có thể kích hoạt nhiệm vụ voucher khi voucher gắn kèm đang ở trạng thái ACTIVE"
            );
        }

        template.setStatus(VoucherTemplatesStatus.ACTIVE);
        voucherTemplateRepository.save(template);
    }

    @Transactional
    public void endVoucherTemplate(Long id) {
        VoucherTemplates template = findVoucherTemplateById(id);
        if (template.getStatus() != VoucherTemplatesStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể kết thúc khi nhiệm vụ voucher đang ở trạng thái ACTIVE"
            );
        }

        template.setStatus(VoucherTemplatesStatus.ENDED);
        voucherTemplateRepository.save(template);
    }

    @Transactional
    public VoucherTemplateResponse cloneVoucherTemplate(Long id) {
        VoucherTemplates template = findVoucherTemplateById(id);

        VoucherTemplates cloned = VoucherTemplates.builder()
                .name(template.getName())
                .voucher(template.getVoucher())
                .customerType(template.getCustomerType())
                .customerGroup(template.getCustomerGroup())
                .orderType(template.getOrderType())
                .completedOrderCount(template.getCompletedOrderCount())
                .minOrderAmount(template.getMinOrderAmount())
                .requiredPoints(template.getRequiredPoints())
                .maxQuantity(template.getMaxQuantity())
                .startDate(template.getStartDate())
                .endDate(template.getEndDate())
                .status(VoucherTemplatesStatus.DRAFT)
                .build();

        VoucherTemplates saved = voucherTemplateRepository.save(cloned);
        return new VoucherTemplateResponse(saved);
    }

    @Transactional
    public void deleteVoucherTemplate(Long id) {
        VoucherTemplates voucherTemplate = findVoucherTemplateById(id);
        if (voucherTemplate.getStatus() == VoucherTemplatesStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần kết thúc nhiệm vụ trước khi xóa");
        }
        voucherTemplateRepository.delete(voucherTemplate);
    }

    @Transactional(readOnly = true)
    public List<VoucherTemplateResponse> getAvailableVoucherTemplatesForCustomer() {
        String username = getCurrentUsername();
        Set<Long> joinedGroupIds = customerGroupMemberRepository.findGroupIdsByUsername(username);
        Long customerId = customerRepository.findCustomerIdByUsername(username).orElse(null);
        LocalDateTime now = LocalDateTime.now();

        return voucherTemplateRepository.findAll().stream()
                .filter(template -> isActive(template)
                        && isWithinPeriod(template, now)
                        && isVoucherActive(template)
                        && isVisibleToCustomer(template, joinedGroupIds))
                .map(template -> {
                    VoucherTemplateResponse response = new VoucherTemplateResponse(template);
                    if (customerId != null && template.getVoucher() != null) {
                        response.setRedeemedQuantity(voucherDetailRepository
                                .countByCustomerIdAndVoucher_Id(customerId, template.getVoucher().getId()));
                    } else {
                        response.setRedeemedQuantity(0L);
                    }
                    return response;
                })
                .toList();
    }

    @Transactional
    public VoucherDetailResponse redeemVoucherTemplate(Long templateId) {
        String username = getCurrentUsername();
        Long customerId = customerRepository.findCustomerIdByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Không tìm thấy khách hàng liên kết với tài khoản"
                ));

        Customer customer = customerRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy khách hàng"));
        VoucherTemplates template = voucherTemplateRepository.findByIdForUpdate(templateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhiệm vụ voucher"));

        LocalDateTime now = LocalDateTime.now();
        if (!isActive(template)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhiệm vụ voucher hiện không hoạt động");
        }
        if (!isWithinPeriod(template, now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhiệm vụ voucher đã hết hạn hoặc chưa bắt đầu");
        }
        if (template.getVoucher() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhiệm vụ voucher chưa được gắn với voucher");
        }

        Voucher voucher = voucherRepository.findByIdForUpdate(template.getVoucher().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher"));
        if (voucher.getStatus() != PromotionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Voucher hiện không hoạt động");
        }

        if (voucher.getMaxQuantity() != null
                && voucherDetailRepository.countTakenSlots(voucher.getId(), now) >= voucher.getMaxQuantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Voucher đã hết");
        }

        long customerIssuedCount = voucherDetailRepository.countByCustomerIdAndVoucher_Id(customerId, voucher.getId());
        if (template.getMaxQuantity() != null && template.getMaxQuantity() > 0
                && customerIssuedCount >= template.getMaxQuantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bạn đã đạt giới hạn số lần đổi voucher này");
        }

        validateOrderCondition(customerId, template);

        long requiredPoints = template.getRequiredPoints() != null ? template.getRequiredPoints() : 0L;
        int currentPoints = customer.getLoyaltyPoints() != null ? customer.getLoyaltyPoints() : 0;
        if (currentPoints < requiredPoints) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không đủ điểm thưởng để đổi voucher");
        }

        if (requiredPoints > 0) {
            customer.setLoyaltyPoints(Math.toIntExact(currentPoints - requiredPoints));
        }

        VoucherDetail savedDetail = saveVoucherDetailWithUniqueCode(customer, voucher, now);
        voucher.setQuantity((voucher.getQuantity() == null ? 0 : voucher.getQuantity()) + 1);
        return new VoucherDetailResponse(savedDetail);
    }

    private CustomerGroup resolveCustomerGroup(VoucherTemplateRequest request) {
        if (request.getCustomerType() == VoucherTemplateCustomerType.CUSTOMER_GROUP
                && request.getCustomerGroupId() != null) {
            return findCustomerGroupById(request.getCustomerGroupId());
        }
        return null;
    }

    private void validateTemplateRequest(VoucherTemplateRequest request, CustomerGroup customerGroup) {
        if (request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên nhiệm vụ không được để trống");
        }

        if (request.getStartDate() != null && request.getEndDate() != null
                && !request.getEndDate().isAfter(request.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate phải sau startDate");
        }

        if (request.getCustomerType() == VoucherTemplateCustomerType.CUSTOMER_GROUP && customerGroup == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cần chọn nhóm khách hàng cho CUSTOMER_GROUP"
            );
        }

        if (request.getRequiredPoints() != null && request.getRequiredPoints() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Điểm đổi thưởng không được âm");
        }

        if (request.getMaxQuantity() != null && request.getMaxQuantity() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giới hạn lượt đổi phải >= 1");
        }

        VoucherTemplateOrderType orderType = request.getOrderType();
        if (orderType == VoucherTemplateOrderType.COUNT || orderType == VoucherTemplateOrderType.COUNT_AMOUNT) {
            if (request.getCompletedOrderCount() == null || request.getCompletedOrderCount() < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần nhập số đơn hoàn thành >= 1");
            }
        }
        if (orderType == VoucherTemplateOrderType.AMOUNT || orderType == VoucherTemplateOrderType.COUNT_AMOUNT) {
            if (request.getMinOrderAmount() == null || request.getMinOrderAmount().compareTo(BigDecimal.ZERO) < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần nhập giá trị đơn tối thiểu >= 0");
            }
        }
    }

    private void validateOrderCondition(Long customerId, VoucherTemplates template) {
        if (template.getOrderType() == null || template.getOrderType() == VoucherTemplateOrderType.ALL) {
            return;
        }

        List<Order> completedOrders = orderRepository.findCompletedOrdersSince(customerId, template.getStartDate());
        long requiredCount = template.getCompletedOrderCount() != null ? template.getCompletedOrderCount() : 0L;
        BigDecimal minAmount = template.getMinOrderAmount() != null ? template.getMinOrderAmount() : BigDecimal.ZERO;

        switch (template.getOrderType()) {
            case COUNT -> {
                if (completedOrders.size() < requiredCount) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Chưa đạt số đơn hoàn thành (" + completedOrders.size() + "/" + requiredCount + ")"
                    );
                }
            }
            case AMOUNT -> {
                BigDecimal totalAmount = completedOrders.stream()
                        .map(Order::getTotalAmount)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                if (totalAmount.compareTo(minAmount) < 0) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Chưa đạt tổng giá trị đơn hàng tối thiểu"
                    );
                }
            }
            case COUNT_AMOUNT -> {
                long qualifyingCount = completedOrders.stream()
                        .filter(order -> order.getTotalAmount() != null
                                && order.getTotalAmount().compareTo(minAmount) >= 0)
                        .count();

                if (qualifyingCount < requiredCount) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Chưa đạt số đơn đạt giá trị tối thiểu (" + qualifyingCount + "/" + requiredCount + ")"
                    );
                }
            }
            case ALL -> {
            }
        }
    }

    private VoucherDetail saveVoucherDetailWithUniqueCode(Customer customer, Voucher voucher, LocalDateTime now) {
        for (int attempt = 0; attempt < 5; attempt++) {
            VoucherDetail detail = VoucherDetail.builder()
                    .voucher(voucher)
                    .customer(customer)
                    .code(getRandomCode())
                    .status(VoucherStatus.ISSUED)
                    .voucherSourceType(VoucherSourceType.REDEEMED)
                    .issuedAt(now)
                    .expiresAt(now.plusDays(voucher.getValidDays() == null ? 30 : voucher.getValidDays()))
                    .build();
            try {
                return voucherDetailRepository.saveAndFlush(detail);
            } catch (DataIntegrityViolationException ex) {
                if (attempt == 4) {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Không thể sinh mã voucher duy nhất");
    }

    private int getStatusPriority(VoucherTemplatesStatus status) {
        if (status == null) return 4;
        return switch (status) {
            case ACTIVE -> 1;
            case DRAFT -> 2;
            case ENDED -> 3;
        };
    }

    private boolean isActive(VoucherTemplates template) {
        return template != null && template.getStatus() == VoucherTemplatesStatus.ACTIVE;
    }

    private boolean isWithinPeriod(VoucherTemplates template, LocalDateTime now) {
        if (template == null) return false;
        if (template.getStartDate() != null && now.isBefore(template.getStartDate())) return false;
        if (template.getEndDate() != null && now.isAfter(template.getEndDate())) return false;
        return true;
    }

    private boolean isVoucherActive(VoucherTemplates template) {
        return template != null
                && template.getVoucher() != null
                && template.getVoucher().getStatus() == PromotionStatus.ACTIVE;
    }

    private boolean isVisibleToCustomer(VoucherTemplates template, Set<Long> joinedGroupIds) {
        if (template.getCustomerType() == null) {
            return false;
        }
        return switch (template.getCustomerType()) {
            case ALL -> true;
            case CUSTOMER_GROUP -> {
                CustomerGroup targetGroup = template.getCustomerGroup();
                yield targetGroup != null && joinedGroupIds.contains(targetGroup.getId());
            }
        };
    }

    private String getCurrentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not authenticated");
        }

        String username = authentication.getName();
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Username is missing from token");
        }
        return username;
    }

    private String getRandomCode() {
        StringBuilder code = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            code.append(CODE_CHARS.charAt(SECURE_RANDOM.nextInt(CODE_CHARS.length())));
        }
        return code.toString();
    }

    private Voucher findVoucherById(Long id) {
        return voucherRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Voucher not found with id: " + id));
    }

    private CustomerGroup findCustomerGroupById(Long id) {
        return customerGroupRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer Group not found with id: " + id));
    }

    private VoucherTemplates findVoucherTemplateById(Long id) {
        return voucherTemplateRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Voucher Templates not found with id: " + id));
    }
}
