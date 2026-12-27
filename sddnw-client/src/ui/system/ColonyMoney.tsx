import type { Colony } from '../../api/types';
import { t } from '../../i18n';
import { Figure } from '../Figure';
import { signed, signTone, type Accent } from '../accent';

/**
 * Деньги колонии тремя числами — доход, содержание и чистый баланс (23.10.2026, решение хозяина проекта):
 * прежде стояло одно чистое число, а содержание пряталось в подсказку, и не было видно, сколько колония
 * зарабатывает и сколько из этого съедают её здания. Сервер отдаёт доход уже за вычетом содержания
 * (`Colony.income`), поэтому заработок — их сумма. Знаки «+», «−» и «=» читаются и без цвета.
 * Одно и то же — в шапке колонии и в строке списка колоний.
 */
export function ColonyMoney({ colony, accent }: { colony: Colony; accent: Accent }) {
  const earned = colony.income + colony.upkeep;
  const title = t('colony.money.title', { earned, upkeep: colony.upkeep, net: signed(colony.income) });
  return (
    <span className="inline-flex items-baseline gap-1.5 whitespace-nowrap" title={title}>
      <span className="sr-only">{title}</span>
      <span aria-hidden className="inline-flex items-baseline gap-1.5">
        <Figure accent={accent}>{signed(earned)}</Figure>
        <span className="text-ink-dim">−</span>
        <Figure accent={accent}>{colony.upkeep}</Figure>
        <span className="text-ink-dim">=</span>
        <Figure accent={accent} tone={signTone(colony.income)}>{signed(colony.income)}</Figure>
      </span>
    </span>
  );
}
