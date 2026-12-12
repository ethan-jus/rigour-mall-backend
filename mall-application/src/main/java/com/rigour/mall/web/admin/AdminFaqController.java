package com.rigour.mall.web.admin;

import com.rigour.mall.support.api.FaqDirectory;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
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

    private final StaffPlatform staff;

    AdminFaqController(FaqDirectory directory, StaffPlatform staff) {
        this.staff = staff;
        this.directory = directory;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('customerService')")
    List<FaqDirectory.Faq> list() {
        return directory.forStaff();
    }

    @PostMapping
    @PreAuthorize("hasAuthority('customerService.create')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    FaqDirectory.Faq create(@RequestAttribute Actor actor, @Valid @RequestBody NewFaq request) {
        try {
            var faq = directory.create(request.question(), request.answer(), request.category());
            staff.record(actor,"客户服务","新增常见问题",faq.question(),true);
            return faq;
        } catch (IllegalArgumentException badCategory) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, badCategory.getMessage(), badCategory);
        }
    }

    @PutMapping("/{id}/visibility")
    @PreAuthorize("hasAuthority('customerService.visibility')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void setVisibility(@RequestAttribute Actor actor, @PathVariable long id, @Valid @RequestBody Visibility request) {
        if (!directory.setEnabled(id, request.version(), request.enabled())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "问题已更新或移除，请刷新后再操作");
        }
        staff.record(actor,"客户服务",request.enabled()?"启用常见问题":"停用常见问题",Long.toString(id),true);
    }
}
