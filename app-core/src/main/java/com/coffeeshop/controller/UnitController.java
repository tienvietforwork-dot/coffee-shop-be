package com.coffeeshop.controller;

import com.coffeeshop.dto.request.UnitRequest;
import com.coffeeshop.dto.response.UnitResponse;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.UnitService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Đơn vị tính dùng chung cho nguyên liệu. */
@RestController
@RequestMapping("/api/units")
@RequiredArgsConstructor
public class UnitController {

    private final UnitService unitService;

    @GetMapping
    @PreAuthorize(Perm.CAN_READ_MATERIALS)
    public List<UnitResponse> units() {
        return unitService.findAll();
    }

    @PostMapping
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public UnitResponse create(@Valid @RequestBody UnitRequest request) {
        return unitService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    public UnitResponse update(@PathVariable Long id, @Valid @RequestBody UnitRequest request) {
        return unitService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        unitService.delete(id);
    }
}
