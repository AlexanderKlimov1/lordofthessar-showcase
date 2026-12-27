import { useModalEscape } from '../useModalEscape';
import { t, tf, useT } from '../../i18n';
import { Figure } from '../Figure';

/**
 * Предупреждение перед сменой стройки — 22.10.2026, решение хозяина проекта: запас колонии при
 * смене стройки переходит не целиком (`ProductionSwitchRules` сервера — остаётся 20%, из
 * «Накопления» 30% или 50% с Improved Storage, шпиону без казарм ничего), и игрок должен знать,
 * сколько потеряет, ДО нажатия: молча пропавшее производство читается как поломка.
 * <p>
 * Само списание — в КОНЦЕ хода, а не в момент смены (19.12.2026, жалоба игрока): вернув прежнюю
 * стройку до конца хода, игрок не теряет ничего, и предупреждение про это говорит (`build.switch.rule`).
 */
export function SwitchWarning({ from, to, stored, loss, onConfirm, onCancel }: {
  /** Нынешняя стройка и та, на которую её меняют, — названиями. */
  from: string;
  to: string;
  stored: number;
  loss: number;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  useT();
  useModalEscape(true, onCancel);
  return (
    // Слой выше окна порядка стройки (z-60): предупреждение встаёт и поверх него.
    <div className="fixed inset-0 z-[70] flex items-center justify-center bg-black/60 p-4" role="dialog" aria-modal="true"
         aria-label={t('build.switch.title')}>
      <div className="panel w-full max-w-md">
        <div className="panel-title">{t('build.switch.title')}</div>
        <p className="text-16 text-ink">{t('build.switch.what', { from, to })}</p>
        <p className="mt-2 text-16 text-warn">
          {tf('build.switch.loss', {
            loss: <Figure accent="value">{loss}</Figure>,
            stored: <Figure accent="value">{stored}</Figure>,
            kept: <Figure accent="value">{stored - loss}</Figure>,
          })}
        </p>
        <p className="mt-2 text-13 text-ink-dim">{t('build.switch.rule')}</p>
        <div className="mt-4 flex justify-end gap-4">
          <button type="button" className="link" onClick={onCancel}>{t('common.cancelEsc')}</button>
          <button type="button" className="link text-warn" onClick={onConfirm}>{t('build.switch.confirm')}</button>
        </div>
      </div>
    </div>
  );
}
