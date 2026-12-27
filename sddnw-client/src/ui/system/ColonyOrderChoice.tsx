import { useEffect, useState, useSyncExternalStore } from 'react';
import type { BuildTemplate, ColonyAcquisition } from '../../api/types';
import { gameApi } from '../../api/client';
import { t, useT } from '../../i18n';

/**
 * Порядок стройки новой колонии, выбранный при заселении, — 21.10.2026, решение хозяина проекта:
 * порядки сохраняются в личном кабинете, и заселяющий называет, какой из них заложить новой
 * колонии, а не только полагается на отметку «по умолчанию».
 * <p>
 * Выбор ОДИН на все места заселения (окно системы, высадка флота, экран «Планеты») и живёт до
 * перезагрузки страницы: игрок, выбравший «колонию-кузницу», заселяет ею планету за планетой, и
 * переспрашивать его у каждой значило бы лишний щелчок на каждую. Умолчание — «по умолчанию»:
 * без выбора колония получает то же, что и прежде.
 */

/** `''` — порядок по умолчанию для этого случая, `'none'` — никакого, иначе номер шаблона. */
export type ColonyOrder = string;

let chosen: ColonyOrder = '';
const listeners = new Set<() => void>();

export function useColonyOrder(): [ColonyOrder, (value: ColonyOrder) => void] {
  const value = useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => chosen,
  );
  return [value, (next) => {
    chosen = next;
    listeners.forEach((listener) => listener());
  }];
}

/** Поля запроса заселения: пусто — сервер возьмёт порядок по умолчанию. */
export function colonyOrderParams(order: ColonyOrder): { buildTemplateId?: string; noBuildTemplate?: boolean } {
  if (order === 'none') return { noBuildTemplate: true };
  return order ? { buildTemplateId: order } : {};
}

/**
 * Список порядков для выбора. Без сохранённых порядков поле не показывается вовсе: выбирать не
 * из чего, а пустой выпадающий список выглядел бы поломкой.
 */
export function ColonyOrderChoice({ kind, className = '' }: { kind: ColonyAcquisition; className?: string }) {
  useT();
  const [order, setOrder] = useColonyOrder();
  const [templates, setTemplates] = useState<BuildTemplate[] | null>(null);

  useEffect(() => {
    let alive = true;
    gameApi.listBuildTemplates()
      .then((list) => {
        if (alive) setTemplates(list);
      })
      .catch(() => {
        if (alive) setTemplates([]);
      });
    return () => {
      alive = false;
    };
  }, []);

  // Выбранный порядок могли удалить в кабинете — тогда выбор возвращается к умолчанию.
  useEffect(() => {
    if (templates && order && order !== 'none' && !templates.some((one) => one.id === order)) {
      setOrder('');
    }
  }, [templates, order, setOrder]);

  if (!templates || templates.length === 0) return null;
  const fallback = templates.find((one) => (one.defaultFor ?? []).includes(kind));
  return (
    <label className={'flex items-baseline gap-2 text-11 text-ink-dim ' + className}>
      <span className="shrink-0">{t('colonyOrder.label')}</span>
      <select className="field min-w-0 text-11" value={order} title={t('colonyOrder.hint')}
              onChange={(event) => setOrder(event.target.value)}>
        <option value="">
          {fallback ? t('colonyOrder.default', { name: fallback.name }) : t('colonyOrder.defaultNone')}
        </option>
        {templates.map((one) => (
          <option key={one.id} value={one.id}>
            {t('template.tier.short', { n: one.tier })} {one.name}
          </option>
        ))}
        <option value="none">{t('colonyOrder.none')}</option>
      </select>
    </label>
  );
}
