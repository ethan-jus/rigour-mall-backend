package com.rigour.mall.web.mini;

import com.rigour.mall.support.api.FaqDirectory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "常见问题")
@RestController
class PublishedFaqController {
    private final FaqDirectory directory;

    PublishedFaqController(FaqDirectory directory) {
        this.directory = directory;
    }

    @Operation(summary = "查询已发布的常见问题")
    @GetMapping("/api/mini/v1/support/faqs")
    List<FaqDirectory.PublishedFaq> list(@RequestParam(defaultValue = "false") boolean shortcutOnly) {
        return directory.published(shortcutOnly);
    }
}
