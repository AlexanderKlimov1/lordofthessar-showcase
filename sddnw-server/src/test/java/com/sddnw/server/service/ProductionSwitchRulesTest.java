package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Потери запаса при смене стройки — 22.10.2026, решение хозяина проекта ({@link ProductionSwitchRules}). */
class ProductionSwitchRulesTest {

    @Test
    @DisplayName("Смена стройки: теряется 80%")
    void switchLosesEighty() {
        assertEquals(20, ProductionSwitchRules.kept(100, "automated-factory", "SHIP:1", 0, false));
        assertEquals(20, ProductionSwitchRules.kept(100, "SHIP:1", "SHIP:2", 0, false));
    }

    @Test
    @DisplayName("Из накопления: теряется 70%, с Improved Storage — 50%")
    void storageLosesSeventyOrFifty() {
        assertEquals(30, ProductionSwitchRules.kept(100, "STORAGE", "automated-factory", 0, false));
        assertEquals(50, ProductionSwitchRules.kept(100, "STORAGE", "automated-factory", 20, false));
    }

    @Test
    @DisplayName("Лестница накопления: за 100% ничего не теряется, излишек — прибавка, потолок — 200%")
    void storageLadderPastHundred() {
        // Improved Marketplaces (+20) и Galactic Logistics (+100): 30 + 120 = 150% —
        // излишек накопленного переносится в следующую постройку очереди.
        assertEquals(150, ProductionSwitchRules.kept(100, "STORAGE", "automated-factory", 120, false));
        // Вся лестница разом: 30 + 500 — потолок режет до 200.
        assertEquals(200, ProductionSwitchRules.kept(100, "STORAGE", "automated-factory", 500, false));
        // Отрицательной прибавки не бывает: файлы данных здесь не виноваты, но правило целое.
        assertEquals(30, ProductionSwitchRules.kept(100, "STORAGE", "automated-factory", -50, false));
    }

    @Test
    @DisplayName("За 100% накопление империи сыто: проекта в списке стройки больше нет")
    void storageSatisfiedPastHundred() {
        assertEquals(false, ProductionSwitchRules.storageSatisfied(0));
        assertEquals(false, ProductionSwitchRules.storageSatisfied(69));
        assertEquals(true, ProductionSwitchRules.storageSatisfied(70));
        assertEquals(true, ProductionSwitchRules.storageSatisfied(170));
    }

    @Test
    @DisplayName("Шпион из накопления — только при казармах, иначе теряется всё")
    void spyNeedsBarracks() {
        assertEquals(0, ProductionSwitchRules.kept(100, "STORAGE", "SPY", 20, false));
        assertEquals(50, ProductionSwitchRules.kept(100, "STORAGE", "SPY", 20, true));
        // Не из накопления шпион — обычная смена стройки.
        assertEquals(20, ProductionSwitchRules.kept(100, "automated-factory", "SPY", 0, false));
    }

    @Test
    @DisplayName("Та же стройка или стапель пуст — запас цел")
    void noSwitchKeepsAll() {
        assertEquals(100, ProductionSwitchRules.kept(100, "STORAGE", "STORAGE", 0, false));
        assertEquals(100, ProductionSwitchRules.kept(100, null, "SPY", 0, false));
    }

    @Test
    @DisplayName("Дома и товары в механике запаса не участвуют: смена на них и с них — без потерь")
    void endlessBuildsExempt() {
        // Даже из накопления — и то в дома без потерь: уход в них «на минутку» сбережений не стоит.
        assertEquals(120, ProductionSwitchRules.kept(120, "STORAGE", "HOUSING", 0, false));
        assertEquals(120, ProductionSwitchRules.kept(120, "HOUSING", "SPY", 0, false));
        assertEquals(120, ProductionSwitchRules.kept(120, "TRADE_GOODS", "STORAGE", 0, false));
        assertEquals(120, ProductionSwitchRules.kept(120, "SHIP:1", "TRADE_GOODS", 0, false));
    }

    @Test
    @DisplayName("Дробное округляется вниз")
    void roundsDown() {
        assertEquals(1, ProductionSwitchRules.kept(9, "automated-factory", "SPY", 0, false));
    }
}
