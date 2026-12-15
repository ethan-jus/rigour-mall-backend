package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.DictionaryAdmin;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/v1/system/dicts/manage")
@PreAuthorize("hasAuthority('dictionaries')")
public class AdminDictionaryManagementController {
    private final DictionaryAdmin admin;

    public AdminDictionaryManagementController(DictionaryAdmin admin) {
        this.admin = admin;
    }

    @GetMapping
    public List<DictionaryAdmin.View> list(@RequestAttribute Actor actor) {
        return admin.list(actor);
    }

    @PostMapping
    public Map<String, Long> create(@RequestAttribute Actor actor, @RequestBody DictionaryAdmin.GroupInput input) {
        return Map.of("id", admin.saveGroup(actor, null, input));
    }

    @PutMapping("/{id}")
    public Map<String, Long> edit(@RequestAttribute Actor actor, @PathVariable long id,
                                  @RequestBody DictionaryAdmin.GroupInput input) {
        return Map.of("id", admin.saveGroup(actor, id, input));
    }

    @PostMapping("/{groupId}/items")
    public Map<String, Long> createItem(@RequestAttribute Actor actor, @PathVariable long groupId,
                                        @RequestBody DictionaryAdmin.ItemInput input) {
        return Map.of("id", admin.saveItem(actor, groupId, null, input));
    }

    @PutMapping("/{groupId}/items/{id}")
    public Map<String, Long> editItem(@RequestAttribute Actor actor, @PathVariable long groupId, @PathVariable long id,
                                      @RequestBody DictionaryAdmin.ItemInput input) {
        return Map.of("id", admin.saveItem(actor, groupId, id, input));
    }
}
