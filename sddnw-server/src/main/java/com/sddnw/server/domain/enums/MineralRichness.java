package com.sddnw.server.domain.enums;

/**
 * Минералы: единиц продукции на одного рабочего без дополнительных технологий — п. 4.1.3.
 * <p>
 * Числа и порядок — MOO II, патч 1.50, {@code PARAMETERS.CFG}: «production_worker_base … Defaults are 1, 2, 3, 5, 8
 * (classic values)» для ultra_poor, poor, abundant, rich, ultra_rich. До 24.10.2026 здесь стояло 1, 2, 3 (Rich),
 * 4 (Average), 5 (Ultra rich): богатая планета была беднее обычной, а «Богатый мир» расы (ступень вверх от Average)
 * давал Ultra rich (баг хозяина проекта). Порядок значим — по нему шагают {@code HomeworldAllocator} и
 * терраформирование; в базе уровень хранится именем, поэтому перестановка партий не ломает.
 */
public enum MineralRichness {

    ULTRA_POOR("Ultra poor", 1),
    POOR("Poor", 2),
    AVERAGE("Average", 3),
    RICH("Rich", 5),
    ULTRA_RICH("Ultra rich", 8);

    private final String label;
    private final Integer productionPerWorker;

    MineralRichness(String label, Integer productionPerWorker) {
        this.label = label;
        this.productionPerWorker = productionPerWorker;
    }

    public String getLabel() {
        return label;
    }

    public Integer getProductionPerWorker() {
        return productionPerWorker;
    }
}
