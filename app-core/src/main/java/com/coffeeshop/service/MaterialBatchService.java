package com.coffeeshop.service;

import com.coffeeshop.dto.request.BatchDisposeRequest;
import com.coffeeshop.dto.request.MaterialReceiptRequest;
import com.coffeeshop.dto.response.MaterialBatchMovementResponse;
import com.coffeeshop.dto.response.MaterialBatchResponse;
import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialBatch;
import com.coffeeshop.entity.MaterialBatchMovement;
import com.coffeeshop.entity.MaterialPackage;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.MaterialBatchMovementRepository;
import com.coffeeshop.repository.MaterialBatchRepository;
import com.coffeeshop.repository.MaterialPackageRepository;
import com.coffeeshop.repository.MaterialRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Lô nguyên liệu: nhập kho (mỗi dòng = 1 lô: quy cách × số gói, một hạn sử dụng chung), chọn lô đang tiêu hao,
 * xuất hủy, danh sách lô sắp hết hạn / quá hạn theo số ngày cảnh báo riêng của từng nguyên liệu.
 */
@Service
@RequiredArgsConstructor
public class MaterialBatchService {

    /** hạn gần nhất trước, lô chưa có hạn ở cuối, cùng hạn thì lô nhập trước */
    static final Comparator<MaterialBatch> FEFO = Comparator
            .comparing(MaterialBatch::getExpiryDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(MaterialBatch::getId);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd");

    private final MaterialRepository materialRepository;
    private final MaterialPackageRepository packageRepository;
    private final MaterialBatchRepository batchRepository;
    private final MaterialBatchMovementRepository movementRepository;
    private final StockService stockService;

    /** Nhập kho: tạo các lô, cộng số lượng nguyên liệu; nguyên liệu chưa có lô đang tiêu hao thì chọn lô hạn gần nhất. */
    @Transactional
    public List<MaterialBatchResponse> receive(MaterialReceiptRequest request) {
        LocalDate today = LocalDate.now();
        LocalDate received = request.receivedDate() == null ? today : request.receivedDate();
        if (received.isAfter(today)) throw new BadRequestException("Ngày nhập không được sau hôm nay");
        String day = received.format(DAY);
        String receiptCode = "PN%s-%02d".formatted(day, batchRepository.countByReceiptCodeStartingWith("PN" + day + "-") + 1);
        long seq = batchRepository.countByCodeStartingWith("L" + day + "-");
        // khóa trước mọi nguyên liệu của phiếu (khóa đọc lại từ DB nên phải làm trước khi cộng số lượng)
        stockService.lock(request.lines().stream().map(l -> material(l.materialId())).toList());
        List<MaterialBatch> created = new ArrayList<>();
        for (var line : request.lines()) {
            Material m = material(line.materialId());
            MaterialPackage p = packageRepository.findById(line.packageId())
                    .filter(x -> x.getMaterial().getId().equals(m.getId()))
                    .orElseThrow(() -> new BadRequestException("Quy cách không thuộc nguyên liệu " + m.getName()));
            if (line.expiryDate().isBefore(received)) {
                throw new BadRequestException("Hạn sử dụng của lô %s trước ngày nhập".formatted(m.getName()));
            }
            BigDecimal qty = p.getSize().multiply(line.packageCount());
            String note = line.note() == null || line.note().isBlank() ? request.note() : line.note().trim();
            MaterialBatch b = batchRepository.save(MaterialBatch.builder()
                    .code("L%s-%03d".formatted(day, ++seq)).receiptCode(receiptCode).material(m)
                    .packageId(p.getId()).packageName(p.getName()).packageSize(p.getSize()).packageCount(line.packageCount())
                    .quantity(qty).remaining(qty).expiryDate(line.expiryDate()).receivedDate(received).note(note)
                    .build());
            m.setQuantity(m.getQuantity().add(qty));
            created.add(b);
        }
        for (Material m : created.stream().map(MaterialBatch::getMaterial).distinct().toList()) {
            stockService.advanceConsuming(m, batchRepository.findInStock(m.getId()));
        }
        stockService.refreshAvailability();
        return created.stream().map(b -> MaterialBatchResponse.from(b, today)).toList();
    }

    /** Chọn lô dùng để tiêu hao: đơn bắt đầu pha trừ lô này trước. */
    @Transactional
    public MaterialBatchResponse setConsuming(Long materialId, Long batchId) {
        Material m = material(materialId);
        MaterialBatch b = batch(batchId);
        if (!b.getMaterial().getId().equals(m.getId())) throw new BadRequestException("Lô không thuộc nguyên liệu " + m.getName());
        if (b.getRemaining().signum() <= 0) throw new BadRequestException("Lô " + b.getCode() + " đã hết, không chọn tiêu hao được");
        m.setConsumingBatch(b);
        return MaterialBatchResponse.from(b, LocalDate.now());
    }

    /** Xuất hủy một phần / cả lô (hết hạn, hỏng…). */
    @Transactional
    public MaterialBatchResponse dispose(Long batchId, BatchDisposeRequest request) {
        MaterialBatch b = batch(batchId);
        BigDecimal q = request.quantity() == null ? b.getRemaining() : request.quantity();
        if (q.signum() <= 0) throw new BadRequestException("Lô " + b.getCode() + " đã hết");
        if (q.compareTo(b.getRemaining()) > 0) {
            throw new BadRequestException("Lô %s chỉ còn %s %s".formatted(b.getCode(), StockService.plain(b.getRemaining()), b.getMaterial().getUnit()));
        }
        Material m = b.getMaterial();
        stockService.lock(List.of(m));
        b.setRemaining(b.getRemaining().subtract(q));
        m.setQuantity(m.getQuantity().subtract(q));
        movementRepository.save(MaterialBatchMovement.builder().batch(b).kind(MaterialBatchMovement.DISPOSE)
                .quantity(q).note(request.reason().trim()).build());
        stockService.advanceConsuming(m, batchRepository.findInStock(m.getId()));
        stockService.refreshAvailability();
        return MaterialBatchResponse.from(b, LocalDate.now());
    }

    /** Lô còn hàng đã quá hạn hoặc còn ≤ số ngày cảnh báo của nguyên liệu, hạn gần nhất trước. */
    @Transactional(readOnly = true)
    public List<MaterialBatchResponse> expiring() {
        LocalDate today = LocalDate.now();
        // lọc thô theo số ngày cảnh báo lớn nhất (365), rồi lọc đúng theo từng nguyên liệu
        return batchRepository.findInStockExpiringBy(today.plusDays(365)).stream()
                .map(b -> MaterialBatchResponse.from(b, today))
                .filter(MaterialBatchResponse::warning)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MaterialBatchMovementResponse> movements(Long batchId) {
        batch(batchId);
        return movementRepository.findByBatch(batchId).stream().map(MaterialBatchMovementResponse::from).toList();
    }

    private Material material(Long id) {
        return materialRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nguyên liệu: " + id));
    }

    private MaterialBatch batch(Long id) {
        return batchRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lô: " + id));
    }
}
