package com.coffeeshop.service;

import com.coffeeshop.dto.request.TableAreaRequest;
import com.coffeeshop.dto.request.TableFloorRequest;
import com.coffeeshop.dto.response.TableFloorResponse;
import com.coffeeshop.entity.DiningTable;
import com.coffeeshop.entity.TableArea;
import com.coffeeshop.entity.TableFloor;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.DiningTableRepository;
import com.coffeeshop.repository.TableAreaRepository;
import com.coffeeshop.repository.TableFloorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tầng và khu vực của sơ đồ bàn. Xóa tầng / khu vực không xóa bàn: bàn trong đó về nhóm "chưa xếp"
 * (xóa tầng thì các khu vực của tầng cũng bị xóa).
 */
@Service
@RequiredArgsConstructor
public class TableLayoutService {

    private final TableFloorRepository floorRepository;
    private final TableAreaRepository areaRepository;
    private final DiningTableRepository tableRepository;

    @Transactional(readOnly = true)
    public List<TableFloorResponse> findAll() {
        Map<Long, Integer> perFloor = new HashMap<>(), perArea = new HashMap<>();
        for (DiningTable t : tableRepository.findAll()) {
            if (t.getTableFloor() != null) perFloor.merge(t.getTableFloor().getId(), 1, Integer::sum);
            if (t.getTableArea() != null) perArea.merge(t.getTableArea().getId(), 1, Integer::sum);
        }
        Map<Long, List<TableFloorResponse.Area>> areas = new HashMap<>();
        for (TableArea a : areaRepository.findAllByOrderBySortOrderAscIdAsc()) {
            areas.computeIfAbsent(a.getFloor().getId(), k -> new java.util.ArrayList<>())
                    .add(TableFloorResponse.Area.of(a, perArea.getOrDefault(a.getId(), 0)));
        }
        return floorRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(f -> TableFloorResponse.of(f, perFloor.getOrDefault(f.getId(), 0), areas.getOrDefault(f.getId(), List.of())))
                .toList();
    }

    // ---- khu vực ----

    @Transactional
    public TableFloorResponse.Area createArea(TableAreaRequest request) {
        TableFloor floor = getFloor(request.floorId());
        String name = request.name().trim();
        if (areaRepository.existsByFloorIdAndNameIgnoreCase(floor.getId(), name)) {
            throw new BadRequestException("Tầng " + floor.getName() + " đã có khu vực: " + name);
        }
        int order = request.sortOrder() != null ? request.sortOrder()
                : areaRepository.findByFloorId(floor.getId()).stream().mapToInt(TableArea::getSortOrder).max().orElse(0) + 1;
        TableArea area = areaRepository.save(TableArea.builder().floor(floor).name(name).sortOrder(order).build());
        return TableFloorResponse.Area.of(area, 0);
    }

    @Transactional
    public TableFloorResponse.Area updateArea(Long id, TableAreaRequest request) {
        TableArea area = getArea(id);
        TableFloor floor = getFloor(request.floorId());
        String name = request.name().trim();
        if (areaRepository.existsByFloorIdAndNameIgnoreCaseAndIdNot(floor.getId(), name, id)) {
            throw new BadRequestException("Tầng " + floor.getName() + " đã có khu vực: " + name);
        }
        List<DiningTable> tables = tableRepository.findByTableAreaId(id);
        if (!area.getFloor().getId().equals(floor.getId())) {
            // chuyển khu vực sang tầng khác: bàn trong khu vực đi theo
            tables.forEach(t -> t.setTableFloor(floor));
            area.setFloor(floor);
        }
        area.setName(name);
        if (request.sortOrder() != null) area.setSortOrder(request.sortOrder());
        return TableFloorResponse.Area.of(area, tables.size());
    }

    @Transactional
    public void deleteArea(Long id) {
        TableArea area = getArea(id);
        tableRepository.findByTableAreaId(id).forEach(t -> t.setTableArea(null));
        area.softDelete();
    }

    // ---- tầng ----

    @Transactional
    public TableFloorResponse createFloor(TableFloorRequest request) {
        String name = request.name().trim();
        if (floorRepository.existsByNameIgnoreCase(name)) {
            throw new BadRequestException("Tầng đã tồn tại: " + name);
        }
        int order = request.sortOrder() != null ? request.sortOrder()
                : floorRepository.findAllByOrderBySortOrderAscIdAsc().stream().mapToInt(TableFloor::getSortOrder).max().orElse(0) + 1;
        TableFloor floor = floorRepository.save(TableFloor.builder().name(name).sortOrder(order).build());
        return TableFloorResponse.of(floor, 0, List.of());
    }

    @Transactional
    public TableFloorResponse updateFloor(Long id, TableFloorRequest request) {
        TableFloor floor = getFloor(id);
        String name = request.name().trim();
        if (floorRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new BadRequestException("Tầng đã tồn tại: " + name);
        }
        floor.setName(name);
        if (request.sortOrder() != null) floor.setSortOrder(request.sortOrder());
        return TableFloorResponse.of(floor, tableRepository.findByTableFloorId(id).size(), List.of());
    }

    @Transactional
    public void deleteFloor(Long id) {
        TableFloor floor = getFloor(id);
        tableRepository.findByTableFloorId(id).forEach(t -> {
            t.setTableFloor(null);
            t.setTableArea(null);
        });
        areaRepository.findByFloorId(id).forEach(TableArea::softDelete);
        floor.softDelete();
    }

    TableFloor getFloor(Long id) {
        return floorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tầng: " + id));
    }

    TableArea getArea(Long id) {
        return areaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khu vực: " + id));
    }
}
