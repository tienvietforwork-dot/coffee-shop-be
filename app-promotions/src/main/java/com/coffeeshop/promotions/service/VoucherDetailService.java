package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.response.VoucherDetailResponse;
import com.coffeeshop.promotions.entity.CustomerGroup;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.VoucherDetail;
import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import com.coffeeshop.promotions.repository.VoucherDetailRepository;
import com.coffeeshop.promotions.repository.VoucherRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class VoucherDetailService {

    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter EXPORT_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final VoucherDetailRepository voucherDetailRepository;
    private final VoucherRepository voucherRepository;

    @Transactional(readOnly = true)
    public Page<VoucherDetailResponse> findIssuedVouchers(Long voucherId, Pageable pageable) {
        Pageable effectivePageable = resolvePageable(pageable);

        if (voucherId == null) {
            return voucherDetailRepository.findAllByOrderByIssuedAtDesc(effectivePageable)
                    .map(VoucherDetailResponse::new);
        }

        if (!voucherRepository.existsById(voucherId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher");
        }

        return voucherDetailRepository.findByVoucher_IdOrderByIssuedAtDesc(voucherId, effectivePageable)
                .map(VoucherDetailResponse::new);
    }

    @Transactional(readOnly = true)
    public List<Object[]> exportRows(
            Long voucherId,
            Long customerId,
            CustomerGroupStatus customerGroupStatus,
            Long customerGroupId,
            VoucherSourceType voucherSourceType,
            LocalDateTime startDate,
            LocalDateTime endDate) {

        return queryVoucherDetailsForExport(
                voucherId,
                customerId,
                customerGroupStatus,
                customerGroupId,
                voucherSourceType,
                startDate,
                endDate)
                .stream()
                .map(detail -> {
                    Voucher parentVoucher = detail.getVoucher();
                    return new Object[]{
                            detail.getId(),
                            detail.getCode(),
                            parentVoucher != null ? parentVoucher.getCode() : null,
                            detail.getCustomer() != null ? detail.getCustomer().getId() : null,
                            resolveCustomerGroupLabel(parentVoucher),
                            detail.getVoucherSourceType() != null ? detail.getVoucherSourceType().name() : null,
                            detail.getIssuedAt() != null ? detail.getIssuedAt().format(EXPORT_DATE_TIME_FORMATTER) : null,
                            detail.getExpiresAt() != null ? detail.getExpiresAt().format(EXPORT_DATE_TIME_FORMATTER) : null,
                            detail.getStatus() != null ? detail.getStatus().name() : null
                    };
                })
                .toList();
    }

    @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void autoEndExpiredVoucher() {
        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        List<VoucherDetail> issuedVouchers = voucherDetailRepository.findByStatus(VoucherStatus.ISSUED);

        List<VoucherDetail> expiredVouchers = new ArrayList<>();
        for (VoucherDetail detail : issuedVouchers) {
            if (detail.getExpiresAt() != null && !detail.getExpiresAt().isAfter(now)) {
                detail.setStatus(VoucherStatus.EXPIRED);
                expiredVouchers.add(detail);
            }
        }

        if (!expiredVouchers.isEmpty()) {
            voucherDetailRepository.saveAll(expiredVouchers);
        }
    }

    @Transactional
    public void revokeVoucher(Long id) {
        VoucherDetail voucherDetail = findByIdVoucherDetail(id);
        if (voucherDetail.getStatus() != VoucherStatus.ISSUED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể thu hồi voucher chưa sử dụng");
        }

        voucherDetail.setStatus(VoucherStatus.REVOKED);
        voucherDetailRepository.save(voucherDetail);

        Voucher voucher = voucherDetail.getVoucher();
        if (voucher != null) {
            int currentQuantity = voucher.getQuantity() != null ? voucher.getQuantity() : 0;
            voucher.setQuantity(currentQuantity + 1);
            voucherRepository.save(voucher);
        }
    }

    private VoucherDetail findByIdVoucherDetail(Long id) {
        return voucherDetailRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher detail"));
    }

    private Pageable resolvePageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "issuedAt"));
        }

        int pageNumber = Math.max(0, pageable.getPageNumber());
        int pageSize = pageable.getPageSize() > 0 ? pageable.getPageSize() : 20;
        Sort sort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : Sort.by(Sort.Direction.DESC, "issuedAt");

        return PageRequest.of(pageNumber, pageSize, sort);
    }

    private List<VoucherDetail> queryVoucherDetailsForExport(
            Long voucherId,
            Long customerId,
            CustomerGroupStatus customerGroupStatus,
            Long customerGroupId,
            VoucherSourceType voucherSourceType,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {
        List<VoucherDetail> baseList = (voucherId != null)
                ? voucherDetailRepository.findByVoucher_IdOrderByIssuedAtDesc(voucherId)
                : voucherDetailRepository.findAllByOrderByIssuedAtDesc();

        Stream<VoucherDetail> stream = baseList.stream();

        if (customerId != null) {
            stream = stream.filter(detail ->
                    detail.getCustomer() != null && customerId.equals(detail.getCustomer().getId()));
        }

        if (voucherSourceType != null) {
            stream = stream.filter(detail -> voucherSourceType == detail.getVoucherSourceType());
        }

        if (customerGroupStatus != null || customerGroupId != null) {
            stream = stream.filter(detail -> {
                Voucher parent = detail.getVoucher();
                if (parent == null) {
                    return false;
                }

                CustomerGroupStatus actualStatus = parent.getCustomerGroupStatus() != null
                        ? parent.getCustomerGroupStatus()
                        : CustomerGroupStatus.ALL;

                if (customerGroupStatus != null && actualStatus != customerGroupStatus) {
                    return false;
                }

                if (customerGroupId != null) {
                    return parent.getCustomerGroup() != null
                            && customerGroupId.equals(parent.getCustomerGroup().getId());
                }

                return true;
            });
        }

        if (startDate != null) {
            stream = stream.filter(detail -> detail.getIssuedAt() != null && !detail.getIssuedAt().isBefore(startDate));
        }

        if (endDate != null) {
            stream = stream.filter(detail -> detail.getIssuedAt() != null && !detail.getIssuedAt().isAfter(endDate));
        }

        return stream
                .sorted(Comparator.comparing(VoucherDetail::getIssuedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private String resolveCustomerGroupLabel(Voucher voucher) {
        if (voucher == null) {
            return "—";
        }

        CustomerGroupStatus groupStatus = voucher.getCustomerGroupStatus() != null
                ? voucher.getCustomerGroupStatus()
                : CustomerGroupStatus.ALL;

        if (groupStatus == CustomerGroupStatus.CUSTOMER_GROUP) {
            CustomerGroup group = voucher.getCustomerGroup();
            if (group != null) {
                if (group.getName() != null && !group.getName().isBlank()) {
                    return group.getName();
                }
                if (group.getId() != null) {
                    return "#" + group.getId();
                }
            }
            return "Nhóm khách hàng";
        }

        return "Tất cả khách hàng";
    }
}
