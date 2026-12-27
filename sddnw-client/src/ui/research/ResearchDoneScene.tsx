import { useState } from 'react';
import type { ResearchTree, TurnReport } from '../../api/types';
import { Laboratory } from '../espionage/TechStolenScene';
import { useModalEscape } from '../useModalEscape';
import { findTechnology } from './researchRules';
import { useUnlocks } from './ResearchScreen';
import { t, useT } from '../../i18n';
import { gameApi } from '../../api/client';
import { useGameStore } from '../../state/gameStore';
import { ActionError } from '../feedback/ActionError';

/**
 * Прорыв в науке — п. 9, сцена MOO II (`tools/moo2-scenes/research-done.png`).
 *
 * В оригинале изученная технология — не строка итогов, а сцена: лаборатория, учёный слева, в середине экран с названием и
 * описанием открытого, справа его образ над установкой, а внизу строка во всю ширину — «Your scientists have completed their
 * research in Nuclear Fission!». Щелчок закрывает её, и тут же открывается выбор нового исследования (SELECT NEW RESEARCH):
 * сперва игрок узнаёт, ЧТО получил, и только потом решает, куда дальше. У нас прежде было наоборот — после итогов сразу
 * открывался выбор, а изученное оставалось строкой «Изучено: …», и что оно даёт, приходилось искать в дереве.
 *
 * Лаборатория та же, что у сцены кражи (`TechStolenScene`): картинок технологий у игры нет, и на месте образа светится луч.
 * Вместо картинки окно говорит больше оригинала — кроме описания технологии, ЧТО она открывает (здания, корпуса, части
 * кораблей), тем же поиском, что у экрана исследований (`useUnlocks`): описание в дереве — строка в несколько слов, а
 * действие написано у открываемой вещи. Изучено несколько (уровень целиком или два прорыва разом) — сцена листается по
 * одной технологии, как в оригинале, где каждая приходит своей сценой.
 * <p>
 * <b>«К постройке»</b> (20.10.2026, решение хозяина проекта): у технологии, открывшей здание, внизу стоит
 * галочка, снятая по умолчанию. Включённая, она ставит здание ТЕКУЩЕЙ стройкой всем колониям, где оно по силам
 * (`POST …/colonies/build-now`), — прежняя стройка уходит первой в очередь и не теряется. Срабатывает, когда игрок
 * идёт дальше: передумать можно до последнего нажатия.
 */
export function ResearchDoneScene({
  codes,
  tree,
  onClose,
}: {
  /** Коды изученных на этом ходу технологий, по порядку отчёта. */
  codes: string[];
  tree: ResearchTree | null;
  /** Сцена пройдена до конца — дальше выбор нового исследования. */
  onClose: () => void;
}) {
  useT();
  const [index, setIndex] = useState(0);
  const [toBuild, setToBuild] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const updatePlanet = useGameStore((state) => state.updatePlanet);
  const unlocks = useUnlocks();

  const code = codes[index];
  const technology = findTechnology(tree, code);
  const opens = unlocks(code);
  const buildings = opens.flatMap((one) => (one.buildingCode ? [one.buildingCode] : []));

  const advance = () => {
    setToBuild(false);
    setError(null);
    if (index + 1 < codes.length) {
      setIndex(index + 1);
    } else {
      onClose();
    }
  };
  // Дальше — и, если галочка стоит, сперва здание в стройку всем колониям: по зданию за запрос, по порядку.
  const next = () => {
    if (busy) {
      return;
    }
    if (!toBuild || buildings.length === 0 || !game || !credentials) {
      advance();
      return;
    }
    setBusy(true);
    setError(null);
    buildings.reduce<Promise<void>>((chain, building) => chain.then(() =>
      gameApi.buildNowEverywhere(game.id, credentials.accessToken, building)
        .then((planets) => planets.forEach(updatePlanet))), Promise.resolve())
      .then(advance)
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };
  useModalEscape(true, next, true);

  return (
    <div className="fixed inset-0 z-[58] flex flex-col bg-space-950" onClick={next}>
      <Laboratory />

      <div className="relative flex min-h-0 flex-1 items-center justify-center p-6">
        {/* Экран с технологией — посередине, поверх лаборатории, как в оригинале. */}
        <div className="panel max-h-full w-[min(36rem,90vw)] overflow-auto border-2 border-space-600 p-4">
          <p className="mb-2 text-center text-18 text-good">{technology?.name ?? code}</p>
          {technology?.description ? (
            <p className="text-center text-14 leading-relaxed text-ink">{technology.description}</p>
          ) : null}
          {opens.length > 0 ? (
            <div className="mt-3 space-y-2">
              <div className="text-12 uppercase tracking-[0.2em] text-ink-dim">{t('research.opens.title')}</div>
              {opens.map((one) => (
                <div key={one.name}>
                  <div className="text-14 text-ink-bright">{one.name}</div>
                  {one.description ? <p className="text-14 leading-relaxed text-ink">{one.description}</p> : null}
                </div>
              ))}
            </div>
          ) : null}
          {technology ? (
            <p className="mt-3 text-12 uppercase tracking-[0.2em] text-ink-dim">
              {technology.category} · {technology.level}
            </p>
          ) : null}
        </div>
      </div>

      {/* Строка во всю ширину внизу — главная надпись сцены. */}
      <footer className="relative flex flex-none flex-col items-center gap-4 px-6 pb-8 text-center">
        <p className="text-18 leading-snug text-good">
          {t('research.done.line', { level: technology?.level ?? technology?.name ?? code })}
        </p>
        {buildings.length > 0 ? (
          <label
            className="flex cursor-pointer items-center gap-2 text-15 text-ink"
            title={t('research.done.toBuild.hint')}
            onClick={(event) => event.stopPropagation()}
          >
            <input
              type="checkbox"
              checked={toBuild}
              disabled={busy}
              onChange={(event) => setToBuild(event.target.checked)}
            />
            {t('research.done.toBuild')}
          </label>
        ) : null}
        {error ? <ActionError className="text-15" message={error} /> : null}
        <button
          type="button"
          className="border border-space-600 bg-space-900 px-8 py-1 text-13 uppercase tracking-[0.2em] text-ink hover:text-accent"
          onClick={(event) => {
            event.stopPropagation();
            next();
          }}
        >
          {codes.length > 1 ? t('research.done.count', { n: index + 1, of: codes.length }) : t('common.ok')}
        </button>
      </footer>
    </div>
  );
}

/** Ключ события прорыва — тот же, что у сервера (`ResearchPhase`, `turn.research.done`). */
const DONE = 'turn.research.done';

/** Ссылка на технологию в подстановке события: `catalog.tech.<код>` — п. 3.5. */
const TECH_PREFIX = 'catalog.tech.';

/**
 * Изученное на этом ходу — коды технологий из отчёта хода; пусто — прорыва не было.
 *
 * Событие узнаётся по КЛЮЧУ, а не по тексту (п. 3.5): текст собран на языке игрока, ключ один на оба языка, а код
 * технологии лежит в подстановке ссылкой на справочник — так же, как у кражи.
 */
export function researchedTechnologies(report: TurnReport | null): string[] {
  return (report?.events ?? [])
    .filter((event) => event.key === DONE)
    .map((event) => (event.args ?? []).find((arg) => arg.startsWith(TECH_PREFIX)))
    .filter((reference): reference is string => reference !== undefined)
    .map((reference) => reference.slice(TECH_PREFIX.length));
}
