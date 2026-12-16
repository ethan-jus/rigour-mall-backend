package com.rigour.mall.trade.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Mode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class AcceptanceValidationTest {
    private static final Instant TIME = Instant.parse("2025-01-03T06:14:16.123456999Z");
    private static final AcceptedLine SALE = new AcceptedLine("SALE", 1, 1, 0);
    private static final AcceptedLine GIFT = new AcceptedLine("GIFT", 1, 0, 1);

    @Test
    void normalizesSourcesEvidenceAndTimeWithoutLeakingMutableLists() {
        var lines = new ArrayList<>(List.of(SALE, GIFT));
        var proofs = new ArrayList<>(List.of("order/z.jpg", "order/a.jpg"));
        var normalized = DatabaseTradeOrderAcceptances.normalize(new Acceptance("D".repeat(32), "S".repeat(32),
                "R".repeat(64), Mode.STAFF_PROOF, 1L, TIME, proofs, lines));
        lines.clear();
        proofs.clear();
        assertThat(normalized.lines()).containsExactly(GIFT, SALE);
        assertThat(normalized.proofKeys()).containsExactly("order/a.jpg", "order/z.jpg");
        assertThat(normalized.acceptedAt()).isEqualTo(Instant.parse("2025-01-03T06:14:16.123456Z"));
    }

    @Test
    void staffRequiresUniquePrivateKeysAndOtherModesCannotForgeActors() {
        invalid(Mode.STAFF_PROOF, 1L, null);
        invalid(Mode.STAFF_PROOF, 1L, Collections.singletonList(null));
        invalid(Mode.STAFF_PROOF, 1L, List.of("a", "a"));
        for (var key : List.of(" ", "/a", "a/../b", " www", "a#b", "a?sig=abc", "a\\b", "a\nb",
                "https://example.test/not-a-key", "图".repeat(342))) {
            invalid(Mode.STAFF_PROOF, 1L, List.of(key));
        }
        invalid(Mode.LOGISTICS, 1L, null);
        invalid(Mode.BUYER_CONFIRM, null, null);
        invalid(Mode.STAFF_PROOF, 0L, List.of("a"));
        invalid(null, 1L, null);
    }

    @Test
    void rejectsInvalidIdsTimesLinesAndQuantitiesButAcceptsFullShortage() {
        invalid(null);
        invalid(new Acceptance("", "S", "R", Mode.LOGISTICS, null, TIME, null, List.of(SALE)));
        invalid(new Acceptance("D", "S".repeat(33), "R", Mode.LOGISTICS, null, TIME, null, List.of(SALE)));
        invalid(new Acceptance("D", "S", "R".repeat(65), Mode.LOGISTICS, null, TIME, null, List.of(SALE)));
        invalid(new Acceptance("D", "S", "R", Mode.LOGISTICS, null, Instant.MAX, null, List.of(SALE)));
        invalid(new Acceptance("D", "S", "R", Mode.LOGISTICS, null, Instant.MIN, null, List.of(SALE)));
        invalid(new Acceptance("D", "S", "R", Mode.LOGISTICS, null, TIME, null, List.of()));
        invalid(new Acceptance("D", "S", "R", Mode.LOGISTICS, null, TIME, null, Collections.singletonList(null)));
        for (var line : List.of(new AcceptedLine("OTHER", 1, 1, 0), new AcceptedLine("SALE", 0, 1, 0),
                new AcceptedLine("SALE", 2, -1, 0), new AcceptedLine("GIFT", 2, 0, -1), new AcceptedLine("SALE", 1, 0, 1))) {
            invalid(new Acceptance("D", "S", "R", Mode.LOGISTICS, null, TIME, null, List.of(SALE, GIFT, line)));
        }
        var shortage = new AcceptedLine("SALE", 1, 0, 0);
        assertThat(DatabaseTradeOrderAcceptances.normalize(new Acceptance("D", "S", "R", Mode.LOGISTICS, null,
                TIME, null, List.of(shortage))).lines()).containsExactly(shortage);
    }

    private static void invalid(Mode mode, Long actor, List<String> proofs) {
        invalid(new Acceptance("D", "S", "R", mode, actor, TIME, proofs, List.of(SALE)));
    }

    private static void invalid(Acceptance receipt) {
        assertThatThrownBy(() -> DatabaseTradeOrderAcceptances.normalize(receipt))
                .isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.INVALID_PARAMETER));
    }
}
