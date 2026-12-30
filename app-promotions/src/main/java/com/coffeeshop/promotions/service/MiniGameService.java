package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.request.MiniGameItemRequest;
import com.coffeeshop.promotions.dto.request.MiniGameRequest;
import com.coffeeshop.promotions.dto.response.MiniGameItemResponse;
import com.coffeeshop.promotions.dto.response.MiniGamePlayResponse;
import com.coffeeshop.promotions.dto.response.MiniGameResponse;
import com.coffeeshop.promotions.entity.Customer;
import com.coffeeshop.promotions.entity.MiniGame;
import com.coffeeshop.promotions.entity.MiniGameItem;
import com.coffeeshop.promotions.entity.Voucher;
import com.coffeeshop.promotions.entity.VoucherDetail;
import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.RewardType;
import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import com.coffeeshop.promotions.repository.CustomerGroupMemberRepository;
import com.coffeeshop.promotions.repository.CustomerRepository;
import com.coffeeshop.promotions.repository.MiniGameItemRepository;
import com.coffeeshop.promotions.repository.MiniGameRepository;
import com.coffeeshop.promotions.repository.VoucherDetailRepository;
import com.coffeeshop.promotions.repository.VoucherRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MiniGameService {

    private static final String MINIGAME_CODE_PREFIX = "MN_";
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String CODE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private final MiniGameRepository miniGameRepository;
    private final MiniGameItemRepository miniGameItemRepository;
    private final VoucherRepository voucherRepository;
    private final VoucherDetailRepository voucherDetailRepository;
    private final CustomerRepository customerRepository;
    private final CustomerGroupMemberRepository customerGroupMemberRepository;

    private int getStatusPriority(PromotionStatus status) {
        if (status == null) return 5;
        return switch (status) {
            case ACTIVE -> 1;
            case PAUSED -> 2;
            case DRAFT -> 3;
            case ENDED -> 4;
        };
    }

    @Transactional
    public List<MiniGameResponse> getAllForAdmin() {
        autoExpireGames(LocalDateTime.now(APP_ZONE));
        return miniGameRepository.findAllWithItemsOrderByIdDesc().stream()
                .sorted(Comparator
                        .comparingInt((MiniGame g) -> getStatusPriority(g.getStatus()))
                        .thenComparing(MiniGame::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(game -> MiniGameResponse.from(game, sortItems(game.getMiniGameItems())))
                .toList();
    }

    @Transactional
    public MiniGameResponse getDetailForAdmin(Long id) {
        MiniGame game = findGame(id);
        expireIfNeeded(game, LocalDateTime.now(APP_ZONE));
        return MiniGameResponse.from(game, sortItems(miniGameItemRepository.findAllByMiniGameIdOrdered(id)));
    }

    @Transactional
    public List<MiniGameResponse> getAvailableForCustomer() {
        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        autoExpireGames(now);

        String username = getCurrentUsername();
        Set<Long> joinedGroupIds = customerGroupMemberRepository.findGroupIdsByUsername(username);

        return miniGameRepository.findAllByStatusOrderByIdDesc(PromotionStatus.ACTIVE).stream()
                .filter(game -> game.getStartDate() != null && game.getEndDate() != null)
                .filter(game -> !now.isBefore(game.getStartDate()) && !now.isAfter(game.getEndDate()))
                .filter(game -> isVisibleToCustomer(game, joinedGroupIds))
                .sorted(Comparator
                        .comparingInt((MiniGame g) -> getStatusPriority(g.getStatus()))
                        .thenComparing(MiniGame::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(game -> MiniGameResponse.from(
                        game,
                        sortItems(miniGameItemRepository.findAllByMiniGameIdOrdered(game.getId())).stream()
                                .filter(MiniGameItem::isActive)
                                .toList()
                ))
                .toList();
    }

    @Transactional
    public MiniGameResponse create(MiniGameRequest request) {
        validatePeriod(request);
        validateQuota(request);
        validateCustomerGroup(request);

        MiniGame game = MiniGame.builder()
                .code(resolveMiniGameCode(request.getCode()))
                .name(request.getName() != null ? request.getName().trim() : null)
                .gameType(request.getGameType())
                .status(PromotionStatus.DRAFT)
                .customerGroupStatus(request.getCustomerGroupStatus())
                .customerGroupId(request.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP
                        ? request.getCustomerGroupId() : null)
                .maxPlaysPerUser(resolveMaxPlaysPerUser(request.getMaxPlaysPerUser()))
                .quantity(0L)
                .maxQuantity(request.getMaxQuantity())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .build();

        syncMiniGameItems(game, request.getItems(), false);

        MiniGame saved = miniGameRepository.save(game);
        return MiniGameResponse.from(saved, sortItems(saved.getMiniGameItems()));
    }

    @Transactional
    public MiniGameResponse update(Long id, MiniGameRequest request) {
        validatePeriod(request);
        validateQuota(request);
        validateCustomerGroup(request);

        MiniGame game = findGame(id);
        expireIfNeeded(game, LocalDateTime.now(APP_ZONE));

        if (game.getStatus() == PromotionStatus.ACTIVE || game.getStatus() == PromotionStatus.ENDED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể sửa mini game ở trạng thái DRAFT hoặc PAUSED");
        }

        if (game.getCode() == null || game.getCode().isBlank()) {
            game.setCode(resolveMiniGameCode(request.getCode()));
        } else {
            String normalizedCode = normalizeCode(request.getCode());
            if (normalizedCode != null && !normalizedCode.equalsIgnoreCase(game.getCode())) {
                if (miniGameRepository.existsByCodeIgnoreCase(normalizedCode)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã mini game đã tồn tại");
                }
                game.setCode(normalizedCode);
            }
        }

        long currentPlayed = game.getQuantity() == null ? 0L : game.getQuantity();
        if (request.getQuantity() != null && request.getQuantity() < currentPlayed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể giảm lượt đã chơi thấp hơn hiện tại");
        }

        game.setName(request.getName() != null ? request.getName().trim() : null);
        game.setGameType(request.getGameType());
        game.setCustomerGroupStatus(request.getCustomerGroupStatus());
        game.setCustomerGroupId(request.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP
                ? request.getCustomerGroupId() : null);
        game.setMaxPlaysPerUser(resolveMaxPlaysPerUser(request.getMaxPlaysPerUser()));
        if (request.getQuantity() != null) {
            game.setQuantity(request.getQuantity());
        }
        game.setMaxQuantity(request.getMaxQuantity());
        game.setStartDate(request.getStartDate());
        game.setEndDate(request.getEndDate());

        syncMiniGameItems(game, request.getItems(), true);

        MiniGame saved = miniGameRepository.save(game);
        return MiniGameResponse.from(saved, sortItems(saved.getMiniGameItems()));
    }

    private void syncMiniGameItems(MiniGame game, List<MiniGameItemRequest> items, boolean isUpdate) {
        if (items == null) {
            if (!isUpdate) {
                game.getMiniGameItems().clear();
            }
            return;
        }

        if (isUpdate) {
            Set<Long> requestedIds = items.stream()
                    .map(MiniGameItemRequest::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());

            game.getMiniGameItems().removeIf(item -> item.getId() != null && !requestedIds.contains(item.getId()));
            miniGameRepository.flush();
        }

        for (long i = 0; i < items.size(); i++) {
            MiniGameItemRequest itemReq = items.get((int) i);
            validateItemGameMatch(game.getId(), itemReq);
            validateItemRequest(itemReq);
            Voucher voucher = resolveVoucher(itemReq);

            Long displayOrder = itemReq.getDisplayOrder() != null ? itemReq.getDisplayOrder() : i;
            String colorHex = (itemReq.getColorHex() == null || itemReq.getColorHex().isBlank())
                    ? "#d97706"
                    : itemReq.getColorHex().trim();

            if (isUpdate && itemReq.getId() != null) {
                MiniGameItem existing = game.getMiniGameItems().stream()
                        .filter(item -> item.getId() != null && item.getId().equals(itemReq.getId()))
                        .findFirst()
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND, "Không tìm thấy ô thưởng #" + itemReq.getId()
                        ));

                existing.setName(itemReq.getName().trim());
                existing.setRewardType(itemReq.getRewardType());
                existing.setPointsAmount(itemReq.getRewardType() == RewardType.POINTS ? itemReq.getPointsAmount() : null);
                existing.setVoucher(itemReq.getRewardType() == RewardType.VOUCHER ? voucher : null);
                existing.setQuantity(itemReq.getQuantity());
                existing.setWeight(itemReq.getWeight());
                existing.setDisplayOrder(displayOrder);
                existing.setColorHex(colorHex);
                existing.setActive(itemReq.isActive());
            } else {
                MiniGameItem newItem = MiniGameItem.builder()
                        .miniGame(game)
                        .name(itemReq.getName().trim())
                        .rewardType(itemReq.getRewardType())
                        .pointsAmount(itemReq.getRewardType() == RewardType.POINTS ? itemReq.getPointsAmount() : null)
                        .voucher(itemReq.getRewardType() == RewardType.VOUCHER ? voucher : null)
                        .quantity(itemReq.getQuantity())
                        .weight(itemReq.getWeight())
                        .displayOrder(displayOrder)
                        .colorHex(colorHex)
                        .isActive(itemReq.isActive())
                        .build();
                game.getMiniGameItems().add(newItem);
            }
        }
    }

    @Transactional
    public void activate(Long id) {
        MiniGame game = findGame(id);
        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        expireIfNeeded(game, now);

        if (game.getStatus() != PromotionStatus.DRAFT && game.getStatus() != PromotionStatus.PAUSED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể kích hoạt mini game ở trạng thái DRAFT hoặc PAUSED");
        }
        if (game.getStartDate() == null || game.getEndDate() == null
                || !game.getEndDate().isAfter(game.getStartDate())
                || now.isAfter(game.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian hiệu lực không hợp lệ");
        }
        List<MiniGameItem> eligibleItems = miniGameItemRepository.findEligibleItems(id);
        if (eligibleItems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần ít nhất 1 ô thưởng đang bật và còn số lượng");
        }
        validateActiveVouchersForActivation(eligibleItems);

        game.setStatus(PromotionStatus.ACTIVE);
        miniGameRepository.save(game);
    }

    private void validateActiveVouchersForActivation(List<MiniGameItem> items) {
        for (MiniGameItem item : items) {
            if (item.getRewardType() != RewardType.VOUCHER) {
                continue;
            }
            Voucher voucher = item.getVoucher();
            if (voucher == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Ô thưởng \"" + item.getName() + "\" chưa gắn voucher"
                );
            }
            Voucher latestVoucher = voucherRepository.findById(voucher.getId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Không tìm thấy voucher #" + voucher.getId()
                    ));
            if (latestVoucher.getStatus() != PromotionStatus.ACTIVE) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không thể kích hoạt mini game: voucher " + latestVoucher.getCode() + " đang ở trạng thái " + latestVoucher.getStatus()
                );
            }
        }
    }

    @Transactional
    public void pause(Long id) {
        MiniGame game = findGame(id);
        expireIfNeeded(game, LocalDateTime.now(APP_ZONE));

        if (game.getStatus() != PromotionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể tạm dừng mini game đang chạy");
        }
        game.setStatus(PromotionStatus.PAUSED);
        miniGameRepository.save(game);
    }

    @Transactional
    public void end(Long id) {
        MiniGame game = findGame(id);
        game.setStatus(PromotionStatus.ENDED);
        miniGameRepository.save(game);
    }

    @Transactional
    public void deleteDraft(Long id) {
        MiniGame game = findGame(id);
        expireIfNeeded(game, LocalDateTime.now(APP_ZONE));

        if (game.getStatus() != PromotionStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ được xóa bản nháp (DRAFT) của mini game");
        }
        miniGameRepository.delete(game);
    }

    @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void scheduledAutoEndExpiredGames() {
        int updated = autoExpireGames(LocalDateTime.now(APP_ZONE));
        if (updated > 0) {
            log.info("Auto-ended {} expired mini games", updated);
        }
    }

    private int autoExpireGames(LocalDateTime now) {
        List<MiniGame> candidates = new ArrayList<>();
        candidates.addAll(miniGameRepository.findAllByStatusOrderByIdDesc(PromotionStatus.ACTIVE));
        candidates.addAll(miniGameRepository.findAllByStatusOrderByIdDesc(PromotionStatus.PAUSED));

        int count = 0;
        for (MiniGame game : candidates) {
            if (expireIfNeeded(game, now)) {
                count++;
            }
        }
        return count;
    }

    private boolean expireIfNeeded(MiniGame game, LocalDateTime now) {
        if (game.getStatus() != PromotionStatus.ENDED && game.getEndDate() != null && now.isAfter(game.getEndDate())) {
            game.setStatus(PromotionStatus.ENDED);
            miniGameRepository.save(game);
            return true;
        }
        return false;
    }

    @Transactional(readOnly = true)
    public List<MiniGameItemResponse> getItems(Long miniGameId) {
        findGame(miniGameId);
        return miniGameItemRepository.findAllByMiniGameIdOrdered(miniGameId).stream()
                .map(MiniGameItemResponse::from)
                .toList();
    }

    @Transactional
    public MiniGameItemResponse addItem(Long miniGameId, MiniGameItemRequest request) {
        MiniGame game = findGame(miniGameId);
        validateItemGameMatch(miniGameId, request);
        validateItemRequest(request);
        Voucher voucher = resolveVoucher(request);

        Long defaultOrder = (long) game.getMiniGameItems().size();
        Long displayOrder = request.getDisplayOrder() != null ? request.getDisplayOrder() : defaultOrder;

        MiniGameItem item = MiniGameItem.builder()
                .miniGame(game)
                .name(request.getName().trim())
                .rewardType(request.getRewardType())
                .pointsAmount(request.getRewardType() == RewardType.POINTS ? request.getPointsAmount() : null)
                .voucher(request.getRewardType() == RewardType.VOUCHER ? voucher : null)
                .quantity(request.getQuantity())
                .weight(request.getWeight())
                .displayOrder(displayOrder)
                .colorHex((request.getColorHex() == null || request.getColorHex().isBlank()) ? "#d97706" : request.getColorHex().trim())
                .isActive(request.isActive())
                .build();

        game.getMiniGameItems().add(item);
        return MiniGameItemResponse.from(miniGameItemRepository.save(item));
    }

    @Transactional
    public MiniGameItemResponse updateItem(Long miniGameId, Long itemId, MiniGameItemRequest request) {
        findGame(miniGameId);
        validateItemGameMatch(miniGameId, request);
        validateItemRequest(request);

        MiniGameItem item = miniGameItemRepository.findByIdAndMiniGame_Id(itemId, miniGameId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ô thưởng #" + itemId));

        Voucher voucher = resolveVoucher(request);

        item.setName(request.getName().trim());
        item.setRewardType(request.getRewardType());
        item.setPointsAmount(request.getRewardType() == RewardType.POINTS ? request.getPointsAmount() : null);
        item.setVoucher(request.getRewardType() == RewardType.VOUCHER ? voucher : null);
        item.setQuantity(request.getQuantity());
        item.setWeight(request.getWeight());
        if (request.getDisplayOrder() != null) {
            item.setDisplayOrder(request.getDisplayOrder());
        }
        if (request.getColorHex() != null && !request.getColorHex().isBlank()) {
            item.setColorHex(request.getColorHex().trim());
        }
        item.setActive(request.isActive());

        return MiniGameItemResponse.from(miniGameItemRepository.save(item));
    }

    @Transactional
    public void deleteItem(Long miniGameId, Long itemId) {
        MiniGameItem item = miniGameItemRepository.findByIdAndMiniGame_Id(itemId, miniGameId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ô thưởng #" + itemId));
        miniGameItemRepository.delete(item);
    }

    @Transactional
    public MiniGamePlayResponse play(Long miniGameId) {
        String username = getCurrentUsername();
        Long customerId = customerRepository.findCustomerIdByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy khách hàng"));

        Customer customer = customerRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy khách hàng"));
        MiniGame game = miniGameRepository.findByIdForUpdate(miniGameId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mini game"));

        LocalDateTime now = LocalDateTime.now(APP_ZONE);
        if (expireIfNeeded(game, now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mini game đã hết thời gian");
        }
        if (game.getStatus() != PromotionStatus.ACTIVE || (game.getStartDate() != null && now.isBefore(game.getStartDate()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mini game hiện không mở");
        }

        long currentPlayed = game.getQuantity() == null ? 0L : game.getQuantity();
        if (game.getMaxQuantity() != null && currentPlayed >= game.getMaxQuantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mini game đã hết lượt chơi");
        }

        long maxPlaysPerUser = resolveMaxPlaysPerUser(game.getMaxPlaysPerUser());
        if (maxPlaysPerUser > 0) {
            long issuedCount = voucherDetailRepository.countIssuedMiniGameVouchersByCustomer(miniGameId, customerId);
            if (issuedCount >= maxPlaysPerUser) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Bạn đã đạt giới hạn " + maxPlaysPerUser + " lượt nhận thưởng voucher cho mini game này"
                );
            }
        }

        Set<Long> joinedGroupIds = customerGroupMemberRepository.findGroupIdsByUsername(username);
        if (!isVisibleToCustomer(game, joinedGroupIds)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc nhóm khách hàng áp dụng");
        }

        List<MiniGameItem> candidates = miniGameItemRepository.findEligibleItems(miniGameId);
        if (candidates.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đã hết phần thưởng");
        }

        MiniGameItem picked = pickWeighted(candidates);
        MiniGameItem lockedItem = miniGameItemRepository.findByIdForUpdate(picked.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ô thưởng"));

        if (lockedItem.getQuantity() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ô thưởng vừa hết số lượng");
        }
        lockedItem.setQuantity(lockedItem.getQuantity() - 1);
        game.setQuantity(currentPlayed + 1);

        int currentPoints = customer.getLoyaltyPoints() == null ? 0 : customer.getLoyaltyPoints();
        String voucherCode = null;

        if (lockedItem.getRewardType() == RewardType.POINTS) {
            long bonus = lockedItem.getPointsAmount() == null ? 0L : lockedItem.getPointsAmount();
            currentPoints = Math.toIntExact(currentPoints + bonus);
            customer.setLoyaltyPoints(currentPoints);
        } else if (lockedItem.getRewardType() == RewardType.VOUCHER && lockedItem.getVoucher() != null) {
            Voucher lockedVoucher = voucherRepository.findByIdForUpdate(lockedItem.getVoucher().getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher"));
            VoucherDetail detail = issueVoucherToCustomer(customer, lockedVoucher, now);
            voucherCode = detail.getCode();
        }

        return MiniGamePlayResponse.builder()
                .itemId(lockedItem.getId())
                .label(lockedItem.getName())
                .rewardType(lockedItem.getRewardType())
                .pointsAmount(lockedItem.getPointsAmount())
                .voucherCode(voucherCode)
                .remainingPoints(currentPoints)
                .build();
    }

    private long resolveMaxPlaysPerUser(Long maxPlaysPerUser) {
        if (maxPlaysPerUser == null) {
            return 1L;
        }
        if (maxPlaysPerUser < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giới hạn lượt chơi mỗi người phải từ 1 trở lên");
        }
        return maxPlaysPerUser;
    }

    private String resolveMiniGameCode(String requestedCode) {
        String normalized = normalizeCode(requestedCode);
        if (normalized != null && !normalized.isEmpty()) {
            if (!miniGameRepository.existsByCodeIgnoreCase(normalized)) {
                return normalized;
            }
            int suffix = 1;
            String candidate = normalized + "_" + suffix;
            while (miniGameRepository.existsByCodeIgnoreCase(candidate)) {
                suffix++;
                candidate = normalized + "_" + suffix;
            }
            return candidate;
        }

        int seq = 1;
        String candidate = String.format("%s%03d", MINIGAME_CODE_PREFIX, seq);
        while (miniGameRepository.existsByCodeIgnoreCase(candidate)) {
            seq++;
            candidate = String.format("%s%03d", MINIGAME_CODE_PREFIX, seq);
        }
        return candidate;
    }

    private String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase();
    }

    private void validatePeriod(MiniGameRequest req) {
        if (req.getStartDate() == null || req.getEndDate() == null || !req.getEndDate().isAfter(req.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate phải sau startDate");
        }
    }

    private void validateQuota(MiniGameRequest req) {
        if (req.getMaxQuantity() == null || req.getMaxQuantity() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxQuantity phải >= 1");
        }
        long qty = req.getQuantity() == null ? 0L : req.getQuantity();
        if (qty < 0 || qty > req.getMaxQuantity()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity không hợp lệ so với maxQuantity");
        }
        if (req.getMaxPlaysPerUser() != null && req.getMaxPlaysPerUser() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giới hạn lượt chơi mỗi người phải từ 1 trở lên");
        }
    }

    private void validateCustomerGroup(MiniGameRequest req) {
        if (req.getCustomerGroupStatus() == CustomerGroupStatus.CUSTOMER_GROUP && req.getCustomerGroupId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần chọn customerGroupId cho nhóm khách hàng");
        }
    }

    private void validateItemGameMatch(Long miniGameId, MiniGameItemRequest req) {
        if (req.getMiniGameId() != null && req.getMiniGameId() > 0 && !req.getMiniGameId().equals(miniGameId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "miniGameId không khớp với đường dẫn");
        }
    }

    private void validateItemRequest(MiniGameItemRequest req) {
        if (req.getName() == null || req.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên ô thưởng không được để trống");
        }
        if (req.getRewardType() == RewardType.POINTS && (req.getPointsAmount() == null || req.getPointsAmount() <= 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ô thưởng POINTS cần pointsAmount > 0");
        }
        if (req.getRewardType() == RewardType.VOUCHER && req.getVoucherId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ô thưởng VOUCHER cần voucherId");
        }
    }

    private Voucher resolveVoucher(MiniGameItemRequest req) {
        if (req.getRewardType() != RewardType.VOUCHER) {
            return null;
        }
        if (req.getVoucherId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ô thưởng VOUCHER phải chọn voucherId");
        }
        return voucherRepository.findById(req.getVoucherId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher #" + req.getVoucherId()));
    }

    private List<MiniGameItem> sortItems(List<MiniGameItem> items) {
        if (items == null || items.isEmpty()) return List.of();
        return items.stream()
                .sorted(Comparator.comparing(MiniGameItem::getDisplayOrder, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(MiniGameItem::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private MiniGameItem pickWeighted(List<MiniGameItem> items) {
        long total = items.stream().mapToLong(i -> Math.max(0L, i.getWeight())).sum();
        if (total <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tổng trọng số ô thưởng không hợp lệ");
        }
        long roll = SECURE_RANDOM.nextLong(total);
        long acc = 0;
        for (MiniGameItem item : items) {
            acc += Math.max(0L, item.getWeight());
            if (roll < acc) return item;
        }
        return items.get(items.size() - 1);
    }

    private VoucherDetail issueVoucherToCustomer(Customer customer, Voucher voucher, LocalDateTime now) {
        if (voucher.getMaxQuantity() != null
                && voucherDetailRepository.countTakenSlots(voucher.getId(), now) >= voucher.getMaxQuantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Voucher đã hết");
        }
        for (int i = 0; i < 5; i++) {
            VoucherDetail detail = VoucherDetail.builder()
                    .voucher(voucher)
                    .customer(customer)
                    .code(randomCode())
                    .status(VoucherStatus.ISSUED)
                    .voucherSourceType(VoucherSourceType.MINI_GAME)
                    .issuedAt(now)
                    .expiresAt(now.plusDays(voucher.getValidDays() == null ? 30 : voucher.getValidDays()))
                    .build();
            try {
                VoucherDetail saved = voucherDetailRepository.saveAndFlush(detail);
                voucher.setQuantity((voucher.getQuantity() == null ? 0 : voucher.getQuantity()) + 1);
                return saved;
            } catch (DataIntegrityViolationException ex) {
                if (i == 4) throw ex;
            }
        }
        throw new IllegalStateException("Không thể sinh mã voucher duy nhất");
    }

    private boolean isVisibleToCustomer(MiniGame game, Set<Long> joinedGroupIds) {
        if (game.getCustomerGroupStatus() == null) return false;
        return switch (game.getCustomerGroupStatus()) {
            case ALL -> true;
            case CUSTOMER_GROUP -> game.getCustomerGroupId() != null && joinedGroupIds.contains(game.getCustomerGroupId());
        };
    }

    private String getCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not authenticated");
        }
        return auth.getName();
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(CODE_CHARS.charAt(SECURE_RANDOM.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }

    private MiniGame findGame(Long id) {
        return miniGameRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mini game #" + id));
    }
}
