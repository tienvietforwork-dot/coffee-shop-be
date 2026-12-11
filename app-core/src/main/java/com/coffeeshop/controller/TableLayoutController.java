package com.coffeeshop.controller;

import com.coffeeshop.dto.request.TableAreaRequest;
import com.coffeeshop.dto.request.TableFloorRequest;
import com.coffeeshop.dto.response.TableFloorResponse;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.TableLayoutService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Tầng và khu vực của sơ đồ bàn. Xóa tầng / khu vực giữ nguyên bàn, bàn về nhóm "chưa xếp". */
@RestController
@RequiredArgsConstructor
public class TableLayoutController {

    private final TableLayoutService layoutService;

    /** tầng (theo thứ tự) kèm khu vực của từng tầng và số bàn */
    @GetMapping("/api/table-floors")
    @PreAuthorize(Perm.CAN_READ_TABLES)
    public List<TableFloorResponse> floors() {
        return layoutService.findAll();
    }

    @PostMapping("/api/table-floors")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public TableFloorResponse createFloor(@Valid @RequestBody TableFloorRequest request) {
        return layoutService.createFloor(request);
    }

    @PutMapping("/api/table-floors/{id}")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    public TableFloorResponse updateFloor(@PathVariable Long id, @Valid @RequestBody TableFloorRequest request) {
        return layoutService.updateFloor(id, request);
    }

    @DeleteMapping("/api/table-floors/{id}")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFloor(@PathVariable Long id) {
        layoutService.deleteFloor(id);
    }

    @PostMapping("/api/table-areas")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public TableFloorResponse.Area createArea(@Valid @RequestBody TableAreaRequest request) {
        return layoutService.createArea(request);
    }

    @PutMapping("/api/table-areas/{id}")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    public TableFloorResponse.Area updateArea(@PathVariable Long id, @Valid @RequestBody TableAreaRequest request) {
        return layoutService.updateArea(id, request);
    }

    @DeleteMapping("/api/table-areas/{id}")
    @PreAuthorize(Perm.CAN_TABLES_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteArea(@PathVariable Long id) {
        layoutService.deleteArea(id);
    }
}
