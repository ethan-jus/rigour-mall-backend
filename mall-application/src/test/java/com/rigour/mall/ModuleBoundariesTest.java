package com.rigour.mall;

import com.rigour.mall.support.api.FaqDirectory;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.ArrayList;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModuleBoundariesTest {
    private static final String ROOT = "com.rigour.mall";
    private static final Set<String> DOMAINS = Set.of("identity", "customer", "catalog", "trade", "credit",
            "contract", "supply", "finance", "aftersale", "support", "operations", "hawk");

    @Test
    void onlyTheApplicationConnectsDomainsThroughTheirPublicApi() {
        var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
        assertThat(classes.contain(FaqDirectory.class)).isTrue();
        var violations = new ArrayList<String>();
        for (var source : classes) {
            String origin = module(source.getPackageName());
            for (var dependency : source.getDirectDependenciesFromSelf()) {
                String targetPackage = dependency.getTargetClass().getPackageName();
                if (!targetPackage.equals(ROOT) && !targetPackage.startsWith(ROOT + ".")) continue;
                String target = module(targetPackage);
                if (origin.equals(target) || target.equals("foundation")) continue;
                if (DOMAINS.contains(origin) || origin.equals("foundation")
                        || (DOMAINS.contains(target) && !targetPackage.matches(
                                "com\\.rigour\\.mall\\." + target + "\\.api(?:\\..*)?"))) {
                    violations.add(dependency.getDescription());
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private String module(String packageName) {
        return packageName.equals(ROOT) ? "" : packageName.substring(ROOT.length() + 1).split("\\.", 2)[0];
    }
}
