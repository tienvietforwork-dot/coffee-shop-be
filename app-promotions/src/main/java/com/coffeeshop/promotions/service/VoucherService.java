    package com.coffeeshop.promotions.service;

    import com.coffeeshop.promotions.dto.request.VoucherIssueRequest;
    import com.coffeeshop.promotions.dto.request.VoucherRequest;
    import com.coffeeshop.promotions.dto.response.VoucherDetailResponse;
    import com.coffeeshop.promotions.dto.response.VoucherResponse;
    import com.coffeeshop.promotions.entity.Customer;
    import com.coffeeshop.promotions.entity.CustomerGroup;
    import com.coffeeshop.promotions.entity.Voucher;
    import com.coffeeshop.promotions.entity.VoucherDetail;
    import com.coffeeshop.promotions.entity.enums.*;
    import com.coffeeshop.promotions.exception.BadRequestException;
    import com.coffeeshop.promotions.exception.ResourceNotFoundException;
    import com.coffeeshop.promotions.repository.*;
    import lombok.RequiredArgsConstructor;
    import org.springframework.scheduling.annotation.Scheduled;
    import org.springframework.stereotype.Service;
    import org.springframework.transaction.annotation.Transactional;

    import java.math.BigDecimal;
    import java.math.BigInteger;
    import java.time.LocalDateTime;
    import java.time.ZoneId;
    import java.time.format.DateTimeFormatter;
    import java.util.ArrayList;
    import java.util.Comparator;
    import java.util.LinkedHashMap;
    import java.util.LinkedHashSet;
    import java.util.List;
    import java.util.Map;
    import java.util.Objects;
    import java.util.Set;
    import java.util.UUID;
    import java.util.stream.Collectors;

    @Service
    @RequiredArgsConstructor
    public class VoucherService {

        private final VoucherRepository voucherRepository;
        private final CustomerGroupRepository customerGroupRepository;
        private final VoucherDetailRepository voucherDetailRepository;
        private final CustomerGroupMemberRepository customerGroupMemberRepository;
        private final CustomerRepository customerRepository;
        private final VoucherBundleItemRepository voucherBundleItemRepository;

        // Queries and exports
        @Transactional(readOnly = true)
        public List<VoucherResponse> getAll(){
            return voucherRepository.findAllWithDetails().stream()
                    .sorted(Comparator.comparing(v -> getStatusPriority(v.getStatus())))
                    .map(VoucherResponse::new).collect(Collectors.toList());
        }

        @Transactional(readOnly = true)
        public List<Object[]> exportRows(
                VoucherScope voucherScope,
                PromotionType discountType,
                CustomerGroupStatus customerGroupStatus,
                Long customerGroupId,
                LocalDateTime startDate,
                LocalDateTime endDate) {

            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy");

            return voucherRepository.findAll().stream()
                    .filter(v -> voucherScope == null || voucherScope.equals(v.getVoucherScope()))
                    .filter(v -> discountType == null || discountType.equals(v.getDiscountType()))
                    .filter(v -> matchesCustomerGroup(v, customerGroupStatus, customerGroupId))
                    .filter(v -> matchesDateRange(v, startDate, endDate))
                    .map(v -> new Object[]{
                            v.getId(),
                            v.getCode(),
                            v.getName(),
                            v.getDiscountType() != null ? v.getDiscountType().name() : null,
                            v.getDiscountValue(),
                            v.getMinOrderValue(),
                            v.getMaxOrderValue(),
                            v.getQuantity(),
                            v.getMaxQuantity(),
                            v.getValidDays(),
                            v.getCustomerGroupStatus() != null ? v.getCustomerGroupStatus().name() : null,
                            v.getVoucherScope() != null ? v.getVoucherScope().name() : null,
                            v.getStartDate() != null ? v.getStartDate().format(formatter) : null,
                            v.getEndDate() != null ? v.getEndDate().format(formatter) : null,
                            v.getStatus() != null ? v.getStatus().name() : null,
                            Boolean.TRUE.equals(v.getAutoIssueEnabled()) ? "Có" : "Không",
                            v.getAutoIssueIntervalHours()
                    })
                    .toList();
        }

        private boolean matchesCustomerGroup(
                Voucher v,
                CustomerGroupStatus status,
                Long groupId) {
            if (status == null && groupId == null) {
                return true;
            }
            if (status != null && !status.equals(v.getCustomerGroupStatus())) {
                return false;
            }
            if (groupId != null) {
                return v.getCustomerGroup() != null && groupId.equals(v.getCustomerGroup().getId());
            }
            return true;
        }


        private boolean matchesDateRange(
                Voucher v,
                LocalDateTime from,
                LocalDateTime to) {
            if (from == null && to == null) {
                return true;
            }
            if (v.getStartDate() == null || v.getEndDate() == null) {
                return false;
            }
            boolean notBeforeFrom = from == null || !v.getEndDate().isBefore(from);
            boolean notAfterTo = to == null || !v.getStartDate().isAfter(to);
            return notBeforeFrom && notAfterTo;
        }




        // Voucher issuance and recipient resolution
        @Transactional
        public List<VoucherDetailResponse> issueToCustomers(Long voucherId, VoucherIssueRequest request) {
            if (request == null || request.getRecipientType() == null
                    || request.getQuantityPerCustomer() == null || request.getQuantityPerCustomer() < 1) {
                throw new BadRequestException("Thông tin phát voucher không hợp lệ");
            }

            Voucher voucher = voucherRepository.findByIdForUpdate(voucherId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + voucherId));
            if (voucher.getStatus() != PromotionStatus.DRAFT
                    && voucher.getStatus() != PromotionStatus.ACTIVE) {
                throw new BadRequestException("Chỉ có thể thêm khách hàng khi voucher ở trạng thái DRAFT hoặc ACTIVE");
            }

            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            boolean issueImmediately = voucher.getStatus() == PromotionStatus.ACTIVE;
            if (issueImmediately && ((voucher.getStartDate() != null && now.isBefore(voucher.getStartDate()))
                    || (voucher.getEndDate() != null && !now.isBefore(voucher.getEndDate())))) {
                throw new BadRequestException("Voucher không nằm trong khoảng thời gian hiệu lực hiện tại");
            }

            List<Long> recipientIds = resolveRecipientIds(request);
            long requestedCount;
            try {
                requestedCount = Math.multiplyExact((long) recipientIds.size(), request.getQuantityPerCustomer());
            } catch (ArithmeticException e) {
                throw new BadRequestException("Số lượng voucher cần phát vượt quá giới hạn");
            }

            long occupiedSlots = voucherDetailRepository.countTakenSlots(voucherId, now);
            long availableSlots = (voucher.getMaxQuantity() == null ? Integer.MAX_VALUE : voucher.getMaxQuantity())
                    - occupiedSlots;
            if (requestedCount > availableSlots) {
                throw new BadRequestException("Không đủ quota để phát: cần " + requestedCount
                        + " lượt, hiện còn " + Math.max(availableSlots, 0) + " lượt");
            }

            Map<Long, Customer> customersById = new LinkedHashMap<>();
            for (Customer customer : customerRepository.findAllById(recipientIds)) {
                customersById.put(customer.getId(), customer);
            }
            if (customersById.size() != recipientIds.size()) {
                Set<Long> missingIds = new LinkedHashSet<>(recipientIds);
                missingIds.removeAll(customersById.keySet());
                throw new ResourceNotFoundException("Không tìm thấy khách hàng: " + missingIds);
            }

            List<VoucherDetail> details = new ArrayList<>((int) requestedCount);
            for (Long customerId : recipientIds) {
                Customer customer = customersById.get(customerId);
                for (int i = 0; i < request.getQuantityPerCustomer(); i++) {
                    details.add(VoucherDetail.builder()
                            .voucher(voucher)
                            .customer(customer)
                            .code(createVoucherDetailCode())
                            .status(issueImmediately ? VoucherStatus.ISSUED : VoucherStatus.UNISSUED)
                            .voucherSourceType(VoucherSourceType.ISSUED)
                            .issuedAt(now)
                            .expiresAt(voucher.getValidDays() == null
                                    ? null
                                    : now.plusDays(voucher.getValidDays()))
                            .build());
                }
            }

            long newQuantity = (voucher.getQuantity() == null ? 0L : voucher.getQuantity()) + requestedCount;
            if (newQuantity > Integer.MAX_VALUE) {
                throw new BadRequestException("Tổng số voucher đã phát vượt quá giới hạn lưu trữ");
            }
            List<VoucherDetail> savedDetails = voucherDetailRepository.saveAll(details);
            voucher.setQuantity((int) newQuantity);
            return savedDetails.stream().map(VoucherDetailResponse::new).toList();
        }

        private List<Long> resolveRecipientIds(VoucherIssueRequest request) {
            if (request.getRecipientType() == VoucherRecipientType.CUSTOMERS) {
                if (request.getCustomerGroupId() != null || request.getCustomerIds() == null
                        || request.getCustomerIds().isEmpty()
                        || request.getCustomerIds().stream().anyMatch(Objects::isNull)) {
                    throw new BadRequestException("Vui lòng chọn một hoặc nhiều khách hàng trực tiếp");
                }
                List<Long> customerIds = request.getCustomerIds();
                if (new LinkedHashSet<>(customerIds).size() != customerIds.size()) {
                    throw new BadRequestException("Danh sách khách hàng không được chứa ID trùng lặp");
                }
                return customerIds;
            }

            if (request.getCustomerIds() != null && !request.getCustomerIds().isEmpty()) {
                throw new BadRequestException("Chỉ chọn nhóm khách hàng khi phát theo nhóm");
            }
            Long groupId = request.getCustomerGroupId();
            if (groupId == null) {
                throw new BadRequestException("Vui lòng chọn nhóm khách hàng");
            }
            customerGroupRepository.findById(groupId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhóm khách hàng: " + groupId));
            List<Long> customerIds = customerGroupMemberRepository.findEligibleCustomerIdsByGroupId(groupId);
            if (customerIds.isEmpty()) {
                throw new BadRequestException("Nhóm khách hàng hiện không có thành viên hợp lệ");
            }
            return customerIds;
        }

        // Voucher creation and updates
        @Transactional
        public VoucherResponse create(VoucherRequest request) {
            validateRequest(request);
            String code = request.getCode() == null || request.getCode().isBlank()
                    ? createNextVoucherCode()
                    : request.getCode().trim().toUpperCase();
            ensureCodeAvailable(code, null);
            CustomerGroup customerGroup = getCustomerGroup(request);

            Voucher voucher = Voucher.builder()
                    .quantity(0)
                    .status(request.getStatus() != null ? request.getStatus() : PromotionStatus.DRAFT)
                    .autoActivationStatus(request.getAutoActivationStatus() != null
                            ? request.getAutoActivationStatus()
                            : AutoActivationStatus.DISABLED)
                    .autoIssueEnabled(Boolean.TRUE.equals(request.getAutoIssueEnabled()))
                    .build();

            apply(voucher, request, customerGroup);
            voucher.setCode(code);
            resetAutoIssueSchedule(voucher, LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
            Voucher saved = voucherRepository.save(voucher);
            return toResponse(saved);
        }

        @Transactional
        public VoucherResponse update(Long id, VoucherRequest request) {
            Voucher voucher = get(id);
            validateRequest(request);
            boolean requestedAutoIssue = request.getAutoIssueEnabled() != null
                    ? request.getAutoIssueEnabled()
                    : Boolean.TRUE.equals(voucher.getAutoIssueEnabled());
            BigDecimal requestedInterval = request.getAutoIssueIntervalHours() != null
                    ? request.getAutoIssueIntervalHours()
                    : voucher.getAutoIssueIntervalHours();
            validateAutoIssueConfig(requestedAutoIssue, requestedInterval,
                    request.getCustomerGroupStatus(), request.getCustomerGroupId());
            if (request.getCode() == null || request.getCode().isBlank()) {
                throw new BadRequestException("Mã voucher không được để trống khi cập nhật");
            }
            ensureCodeAvailable(request.getCode(), voucher);

            CustomerGroup customerGroup = getCustomerGroup(request);
            long occupiedSlots = voucherDetailRepository.countTakenSlots(
                    voucher.getId(), LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
            if (occupiedSlots > request.getMaxQuantity()) {
                throw new BadRequestException("Số lượng tối đa không được nhỏ hơn số lượt voucher đang chiếm quota (" + occupiedSlots + ")");
            }

            PromotionStatus previousStatus = voucher.getStatus();
            boolean scheduleChanged = !Objects.equals(voucher.getStartDate(), request.getStartDate())
                    || !Objects.equals(voucher.getAutoIssueIntervalHours(), requestedInterval)
                    || !Objects.equals(voucher.getCustomerGroup() == null ? null : voucher.getCustomerGroup().getId(),
                            request.getCustomerGroupId());
            apply(voucher, request, customerGroup);
            if (request.getStatus() != null) {
                voucher.setStatus(request.getStatus());
            }
            if (request.getAutoActivationStatus() != null) {
                voucher.setAutoActivationStatus(request.getAutoActivationStatus());
            }
            if (scheduleChanged || request.getAutoIssueEnabled() != null
                    || (previousStatus != PromotionStatus.ACTIVE && voucher.getStatus() == PromotionStatus.ACTIVE)) {
                resetAutoIssueSchedule(voucher, LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
                if (scheduleChanged) {
                    voucher.setAutoIssueLastCustomerId(null);
                }
            }

            return toResponse(voucher);
        }

        // Mapping and validation
        private void apply(Voucher voucher, VoucherRequest request, CustomerGroup customerGroup) {
            voucher.setCode(request.getCode().trim().toUpperCase());
            voucher.setName(request.getName().trim());
            voucher.setDiscountType(request.getDiscountType());
            voucher.setDiscountValue(request.getDiscountValue());
            voucher.setMinOrderValue(request.getMinOrderValue());
            voucher.setMaxOrderValue(request.getMaxOrderValue());
            voucher.setMaxQuantity(request.getMaxQuantity());
            voucher.setValidDays(request.getValidDays());
            voucher.setCustomerGroupStatus(request.getCustomerGroupStatus());
            voucher.setCustomerGroup(customerGroup);
            voucher.setVoucherScope(request.getVoucherScope());
            voucher.setCoffeeScopeType(request.getCoffeeScopeType());
            voucher.setCategoryId(request.getCategoryId());
            voucher.setCoffeeId(request.getCoffeeId());
            voucher.setPaymentScopeType(request.getPaymentScopeType());
            voucher.setStartDate(request.getStartDate());
            voucher.setEndDate(request.getEndDate());
            if (request.getAutoIssueIntervalHours() != null) {
                voucher.setAutoIssueIntervalHours(request.getAutoIssueIntervalHours());
            }
            if (request.getAutoIssueEnabled() != null) {
                voucher.setAutoIssueEnabled(request.getAutoIssueEnabled());
            }
        }

        private VoucherResponse toResponse(Voucher voucher) {
            return VoucherResponse.from(voucher);
        }

        private void validateRequest(VoucherRequest request) {
            if (request == null) {
                throw new BadRequestException("Dữ liệu voucher không được để trống");
            }

            if (request.getStartDate() != null && request.getEndDate() != null
                    && request.getEndDate().isBefore(request.getStartDate())) {
                throw new BadRequestException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
            }

            if (request.getAutoIssueIntervalHours() != null
                    && request.getAutoIssueIntervalHours().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BadRequestException("Khoảng cách giữa các lần phát phải lớn hơn 0 giờ");
            }
            if (request.getAutoIssueIntervalHours() != null
                    && (request.getCustomerGroupStatus() != CustomerGroupStatus.CUSTOMER_GROUP
                    || request.getCustomerGroupId() == null)) {
                throw new BadRequestException("Tự phát theo lịch yêu cầu chọn nhóm khách hàng");
            }
            if (Boolean.TRUE.equals(request.getAutoIssueEnabled())) {
                validateAutoIssueConfig(true, request.getAutoIssueIntervalHours(),
                        request.getCustomerGroupStatus(), request.getCustomerGroupId());
            }

            if (request.getDiscountType() != null && request.getDiscountValue() != null) {
                if (request.getDiscountType() == PromotionType.PERCENTAGE
                        && request.getDiscountValue().compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new BadRequestException("Giá trị giảm theo phần trăm không được vượt quá 100%");
                }
                if (request.getDiscountValue().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BadRequestException("Giá trị giảm phải lớn hơn 0");
                }
            }

            if (request.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP
                    && request.getCustomerGroupId() == null) {
                throw new BadRequestException("Vui lòng chọn nhóm khách hàng");
            }
        }

        private void validateAutoIssueConfig(
                boolean autoIssueEnabled,
                BigDecimal intervalHours,
                CustomerGroupStatus groupStatus,
                Long groupId) {
            if (!autoIssueEnabled) {
                return;
            }
            if (intervalHours == null || intervalHours.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BadRequestException("Vui lòng cấu hình khoảng cách phát lớn hơn 0 giờ");
            }
            if (groupStatus != CustomerGroupStatus.CUSTOMER_GROUP || groupId == null) {
                throw new BadRequestException("Tự động phát voucher yêu cầu chọn nhóm khách hàng");
            }
        }

        private void ensureCodeAvailable(String requestedCode, Voucher currentVoucher) {
            String code = requestedCode.trim();
            if (currentVoucher != null && code.equalsIgnoreCase(currentVoucher.getCode())) {
                return;
            }
            if (voucherRepository.existsByCodeIgnoreCase(code)) {
                throw new BadRequestException("Mã voucher đã tồn tại");
            }
        }

        private CustomerGroup getCustomerGroup(VoucherRequest request) {
            if (request.getCustomerGroupStatus() != CustomerGroupStatus.CUSTOMER_GROUP) {
                return null;
            }
            return customerGroupRepository.findById(request.getCustomerGroupId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhóm khách hàng: " + request.getCustomerGroupId()));
        }

        // Voucher deletion and lifecycle
        @Transactional
        public void delete(Long id) {
            Voucher voucher = get(id);
            if (voucher.getStatus() != PromotionStatus.DRAFT) {
                throw new BadRequestException("Chỉ có thể xóa voucher ở trạng thái DRAFT");
            }

            boolean inBundle = voucherBundleItemRepository.existsByVoucher_Id(voucher.getId());
            if (inBundle) {
                throw new BadRequestException("Không thể xóa voucher vì đang nằm trong gói voucher (voucher_bundle_items)");
            }

            for (VoucherDetail items : voucher.getVoucherDetails()) {
                items.setDelFlag(true);
            }
            voucherRepository.delete(voucher);
        }


        @Transactional
        public void activate(Long id) {
            Voucher voucher = voucherRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + id));
            if (voucher.getStatus() != PromotionStatus.DRAFT
                    && voucher.getStatus() != PromotionStatus.PAUSED) {
                throw new BadRequestException("Chỉ có thể kích hoạt voucher ở trạng thái DRAFT hoặc PAUSED");
            }
            validateEffectivePeriod(voucher);

            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            if (voucher.getStatus() == PromotionStatus.DRAFT) {
                List<VoucherDetail> unissuedDetails = voucherDetailRepository
                        .findByVoucher_IdAndStatus(voucher.getId(), VoucherStatus.UNISSUED);
                for (VoucherDetail detail : unissuedDetails) {
                    detail.setStatus(VoucherStatus.ISSUED);
                    detail.setIssuedAt(now);
                    detail.setExpiresAt(voucher.getValidDays() == null
                            ? null
                            : now.plusDays(voucher.getValidDays()));
                }
                voucherDetailRepository.saveAll(unissuedDetails);
            } else if (voucher.getStatus() == PromotionStatus.PAUSED) {
                List<VoucherDetail> unissuedDetails = voucherDetailRepository
                        .findByVoucher_IdAndStatus(voucher.getId(), VoucherStatus.UNISSUED);
                for (VoucherDetail detail : unissuedDetails) {
                    detail.setStatus(VoucherStatus.ISSUED);
                }
                voucherDetailRepository.saveAll(unissuedDetails);
                if (voucher.getAutoIssueEnabledBeforePause() != null) {
                    voucher.setAutoIssueEnabled(voucher.getAutoIssueEnabledBeforePause());
                }
                voucher.setAutoIssueEnabledBeforePause(null);
            }

            voucher.setStatus(PromotionStatus.ACTIVE);
            resetAutoIssueSchedule(voucher, now);
            voucherRepository.save(voucher);
        }

        @Transactional
        public void pause(Long id) {
            Voucher voucher = voucherRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + id));
            if (voucher.getStatus() != PromotionStatus.ACTIVE) {
                throw new BadRequestException("Chỉ có thể tạm dừng voucher đang ở trạng thái ACTIVE");
            }
            validateEffectivePeriod(voucher);

            List<VoucherDetail> issuedDetails = voucherDetailRepository
                    .findByVoucher_IdAndStatus(voucher.getId(),
                            com.coffeeshop.promotions.entity.enums.VoucherStatus.ISSUED);
            for (VoucherDetail detail : issuedDetails) {
                detail.setStatus(VoucherStatus.UNISSUED);
            }
            voucherDetailRepository.saveAll(issuedDetails);

            voucher.setAutoIssueEnabledBeforePause(Boolean.TRUE.equals(voucher.getAutoIssueEnabled()));
            voucher.setAutoIssueEnabled(false);
            voucher.setAutoIssueNextAt(null);
            voucher.setStatus(PromotionStatus.PAUSED);
            voucherRepository.save(voucher);
        }

        @Transactional
        public void end(Long id) {
            Voucher voucher = voucherRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + id));
            if (voucher.getStatus() != PromotionStatus.ACTIVE
                    && voucher.getStatus() != PromotionStatus.PAUSED) {
                throw new BadRequestException("Chỉ có thể kết thúc voucher đang ở trạng thái ACTIVE hoặc PAUSED");
            }

            markVoucherEnded(voucher);
        }

        private void markVoucherEnded(Voucher voucher) {
            List<VoucherDetail> voucherDetails = voucherDetailRepository.findByVoucher_IdAndStatusNot(
                    voucher.getId(), VoucherStatus.ENDED);
            for (VoucherDetail detail : voucherDetails) {
                detail.setStatus(VoucherStatus.ENDED);
            }
            voucherDetailRepository.saveAll(voucherDetails);

            voucher.setStatus(PromotionStatus.ENDED);
            voucherRepository.save(voucher);
        }

        // Cloning and automation settings
        @Transactional
        public VoucherResponse clone(Long id) {
            Voucher voucher = get(id);

            Voucher cloned = Voucher.builder()
                    .code(createCloneCode(voucher.getCode()))
                    .name(voucher.getName())
                    .quantity(0)
                    .discountType(voucher.getDiscountType())
                    .discountValue(voucher.getDiscountValue())
                    .minOrderValue(voucher.getMinOrderValue())
                    .maxOrderValue(voucher.getMaxOrderValue())
                    .maxQuantity(voucher.getMaxQuantity())
                    .validDays(voucher.getValidDays())
                    .customerGroupStatus(voucher.getCustomerGroupStatus())
                    .customerGroup(voucher.getCustomerGroup())
                    .voucherScope(voucher.getVoucherScope())
                    .coffeeScopeType(voucher.getCoffeeScopeType())
                    .categoryId(voucher.getCategoryId())
                    .coffeeId(voucher.getCoffeeId())
                    .paymentScopeType(voucher.getPaymentScopeType())
                    .startDate(voucher.getStartDate())
                    .endDate(voucher.getEndDate())
                    .status(PromotionStatus.DRAFT)
                    .autoActivationStatus(AutoActivationStatus.DISABLED)
                    .autoIssueEnabled(false)
                    .autoIssueIntervalHours(voucher.getAutoIssueIntervalHours())
                    .build();

            cloned.setAutoIssueNextAt(cloned.getStartDate());
            return VoucherResponse.from(voucherRepository.save(cloned));
        }

        @Transactional
        public VoucherResponse setAutoActivation(Long id, Boolean enabled) {
            Voucher voucher = get(id);
            AutoActivationStatus status = enabled == null
                    ? (voucher.getAutoActivationStatus() == AutoActivationStatus.ENABLED
                            ? AutoActivationStatus.DISABLED
                            : AutoActivationStatus.ENABLED)
                    : (enabled ? AutoActivationStatus.ENABLED : AutoActivationStatus.DISABLED);

            voucher.setAutoActivationStatus(status);
            return VoucherResponse.from(voucherRepository.save(voucher));
        }

        @Transactional
        public VoucherResponse setAutoIssueEnabled(Long id, Boolean enabled, BigDecimal intervalHours) {
            Voucher voucher = get(id);
            boolean configuredAutoIssueEnabled = Boolean.TRUE.equals(voucher.getAutoIssueEnabled());
            if (voucher.getStatus() == PromotionStatus.PAUSED
                    && voucher.getAutoIssueEnabledBeforePause() != null) {
                configuredAutoIssueEnabled = Boolean.TRUE.equals(voucher.getAutoIssueEnabledBeforePause());
            }
            boolean autoIssueEnabled = enabled == null ? !configuredAutoIssueEnabled : enabled;
            BigDecimal resolvedIntervalHours = intervalHours == null ? voucher.getAutoIssueIntervalHours() : intervalHours;
            if (intervalHours != null
                    && (intervalHours.compareTo(BigDecimal.ZERO) <= 0
                    || intervalHours.compareTo(BigDecimal.valueOf(999999)) > 0)) {
                throw new BadRequestException("Khoảng cách phát phải lớn hơn 0 và không vượt quá 999999 giờ");
            }
            validateAutoIssueConfig(autoIssueEnabled, resolvedIntervalHours,
                    voucher.getCustomerGroupStatus(),
                    voucher.getCustomerGroup() == null ? null : voucher.getCustomerGroup().getId());
            if (intervalHours != null) {
                voucher.setAutoIssueIntervalHours(intervalHours);
            }
            if (voucher.getStatus() == PromotionStatus.PAUSED) {
                voucher.setAutoIssueEnabledBeforePause(autoIssueEnabled);
                voucher.setAutoIssueEnabled(false);
            } else {
                voucher.setAutoIssueEnabled(autoIssueEnabled);
            }
            resetAutoIssueSchedule(voucher, LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
            return VoucherResponse.from(voucherRepository.save(voucher));
        }

        // Scheduled activation, ending, and issuance
        @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
        @Transactional
        public void autoActivateAndEnd() {
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

            for (Voucher candidate : voucherRepository.findByStatusIn(List.of(PromotionStatus.DRAFT))) {
                Voucher voucher = voucherRepository.findByIdForUpdate(candidate.getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + candidate.getId()));
                if (voucher.getStatus() != PromotionStatus.DRAFT) {
                    continue;
                }
                if (voucher.getAutoActivationStatus() == AutoActivationStatus.ENABLED
                        && voucher.getStartDate() != null
                        && !now.isBefore(voucher.getStartDate())
                        && (voucher.getEndDate() == null || !now.isAfter(voucher.getEndDate()))) {
                    voucher.setStatus(PromotionStatus.ACTIVE);
                    resetAutoIssueSchedule(voucher, now);
                }
            }

            for (Voucher candidate : voucherRepository.findByStatusIn(
                    List.of(PromotionStatus.ACTIVE, PromotionStatus.PAUSED))) {
                Voucher voucher = voucherRepository.findByIdForUpdate(candidate.getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + candidate.getId()));
                if (voucher.getStatus() != PromotionStatus.ACTIVE
                        && voucher.getStatus() != PromotionStatus.PAUSED) {
                    continue;
                }
                if (voucher.getEndDate() != null && !now.isBefore(voucher.getEndDate())) {
                    markVoucherEnded(voucher);
                } else if (voucher.getStatus() == PromotionStatus.ACTIVE) {
                    issueOnSchedule(voucher, now);
                }
            }
        }

        private void issueOnSchedule(Voucher voucher, LocalDateTime now) {
            BigDecimal intervalHours = voucher.getAutoIssueIntervalHours();
            if (!Boolean.TRUE.equals(voucher.getAutoIssueEnabled()) || intervalHours == null) {
                return;
            }
            if (isQuantityLimitReached(voucher, now)) {
                return;
            }
            if (voucher.getCustomerGroup() == null) {
                throw new IllegalStateException("Voucher tự phát theo lịch chưa được gán nhóm khách hàng: " + voucher.getId());
            }
            if (voucher.getStartDate() != null && now.isBefore(voucher.getStartDate())) {
                return;
            }

            LocalDateTime nextIssueAt = voucher.getAutoIssueNextAt() != null
                    ? voucher.getAutoIssueNextAt()
                    : voucher.getStartDate();
            if (nextIssueAt == null || now.isBefore(nextIssueAt)) {
                return;
            }

<<<<<<< Updated upstream
        Voucher cloneVoucher = Voucher.builder()
                .name(cloneName)
                .discountType(voucher.getDiscountType())
                .discountValue(voucher.getDiscountValue())
                .minOrderValue(voucher.getMinOrderValue())
                .voucherScope(voucher.getVoucherScope())
                .quantity(0)
                .maxQuantity(voucher.getMaxQuantity())
                .validDays(voucher.getValidDays())
                .status(VoucherTypeStatus.DRAFT)
                .build();
=======
            List<Long> customerIds = customerGroupMemberRepository
                    .findEligibleCustomerIdsByGroupId(voucher.getCustomerGroup().getId());
            if (customerIds.isEmpty()) {
                return;
            }
>>>>>>> Stashed changes

            Long customerId = nextCustomerId(customerIds, voucher.getAutoIssueLastCustomerId());
            Customer customer = customerRepository.findById(customerId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng: " + customerId));
            VoucherDetail detail = VoucherDetail.builder()
                    .voucher(voucher)
                    .customer(customer)
                    .code(createVoucherDetailCode())
                    .status(VoucherStatus.ISSUED)
                    .voucherSourceType(VoucherSourceType.ISSUED)
                    .issuedAt(now)
                    .expiresAt(voucher.getValidDays() == null ? null : now.plusDays(voucher.getValidDays()))
                    .build();

            voucherDetailRepository.save(detail);
            voucher.setQuantity((voucher.getQuantity() == null ? 0 : voucher.getQuantity()) + 1);
            voucher.setAutoIssueLastCustomerId(customerId);
            long intervalNanos = intervalHours
                    .multiply(BigDecimal.valueOf(3_600_000_000_000L))
                    .longValueExact();
            voucher.setAutoIssueNextAt(now.plusNanos(intervalNanos));
        }

        // Shared scheduling and code-generation helpers
        private void resetAutoIssueSchedule(Voucher voucher, LocalDateTime now) {
            if (!Boolean.TRUE.equals(voucher.getAutoIssueEnabled())
                    || voucher.getStatus() != PromotionStatus.ACTIVE) {
                voucher.setAutoIssueNextAt(null);
                return;
            }

            LocalDateTime startDate = voucher.getStartDate();
            voucher.setAutoIssueNextAt(startDate != null && startDate.isAfter(now) ? startDate : now);
        }

        private Long nextCustomerId(List<Long> customerIds, Long lastCustomerId) {
            if (lastCustomerId != null) {
                for (Long customerId : customerIds) {
                    if (customerId > lastCustomerId) {
                        return customerId;
                    }
                }
            }
            return customerIds.get(0);
        }

        private String createVoucherDetailCode() {
            String code;
            do {
                code = "AUTO" + UUID.randomUUID().toString().replace("-", "")
                        .substring(0, 10).toUpperCase();
            } while (voucherDetailRepository.existsByCode(code));
            return code;
        }

        private boolean isQuantityLimitReached(Voucher voucher, LocalDateTime now) {
            return voucher.getMaxQuantity() != null
                    && voucherDetailRepository.countTakenSlots(voucher.getId(), now) >= voucher.getMaxQuantity();
        }

        private Voucher get(Long id){
            return voucherRepository.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + id));
        }

        private void validateEffectivePeriod(Voucher voucher) {
            if (voucher.getStartDate() == null || voucher.getEndDate() == null) {
                throw new BadRequestException("Chưa thiết lập thời gian bắt đầu hoặc kết thúc cho voucher");
            }
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            if (now.isBefore(voucher.getStartDate()) || now.isAfter(voucher.getEndDate())) {
                throw new BadRequestException("Voucher không nằm trong khoảng thời gian hiệu lực hiện tại");
            }
        }

        private String createCloneCode(String originalCode) {
            String normalizedCode = originalCode.toUpperCase();
            int separatorIndex = normalizedCode.lastIndexOf('_');
            if (separatorIndex > 0 && separatorIndex < normalizedCode.length() - 1) {
                String numericSuffix = normalizedCode.substring(separatorIndex + 1);
                if (numericSuffix.chars().allMatch(Character::isDigit)) {
                    String prefix = normalizedCode.substring(0, separatorIndex + 1);
                    int minimumWidth = numericSuffix.length();
                    BigInteger nextNumber = new BigInteger(numericSuffix).add(BigInteger.ONE);
                    while (true) {
                        String nextSuffix = nextNumber.toString();
                        if (nextSuffix.length() < minimumWidth) {
                            nextSuffix = "0".repeat(minimumWidth - nextSuffix.length()) + nextSuffix;
                        }
                        String candidate = prefix + nextSuffix;
                        if (candidate.length() > 50) {
                            throw new BadRequestException("Không thể tạo mã voucher tiếp theo");
                        }
                        if (!voucherRepository.existsByCodeIgnoreCase(candidate)) {
                            return candidate;
                        }
                        nextNumber = nextNumber.add(BigInteger.ONE);
                    }
                }
            }

            int suffix = 1;
            String candidate = normalizedCode;
            while (voucherRepository.existsByCodeIgnoreCase(candidate)) {
                String suffixText = "-COPY-" + suffix++;
                int prefixLength = Math.min(normalizedCode.length(), 50 - suffixText.length());
                candidate = normalizedCode.substring(0, prefixLength) + suffixText;
            }
            return candidate;
        }

        private String createNextVoucherCode() {
            BigInteger nextNumber = voucherRepository.findVoucherCodesWithDefaultPrefix().stream()
                    .map(code -> code.substring(3))
                    .filter(suffix -> suffix.matches("[0-9]+"))
                    .map(BigInteger::new)
                    .max(BigInteger::compareTo)
                    .orElse(BigInteger.ZERO)
                    .add(BigInteger.ONE);

            while (true) {
                String sequence = nextNumber.toString();
                String paddedSequence = "0".repeat(Math.max(0, 3 - sequence.length())) + sequence;
                String candidate = "VC_" + paddedSequence;
                if (!voucherRepository.existsByCodeIgnoreCase(candidate)) {
                    return candidate;
                }
                nextNumber = nextNumber.add(BigInteger.ONE);
            }
        }

        private int getStatusPriority(PromotionStatus status){
            if (status == null) return 5;
            switch (status){
                case ACTIVE:
                    return 1;
                case PAUSED:
                    return 2;
                case DRAFT:
                    return 3;
                case ENDED:
                default:
                    return 4;

            }
        }



    }
