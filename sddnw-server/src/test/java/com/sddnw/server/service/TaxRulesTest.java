package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ставка налогов — 20.12.2026, решение хозяина проекта ({@link TaxRules}): перенос MOO II
 * (HELP.LBX, «Change Tax Rates») — доля производства всех колоний превращается в деньги.
 */
class TaxRulesTest {

    @Test
    @DisplayName("Ставка — ступени по десять, ноль…половина")
    void allowedSteps() {
        for (int step = 0; step <= 50; step += 10) {
            assertTrue(TaxRules.allowed(step), "ставка " + step);
        }
        assertFalse(TaxRules.allowed(null));
        assertFalse(TaxRules.allowed(15));
        assertFalse(TaxRules.allowed(60));
        assertFalse(TaxRules.allowed(-10));
    }

    @Test
    @DisplayName("Казна забирает долю один к одному, дробное — вниз")
    void taxedShare() {
        assertEquals(0, TaxRules.taxed(100, null));
        assertEquals(0, TaxRules.taxed(100, 0));
        assertEquals(10, TaxRules.taxed(100, 10));
        assertEquals(50, TaxRules.taxed(100, 50));
        assertEquals(1, TaxRules.taxed(12, 10)); // 12 × 10% = 1,2 → 1
        assertEquals(0, TaxRules.taxed(9, 10)); // 0,9 → 0
        assertEquals(0, TaxRules.taxed(-5, 50)); // отрицательной выработки не бывает
    }

    @Test
    @DisplayName("Стройке остаётся выработка без налога")
    void keptRest() {
        assertEquals(90, TaxRules.kept(100, 10));
        assertEquals(108, TaxRules.kept(120, 10));
        assertEquals(100, TaxRules.kept(100, null));
    }
}
