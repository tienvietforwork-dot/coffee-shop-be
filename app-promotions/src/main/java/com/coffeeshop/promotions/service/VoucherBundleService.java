package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.request.VoucherBundleItemRequest;
import com.coffeeshop.promotions.dto.request.VoucherBundleRegisterRequest;
import com.coffeeshop.promotions.dto.request.VoucherBundleRequest;
import com.coffeeshop.promotions.dto.response.VoucherBundleResponse;
import com.coffeeshop.promotions.entity.*;
import com.coffeeshop.promotions.entity.enums.*;
import com.coffeeshop.promotions.exception.BadRequestException;
import com.coffeeshop.promotions.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class VoucherBundleService {

    private static final String BUNDLE_CODE_PREFIX = "VB_";
    private static final Pattern BUNDLE_CODE_PATTERN = Pattern.compile("^VB_(\\d+)$");
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final VoucherBundleRepository voucherBundleRepository;
    private final VoucherRepository voucherRepository;
    private final CustomerGroupMemberRepository customerGroupMemberRepository;
    private final CustomerRepository customerRepository;
    private final VoucherDetailRepository voucherDetailRepository;
    private final VoucherBundleRegistrationRepository voucherBundleRegistrationRepository;

    @Transactional(readOnly = true)
    public List<VoucherBundleResponse> getAll() {
        return voucherBundleRepository.findAllWithBundleItems().stream()
                .sorted(Comparator.comparing(v -> getStatusPriority(v.getStatus())))
                .map(VoucherBundleResponse::new)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<VoucherBundleResponse> getAvailableForCustomer() {
        String username = getCurrentUsername();
        Set<Long> joinedGroupIds = customerGroupMemberRepository.findGroupIdsByUsername(username);
        Set<Long> safeGroupIds = joinedGroupIds != null ? joinedGroupIds : Collections.emptySet();

        return voucherBundleRepository.findAllWithBundleItems().stream()
                .filter(bundle -> bundle.getStatus() == PromotionStatus.ACTIVE)
                .filter(bundle -> isVisibleToCustomer(bundle, safeGroupIds))
                .sorted(Comparator.comparing(VoucherBundle::getPrice, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(VoucherBundleResponse::new)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public VoucherBundleResponse getById(Long id) {
        VoucherBundle bundle = voucherBundleRepository.findByIdWithItems(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy gói voucher"));
        return new VoucherBundleResponse(bundle);
    }

    private int getStatusPriority(PromotionStatus status) {
        if (status == null) return 5;
        return switch (status) {
            case ACTIVE -> 1;
            case PAUSED -> 2;
            case DRAFT -> 3;
            case ENDED -> 4;
        };
    }

    @Transactional(readOnly = true)
    public VoucherBundle findById(Long id) {
        return voucherBundleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy gói voucher"));
    }

    @Transactional
    public VoucherBundleResponse create(VoucherBundleRequest request) {
        validateRequest(request, false);

        String rawCode = request.getCode();
        String code = (rawCode == null || rawCode.isBlank())
                ? generateNextBundleCode(null)
                : rawCode.trim();

        validateUniqueCode(code, null);

        VoucherBundle bundle = VoucherBundle.builder()
                .code(code)
                .name(request.getName().trim())
                .price(request.getPrice())
                .bundleValue(BigDecimal.ZERO)
                .validDays(request.getValidDays())
                .quantity(0)
                .maxQuantity(request.getMaxQuantity())
                .customerGroupStatus(request.getCustomerGroupStatus())
                .customerGroupId(resolveCustomerGroupId(request))
                .status(PromotionStatus.DRAFT)
                .build();

        syncBundleItems(bundle, request.getItems());
        return new VoucherBundleResponse(voucherBundleRepository.save(bundle));
    }

    @Transactional
    public VoucherBundleResponse update(Long id, VoucherBundleRequest request) {
        validateRequest(request, true);

        VoucherBundle bundle = voucherBundleRepository.findByIdWithItems(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy gói voucher"));

        if (bundle.getStatus() == PromotionStatus.ACTIVE || bundle.getStatus() == PromotionStatus.ENDED) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ có thể sửa gói voucher ở trạng thái nháp hoặc tạm dừng"
            );
        }

        if (request.getCode() != null && !request.getCode().isBlank()) {
            String nextCode = request.getCode().trim();
            if (!nextCode.equalsIgnoreCase(bundle.getCode())) {
                validateUniqueCode(nextCode, bundle.getId());
                bundle.setCode(nextCode);
            }
        }

        if (request.getName() != null && !request.getName().isBlank()) {
            bundle.setName(request.getName().trim());
        }
        bundle.setPrice(request.getPrice());
        bundle.setValidDays(request.getValidDays());
        if (bundle.getQuantity() == null) {
            bundle.setQuantity(0);
        }
        bundle.setMaxQuantity(request.getMaxQuantity());
        bundle.setCustomerGroupStatus(request.getCustomerGroupStatus());
        bundle.setCustomerGroupId(resolveCustomerGroupId(request));

        syncBundleItems(bundle, request.getItems());
        return new VoucherBundleResponse(voucherBundleRepository.save(bundle));
    }

    @Transactional
    public void delete(Long id) {
        VoucherBundle bundle = findById(id);
        if (bundle.getStatus() != PromotionStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ có thể xóa gói voucher ở trạng thái bản nháp");
        }
        voucherBundleRepository.delete(bundle);
    }

    @Transactional
    public VoucherBundleResponse activate(Long id) {
        VoucherBundle bundle = findById(id);
        if (bundle.getStatus() != PromotionStatus.DRAFT && bundle.getStatus() != PromotionStatus.PAUSED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể kích hoạt gói voucher ở trạng thái hiện tại");
        }
        bundle.setStatus(PromotionStatus.ACTIVE);
        return new VoucherBundleResponse(voucherBundleRepository.save(bundle));
    }

    @Transactional
    public VoucherBundleResponse pause(Long id) {
        VoucherBundle bundle = findById(id);
        if (bundle.getStatus() != PromotionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ có thể tạm dừng gói voucher đang hoạt động");
        }
        bundle.setStatus(PromotionStatus.PAUSED);
        return new VoucherBundleResponse(voucherBundleRepository.save(bundle));
    }

    @Transactional
    public VoucherBundleResponse end(Long id) {
        VoucherBundle bundle = findById(id);
        if (bundle.getStatus() != PromotionStatus.ACTIVE && bundle.getStatus() != PromotionStatus.PAUSED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể kết thúc gói voucher ở trạng thái hiện tại");
        }
        bundle.setStatus(PromotionStatus.ENDED);
        return new VoucherBundleResponse(voucherBundleRepository.save(bundle));
    }

    @Transactional
    public VoucherBundleResponse cloneBundle(Long id) {
        VoucherBundle source = voucherBundleRepository.findByIdWithItems(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy gói voucher"));
        String clonedCode = generateNextBundleCode(source.getCode());
        validateUniqueCode(clonedCode, null);

        VoucherBundle copy = VoucherBundle.builder()
                .code(clonedCode)
                .name(source.getName())
                .price(source.getPrice())
                .bundleValue(BigDecimal.ZERO)
                .validDays(source.getValidDays())
                .quantity(0)
                .maxQuantity(source.getMaxQuantity())
                .customerGroupStatus(source.getCustomerGroupStatus())
                .customerGroupId(source.getCustomerGroupId())
                .status(PromotionStatus.DRAFT)
                .build();

        BigDecimal totalBundleValue = BigDecimal.ZERO;
        List<VoucherBundleItem> copiedItems = source.getVoucherBundleItems().stream()
                .map(item -> {
                    long qty = item.getQuantityPerBundle() != null ? item.getQuantityPerBundle() : 0L;
                    BigDecimal itemValue = calculateBundleItemValue(item.getVoucher(), qty);

                    return VoucherBundleItem.builder()
                            .voucher(item.getVoucher())
                            .voucherBundle(copy)
                            .quantityPerBundle(qty)
                            .bundleItemValue(itemValue)
                            .build();
                })
                .toList();

        for (VoucherBundleItem copied : copiedItems) {
            totalBundleValue = totalBundleValue.add(copied.getBundleItemValue());
        }

        copy.getVoucherBundleItems().addAll(copiedItems);
        copy.setBundleValue(totalBundleValue);
        return new VoucherBundleResponse(voucherBundleRepository.save(copy));
    }

    @Transactional
    public VoucherBundleResponse registerBundle(Long bundleId, VoucherBundleRegisterRequest request) {
        Authentication authentication = getCurrentAuthentication();
        String username = extractUsername(authentication);

        // Khóa gói để tránh bán vượt quota khi nhiều yêu cầu cùng lúc
        VoucherBundle bundle = voucherBundleRepository.findByIdForUpdate(bundleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy gói voucher"));

        if (bundle.getStatus() != PromotionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gói voucher hiện không hoạt động");
        }

        int currentBundleQty = bundle.getQuantity() != null ? bundle.getQuantity() : 0;
        int maxBundleQty = bundle.getMaxQuantity() != null ? bundle.getMaxQuantity() : 0;
        if (maxBundleQty > 0 && currentBundleQty >= maxBundleQty) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gói voucher đã hết số lượng");
        }

        Customer customer = resolveCustomerForRegistration(authentication, username, request);
        if (customer == null || customer.getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không xác định được khách hàng nhận gói");
        }

        // Xét nhóm của khách nhận gói, không phải của nhân viên đang thao tác
        if (bundle.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP) {
            Long groupId = bundle.getCustomerGroupId();
            if (groupId == null
                    || !customerGroupMemberRepository.findEligibleCustomerIdsByGroupId(groupId).contains(customer.getId())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Khách hàng không thuộc đối tượng áp dụng của gói voucher này"
                );
            }
        }

        boolean selfRegister = request == null || request.getCustomerId() == null;
        BigDecimal price = bundle.getPrice() != null ? bundle.getPrice() : BigDecimal.ZERO;
        if (selfRegister && price.signum() > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Gói voucher này có phí, vui lòng thanh toán tại quầy để nhân viên đăng ký cho bạn"
            );
        }

        if (voucherBundleRegistrationRepository.existsByVoucherBundleIdAndCustomerId(bundleId, customer.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Khách hàng đã đăng ký gói voucher này rồi");
        }

        // Khóa voucher theo thứ tự ID để tránh deadlock khi hai gói dùng chung voucher
        List<VoucherBundleItem> items = (bundle.getVoucherBundleItems() == null ? List.<VoucherBundleItem>of() : bundle.getVoucherBundleItems())
                .stream()
                .filter(item -> item.getVoucher() != null && item.getVoucher().getId() != null)
                .sorted(Comparator.comparing(item -> item.getVoucher().getId()))
                .toList();

        if (items.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gói voucher chưa có voucher thành phần");
        }

        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        Integer bundleValidDays = bundle.getValidDays();
        List<VoucherDetail> detailsToSave = new ArrayList<>();

        for (VoucherBundleItem item : items) {
            Long qtyPerBundle = item.getQuantityPerBundle();
            if (qtyPerBundle == null || qtyPerBundle <= 0) {
                continue;
            }
            if (qtyPerBundle > Integer.MAX_VALUE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng voucher trong gói vượt giới hạn");
            }

            Long voucherId = item.getVoucher().getId();
            Voucher voucher = voucherRepository.findByIdForUpdate(voucherId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher #" + voucherId));

            boolean outsidePeriod =
                    (voucher.getStartDate() != null && now.isBefore(voucher.getStartDate()))
                            || (voucher.getEndDate() != null && !now.isBefore(voucher.getEndDate()));
            if (voucher.getStatus() != PromotionStatus.ACTIVE || outsidePeriod) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Voucher " + voucher.getCode() + " trong gói hiện không phát hành"
                );
            }

            int issueCount = qtyPerBundle.intValue();
            long occupiedSlots = voucherDetailRepository.countTakenSlots(voucherId, now);
            long maxVoucherQty = voucher.getMaxQuantity() == null ? Long.MAX_VALUE : voucher.getMaxQuantity();
            if (occupiedSlots > maxVoucherQty || issueCount > maxVoucherQty - occupiedSlots) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Voucher " + voucher.getCode() + " không đủ quota để cấp gói"
                );
            }

            long currentVoucherQty = voucher.getQuantity() == null ? 0L : voucher.getQuantity();
            long newQuantity = currentVoucherQty + issueCount;
            if (newQuantity > Integer.MAX_VALUE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tổng số voucher đã phát vượt quá giới hạn lưu trữ");
            }

            Integer effectiveValidDays = bundleValidDays != null ? bundleValidDays : voucher.getValidDays();
            LocalDateTime expiresAt = effectiveValidDays == null ? null : now.plusDays(effectiveValidDays);

            for (int i = 0; i < issueCount; i++) {
                detailsToSave.add(VoucherDetail.builder()
                        .voucher(voucher)
                        .customer(customer)
                        .code(createVoucherDetailCode())
                        .status(VoucherStatus.ISSUED)
                        .voucherSourceType(VoucherSourceType.ISSUED)
                        .issuedAt(now)
                        .expiresAt(expiresAt)
                        .build());
            }

            voucher.setQuantity((int) newQuantity);
        }

        if (detailsToSave.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không có voucher hợp lệ để cấp cho gói");
        }

        voucherDetailRepository.saveAll(detailsToSave);
        voucherBundleRegistrationRepository.save(VoucherBundleRegistration.builder()
                .voucherBundleId(bundleId)
                .customerId(customer.getId())
                .price(price)
                .registeredAt(now)
                .build());

        bundle.setQuantity(currentBundleQty + 1);
        VoucherBundle savedBundle = voucherBundleRepository.saveAndFlush(bundle);
        return new VoucherBundleResponse(savedBundle);
    }


    private Customer resolveCustomerForRegistration(
            Authentication authentication,
            String username,
            VoucherBundleRegisterRequest request
    ) {
        if (request != null && request.getCustomerId() != null) {
            if (!hasPrivilegedRegistrationRole(authentication)) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Không có quyền đăng ký gói voucher cho khách hàng khác"
                );
            }
            return customerRepository.findById(request.getCustomerId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy khách hàng"));
        }

        // tài khoản liên kết khách qua users.customer_id; số điện thoại chỉ là dự phòng
        Optional<Customer> customer = customerRepository.findCustomerIdByUsername(username)
                .flatMap(customerRepository::findById)
                .or(() -> customerRepository.findByPhoneNative(username.trim()));
        if (customer.isPresent()) {
            return customer.get();
        }

        throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Không tìm thấy khách hàng tương ứng với tài khoản: " + username
        );
    }

    private boolean hasPrivilegedRegistrationRole(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream().anyMatch(auth -> {
            String role = auth.getAuthority();
            return "ROLE_ADMIN".equals(role)
                    || "ROLE_MANAGER".equals(role)
                    || "ROLE_STAFF".equals(role)
                    || "vouchers".equals(role);
        });
    }

    private Authentication getCurrentAuthentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa đăng nhập");
        }
        return authentication;
    }

    private String extractUsername(Authentication authentication) {
        String username = authentication.getName();
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Token thiếu thông tin người dùng");
        }
        return username;
    }

    private String getCurrentUsername() {
        return extractUsername(getCurrentAuthentication());
    }

    private String createVoucherDetailCode() {
        String code;
        do {
            code = "BDL" + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, 10).toUpperCase();
        } while (voucherDetailRepository.existsByCode(code));
        return code;
    }

    private boolean isVisibleToCustomer(VoucherBundle bundle, Set<Long> joinedGroupIds) {
        CustomerGroupStatus status = bundle.getCustomerGroupStatus();
        if (status == null || status == CustomerGroupStatus.ALL) {
            return true;
        }
        if (status == CustomerGroupStatus.CUSTOMER_GROUP) {
            Long targetGroupId = bundle.getCustomerGroupId();
            return targetGroupId != null && joinedGroupIds.contains(targetGroupId);
        }
        return false;
    }

    /** Số tiền tối đa khách được giảm nhờ voucher này trong gói ("Trị giá đến"). */
    private BigDecimal calculateBundleItemValue(Voucher voucher, long quantityPerBundle) {
        if (voucher == null || quantityPerBundle <= 0) {
            return BigDecimal.ZERO;
        }

        BigDecimal maxOrderValue = voucher.getMaxOrderValue() != null
                ? voucher.getMaxOrderValue()
                : BigDecimal.ZERO;
        BigDecimal discountValue = voucher.getDiscountValue() != null
                ? voucher.getDiscountValue()
                : BigDecimal.ZERO;
        PromotionType discountType = voucher.getDiscountType();

        if (discountType == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Voucher #" + voucher.getId() + " chưa cấu hình loại giảm giá"
            );
        }

        BigDecimal unitValue = switch (discountType) {
            case PERCENTAGE -> maxOrderValue.multiply(discountValue).divide(ONE_HUNDRED, MathContext.DECIMAL64);
            case FIXED_AMOUNT -> discountValue;
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Loại giảm giá không được hỗ trợ cho gói voucher: " + discountType
            );
        };

        return unitValue.multiply(BigDecimal.valueOf(quantityPerBundle));
    }

    private void validateUniqueCode(String code, Long excludeId) {
        boolean exists = excludeId == null
                ? voucherBundleRepository.existsByCodeIncludingDeleted(code)
                : voucherBundleRepository.existsByCodeAndIdNot(code, excludeId);
        if (exists) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã gói voucher đã tồn tại");
        }
    }

    private String generateNextBundleCode(String baseCode) {
        String prefix = resolveBundlePrefix(baseCode);
        List<String> existingCodes = voucherBundleRepository.findAllCodesIncludingDeletedByPrefix(prefix + "%");
        Pattern pattern = Pattern.compile("^" + Pattern.quote(prefix) + "(\\d+)$");

        Set<String> normalizedExisting = new HashSet<>();
        int maxNumber = 0;
        for (String existing : existingCodes) {
            if (existing == null) continue;
            String trimmed = existing.trim();
            normalizedExisting.add(trimmed.toUpperCase());
            Matcher matcher = pattern.matcher(trimmed);
            if (matcher.matches()) {
                int num = Integer.parseInt(matcher.group(1));
                if (num > maxNumber) {
                    maxNumber = num;
                }
            }
        }

        int nextNumber = maxNumber + 1;
        String candidate = prefix + String.format("%03d", nextNumber);
        while (normalizedExisting.contains(candidate.toUpperCase())
                || voucherBundleRepository.existsByCodeIncludingDeleted(candidate)) {
            nextNumber++;
            candidate = prefix + String.format("%03d", nextNumber);
        }
        return candidate;
    }

    private String resolveBundlePrefix(String code) {
        if (code != null) {
            Matcher matcher = BUNDLE_CODE_PATTERN.matcher(code.trim());
            if (matcher.matches()) {
                return BUNDLE_CODE_PREFIX;
            }
        }
        return BUNDLE_CODE_PREFIX;
    }

    private void validateRequest(VoucherBundleRequest request, boolean isUpdate) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu gói voucher không hợp lệ");
        }
        if (!isUpdate && (request.getName() == null || request.getName().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên gói voucher không được để trống");
        }
        if (request.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP
                && request.getCustomerGroupId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn nhóm khách hàng");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gói voucher phải có ít nhất 1 voucher thành phần");
        }
    }

    private Long resolveCustomerGroupId(VoucherBundleRequest request) {
        return request.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP
                ? request.getCustomerGroupId()
                : null;
    }

    private void syncBundleItems(VoucherBundle bundle, List<VoucherBundleItemRequest> itemRequests) {
        Set<Long> uniqueVoucherIds = new LinkedHashSet<>(itemRequests.size());
        Set<Long> seenInRequest = new HashSet<>(itemRequests.size());

        for (VoucherBundleItemRequest req : itemRequests) {
            if (req.getVoucherId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu voucherId trong danh sách");
            }
            if (!seenInRequest.add(req.getVoucherId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Voucher #" + req.getVoucherId() + " bị trùng trong gói"
                );
            }
            if (req.getQuantityPerBundle() == null || req.getQuantityPerBundle() <= 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Số lượng voucher trong gói phải lớn hơn 0"
                );
            }
            uniqueVoucherIds.add(req.getVoucherId());
        }

        List<Voucher> foundVouchers = voucherRepository.findAllById(uniqueVoucherIds);
        Map<Long, Voucher> voucherRefs = new HashMap<>(foundVouchers.size());
        for (Voucher voucher : foundVouchers) {
            voucherRefs.put(voucher.getId(), voucher);
        }

        if (voucherRefs.size() != uniqueVoucherIds.size()) {
            Set<Long> missingIds = new HashSet<>(uniqueVoucherIds);
            missingIds.removeAll(voucherRefs.keySet());
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Không tìm thấy voucher #" + missingIds.iterator().next()
            );
        }

        Map<Long, VoucherBundleItem> existingByVoucherId = new HashMap<>(bundle.getVoucherBundleItems().size());
        for (VoucherBundleItem existing : bundle.getVoucherBundleItems()) {
            if (existing.getVoucher() != null && existing.getVoucher().getId() != null) {
                existingByVoucherId.put(existing.getVoucher().getId(), existing);
            }
        }

        List<VoucherBundleItem> targetItems = bundle.getVoucherBundleItems();
        targetItems.clear();

        BigDecimal totalBundleValue = BigDecimal.ZERO;

        for (VoucherBundleItemRequest req : itemRequests) {
            Voucher voucher = voucherRefs.get(req.getVoucherId());
            VoucherBundleItem item = existingByVoucherId.get(req.getVoucherId());
            if (item == null) {
                item = VoucherBundleItem.builder()
                        .voucher(voucher)
                        .voucherBundle(bundle)
                        .build();
            }

            long quantityPerBundle = req.getQuantityPerBundle();
            BigDecimal bundleItemValue = calculateBundleItemValue(voucher, quantityPerBundle);

            item.setQuantityPerBundle(quantityPerBundle);
            item.setBundleItemValue(bundleItemValue);
            targetItems.add(item);

            totalBundleValue = totalBundleValue.add(bundleItemValue);
        }

        bundle.setBundleValue(totalBundleValue);
    }
}
