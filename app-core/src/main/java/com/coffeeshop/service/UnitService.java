package com.coffeeshop.service;

import com.coffeeshop.dto.request.UnitRequest;
import com.coffeeshop.dto.response.UnitResponse;
import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.Unit;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.MaterialRepository;
import com.coffeeshop.repository.UnitRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Đơn vị tính dùng chung cho mọi nguyên liệu. Đổi tên thì các nguyên liệu đang dùng đổi theo;
 * đơn vị đang có nguyên liệu dùng thì không xóa được.
 */
@Service
@RequiredArgsConstructor
public class UnitService {

    private final UnitRepository unitRepository;
    private final MaterialRepository materialRepository;

    @Transactional(readOnly = true)
    public List<UnitResponse> findAll() {
        Map<String, Long> used = materialRepository.findAll().stream()
                .collect(Collectors.groupingBy(m -> m.getUnit().toLowerCase(), Collectors.counting()));
        return unitRepository.findAllByOrderByNameAsc().stream()
                .map(u -> new UnitResponse(u.getId(), u.getName(), used.getOrDefault(u.getName().toLowerCase(), 0L)))
                .toList();
    }

    @Transactional
    public UnitResponse create(UnitRequest request) {
        String name = request.name().trim();
        if (unitRepository.findByNameIgnoreCase(name).isPresent()) throw new BadRequestException("Đơn vị tính đã tồn tại: " + name);
        Unit u = unitRepository.save(Unit.builder().name(name).build());
        return new UnitResponse(u.getId(), u.getName(), 0);
    }

    @Transactional
    public UnitResponse update(Long id, UnitRequest request) {
        Unit u = get(id);
        String name = request.name().trim();
        unitRepository.findByNameIgnoreCase(name).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw new BadRequestException("Đơn vị tính đã tồn tại: " + name);
        });
        List<Material> materials = materialRepository.findByUnitIgnoreCase(u.getName());
        materials.forEach(m -> m.setUnit(name));
        u.setName(name);
        return new UnitResponse(u.getId(), u.getName(), materials.size());
    }

    @Transactional
    public void delete(Long id) {
        Unit u = get(id);
        int used = materialRepository.findByUnitIgnoreCase(u.getName()).size();
        if (used > 0) throw new BadRequestException("Đơn vị \"%s\" đang dùng cho %d nguyên liệu, không thể xóa".formatted(u.getName(), used));
        u.softDelete();
    }

    /** Tên chuẩn của đơn vị trong danh mục; không có thì báo lỗi. */
    String requireName(String name) {
        return unitRepository.findByNameIgnoreCase(name.trim()).map(Unit::getName)
                .orElseThrow(() -> new BadRequestException("Đơn vị tính chưa có trong danh mục: " + name.trim()));
    }

    private Unit get(Long id) {
        return unitRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn vị tính: " + id));
    }
}
