package com.sddnw.server.domain.enums;

/**
 * Тяжесть планеты — п. 4.1, п. 7.
 * <p>
 * В MOO II у каждого мира своя тяжесть, и раса, к ней не привыкшая, работает на нём
 * хуже: обычная теряет четверть выработки на лёгком мире и половину на тяжёлом. Раса
 * малой тяжести чувствует себя дома на лёгких мирах, но платит за это на обычных; раса
 * большой тяжести одинаково хорошо работает и на тяжёлых, и на обычных, а на лёгких
 * теряет половину. Числа — из описания сторон расы (п. 7).
 * <p>
 * <b>Реконструкция — откуда тяжесть берётся.</b> Таблицы «размер → тяжесть» оригинал не
 * публикует, но связь очевидна и видна в самой игре: крошечные и малые миры лёгкие,
 * средние и большие обычные, огромные тяжёлые. Поэтому тяжесть здесь не хранится, а
 * считается от размера ({@link #of}) — тогда ей неоткуда разъехаться с размером, и
 * терраформирование, меняющее климат, тяжесть не трогает, как и в оригинале.
 */
public enum PlanetGravity {

    LOW("Малая тяжесть"),
    NORMAL("Обычная тяжесть"),
    HIGH("Большая тяжесть");

    /** Сколько выработки теряет непривычная раса на лёгком мире — п. 7. */
    private static final int LOW_PENALTY_PERCENT = -25;

    /** Сколько её теряется на тяжёлом мире — п. 7. */
    private static final int HIGH_PENALTY_PERCENT = -50;

    private final String label;

    PlanetGravity(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Тяжесть мира по его размеру — см. реконструкцию в описании класса. */
    public static PlanetGravity of(PlanetSize size) {
        return switch (size) {
            case TINY, SMALL -> LOW;
            case MEDIUM, LARGE -> NORMAL;
            case HUGE -> HIGH;
        };
    }

    /**
     * Тяжесть мира по размеру И НЕДРАМ — MOO II, патч 1.50, {@code planet_size_to_gravity} («Planet mineral
     * classification (row) and size (column) determine its gravity», значения по умолчанию из config.json; сверено
     * 25.10.2026). Строки — недра от очень бедных до очень богатых, столбцы — размер от крошечного до огромного:
     * богатый мир тяжелее, бедный легче. Прежняя реконструкция «только по размеру» ({@link #of(PlanetSize)})
     * осталась для справочника размеров.
     */
    private static final PlanetGravity[][] BY_MINERALS_AND_SIZE = {
            {LOW, LOW, LOW, NORMAL, NORMAL},
            {LOW, LOW, NORMAL, NORMAL, NORMAL},
            {LOW, NORMAL, NORMAL, NORMAL, HIGH},
            {NORMAL, NORMAL, NORMAL, HIGH, HIGH},
            {NORMAL, NORMAL, HIGH, HIGH, HIGH},
    };

    /** Тяжесть мира по размеру и недрам — таблица оригинала, см. {@link #BY_MINERALS_AND_SIZE}. */
    public static PlanetGravity of(PlanetSize size, MineralRichness minerals) {
        return BY_MINERALS_AND_SIZE[mineralRow(minerals)][size.ordinal()];
    }

    /** Строка таблицы по недрам — по выработке рабочего, а не по порядку перечисления. */
    private static int mineralRow(MineralRichness minerals) {
        return switch (minerals) {
            case ULTRA_POOR -> 0;
            case POOR -> 1;
            case AVERAGE -> 2;
            case RICH -> 3;
            case ULTRA_RICH -> 4;
        };
    }

    /** То же с оглядкой на родной мир: родной мир расе всегда по силам (см. {@link #of(PlanetSize, Boolean)}). */
    public static PlanetGravity of(PlanetSize size, MineralRichness minerals, Boolean homeworld) {
        return Boolean.TRUE.equals(homeworld) ? NORMAL : of(size, minerals);
    }

    /**
     * Тяжесть мира с оглядкой на то, родной ли он, — п. 4.1, п. 7.
     * <p>
     * <b>Родной мир расе всегда по силам</b>: она на нём выросла, и штрафа за тяжесть на
     * нём нет ни у кого — в MOO II раса начинает партию в полную силу, а «большой родной
     * мир» за очко расы делает мир просторнее, а не хуже. Без этой оговорки сторона
     * «большой родной мир» (1 очко) оборачивалась бы половиной производства на старте.
     */
    public static PlanetGravity of(PlanetSize size, Boolean homeworld) {
        return Boolean.TRUE.equals(homeworld) ? NORMAL : of(size);
    }

    /**
     * Сколько процентов производства теряет раса на этом мире с оглядкой на родной мир — п. 4.1, п. 7: на родном
     * мире не теряет никто (см. {@link #of(PlanetSize, Boolean)}). До 24.10.2026 родной мир считался просто обычной
     * тяжестью, и раса малой тяжести (Церебри) теряла на нём четверть производства — вопреки этому же правилу;
     * с числами недр MOO II стартовая расстановка оставляла ей ни одного учёного.
     */
    public static Integer productionPercent(PlanetSize size, MineralRichness minerals, Boolean homeworld,
                                            Boolean lowGravityRace, Boolean highGravityRace) {
        return Boolean.TRUE.equals(homeworld) ? 0
                : of(size, minerals).productionPercent(lowGravityRace, highGravityRace);
    }

    /**
     * Сколько процентов производства теряет на этом мире раса с такими привычками — п. 7.
     *
     * @param lowGravityRace  раса малой тяжести: лёгкие миры ей родные, обычные — уже нет
     * @param highGravityRace раса большой тяжести: тяжёлые и обычные миры ей нипочём
     */
    public Integer productionPercent(Boolean lowGravityRace, Boolean highGravityRace) {
        boolean low = Boolean.TRUE.equals(lowGravityRace);
        boolean high = Boolean.TRUE.equals(highGravityRace);
        // Раса большой тяжести на лёгком мире теряет ту же четверть, что и обычная (StrategyWiki, Race design
        // options: High-G World снимает только штраф тяжёлого мира; 25.10.2026 — прежде здесь стояла половина).
        return switch (this) {
            case LOW -> low ? 0 : LOW_PENALTY_PERCENT;
            case NORMAL -> low ? LOW_PENALTY_PERCENT : 0;
            case HIGH -> high ? 0 : HIGH_PENALTY_PERCENT;
        };
    }
}
