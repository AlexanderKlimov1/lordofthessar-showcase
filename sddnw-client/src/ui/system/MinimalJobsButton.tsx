import { useState } from 'react';
import type { Planet } from '../../api/types';
import { gameApi } from '../../api/client';
import { useGameStore } from '../../state/gameStore';
import { t, useT } from '../../i18n';

/**
 * «Расстановка по умолчанию» — кнопка сцен «Колония» и «Колонии» (решение хозяина проекта 22.10.2026; прежде
 * звалась «Минимум еды и грязи» и была одним значком — её не находили): одно нажатие раскладывает жителей по
 * правилу стартовой расстановки родного мира — на прокорм впритык (еды ноль или чуть больше, с подвозом
 * грузовиками), к станку — до первой бочки загрязнения, остальных — в науку. На экране колонии у значка подпись,
 * в строке списка колоний — один значок с подсказкой. Считает сервер (`ColonyService.minimalJobs`): он знает здания,
 * расу, лидеров и подвоз. Это не режим, а действие: дальше колония живёт расстановкой игрока, поэтому кнопка
 * не залипает, в отличие от «жители сами».
 */
export function MinimalJobsButton({ planet, small = false }: { planet: Planet; small?: boolean }) {
  useT();
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const updatePlanet = useGameStore((state) => state.updatePlanet);
  const setResearch = useGameStore((state) => state.setResearch);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const apply = () => {
    if (!game || !credentials || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    gameApi.minimalJobs(game.id, planet.id, credentials.accessToken)
      .then(async (updated) => {
        updatePlanet(updated);
        // Учёные колонии — часть дохода очков всей империи (п. 9).
        setResearch(await gameApi.getResearch(game.id, credentials.accessToken));
      })
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };
  const label = `${t('colony.jobs.minimal')} — ${t('colony.jobs.minimal.title')}${error ? ` ⚠ ${error}` : ''}`;
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      onClick={(event) => {
        event.stopPropagation();
        apply();
      }}
      disabled={busy}
      className={'hit-24 flex flex-none items-center justify-center rounded border '
        + (small ? 'h-6 w-6 ' : 'h-9 gap-1.5 px-2 text-13 ')
        + (error ? 'border-danger text-danger '
          : 'border-space-600 bg-space-900 text-ink-soft hover:border-accent hover:text-accent ')}
    >
      <MinimalJobsIcon small={small} />
      {small ? null : <span>{t('colony.jobs.minimal.short')}</span>}
    </button>
  );
}

/** Колос и капля со стрелкой вниз: еды впритык, грязи меньше. */
function MinimalJobsIcon({ small }: { small: boolean }) {
  return (
    <svg viewBox="0 0 24 24" aria-hidden className={small ? 'h-4 w-4' : 'h-6 w-6'} fill="none" stroke="currentColor"
         strokeWidth={1.6} strokeLinecap="round" strokeLinejoin="round">
      <path d="M8 21V9" />
      <path d="M8 9c-2-1-3-3-3-5 2 0 3 1 3 3 0-2 1-3 3-3 0 2-1 4-3 5Z" fill="currentColor" stroke="none" />
      <path d="M8 14c-2-1-3-2.5-3-4.5 2 0 3 1 3 2.5 0-1.5 1-2.5 3-2.5 0 2-1 3.5-3 4.5Z" fill="currentColor" stroke="none" />
      <path d="M17 4.5c-1.6 2.2-2.6 3.8-2.6 5.2a2.6 2.6 0 0 0 5.2 0c0-1.4-1-3-2.6-5.2Z" />
      <path d="M17 14.5v6" /><path d="M14.8 18.4 17 20.6l2.2-2.2" />
    </svg>
  );
}

/**
 * «Расстановка по умолчанию» ВСЕМ колониям — групповая кнопка в шапке сцены «Колонии» (25.10.2026, решение хозяина
 * проекта): то же правило, что у кнопки одной колонии, сразу по всей империи. В два нажатия, как выкуп набора:
 * она переписывает расстановку, которую игрок мог выверять руками, у всех колоний сразу.
 */
export function MinimalJobsAllButton() {
  useT();
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const updatePlanet = useGameStore((state) => state.updatePlanet);
  const setResearch = useGameStore((state) => state.setResearch);
  const [busy, setBusy] = useState(false);
  const [armed, setArmed] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const apply = () => {
    if (!game || !credentials || busy) {
      return;
    }
    if (!armed) {
      setArmed(true);
      return;
    }
    setArmed(false);
    setBusy(true);
    setError(null);
    gameApi.minimalJobsAll(game.id, credentials.accessToken)
      .then(async (planets) => {
        planets.forEach(updatePlanet);
        setResearch(await gameApi.getResearch(game.id, credentials.accessToken));
      })
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };
  const label = `${t('colonies.jobs.minimalAll.title')}${error ? ` ⚠ ${error}` : ''}`;
  return (
    <button
      type="button"
      title={label}
      onClick={apply}
      onBlur={() => setArmed(false)}
      disabled={busy}
      // Заметная, а не тихая (20.12.2026, просьба хозяина проекта): её искали в шапке
      // и не находили среди прочих строк — теперь граница и заливка акцента, как у
      // кнопок, на которые смотрят сразу.
      className={'hit-24 flex h-10 flex-none items-center justify-center gap-1.5 rounded border px-3 text-15 '
        + (error ? 'border-danger text-danger '
          : armed ? 'border-warn bg-warn/10 text-warn '
          : 'border-accent/60 bg-accent/10 text-accent hover:bg-accent/20 ')}
    >
      <MinimalJobsIcon small={false} />
      <span>{armed ? t('colonies.jobs.minimalAll.confirm') : t('colonies.jobs.minimalAll')}</span>
    </button>
  );
}
