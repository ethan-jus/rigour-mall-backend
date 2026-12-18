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

@RestController
@RequestMapping("/api/admin/v1/support/faqs")
class AdminFaqController {
    record NewFaq(@NotBlank @Size(max = 200) String question, @NotBlank @Size(max = 6000) String answer,
                  @NotBlank String category, Boolean enabled, Boolean shortcut) {}
    record EditFaq(@NotBlank @Size(max = 200) String question, @NotBlank @Size(max = 6000) String answer,
                   @NotBlank String category, @NotNull Boolean enabled, @NotNull Boolean shortcut,
                   @NotNull @Min(1) Long version) {}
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
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.create')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    FaqDirectory.Faq create(@RequestAttribute Actor actor, @Valid @RequestBody NewFaq request) {
        var faq = directory.create(new FaqDirectory.Draft(request.question(), request.answer(), request.category(),
                !Boolean.FALSE.equals(request.enabled()), Boolean.TRUE.equals(request.shortcut())), actor.access().id());
        staff.record(actor, "客户服务", "新增常见问题", faq.question(), true);
        return faq;
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.edit')")
    @Transactional
    FaqDirectory.Faq edit(@RequestAttribute Actor actor, @PathVariable long id, @Valid @RequestBody EditFaq request) {
        var draft = new FaqDirectory.Draft(request.question(), request.answer(), request.category(),
                request.enabled(), request.shortcut());
        var faq = directory.edit(id, request.version(), draft,
                actor.access().permissions().containsKey("customerService.visibility"), actor.access().id());
        staff.record(actor, "客户服务", "编辑常见问题", faq.question(), true);
        return faq;
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(@RequestAttribute Actor actor, @PathVariable long id, @RequestParam long version) {
        directory.delete(id, version, actor.access().id());
        staff.record(actor, "客户服务", "删除常见问题", Long.toString(id), true);
    }

    @PutMapping("/{id}/visibility")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.visibility')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void setVisibility(@RequestAttribute Actor actor, @PathVariable long id, @Valid @RequestBody Visibility request) {
        directory.setEnabled(id, request.version(), request.enabled(), actor.access().id());
        staff.record(actor, "客户服务", request.enabled() ? "启用常见问题" : "停用常见问题", Long.toString(id), true);
    }
}
