import type { FleetGroup, FleetShip } from '../../api/types';
import { t, useT } from '../../i18n';
import { useModalEscape } from '../useModalEscape';
import { useWindowDrag } from '../useWindowDrag';
import { FleetShipCard } from './FleetShipCard';

/**
 * Карточка корабля окном — 05.11.2026, решение хозяина проекта: щелчок по кораблю в окне флота показывает, что
 * это за корабль. Внутри — та же карточка, что на экране флота (FleetShipCard), чтобы корабль описывался одинаково.
 * Закрывается щелчком мимо окна, крестиком в углу, кнопкой «ОК» и Esc (Esc — только это окно, окно флота остаётся).
 * Тащится за заголовок (21.12.2026, просьба хозяина проекта) — окно флота стоит поверх карты
 * галактики, и карточку бывает нужно отодвинуть, не закрывая.
 */
export function ShipCardDialog({ ship, fleet, onClose }: { ship: FleetShip; fleet: FleetGroup; onClose: () => void }) {
  useT();
  useModalEscape(true, onClose, true);
  const drag = useWindowDrag();
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-6" onClick={onClose}>
      <section role="dialog" aria-modal="true" aria-label={ship.designName}
               className="panel relative w-full max-w-sm"
               style={{ transform: `translate(${drag.offset.x}px, ${drag.offset.y}px)` }}
               onClick={(event) => event.stopPropagation()}>
        <button type="button" className="absolute right-2 top-1 px-1 text-14 text-ink-dim hover:text-accent"
                aria-label={t('common.close')} title={t('common.close')} onClick={onClose}>
          ✕
        </button>
        <div className={`panel-title cursor-grab touch-none select-none pr-6 ${drag.dragging ? 'cursor-grabbing' : ''}`}
             onPointerDown={drag.onHeaderPointerDown}>
          {t('shipCard.dialogTitle')}
        </div>
        <FleetShipCard ship={ship} fleet={fleet} />
        <div className="mt-3 flex justify-end">
          <button type="button" className="link" onClick={onClose}>{t('common.ok')}</button>
        </div>
      </section>
    </div>
  );
}
