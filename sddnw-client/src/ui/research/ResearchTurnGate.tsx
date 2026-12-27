import { useCallback, useEffect, useState } from 'react';
import { useGameStore } from '../../state/gameStore';
import { useModalEscape } from '../useModalEscape';
import { t, useT } from '../../i18n';
import { nextLevel } from './researchRules';

/** Сколько висит строка «выберите проект», мс. */
const NOTICE_MS = 4000;

/**
 * Ход не уходит без науки — п. 9 (решение хозяина проекта 22.10.2026).
 *
 * Без цели доход очков исследований либо пропадает (прорыва ещё не было — продолжать нечего),
 * либо уходит в тот же раздел, что и в прошлый раз (`ResearchService.keepSection`), — и ни того ни
 * другого игрок не должен узнать задним числом. Поэтому перед концом хода:
 *
 * * цели нет и прорыва не было — ход не передаётся, над картой строка «выберите проект»;
 * * цели нет, а прорыв был — окно «остаёмся в разделе такой-то» с выбором: «Ок» передаёт ход,
 *   «Выбрать» открывает экран исследований;
 * * изучать больше нечего — ход идёт как обычно.
 *
 * Сервер такого правила не держит нарочно: проверки и обучение сети проматывают ходы без выбора
 * науки, а потерю очков без раздела сервер и так понимает. Шлагбаум стоит на ОБОИХ путях конца хода —
 * кнопке и клавише T: их оба оборачивает {@link useResearchTurnGate}.
 */
export function useResearchTurnGate(endTurn: () => void) {
  const [asking, setAsking] = useState<string | null>(null);
  const [notice, setNotice] = useState(false);

  useEffect(() => {
    if (!notice) {
      return undefined;
    }
    const timer = window.setTimeout(() => setNotice(false), NOTICE_MS);
    return () => window.clearTimeout(timer);
  }, [notice]);

  const request = useCallback(() => {
    const { research, researchTree } = useGameStore.getState();
    const nothingLeft = !researchTree || !research
      || !researchTree.categories.some((category) => nextLevel(category, research) !== null);
    if (nothingLeft || research?.categoryCode) {
      endTurn();
      return;
    }
    if (!research?.lastCategoryCode) {
      setNotice(true);
      return;
    }
    const category = researchTree?.categories.find((one) => one.code === research.lastCategoryCode);
    setAsking(category?.name ?? research.lastCategoryCode);
  }, [endTurn]);

  const element = (
    <>
      {notice && (
        <div role="status"
             className="pointer-events-none fixed left-1/2 top-24 z-40 -translate-x-1/2 border border-warn bg-space-900/95 px-4 py-1 text-16 text-warn">
          {t('research.gate.choose')}
        </div>
      )}
      {asking !== null && (
        <KeepSectionDialog
          section={asking}
          onOk={() => {
            setAsking(null);
            endTurn();
          }}
          onChoose={() => {
            setAsking(null);
            useGameStore.getState().setOverlay('research');
          }}
          onClose={() => setAsking(null)}
        />
      )}
    </>
  );
  return { request, element };
}

/** «Вы не выбрали проект — остаёмся в разделе…»: «Ок» передаёт ход, «Выбрать» ведёт к исследованиям. */
function KeepSectionDialog({ section, onOk, onChoose, onClose }: {
  section: string;
  onOk: () => void;
  onChoose: () => void;
  onClose: () => void;
}) {
  useT();
  useModalEscape(true, onClose);
  return (
    <div className="fixed inset-0 z-[70] flex items-center justify-center bg-black/60 p-4" role="dialog" aria-modal="true"
         aria-label={t('research.gate.title')}>
      <div className="panel w-full max-w-md">
        <div className="panel-title">{t('research.gate.title')}</div>
        <p className="text-16 text-ink">{t('research.gate.keep', { section })}</p>
        <div className="mt-4 flex justify-end gap-4">
          <button type="button" className="link" onClick={onChoose}>{t('research.gate.choose.button')}</button>
          <button type="button" className="link text-ink-bright" autoFocus onClick={onOk}>{t('research.gate.ok')}</button>
        </div>
      </div>
    </div>
  );
}
