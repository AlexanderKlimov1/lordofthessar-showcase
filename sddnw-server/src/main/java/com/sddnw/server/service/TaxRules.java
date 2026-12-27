package com.sddnw.server.service;

/**
 * Ставка налогов империи — 20.12.2026, решение хозяина проекта: перенос MOO II. В оригинале
 * ставка открывается щелчком по окну казны на карте галактики (HELP.LBX патча 1.50, статья
 * «Change Tax Rates»: «The percentage value of the tax rate is the percentage of all
 * production from your colonies to be turned into cash») и забирает долю ПРОИЗВОДСТВА всех
 * колоний в казну — не доход с жителей, который платится всегда.
 * <p>
 * У нас ставка — ступени по десять процентов, от нуля до половины ({@link #MAX_PERCENT});
 * забранное идёт в казну один к одному, остаток — в стройку и запас колонии. У ИИ ставки нет:
 * его экономика меряна без неё, и казна соседа не наша забота.
 * <p>
 * Чистое правило: держит юнит-тест, звёны — {@code ProductionPhase.buildable} в конце хода и
 * {@code GameService.setTaxRate} при смене.
 */
public final class TaxRules {

    /** Верх ставки, процентов: больше половины производства казне не отдают. */
    public static final int MAX_PERCENT = 50;

    /** Шаг ставки, процентов: крупные ступени видны в казне сразу. */
    public static final int STEP_PERCENT = 10;

    private TaxRules() {
    }

    /** Законна ли ставка: ноль…половина, шаг десять. */
    public static boolean allowed(Integer rate) {
        return rate != null && rate >= 0 && rate <= MAX_PERCENT && rate % STEP_PERCENT == 0;
    }

    /** Сколько единиц производства казна заберёт с выработки {@code made} за ход. */
    public static int taxed(int made, Integer rate) {
        if (rate == null || rate <= 0 || made <= 0) {
            return 0;
        }
        return Math.min(made, made * rate / 100);
    }

    /** Сколько производства останется стройке после налога. */
    public static int kept(int made, Integer rate) {
        return made - taxed(made, rate);
    }
}
