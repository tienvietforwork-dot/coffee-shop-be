package com.coffeeshop.service;

import com.coffeeshop.dto.request.DiningTableRequest;
import com.coffeeshop.entity.TableArea;
import com.coffeeshop.entity.TableFloor;
import com.coffeeshop.dto.response.DiningTableResponse;
import com.coffeeshop.entity.DiningTable;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.DiningTableRepository;
import com.coffeeshop.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DiningTableService {

    private final DiningTableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final TableLayoutService layoutService;

    /** đơn tại bàn còn "mở": giống bảng bàn của OrderService */
    private static final Set<OrderStatus> OPEN = EnumSet.of(OrderStatus.PENDING, OrderStatus.CONFIRMED,
            OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.DELIVERING);

    @Transactional(readOnly = true)
    public List<DiningTableResponse> findAll() {
        Map<Long, List<Order>> open = new HashMap<>();
        for (Order o : orderRepository.findOpenAtTables(null, OPEN)) {
            open.computeIfAbsent(o.getTable().getId(), k -> new ArrayList<>()).add(o);
        }
        LocalDateTime today = LocalDate.now().atStartOfDay();
        Map<Long, Object[]> todayStats = new HashMap<>();
        for (Object[] row : orderRepository.tableStatsBetween(today, today.plusDays(1))) {
            todayStats.put((Long) row[0], row);
        }
        return all().stream().map(t -> {
            List<Order> orders = open.getOrDefault(t.getId(), List.of());
            Object[] day = todayStats.get(t.getId());
            return DiningTableResponse.from(t, new DiningTableResponse.Stats(
                    orders.size(),
                    orders.stream().map(Order::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add),
                    day == null ? 0 : ((Number) day[1]).longValue(),
                    day == null ? BigDecimal.ZERO : new BigDecimal(day[2].toString())));
        }).toList();
    }

    @Transactional(readOnly = true)
    public DiningTableResponse findByQr(String qrCode) {
        return DiningTableResponse.from(getByQr(qrCode));
    }

    @Transactional
    public DiningTableResponse create(DiningTableRequest request) {
        if (tableRepository.existsByTableNo(request.tableNo())) {
            throw new BadRequestException("Số bàn đã tồn tại: " + request.tableNo());
        }
        DiningTable table = DiningTable.builder()
                .qrCode(UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                .build();
        apply(table, request);
        return DiningTableResponse.from(tableRepository.save(table));
    }

    @Transactional
    public DiningTableResponse update(Long id, DiningTableRequest request) {
        DiningTable table = get(id);
        if (!table.getTableNo().equals(request.tableNo()) && tableRepository.existsByTableNo(request.tableNo())) {
            throw new BadRequestException("Số bàn đã tồn tại: " + request.tableNo());
        }
        apply(table, request);
        return DiningTableResponse.from(table);
    }

    /** Issues a new QR code, invalidating the old sticker. */
    @Transactional
    public DiningTableResponse regenerateQr(Long id) {
        DiningTable table = get(id);
        table.setQrCode(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        return DiningTableResponse.from(table);
    }

    @Transactional
    public void delete(Long id) {
        get(id).softDelete();
    }

    /**
     * Sơ đồ bàn: theo thứ tự tầng, rồi khu vực trong tầng (bàn chưa xếp tầng / khu vực đứng sau), rồi số bàn —
     * màn order và màn Bàn nhóm theo thứ tự xuất hiện.
     */
    List<DiningTable> all() {
        return tableRepository.findAllByOrderByTableNoAsc().stream().sorted(LAYOUT_ORDER).toList();
    }

    private static final Comparator<DiningTable> LAYOUT_ORDER = Comparator
            .comparing((DiningTable t) -> t.getTableFloor() == null)
            .thenComparing(t -> t.getTableFloor() == null ? 0 : t.getTableFloor().getSortOrder())
            .thenComparing(t -> t.getTableFloor() == null ? 0L : t.getTableFloor().getId())
            .thenComparing(t -> t.getTableArea() == null)
            .thenComparing(t -> t.getTableArea() == null ? 0 : t.getTableArea().getSortOrder())
            .thenComparing(t -> t.getTableArea() == null ? 0L : t.getTableArea().getId());

    DiningTable get(Long id) {
        return tableRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn: " + id));
    }

    DiningTable getByQr(String qrCode) {
        return tableRepository.findByQrCode(qrCode)
                .orElseThrow(() -> new ResourceNotFoundException("Mã QR bàn không hợp lệ"));
    }

    /** khu vực quyết định tầng: chọn khu vực mà không chọn tầng thì lấy tầng của khu vực; khác tầng thì báo lỗi */
    private void apply(DiningTable table, DiningTableRequest request) {
        table.setTableNo(request.tableNo().trim());
        TableArea area = request.areaId() == null ? null : layoutService.getArea(request.areaId());
        TableFloor floor = request.floorId() == null ? (area == null ? null : area.getFloor()) : layoutService.getFloor(request.floorId());
        if (area != null && !area.getFloor().getId().equals(floor.getId())) {
            throw new BadRequestException("Khu vực " + area.getName() + " không thuộc tầng " + floor.getName());
        }
        table.setTableFloor(floor);
        table.setTableArea(area);
        table.setCapacity(request.capacity());
        if (request.status() != null) table.setStatus(request.status());
    }
}
