package com.sddnw.server.domain.enums;

/**
 * Размеры галактик — п. 4.2 / 4.2.1.
 * <p>
 * Меряются <b>парсеками</b>, теми же, что и дальность топливных элементов (п. 8): 4
 * парсека Standard Fuel Cells на карте и есть четыре парсека, переводить нечего.
 * <p>
 * <b>Звёзд — 40, 60, 80 и 100 вместе с особой</b> (19.10.2026, решение хозяина проекта: огромная
 * галактика — сто звёзд, остальные — в той же пропорции). <b>Площадь карты выведена из
 * окрестности родного мира, а не из оригинала</b> ({@code HomeNeighbourhood}): стартовое топливо
 * обязано доставать до ОДНОЙ соседней звезды, а на прежних картах (12,8 квадратного парсека на
 * звезду у Huge) в четырёх парсеках от дома их стояло три-четыре. Узор окрестности держит вокруг
 * каждого дома круг в 7,4 парсека без чужих звёзд, поэтому карта взята из расчёта около 25
 * квадратных парсеков на звезду, пропорция прежняя — 1,4:1.
 * <p>
 * <b>Империй на карте — не больше {@link #getMaxEmpires()}</b>: у каждой свой узор из семи звёзд и
 * своя пустая округа, и восемь таких на малой карте не помещаются ни звёздами, ни площадью.
 * <p>
 * Количество звёзд в {@link #getStarCount()} не включает особую звезду, она добавляется
 * генератором отдельно.
 */
public enum GalaxySize {

    SMALL("Small", 37, 27, 39, 4),
    MEDIUM("Medium", 46, 33, 59, 6),
    LARGE("Large", 53, 38, 79, 8),
    HUGE("Huge", 59, 42, 99, 8);

    /**
     * Значение по умолчанию в лобби (п. 3): с ним открывается окно новой игры.
     * <p>
     * <b>Малая, а не огромная.</b> Прежде здесь стояла Huge, и первая партия того, кто
     * обучение пропустил, начиналась на восьмидесяти звёздах против семи соперников — не
     * первая партия, а марафон, который новичок не доигрывает и потому не узнаёт, чем она
     * кончилась. Огромная галактика никуда не делась: её выбирают в окне нажатием, а
     * начинать с неё незачем (трек техдолга, пункт 5).
     * <p>
     * Это же умолчание и у API — для запроса, не назвавшего размер. Прогоны называют
     * размер всегда, поэтому на них правка не сказывается.
     */
    public static final GalaxySize DEFAULT = SMALL;

    private final String label;
    private final Integer widthParsecs;
    private final Integer heightParsecs;
    private final Integer starCount;
    private final Integer maxEmpires;

    GalaxySize(String label, Integer widthParsecs, Integer heightParsecs, Integer starCount, Integer maxEmpires) {
        this.label = label;
        this.widthParsecs = widthParsecs;
        this.heightParsecs = heightParsecs;
        this.starCount = starCount;
        this.maxEmpires = maxEmpires;
    }

    /**
     * Сколько империй помещается в галактику: у каждой узор окрестности из семи звёзд и пустая
     * округа вокруг дома ({@code HomeNeighbourhood}). Партия, заказанная на большее число,
     * получает этот предел ({@code GameService.createGame}).
     */
    public Integer getMaxEmpires() {
        return maxEmpires;
    }

    public String getLabel() {
        return label;
    }

    public Integer getWidthParsecs() {
        return widthParsecs;
    }

    public Integer getHeightParsecs() {
        return heightParsecs;
    }

    /** Обычные звёзды, без особой. */
    public Integer getStarCount() {
        return starCount;
    }

    /** Обычные звёзды и особая. */
    public Integer getTotalStarCount() {
        return starCount + 1;
    }
}
