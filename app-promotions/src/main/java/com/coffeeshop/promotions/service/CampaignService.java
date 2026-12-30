package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.request.CampaignItemRequest;
import com.coffeeshop.promotions.dto.request.CampaignRequest;
import com.coffeeshop.promotions.dto.response.ActiveCampaignResponse;
import com.coffeeshop.promotions.dto.response.CampaignResponse;
import com.coffeeshop.promotions.entity.Campaign;
import com.coffeeshop.promotions.entity.CampaignItem;
import com.coffeeshop.promotions.entity.Promotion;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.CampaignScopeStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.exception.ResourceNotFoundException;
import com.coffeeshop.promotions.export.ExcelSheet;
import com.coffeeshop.promotions.repository.CampaignRepository;
import com.coffeeshop.promotions.repository.PromotionRepository;
import com.coffeeshop.promotions.repository.VoucherRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CampaignService {

    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter EXPORT_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CampaignRepository campaignRepository;
    private final PromotionRepository promotionRepository;
    private final VoucherRepository voucherRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<CampaignResponse> getAll() {
        return campaignRepository.findAll().stream()
                .sorted(Comparator
                        .comparingInt((Campaign c) -> getStatusPriority(c.getStatus()))
                        .thenComparing(Campaign::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(CampaignResponse::new)
                .toList();
    }

    /** Chiến dịch ACTIVE và đang trong thời gian áp dụng, sắp kết thúc trước lên đầu. */
    @Transactional(readOnly = true)
    public List<ActiveCampaignResponse> getActive() {
        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        return campaignRepository.findByStatusIn(List.of(PromotionStatus.ACTIVE)).stream()
                .filter(c -> !now.isBefore(c.getStartDate()) && !now.isAfter(c.getEndDate()))
                .sorted(Comparator.comparing(Campaign::getEndDate).thenComparing(Campaign::getId))
                .map(ActiveCampaignResponse::of)
                .toList();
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
    public CampaignResponse findById(Long id) {
        Campaign campaign = getCampaignOrThrow(id);
        return new CampaignResponse(campaign);
    }

    @Transactional
    public CampaignResponse create(CampaignRequest request) {
        Campaign campaign = new Campaign();
        campaign.setCode(resolveCodeForCreate(request != null ? request.getCode() : null));
        return saveOrUpdate(campaign, request, true);
    }

    @Transactional
    public CampaignResponse update(Long id, CampaignRequest request) {
        Campaign campaign = getCampaignOrThrow(id);

        if (request != null && request.getCode() != null && !request.getCode().isBlank()) {
            String normalizedCode = request.getCode().trim().toUpperCase(Locale.ROOT);
            if (!normalizedCode.equals(campaign.getCode()) && campaignRepository.existsByCode(normalizedCode)) {
                throw new IllegalArgumentException("Mã chiến dịch đã tồn tại: " + normalizedCode);
            }
            campaign.setCode(normalizedCode);
        }

        return saveOrUpdate(campaign, request, false);
    }

    @Transactional
    public void deleteDraft(Long id) {
        Campaign campaign = getCampaignOrThrow(id);
        if (campaign.getStatus() != PromotionStatus.DRAFT) {
            throw new IllegalStateException("Chỉ có thể xóa chiến dịch ở trạng thái DRAFT");
        }

        if (campaign.getCampaignItems() != null) {
            campaign.getCampaignItems().clear();
        }
        campaignRepository.delete(campaign);
    }

    // 1. DRAFT -> ACTIVE (chỉ đổi campaign)
    // 3. PAUSED -> ACTIVE (đổi campaign + promotion/voucher đang PAUSED -> ACTIVE)
    @Transactional
    public CampaignResponse activate(Long id) {
        Campaign campaign = getCampaignOrThrow(id);
        PromotionStatus current = campaign.getStatus();

        if (current == PromotionStatus.DRAFT) {
            campaign.setStatus(PromotionStatus.ACTIVE);
            return new CampaignResponse(campaignRepository.save(campaign));
        }

        if (current == PromotionStatus.PAUSED) {
            campaign.setStatus(PromotionStatus.ACTIVE);
            transitionLinkedTargets(campaign, Set.of(PromotionStatus.PAUSED), PromotionStatus.ACTIVE);
            return new CampaignResponse(campaignRepository.save(campaign));
        }

        throw new IllegalStateException("Chỉ có thể kích hoạt chiến dịch ở trạng thái DRAFT hoặc PAUSED");
    }

    // 2. ACTIVE -> PAUSED (đổi campaign + promotion/voucher đang ACTIVE -> PAUSED)
    @Transactional
    public CampaignResponse pause(Long id) {
        Campaign campaign = getCampaignOrThrow(id);
        if (campaign.getStatus() != PromotionStatus.ACTIVE) {
            throw new IllegalStateException("Chỉ có thể tạm dừng chiến dịch ở trạng thái ACTIVE");
        }

        campaign.setStatus(PromotionStatus.PAUSED);
        transitionLinkedTargets(campaign, Set.of(PromotionStatus.ACTIVE), PromotionStatus.PAUSED);
        return new CampaignResponse(campaignRepository.save(campaign));
    }

    // 4. DRAFT / ACTIVE / PAUSED -> ENDED (đổi campaign + promotion/voucher liên kết)
    @Transactional
    public CampaignResponse end(Long id) {
        Campaign campaign = getCampaignOrThrow(id);
        PromotionStatus current = campaign.getStatus();
        if (current != PromotionStatus.DRAFT
                && current != PromotionStatus.ACTIVE
                && current != PromotionStatus.PAUSED) {
            throw new IllegalStateException("Chỉ có thể kết thúc chiến dịch ở trạng thái DRAFT, ACTIVE hoặc PAUSED");
        }

        campaign.setStatus(PromotionStatus.ENDED);
        transitionLinkedTargets(
                campaign,
                Set.of(PromotionStatus.DRAFT, PromotionStatus.ACTIVE, PromotionStatus.PAUSED),
                PromotionStatus.ENDED
        );
        return new CampaignResponse(campaignRepository.save(campaign));
    }

    // 5. Bật / tắt tự động kích hoạt cho campaign + promotion/voucher liên kết đang DRAFT
    @Transactional
    public CampaignResponse setAutoActivation(Long id, boolean enabled) {
        Campaign campaign = getCampaignOrThrow(id);
        AutoActivationStatus target = enabled ? AutoActivationStatus.ENABLED : AutoActivationStatus.DISABLED;

        campaign.setAutoActivationStatus(target);

        for (Long promotionId : collectPromotionIds(campaign)) {
            promotionRepository.findById(promotionId).ifPresent(promo -> {
                if (promo.getStatus() == PromotionStatus.DRAFT) {
                    promo.setAutoActivationStatus(target);
                    promotionRepository.save(promo);
                }
            });
        }

        for (Long voucherId : collectVoucherIds(campaign)) {
            voucherRepository.findById(voucherId).ifPresent(voucher -> {
                if (voucher.getStatus() == PromotionStatus.DRAFT) {
                    voucher.setAutoActivationStatus(target);
                    voucherRepository.save(voucher);
                }
            });
        }

        return new CampaignResponse(campaignRepository.save(campaign));
    }

    // 6. Tự động kết thúc khi hết hạn (DRAFT / ACTIVE / PAUSED -> ENDED)
    @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public int autoEndExpiredCampaigns() {
        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        List<Campaign> candidates = campaignRepository.findByStatusIn(
                List.of(PromotionStatus.DRAFT, PromotionStatus.ACTIVE, PromotionStatus.PAUSED)
        );

        int endedCount = 0;
        for (Campaign candidate : candidates) {
            Campaign campaign = campaignRepository.findById(candidate.getId()).orElse(null);
            if (campaign == null) {
                continue;
            }
            PromotionStatus status = campaign.getStatus();
            if (status != PromotionStatus.DRAFT
                    && status != PromotionStatus.ACTIVE
                    && status != PromotionStatus.PAUSED) {
                continue;
            }
            if (campaign.getEndDate() != null && !now.isBefore(campaign.getEndDate())) {
                campaign.setStatus(PromotionStatus.ENDED);
                transitionLinkedTargets(
                        campaign,
                        Set.of(PromotionStatus.DRAFT, PromotionStatus.ACTIVE, PromotionStatus.PAUSED),
                        PromotionStatus.ENDED
                );
                campaignRepository.save(campaign);
                endedCount++;
            }
        }
        return endedCount;
    }

    private void transitionLinkedTargets(
            Campaign campaign,
            Set<PromotionStatus> allowedSourceStatuses,
            PromotionStatus targetStatus) {
        for (Long promotionId : collectPromotionIds(campaign)) {
            promotionRepository.findById(promotionId).ifPresent(promo -> {
                if (allowedSourceStatuses.contains(promo.getStatus())) {
                    promo.setStatus(targetStatus);
                    promotionRepository.save(promo);
                }
            });
        }

        for (Long voucherId : collectVoucherIds(campaign)) {
            voucherRepository.findById(voucherId).ifPresent(voucher -> {
                if (allowedSourceStatuses.contains(voucher.getStatus())) {
                    voucher.setStatus(targetStatus);
                    voucherRepository.save(voucher);
                }
            });
        }
    }

    private Set<Long> collectPromotionIds(Campaign campaign) {
        Set<Long> ids = new LinkedHashSet<>();
        if (campaign.getCampaignItems() == null) {
            return ids;
        }
        for (CampaignItem item : campaign.getCampaignItems()) {
            if (item.getPromotion() != null && item.getPromotion().getId() != null) {
                ids.add(item.getPromotion().getId());
            }
        }
        return ids;
    }

    private Set<Long> collectVoucherIds(Campaign campaign) {
        Set<Long> ids = new LinkedHashSet<>();
        if (campaign.getCampaignItems() == null) {
            return ids;
        }
        for (CampaignItem item : campaign.getCampaignItems()) {
            if (item.getVoucher() != null && item.getVoucher().getId() != null) {
                ids.add(item.getVoucher().getId());
            }
        }
        return ids;
    }

    private Campaign getCampaignOrThrow(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("ID chiến dịch không hợp lệ");
        }
        return campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chiến dịch #" + id));
    }

    private CampaignResponse saveOrUpdate(Campaign campaign, CampaignRequest request, boolean isCreate) {
        validateRequest(request);
        applyHeaderFields(campaign, request, isCreate);

        syncItems(campaign, request.getCampaignItems());
        entityManager.flush();

        Campaign saved = campaignRepository.save(campaign);
        return new CampaignResponse(saved);
    }

    private void validateRequest(CampaignRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Dữ liệu chiến dịch không được để trống");
        }
        if (request.getName() == null || request.getName().isBlank()) {
            throw new IllegalArgumentException("Tên chiến dịch không được để trống");
        }
        if (request.getName().trim().length() > 150) {
            throw new IllegalArgumentException("Tên chiến dịch không được vượt quá 150 ký tự");
        }
        if (request.getDescription() != null && request.getDescription().trim().length() > 500) {
            throw new IllegalArgumentException("Mô tả chiến dịch không được vượt quá 500 ký tự");
        }
        if (request.getStartDate() == null || request.getEndDate() == null) {
            throw new IllegalArgumentException("Ngày bắt đầu và ngày kết thúc không được để trống");
        }
        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new IllegalArgumentException("Ngày kết thúc phải sau hoặc bằng ngày bắt đầu");
        }
    }

    private String resolveCodeForCreate(String rawCode) {
        if (rawCode != null && !rawCode.isBlank()) {
            String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
            if (normalized.length() > 50) {
                throw new IllegalArgumentException("Mã chiến dịch không được vượt quá 50 ký tự");
            }
            if (campaignRepository.existsByCode(normalized)) {
                throw new IllegalArgumentException("Mã chiến dịch đã tồn tại: " + normalized);
            }
            return normalized;
        }

        long nextSeq = campaignRepository.count() + 1;
        String candidate;
        do {
            candidate = String.format("CMP_%03d", nextSeq++);
        } while (campaignRepository.existsByCode(candidate));
        return candidate;
    }

    private void applyHeaderFields(Campaign campaign, CampaignRequest request, boolean isCreate) {
        campaign.setName(request.getName().trim());

        String description = request.getDescription();
        campaign.setDescription(description != null && !description.isBlank() ? description.trim() : null);

        campaign.setStartDate(request.getStartDate());
        campaign.setEndDate(request.getEndDate());

        if (isCreate && campaign.getStatus() == null) {
            campaign.setStatus(PromotionStatus.DRAFT);
        }

        AutoActivationStatus autoStatus = request.getStatus() != null
                ? request.getStatus()
                : AutoActivationStatus.DISABLED;
        campaign.setAutoActivationStatus(autoStatus);
    }

    private void syncItems(Campaign campaign, List<CampaignItemRequest> requests) {
        List<CampaignItem> currentItems = campaign.getCampaignItems();
        if (requests == null || requests.isEmpty()) {
            currentItems.clear();
            return;
        }

        Map<String, CampaignItem> existingByKey = new HashMap<>();
        for (CampaignItem existing : currentItems) {
            String key = targetKey(existing);
            if (key != null) {
                existingByKey.putIfAbsent(key, existing);
            }
        }

        Set<String> seenTargets = new HashSet<>();
        List<CampaignItem> resolvedItems = new ArrayList<>(requests.size());

        for (int i = 0; i < requests.size(); i++) {
            CampaignItemRequest req = requests.get(i);
            if (req == null) {
                throw new IllegalArgumentException("Mục chiến dịch tại vị trí #" + (i + 1) + " không hợp lệ");
            }

            CampaignScopeStatus scope = req.getCampaignScopeStatus() != null
                    ? req.getCampaignScopeStatus()
                    : CampaignScopeStatus.PROMOTION;

            if (req.getSortOrder() != null && req.getSortOrder() < 0) {
                throw new IllegalArgumentException("Thứ tự hiển thị phải >= 0");
            }
            if (req.getNote() != null && req.getNote().trim().length() > 255) {
                throw new IllegalArgumentException("Ghi chú mục chiến dịch không được vượt quá 255 ký tự");
            }

            Promotion promotion = null;
            Voucher voucher = null;
            String key;

            if (scope == CampaignScopeStatus.PROMOTION) {
                Long promotionId = req.getPromotion();
                if (promotionId == null) {
                    throw new IllegalArgumentException("Mục PROMOTION bắt buộc chọn đợt giảm giá");
                }
                key = "PROMOTION:" + promotionId;
                if (!seenTargets.add(key)) {
                    throw new IllegalArgumentException("Đợt giảm giá #" + promotionId + " bị trùng trong chiến dịch");
                }
                promotion = promotionRepository.findById(promotionId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đợt giảm giá #" + promotionId));
                if (promotion.getStatus() == PromotionStatus.ENDED) {
                    throw new IllegalArgumentException("Không thể gắn đợt giảm giá #" + promotionId + " đã kết thúc");
                }
            } else if (scope == CampaignScopeStatus.VOUCHER) {
                Long voucherId = req.getVoucher();
                if (voucherId == null) {
                    throw new IllegalArgumentException("Mục VOUCHER bắt buộc chọn voucher");
                }
                key = "VOUCHER:" + voucherId;
                if (!seenTargets.add(key)) {
                    throw new IllegalArgumentException("Voucher #" + voucherId + " bị trùng trong chiến dịch");
                }
                voucher = voucherRepository.findById(voucherId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher #" + voucherId));
            } else {
                throw new IllegalArgumentException("Loại mục chiến dịch không được hỗ trợ: " + scope);
            }

            CampaignItem item = existingByKey.get(key);
            if (item == null) {
                item = new CampaignItem();
                item.setCampaign(campaign);
            }

            item.setCampaignScopeStatus(scope);
            item.setPromotion(promotion);
            item.setVoucher(voucher);
            item.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : i + 1);
            item.setIsFeatured(Boolean.TRUE.equals(req.getIsFeatured()));
            item.setNote(req.getNote() != null && !req.getNote().isBlank() ? req.getNote().trim() : null);

            resolvedItems.add(item);
        }

        Set<CampaignItem> keepSet = new HashSet<>(resolvedItems);
        Iterator<CampaignItem> iterator = currentItems.iterator();
        while (iterator.hasNext()) {
            CampaignItem existing = iterator.next();
            if (!keepSet.contains(existing)) {
                iterator.remove();
            }
        }

        for (CampaignItem resolved : resolvedItems) {
            if (!currentItems.contains(resolved)) {
                currentItems.add(resolved);
            }
        }
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportExcel(
            LocalDate fromDate,
            LocalDate toDate,
            PromotionStatus status
    ) {
        LocalDate end = toDate != null ? toDate : LocalDate.now(APP_ZONE);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(29);
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("Ngày kết thúc phải bằng hoặc sau ngày bắt đầu");
        }

        LocalDateTime startDt = start.atStartOfDay();
        LocalDateTime endDt = end.atTime(LocalTime.MAX);

        List<Campaign> campaigns = campaignRepository.findAll().stream()
                .sorted(Comparator
                        .comparingInt((Campaign c) -> getStatusPriority(c.getStatus()))
                        .thenComparing(Campaign::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .filter(c -> status == null || status == c.getStatus())
                .filter(c -> matchesDateRange(c, startDt, endDt))
                .toList();

        long totalItems = campaigns.stream()
                .mapToLong(c -> c.getCampaignItems() != null ? c.getCampaignItems().size() : 0L)
                .sum();
        long activeCount = campaigns.stream().filter(c -> c.getStatus() == PromotionStatus.ACTIVE).count();
        long draftCount = campaigns.stream().filter(c -> c.getStatus() == PromotionStatus.DRAFT).count();
        long pausedCount = campaigns.stream().filter(c -> c.getStatus() == PromotionStatus.PAUSED).count();
        long endedCount = campaigns.stream().filter(c -> c.getStatus() == PromotionStatus.ENDED).count();

        long days = end.toEpochDay() - start.toEpochDay() + 1;

        ExcelSheet sheet = new ExcelSheet("ThongKeChienDich")
                .title("BÁO CÁO DANH SÁCH CHIẾN DỊCH")
                .line("Khoảng thời gian: " + start.format(EXPORT_DATE_FMT) + " - " + end.format(EXPORT_DATE_FMT) + " (" + days + " ngày)")
                .line("Tổng: " + campaigns.size() + " chiến dịch"
                        + " | Đang hoạt động: " + activeCount
                        + " | Tạm dừng: " + pausedCount
                        + " | Nháp: " + draftCount
                        + " | Đã kết thúc: " + endedCount
                        + " | Tổng mục gắn: " + totalItems)
                .header(
                        "Mã chiến dịch",
                        "Tên chiến dịch",
                        "Mô tả",
                        "Trạng thái",
                        "Tự kích hoạt",
                        "Ngày bắt đầu",
                        "Ngày kết thúc",
                        "Số mục gắn"
                );

        for (Campaign c : campaigns) {
            int itemCount = c.getCampaignItems() != null ? c.getCampaignItems().size() : 0;
            sheet.row(
                    c.getCode(),
                    c.getName(),
                    c.getDescription() != null ? c.getDescription() : "",
                    c.getStatus() != null ? c.getStatus().name() : "",
                    c.getAutoActivationStatus() != null ? c.getAutoActivationStatus().name() : "",
                    c.getStartDate(),
                    c.getEndDate(),
                    itemCount
            );
        }

        sheet.mergeTitle();
        return sheet.download("danh-sach-chien-dich-" + start + "-den-" + end);
    }

    private boolean matchesDateRange(Campaign c, LocalDateTime filterStart, LocalDateTime filterEnd) {
        LocalDateTime cStart = c.getStartDate();
        LocalDateTime cEnd = c.getEndDate() != null ? c.getEndDate() : cStart;
        if (cStart == null && cEnd == null) {
            return false;
        }
        LocalDateTime effectiveStart = cStart != null ? cStart : cEnd;
        LocalDateTime effectiveEnd = cEnd != null ? cEnd : cStart;
        return !effectiveEnd.isBefore(filterStart) && !effectiveStart.isAfter(filterEnd);
    }

    private String targetKey(CampaignItem item) {
        if (item == null) {
            return null;
        }
        if (item.getCampaignScopeStatus() == CampaignScopeStatus.VOUCHER && item.getVoucher() != null) {
            return "VOUCHER:" + item.getVoucher().getId();
        }
        if (item.getPromotion() != null) {
            return "PROMOTION:" + item.getPromotion().getId();
        }
        if (item.getVoucher() != null) {
            return "VOUCHER:" + item.getVoucher().getId();
        }
        return null;
    }
}
