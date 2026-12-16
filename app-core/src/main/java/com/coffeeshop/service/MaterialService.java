package com.coffeeshop.service;

import com.coffeeshop.dto.request.MaterialPackageRequest;
import com.coffeeshop.dto.request.MaterialRequest;
import com.coffeeshop.dto.response.MaterialBatchResponse;
import com.coffeeshop.dto.response.MaterialResponse;
import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialPackage;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.MaterialBatchRepository;
import com.coffeeshop.repository.MaterialPackageRepository;
import com.coffeeshop.repository.MaterialRepository;
import com.coffeeshop.repository.RecipeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Nguyên liệu thô: tên, đơn vị tính (danh mục dùng chung), quy cách đóng gói, số ngày cảnh báo hạn.
 * Số lượng = tổng còn lại các lô: chỉ đổi qua nhập kho / xuất hủy (MaterialBatchService) và đơn pha (StockService).
 */
@Service
@RequiredArgsConstructor
public class MaterialService {

    private final MaterialRepository materialRepository;
    private final MaterialPackageRepository packageRepository;
    private final MaterialBatchRepository batchRepository;
    private final RecipeRepository recipeRepository;
    private final StockService stockService;
    private final CoffeeCostSnapshotService costSnapshotService;

    @Transactional(readOnly = true)
    public List<MaterialResponse> findAll() {
        LocalDate today = LocalDate.now();
        Map<Long, List<MaterialResponse.Usage>> usedIn = usage();
        Map<Long, List<MaterialPackage>> packages = packageRepository.findAllByOrderBySizeAsc().stream()
                .collect(Collectors.groupingBy(p -> p.getMaterial().getId()));
        Map<Long, List<MaterialBatchResponse>> batches = batchRepository.findAllInStock().stream()
                .map(b -> MaterialBatchResponse.from(b, today))
                .collect(Collectors.groupingBy(MaterialBatchResponse::materialId));
        return materialRepository.findAllByOrderByNameAsc().stream()
                .map(m -> MaterialResponse.from(m, usedIn.getOrDefault(m.getId(), List.of()),
                        packages.getOrDefault(m.getId(), List.of()), batches.getOrDefault(m.getId(), List.of())))
                .toList();
    }

    @Transactional
    public MaterialResponse create(MaterialRequest request) {
        String name = request.name().trim();
        if (materialRepository.existsByNameIgnoreCase(name)) {
            throw new BadRequestException("Nguyên liệu đã tồn tại: " + name);
        }
        Material material = Material.builder().name(name).unit(request.unit().trim())
                .quantity(request.quantity() == null ? BigDecimal.ZERO : request.quantity())
                .unitCost(request.unitCost()).build();
        Material saved = materialRepository.saveAndFlush(material);
        costSnapshotService.captureAllActiveRecipes();
        return MaterialResponse.from(saved);
    }

    @Transactional
    public MaterialResponse update(Long id, MaterialRequest request) {
        Material material = get(id);
        String name = request.name().trim();
        if (!material.getName().equalsIgnoreCase(name) && materialRepository.existsByNameIgnoreCase(name)) {
            throw new BadRequestException("Nguyên liệu đã tồn tại: " + name);
        }
        String unit = unitService.requireName(request.unit());
        if (!unit.equalsIgnoreCase(material.getUnit())
                && (packageRepository.existsByMaterialId(id) || batchRepository.existsByMaterialId(id))) {
            throw new BadRequestException("Nguyên liệu đã có quy cách / lô theo \"%s\", không đổi đơn vị tính được".formatted(material.getUnit()));
        }
        material.setName(name);
        material.setUnit(request.unit().trim());
        if (request.quantity() != null) material.setQuantity(request.quantity());
        if (request.unitCost() != null) material.setUnitCost(request.unitCost());
        materialRepository.flush();
        stockService.refreshAvailability();
        costSnapshotService.captureAllActiveRecipes();
        return withUsage(material);
    }

    /** Còn trong công thức (bất kỳ phiên bản nào) hoặc còn hàng trong lô thì không xóa được. */
    @Transactional
    public void delete(Long id) {
        Material material = get(id);
        if (materialRepository.isUsedInRecipe(id)) {
            throw new BadRequestException("Nguyên liệu đang có trong công thức, không thể xóa: " + material.getName());
        }
        if (material.getQuantity().signum() > 0) {
            throw new BadRequestException("Nguyên liệu còn hàng trong lô, xuất hủy hết trước khi xóa: " + material.getName());
        }
        material.softDelete();
    }

    // ---- quy cách đóng gói ------------------------------------------------

    @Transactional
    public MaterialResponse.Package addPackage(Long materialId, MaterialPackageRequest request) {
        Material material = get(materialId);
        String name = request.name().trim();
        if (packageRepository.existsByMaterialIdAndNameIgnoreCase(materialId, name)) {
            throw new BadRequestException("Quy cách đã có: " + name);
        }
        return MaterialResponse.Package.from(packageRepository.save(
                MaterialPackage.builder().material(material).name(name).size(request.size()).build()));
    }

    /** Sửa quy cách không đổi các lô đã nhập (lô chụp lại tên + dung tích lúc nhập). */
    @Transactional
    public MaterialResponse.Package updatePackage(Long id, MaterialPackageRequest request) {
        MaterialPackage p = getPackage(id);
        String name = request.name().trim();
        if (!p.getName().equalsIgnoreCase(name) && packageRepository.existsByMaterialIdAndNameIgnoreCase(p.getMaterial().getId(), name)) {
            throw new BadRequestException("Quy cách đã có: " + name);
        }
        p.setName(name);
        p.setSize(request.size());
        return MaterialResponse.Package.from(p);
    }

    @Transactional
    public void deletePackage(Long id) {
        getPackage(id).softDelete();
    }

    Material get(Long id) {
        return materialRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nguyên liệu: " + id));
    }

    private MaterialPackage getPackage(Long id) {
        return packageRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quy cách: " + id));
    }

    private MaterialResponse one(Material m) {
        LocalDate today = LocalDate.now();
        return MaterialResponse.from(m, usage().getOrDefault(m.getId(), List.of()),
                packageRepository.findByMaterialIdOrderBySizeAsc(m.getId()),
                batchRepository.findInStock(m.getId()).stream().map(b -> MaterialBatchResponse.from(b, today)).toList());
    }

    private Map<Long, List<MaterialResponse.Usage>> usage() {
        Map<Long, List<MaterialResponse.Usage>> usedIn = new HashMap<>();
        for (var recipe : recipeRepository.findAllActiveWithMaterials()) {
            for (var line : recipe.getMaterials()) {
                usedIn.computeIfAbsent(line.getMaterial().getId(), k -> new ArrayList<>()).add(new MaterialResponse.Usage(
                        "COFFEE", recipe.getCoffee().getId(), recipe.getCoffee().getName(), line.getQuantity()));
            }
        }
        return usedIn;
    }
}
