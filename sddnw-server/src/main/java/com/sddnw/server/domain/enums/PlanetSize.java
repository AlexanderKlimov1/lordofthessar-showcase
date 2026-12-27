package com.sddnw.server.domain.enums;

/**
 * Размер планеты и базовое население для климата Gaya — п. 4.1.1 / 4.1.1.1.
 * <p>
 * Размер решает и то, сколько промышленности планета терпит без грязи (п. 10):
 * маленькому миру некуда девать отходы, большому есть. Числа оригинала — 2, 4, 6, 8, 10
 * от крошечной до огромной (StrategyWiki, Calculations: в примере с планетой среднего
 * размера из грязного производства вычитается именно 6).
 * <p>
 * Вместимость райского мира — MOO II, патч 1.50, {@code pop_max}: «Defaults to classic values: 5, 10, 15, 20, 25»
 * (сверено 25.10.2026, баг хозяина проекта: у нас стояло 6, 12, 18, 24, 30, и прирост водной расы на большом
 * мире выходил +154 тыс. вместо +145). Действует на новые партии: вместимость записана на планете при рождении
 * галактики.
 */
public enum PlanetSize {

    TINY("Tiny", 5, 2),
    SMALL("Small", 10, 4),
    MEDIUM("Medium", 15, 6),
    LARGE("Large", 20, 8),
    HUGE("Huge", 25, 10);

    private final String label;
    private final Integer basePopulation;
    private final Integer pollutionTolerance;

    PlanetSize(String label, Integer basePopulation, Integer pollutionTolerance) {
        this.label = label;
        this.basePopulation = basePopulation;
        this.pollutionTolerance = pollutionTolerance;
    }

    /**
     * Сколько единиц производства планета этого размера переносит без загрязнения — п. 10.
     * Всё, что сверх, приходится убирать, и уборка съедает само производство.
     */
    public Integer getPollutionTolerance() {
        return pollutionTolerance;
    }

    public String getLabel() {
        return label;
    }

    /** Максимальное население на планете этого размера при климате Gaya. */
    public Integer getBasePopulation() {
        return basePopulation;
    }
}
