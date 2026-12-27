import { useEffect, useState } from 'react';

import { mapPoint } from '../../game/mapPoints';
import { t, useT } from '../../i18n';
import { useGameStore, type GameState } from '../../state/gameStore';
import { useReducedMotion } from '../motion';
import type { TutorialAction } from './tutorialSteps';

interface Box {
  left: number;
  top: number;
  width: number;
  height: number;
}

/** Размер рамки вокруг звезды или флота на карте: у них нет своего прямоугольника. */
const MAP_BOX = 30;

/** Карта закрыта окном — по звезде под ним не щёлкнуть, и указывать туда нельзя. */
const mapCovered = (state: GameState): boolean =>
  state.overlay !== 'none' || state.openedSystem !== null || state.openedColonyId !== null;

/** Где сейчас цель действия; нет на экране — {@code null}. */
export const locate = (action: TutorialAction | null, state: GameState): Box | null => {
  const target = action?.target;
  if (!target) {
    return null;
  }
  if ('dom' in target) {
    for (const selector of target.dom(state)) {
      for (const element of Array.from(document.querySelectorAll(selector))) {
        const rect = element.getBoundingClientRect();
        if (rect.width > 0 && rect.height > 0 && rect.bottom > 0 && rect.top < window.innerHeight) {
          return { left: rect.left, top: rect.top, width: rect.width, height: rect.height };
        }
      }
    }
    return null;
  }
  if (mapCovered(state)) {
    return null;
  }
  const id = 'star' in target ? target.star(state) : target.fleet(state);
  const point = id ? mapPoint('star' in target ? 'star' : 'fleet', id) : null;
  return point ? { left: point.x - MAP_BOX / 2, top: point.y - MAP_BOX / 2, width: MAP_BOX, height: MAP_BOX } : null;
};

/**
 * Указка обучения — 26.10.2026, решение хозяина проекта: «показывать динамически мышкой, как сделать то или иное
 * действие». Рамка обводит то, что нажать, курсор подъезжает к нему и щёлкает — один раз или дважды, как требует
 * действие, — и рядом номер шага. Цель ищется заново четыре раза в секунду: окна открываются, карта двигается, и
 * указка идёт следом. Нет цели на экране — нет и указки; текст шага остаётся в карточке.
 * <p>
 * Указка ничего не перехватывает (`pointer-events: none`) и лежит над экранами игры (z-40) и карточкой обучения,
 * но под окнами решений (z-50): итоги хода и бой важнее. При «меньше движения» курсор стоит на цели без полёта.
 */
export function TutorialPointer({ action, number }: { action: TutorialAction | null; number: string }) {
  useT();
  const reduced = useReducedMotion();
  const [box, setBox] = useState<Box | null>(null);

  useEffect(() => {
    const tick = () => {
      const next = locate(action, useGameStore.getState());
      setBox((current) => (current && next && Math.abs(current.left - next.left) < 1 && Math.abs(current.top - next.top) < 1
        && current.width === next.width && current.height === next.height ? current : next));
    };
    tick();
    const timer = window.setInterval(tick, 250);
    return () => window.clearInterval(timer);
  }, [action]);

  if (!box || !action) {
    return null;
  }
  const double = action.gesture === 'double';
  const x = box.left + box.width / 2;
  const y = box.top + box.height / 2;
  const pad = 6;
  return (
    <div className="pointer-events-none fixed inset-0 z-[46]" aria-hidden>
      <div
        className={'absolute rounded border-2 border-accent shadow-[0_0_14px_rgba(230,168,74,0.55)] ' + (reduced ? '' : 'animate-pulse')}
        style={{ left: box.left - pad, top: box.top - pad, width: box.width + pad * 2, height: box.height + pad * 2 }}
      />
      <div className="absolute" style={{ left: x, top: y }}>
        <span className={'absolute -left-4 -top-4 h-8 w-8 rounded-full border-2 border-accent ' + (reduced ? 'hidden' : 'tutorial-click')} />
        {double ? <span className={'absolute -left-4 -top-4 h-8 w-8 rounded-full border-2 border-accent ' + (reduced ? 'hidden' : 'tutorial-click tutorial-click-second')} /> : null}
        <div className={reduced ? '' : 'tutorial-cursor'}>
          <svg width="26" height="30" viewBox="0 0 26 30" className="drop-shadow-[0_2px_3px_rgba(0,0,0,0.8)]">
            <path d="M2 2 L2 24 L8 18.5 L12.5 28 L16.5 26.2 L12 17 L20 17 Z" fill="rgb(var(--lamp))" stroke="#120d08"
                  strokeWidth="1.6" strokeLinejoin="round" />
          </svg>
          {/* У правого и нижнего края подпись уходит на другую сторону курсора, чтобы не обрезаться. */}
          <span
            className={'absolute whitespace-nowrap rounded border border-accent bg-space-950/95 px-1.5 py-0.5 text-12 text-accent '
              + (x > window.innerWidth - 200 ? 'right-2 ' : 'left-6 ') + (y > window.innerHeight - 70 ? '-top-7' : 'top-6')}>
            {t('tutorial.act.label', { n: number })}{double ? ` · ${t('tutorial.act.double')}` : ''}
          </span>
        </div>
      </div>
    </div>
  );
}
