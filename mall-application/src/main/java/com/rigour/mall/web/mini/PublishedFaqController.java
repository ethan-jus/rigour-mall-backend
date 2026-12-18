package com.rigour.mall.web.mini;

import com.rigour.mall.support.api.FaqDirectory;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PublishedFaqController {
    private final FaqDirectory directory;

    PublishedFaqController(FaqDirectory directory) {
        this.directory = directory;
    }

    @GetMapping("/api/mini/v1/support/faqs")
    List<FaqDirectory.PublishedFaq> list(@RequestParam(defaultValue = "false") boolean shortcutOnly) {
        return directory.published(shortcutOnly);
    }
}
