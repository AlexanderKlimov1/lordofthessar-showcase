import { useCallback, useEffect, useState } from 'react';
import { gameApi } from '../../api/client';
import type { LogPage, TurnEvent } from '../../api/types';
import { selectSelf, useGameStore } from '../../state/gameStore';
import { useModalEscape } from '../useModalEscape';
import { eventMark, isLoss } from '../TurnResults';
import { t, useT, type Key } from '../../i18n';
import { ActionError } from '../feedback/ActionError';

/**
 * Сцена «Журнал» — события игрока по ходам (п. 10, 21.12.2026, требование хозяина проекта).
 *
 * Отчёт хода живёт один ход, а журнал копит события за всю партию: «Ход N», под ним его
 * события в хронологическом порядке записи. Управление — то, что просил хозяин проекта:
 * поиск по типу события (чипы типов), поиск по номеру хода (прыжок к ходу) и постраничный
 * вывод по 10 ходов, от свежих к старым.
 *
 * Цвет строки — по ТИПУ события, и для каждого типа он один и тот же ({@link logShade}):
 * хорошие события — оттенки зелёного, потери — оттенки красного, нейтральные (новости GNN,
 * выборы, чужие события из новостей) — оттенки серого. Цвет не единственный признак: у
 * каждой строки стоит значок вида события, а убыток отличим и знаком в самом тексте.
 *
 * Журнал читается и из ЗАВЕРШЁННОЙ партии — три дня после конца; ссылка на сцену стоит под
 * заметками правой панели.
 */
export function LogScreen({ onClose }: { onClose: () => void }) {
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const self = useGameStore(selectSelf);
  const [page, setPage] = useState(0);
  /** Выбранные типы — «поиск по типу события» и фильтр разом (п. 10). */
  const [codes, setCodes] = useState<string[]>([]);
  const [turnField, setTurnField] = useState('');
  /** Ход поиска: пусто — журнал целиком, число — только этот ход, если в нём есть отбор. */
  const [turn, setTurn] = useState<number | null>(null);
  const [data, setData] = useState<LogPage | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  useT();

  useModalEscape(true, onClose);

  const load = useCallback(
    (at: number) => {
      if (!game || !credentials) {
        return;
      }
      setBusy(true);
      setError(null);
      gameApi
        .gameLog(game.id, credentials.accessToken, at,
          codes.length > 0 ? codes : undefined, turn ?? undefined)
        .then((fresh) => {
          setData(fresh);
          setPage(fresh.page);
        })
        .catch((failure: Error) => setError(failure.message))
        .finally(() => setBusy(false));
    },
    [game, credentials, codes, turn],
  );

  // Отбор сменился — чтение заново с первой страницы: прежний номер мог остаться за краем.
  useEffect(() => {
    load(0);
  }, [load]);

  const toggleCode = (code: string) => {
    setCodes((current) => current.includes(code)
      ? current.filter((one) => one !== code)
      : [...current, code]);
  };

  const jumpToTurn = () => {
    const parsed = Number(turnField);
    setTurn(Number.isInteger(parsed) && parsed > 0 ? parsed : null);
  };

  return (
    <div className="absolute inset-0 z-40 flex flex-col bg-space-950 text-ink">
      <header className="flex flex-none items-center justify-between gap-4 border-b border-space-700 px-4 py-2">
        <h2 className="panel-title">{t('log.title')}</h2>
        <div className="flex items-center gap-3 text-12">
          {/* Поиск по номеру хода (п. 10): число и «найти»; пустое поле возвращает весь журнал. */}
          <label className="flex items-center gap-1 text-ink-soft">
            {t('log.turnSearch')}
            <input
              type="number"
              min={1}
              className="w-20 border border-space-700 bg-space-900 px-1 py-0.5 text-ink"
              value={turnField}
              onChange={(event) => setTurnField(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  jumpToTurn();
                }
              }}
            />
            <button
              type="button"
              className="link"
              onClick={() => {
                if (turn !== null) {
                  setTurnField('');
                  setTurn(null);
                } else {
                  jumpToTurn();
                }
              }}
            >
              {turn !== null ? t('log.turnClear') : t('log.turnFind')}
            </button>
          </label>
          <button type="button" className="link" data-tutorial="close-log" onClick={onClose}>
            {t('common.closeEsc')}
          </button>
        </div>
      </header>

      {/*
        Фильтры по типу (п. 10): типы берутся из самого журнала — пустых не бывает. Чип
        «выбран» — заливкой, а не только цветом: цвет не единственный признак.
      */}
      {data && data.codes.length > 0 ? (
        <div className="flex flex-none flex-wrap gap-1.5 border-b border-space-700 px-4 py-2">
          {data.codes.map((code) => (
            <button
              key={code}
              type="button"
              onClick={() => toggleCode(code)}
              className={`rounded border px-2 py-0.5 text-11 ${
                codes.includes(code)
                  ? 'border-accent bg-space-800 text-accent'
                  : 'border-space-700 bg-space-950 text-ink-soft hover:text-ink-bright'
              }`}
            >
              <span className="mr-1" style={{ color: logShade({ code, text: '' }) }} aria-hidden>
                {eventMark({ code, text: '' })}
              </span>
              {t(`log.code.${code}` as Key)}
            </button>
          ))}
          {codes.length > 1 ? (
            <button type="button" className="link text-11" onClick={() => setCodes([])}>
              {t('log.filters.clear')}
            </button>
          ) : null}
        </div>
      ) : null}

      {error ? <ActionError className="px-4 py-1 text-11" message={error} /> : null}

      <div className="min-h-0 flex-1 overflow-y-auto px-4 py-2">
        {busy && !data ? (
          <p className="text-12 text-ink-dim">{t('log.loading')}</p>
        ) : data && data.turns.length === 0 ? (
          <p className="text-12 text-ink-dim">{t(turn !== null ? 'log.empty.turn' : 'log.empty')}</p>
        ) : (
          data?.turns.map((turnEntry) => (
            <section key={turnEntry.turn} className="mb-4">
              <h3 className="border-b border-space-800 pb-0.5 text-14 uppercase tracking-[0.25em] text-ink-bright">
                {t('log.turn', { n: turnEntry.turn })}
              </h3>
              <ul className="mt-1">
                {turnEntry.events.map((event, index) => (
                  <li key={index} className="flex gap-2 py-0.5 text-20 leading-snug"
                      style={{ color: logShade(event) }}>
                    <span className="w-5 shrink-0 text-ink-faint" aria-hidden>{eventMark(event)}</span>
                    <span>{event.text}</span>
                  </li>
                ))}
              </ul>
            </section>
          ))
        )}
      </div>

      {/*
        Постраничный вывод по 10 ходов (п. 10): страницы нумеруются от нуля на сервере, а
        игроку показывается номер страницы и сколько их. Номер страницы одна и та же у
        поиска и обычного листания: сервер сам поджимает запрос к границам отбора.
      */}
      <footer className="flex flex-none items-center justify-between border-t border-space-700 px-4 py-2 text-12">
        <span className="text-ink-dim">{self ? t('log.hint') : ''}</span>
        <div className="flex items-center gap-3">
          <button
            type="button"
            className="link disabled:cursor-not-allowed disabled:text-ink-off"
            disabled={busy || page <= 0}
            onClick={() => load(page - 1)}
          >
            ‹ {t('log.page.prev')}
          </button>
          <span>{data ? t('log.page.of', { n: page + 1, m: data.totalPages }) : ''}</span>
          <button
            type="button"
            className="link disabled:cursor-not-allowed disabled:text-ink-off"
            disabled={busy || (data ? page >= data.totalPages - 1 : true)}
            onClick={() => load(page + 1)}
          >
            {t('log.page.next')} ›
          </button>
        </div>
      </footer>
    </div>
  );
}

/*
  Оттенок типа события журнала (п. 10, 21.12.2026, требование хозяина проекта): хорошие —
  оттенки зелёного, потери — оттенки красного, нейтральные — оттенки серого, «для каждого
  типа один и тот же оттенок». Типы, что бывают и хорошими, и плохими (бой, дипломатия,
  события галактики), красятся по самому событию: урон и война — красным оттенком своего
  типа, победа и договор — зелёным. Серый — для вестей без отношения к игроку.
*/
const GOOD: Record<string, string> = {
  POPULATION: '#34d399',
  BUILDING: '#4ade80',
  SHIP: '#86efac',
  COLONY_BASE: '#a3e635',
  OUTPOST: '#65a30d',
  RESEARCH: '#2dd4bf',
  INCOME: '#5eead4',
  FLEET_ARRIVED: '#99f6e4',
  EXPLORATION: '#14b8a6',
  LEADERS: '#6ee7b7',
  DIPLOMACY: '#22c55e',
  SPECIAL_STAR: '#10b981',
  MINES: '#7ee787',
};

const RED: Record<string, string> = {
  LOSS: '#ef4444',
  DEBT: '#dc2626',
  BATTLE: '#f87171',
  MONSTER: '#b91c1c',
  GALACTIC: '#fb7185',
  ESPIONAGE: '#e11d48',
  BLOCKADE: '#fca5a5',
  INVASION: '#c2410c',
  MIND_CONTROL: '#be123c',
  DIPLOMACY: '#f43f5e',
  POPULATION: '#f87171',
  INCOME: '#f87171',
  COLONY: '#991b1b',
  SPY: '#fda4af',
  FLEET: '#f87171',
  WAR: '#b91c1c',
};

const GREY: Record<string, string> = {
  GNN: '#9aa4b2',
  COUNCIL: '#8b95a3',
  ENCOUNTER: '#7c8794',
  TRANSFER: '#94a3b8',
  FREIGHTER: '#7e8a98',
  COMMAND: '#b0bac6',
  ASSIMILATION: '#8d98a6',
  CHAPTER: '#6b7684',
  TURNING: '#64748b',
  THREAT: '#9ca3af',
  MIGHT_VERDICT: '#8896a5',
  WARDENHOLD: '#8896a5',
  BUILD_QUEUE: '#9aa4b2',
};

/** Оттенок строки журнала — по типу события; урон и война красятся красным своего типа. */
export function logShade(event: TurnEvent): string {
  const code = event.code;
  // Война — потеря и по смыслу (п. 10): её ключ тоже знает слово war.
  const bad = isLoss(event) || /warDeclared/i.test(event.key ?? '');
  if (bad) {
    return RED[code] ?? '#f87171';
  }
  if (event.success) {
    return GOOD[code] ?? '#34d399';
  }
  return GOOD[code] ?? GREY[code] ?? '#98a2b0';
}
