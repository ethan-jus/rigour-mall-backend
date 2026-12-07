package com.rigour.mall.web.admin;

import com.rigour.mall.support.api.FaqDirectory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/v1/support/faqs")
class AdminFaqController {
    record NewFaq(@NotBlank @Size(max = 200) String question, @NotBlank @Size(max = 6000) String answer,
                  @NotBlank String category) {}
    record Visibility(@NotNull @Min(1) Long version, @NotNull Boolean enabled) {}

    private final FaqDirectory directory;

    AdminFaqController(FaqDirectory directory) {
        this.directory = directory;
    }

    @GetMapping
    List<FaqDirectory.Faq> list() {
        return directory.forStaff();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    FaqDirectory.Faq create(@Valid @RequestBody NewFaq request) {
        try {
            return directory.create(request.question(), request.answer(), request.category());
        } catch (IllegalArgumentException badCategory) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, badCategory.getMessage(), badCategory);
        }
    }

    @PutMapping("/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setVisibility(@PathVariable String id, @Valid @RequestBody Visibility request) {
        if (!directory.setEnabled(id, request.version(), request.enabled())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "问题已更新或移除，请刷新后再操作");
        }
    }
}
