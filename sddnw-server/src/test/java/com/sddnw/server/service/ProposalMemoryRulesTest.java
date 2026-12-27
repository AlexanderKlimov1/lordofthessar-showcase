package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Память ИИ о прошлом предложении человеку — п. 15, 22.10.2026. */
class ProposalMemoryRulesTest {

    @Test
    @DisplayName("Не спрашивали — можно; отказ при прежних отношениях — не раньше 25 ходов")
    void refusalWaits() {
        assertTrue(ProposalMemoryRules.mayAsk(null, null, null, 30, 50));
        assertFalse(ProposalMemoryRules.mayAsk(10, 50, Boolean.FALSE, 11, 50), "каждый ход — нельзя");
        assertFalse(ProposalMemoryRules.mayAsk(10, 50, Boolean.FALSE, 34, 55));
        assertTrue(ProposalMemoryRules.mayAsk(10, 50, Boolean.FALSE, 35, 55));
        assertFalse(ProposalMemoryRules.mayAsk(10, 50, null, 30, 50), "без ответа — как отказ");
    }

    @Test
    @DisplayName("Изменились отношения или было согласие — снова можно, но не раньше 10 ходов")
    void changedOrAccepted() {
        assertFalse(ProposalMemoryRules.mayAsk(10, 50, Boolean.FALSE, 15, 70));
        assertTrue(ProposalMemoryRules.mayAsk(10, 50, Boolean.FALSE, 20, 70));
        assertFalse(ProposalMemoryRules.mayAsk(10, 50, Boolean.TRUE, 19, 50));
        assertTrue(ProposalMemoryRules.mayAsk(10, 50, Boolean.TRUE, 20, 50));
    }
}
