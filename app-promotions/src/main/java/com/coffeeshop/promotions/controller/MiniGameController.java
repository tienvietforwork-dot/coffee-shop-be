package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.MiniGameRequest;
import com.coffeeshop.promotions.dto.response.MiniGameItemResponse;
import com.coffeeshop.promotions.dto.response.MiniGamePlayResponse;
import com.coffeeshop.promotions.dto.response.MiniGameResponse;
import com.coffeeshop.promotions.service.MiniGameService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/quests/mini-games")
@RequiredArgsConstructor
public class MiniGameController {

    private final MiniGameService miniGameService;

    // --- Admin / Quản lý ---
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public List<MiniGameResponse> getAll() {
        return miniGameService.getAllForAdmin();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public MiniGameResponse create(@Valid @RequestBody MiniGameRequest request) {
        return miniGameService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public MiniGameResponse update(@PathVariable Long id, @Valid @RequestBody MiniGameRequest request) {
        return miniGameService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public void deleteDraft(@PathVariable Long id) {
        miniGameService.deleteDraft(id);
    }

    @PostMapping("/{id}/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public void activate(@PathVariable Long id) {
        miniGameService.activate(id);
    }

    @PostMapping("/{id}/pause")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public void pause(@PathVariable Long id) {
        miniGameService.pause(id);
    }

    @PostMapping("/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public void end(@PathVariable Long id) {
        miniGameService.end(id);
    }

    // --- Khách hàng ---
    @GetMapping("/available")
    public List<MiniGameResponse> available() {
        return miniGameService.getAvailableForCustomer();
    }

    @GetMapping("/{id}/items")
    public List<MiniGameItemResponse> items(@PathVariable Long id) {
        return miniGameService.getItems(id);
    }

    @PostMapping("/{id}/play")
    public MiniGamePlayResponse play(@PathVariable Long id) {
        return miniGameService.play(id);
    }
}
