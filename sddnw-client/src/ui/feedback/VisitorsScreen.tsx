import { useEffect, useState } from 'react';
import { gameApi, GameApiError } from '../../api/client';
import type { BlogShare, BlogStats, Visitor, VisitorFilter, VisitorVerdict } from '../../api/types';
import { SIDE_PANEL_EDGE_HEIGHT } from '../layout';
import { useModalEscape } from '../useModalEscape';
import { t, useT, type Key } from '../../i18n';
import { Figure } from '../Figure';
import { ActionError } from './ActionError';

/** Окна сводки: неделя по умолчанию — столько живёт один пост в лентах площадок. */
const SPANS = [7, 30, 90] as const;
const FILTERS: VisitorFilter[] = ['all', 'nobots', 'humans'];
const VERDICTS: VisitorVerdict[] = ['HUMAN', 'UNCLEAR', 'BOT', 'STAFF'];

/**
 * Посетители блога и игры — backlog-promo, пункты 62 и 63: раздел «Visitors» страницы хозяина.
 *
 * Сделан по образцу «Сообщений о проблемах»: про сервер, а не про партию, только администратору. Две вкладки: сводка
 * блога (путь читателя от просмотра до хода в партии) и посетители поимённо — браузер, путь и приговор «человек / бот
 * / неясно» с причинами, чтобы разбирать поведение именно людей. Фильтр «без ботов / только люди» действует на обе.
 * Приговор — словом, а не только цветом. Свои браузеры хозяина и модераторов в сводку не входят.
 */
export function VisitorsScreen({ onClose }: { onClose: () => void }) {
  const [days, setDays] = useState<number>(SPANS[0]);
  const [filter, setFilter] = useState<VisitorFilter>('all');
  const [tab, setTab] = useState<'summary' | 'list'>('summary');
  useModalEscape(true, onClose);
  useT();

  return (
    <div className="fixed inset-0 z-50 flex flex-col bg-space-900 text-xs">
      <header
        style={{ height: SIDE_PANEL_EDGE_HEIGHT }}
        className="relative flex flex-none items-center justify-center border-b border-space-700 px-3"
      >
        <span className="absolute left-3 uppercase tracking-[0.2em] text-ink-dim">{t('requests.admin')}</span>
        <span className="border border-space-600 bg-space-950 px-6 py-0.5 uppercase tracking-[0.3em] text-accent">
          {t('visitors.title')}
        </span>
        <span className="absolute right-3 flex gap-3 uppercase tracking-[0.2em]">
          <button type="button" className={tab === 'summary' ? 'text-accent' : 'link'} onClick={() => setTab('summary')}>
            {t('visitors.tab.summary')}
          </button>
          <button type="button" className={tab === 'list' ? 'text-accent' : 'link'} onClick={() => setTab('list')}>
            {t('visitors.tab.list')}
          </button>
          <button type="button" className="link" onClick={onClose}>{t('visitors.close')}</button>
        </span>
      </header>

      <div className="flex flex-none flex-wrap items-baseline gap-x-6 gap-y-1 border-b border-space-800 px-4 py-2">
        <span className="flex gap-3">
          {SPANS.map((span) => (
            <button key={span} type="button" className={span === days ? 'text-accent' : 'link'} onClick={() => setDays(span)}>
              {t('visitors.days', { n: span })}
            </button>
          ))}
        </span>
        <span className="flex gap-3">
          {FILTERS.map((option) => (
            <button key={option} type="button" className={option === filter ? 'text-accent' : 'link'}
              onClick={() => setFilter(option)}>
              {t(`visitors.filter.${option}` as Key)}
            </button>
          ))}
        </span>
      </div>

      <div className="min-h-0 flex-1 overflow-auto px-4 py-3">
        {tab === 'summary' ? <SummaryTab days={days} filter={filter} /> : <ListTab days={days} filter={filter} />}
      </div>
    </div>
  );
}

/** Загрузка с отменой: окно и фильтр меняются быстрее, чем отвечает сервер. */
function useLoad<T>(load: () => Promise<T>, deps: unknown[]): { data: T | null; error: string | null } {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    setData(null);
    setError(null);
    load()
      .then((loaded) => !cancelled && setData(loaded))
      .catch((failure: unknown) => {
        if (!cancelled) {
          setError(failure instanceof GameApiError ? failure.message : t('visitors.failed'));
        }
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return { data, error };
}

function SummaryTab({ days, filter }: { days: number; filter: VisitorFilter }) {
  const { data: stats, error } = useLoad(() => gameApi.blogStats(days, filter), [days, filter]);
  return (
    <>
      <p className="mb-3 max-w-5xl text-ink-dim">{t('visitors.what')}</p>
      {error ? <ActionError className="mb-2" message={error} /> : null}
      {stats === null && !error ? <p className="text-ink-dim">{t('requests.loading')}</p> : null}
      {stats ? <Summary stats={stats} /> : null}
    </>
  );
}

function Verdicts({ rows }: { rows: BlogShare[] }) {
  const count = (verdict: VisitorVerdict) => rows.find((row) => row.key === verdict)?.visitors ?? 0;
  return (
    <p className="text-ink-dim">
      {t('visitors.verdicts')}{' '}
      {VERDICTS.map((verdict, index) => (
        <span key={verdict}>
          {index > 0 ? ' · ' : ''}
          <span className="text-ink">{t(`visitors.verdict.${verdict}` as Key)}</span> {count(verdict)}
        </span>
      ))}
    </p>
  );
}

function Summary({ stats }: { stats: BlogStats }) {
  const funnel: [string, number][] = [
    [t('visitors.views'), stats.views],
    [t('visitors.visitors'), stats.visitors],
    [t('visitors.readers'), stats.readers],
    [t('visitors.playClicks'), stats.playClicks],
    [t('visitors.players'), stats.players],
  ];
  return (
    <div className="max-w-5xl space-y-5">
      <Verdicts rows={stats.verdicts} />
      {stats.views === 0 ? <p className="text-ink-faint">{t('visitors.none')}</p> : (
        <>
          <section className="flex flex-wrap gap-x-8 gap-y-2">
            {funnel.map(([label, value]) => (
              <div key={label}>
                <div className="text-ink-dim">{label}</div>
                <Figure accent="value" className="text-16">{value}</Figure>
              </div>
            ))}
            <div>
              <div className="text-ink-dim">{t('visitors.median')}</div>
              <span className="text-16 text-ink">{seconds(stats.medianSeconds)}</span>
            </div>
          </section>
          {stats.staffExcluded > 0 ? (
            <p className="text-ink-faint">{t('visitors.staff', { n: stats.staffExcluded })}</p>
          ) : null}

          <section>
            <h3 className="mb-1 uppercase tracking-[0.2em] text-ink-dim">{t('visitors.posts')}</h3>
            <table className="text-left">
              <thead className="text-ink-dim">
                <tr>
                  <th className="py-1 pr-4 font-normal">{t('visitors.post')}</th>
                  <th className="py-1 pr-4 text-right font-normal">{t('visitors.views')}</th>
                  <th className="py-1 pr-4 text-right font-normal">{t('visitors.visitors')}</th>
                  <th className="py-1 pr-4 text-right font-normal">{t('visitors.readers')}</th>
                  <th className="py-1 pr-4 text-right font-normal">{t('visitors.playClicks')}</th>
                  <th className="py-1 pr-4 text-right font-normal">{t('visitors.players')}</th>
                  <th className="py-1 text-right font-normal">{t('visitors.median')}</th>
                </tr>
              </thead>
              <tbody>
                {stats.posts.map((row) => (
                  <tr key={row.post} className="border-b border-space-800 align-baseline">
                    <td className="py-1 pr-4">
                      <a className="link" href={row.post === 'index' ? '/blog' : `/blog/${row.post}`} target="_blank" rel="noopener noreferrer">
                        {row.post === 'index' ? t('visitors.index') : row.post}
                      </a>
                    </td>
                    <td className="py-1 pr-4 text-right"><Figure accent="value">{row.views}</Figure></td>
                    <td className="py-1 pr-4 text-right text-ink">{row.visitors}</td>
                    <td className="py-1 pr-4 text-right text-ink">{row.readers}</td>
                    <td className="py-1 pr-4 text-right text-ink">{row.playClicks}</td>
                    <td className="py-1 pr-4 text-right text-ink">{row.players}</td>
                    <td className="py-1 text-right text-ink-dim">{seconds(row.medianSeconds)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>

          <section className="grid gap-x-8 gap-y-4 sm:grid-cols-2 lg:grid-cols-3">
            <Shares title={t('visitors.referrers')} rows={stats.referrers} rename={{ direct: t('visitors.direct') }} />
            <Shares title={t('visitors.sources')} rows={stats.sources} />
            <Shares title={t('visitors.regions')} rows={stats.regions} />
            <Shares title={t('visitors.devices')} rows={stats.devices}
              rename={{ pc: t('visitors.pc'), phone: t('visitors.phone'), tablet: t('visitors.tablet') }} />
            <Shares title={t('visitors.languages')} rows={stats.languages} />
            <Daily stats={stats} />
          </section>
        </>
      )}
    </div>
  );
}

/**
 * Посетители поимённо — пункт 63. Строка: приговор словом, браузер, когда, путь коротко и причины; по нажатию —
 * полная строка браузера, номер и где ушёл. Свежие первыми.
 */
function ListTab({ days, filter }: { days: number; filter: VisitorFilter }) {
  const { data: visitors, error } = useLoad(() => gameApi.visitors(days, filter), [days, filter]);
  const [open, setOpen] = useState<string | null>(null);
  return (
    <>
      <p className="mb-3 max-w-5xl text-ink-dim">{t('visitors.list.what')}</p>
      {error ? <ActionError className="mb-2" message={error} /> : null}
      {visitors === null && !error ? <p className="text-ink-dim">{t('requests.loading')}</p> : null}
      {visitors !== null && visitors.length === 0 ? <p className="text-ink-faint">{t('visitors.list.none')}</p> : null}
      {visitors && visitors.length > 0 ? (
        <table className="max-w-6xl text-left">
          <thead className="text-ink-dim">
            <tr>
              <th className="py-1 pr-4 font-normal">{t('visitors.list.verdict')}</th>
              <th className="py-1 pr-4 font-normal">{t('visitors.list.browser')}</th>
              <th className="py-1 pr-4 font-normal">{t('visitors.list.when')}</th>
              <th className="py-1 pr-4 font-normal">{t('visitors.list.path')}</th>
              <th className="py-1 pr-4 font-normal">{t('visitors.list.from')}</th>
              <th className="py-1 font-normal">{t('visitors.list.why')}</th>
            </tr>
          </thead>
          <tbody>
            {visitors.map((visitor) => (
              <VisitorRow key={visitor.visitor} visitor={visitor} open={open === visitor.visitor}
                onToggle={() => setOpen(open === visitor.visitor ? null : visitor.visitor)} />
            ))}
          </tbody>
        </table>
      ) : null}
    </>
  );
}

function VisitorRow({ visitor, open, onToggle }: { visitor: Visitor; open: boolean; onToggle: () => void }) {
  const path = [
    visitor.blogViews > 0 ? t('visitors.list.views', { n: visitor.blogViews, posts: visitor.posts.join(', ') }) : null,
    visitor.read ? t('visitors.list.read') : null,
    visitor.maxSeconds !== undefined ? seconds(visitor.maxSeconds) : null,
    visitor.played ? t('visitors.list.played') : null,
    visitor.entered ? t('visitors.list.entered') : null,
    visitor.maxTurn !== undefined ? t('visitors.list.turn', { n: visitor.maxTurn }) : null,
  ].filter(Boolean).join(' · ');
  const from = [visitor.referrer, visitor.source ? `utm ${visitor.source}` : null, visitor.timeZone, visitor.language,
    visitor.device ? t(`visitors.${visitor.device}` as Key) : null].filter(Boolean).join(' · ');
  return (
    <>
      <tr className="cursor-pointer border-b border-space-800 align-baseline hover:bg-space-950" onClick={onToggle}>
        <td className="py-1 pr-4">
          <span className={visitor.verdict === 'HUMAN' ? 'text-accent' : visitor.verdict === 'BOT' ? 'text-ink-faint' : 'text-ink'}>
            {t(`visitors.verdict.${visitor.verdict}` as Key)}
          </span>
        </td>
        <td className="py-1 pr-4 text-ink">{visitor.browser ?? t('visitors.list.noAgent')}</td>
        <td className="py-1 pr-4 whitespace-nowrap text-ink-dim">{when(visitor.lastSeen)}</td>
        <td className="py-1 pr-4 text-ink">{path || t('visitors.list.steps', { n: visitor.steps })}</td>
        <td className="py-1 pr-4 text-ink-dim">{from || '—'}</td>
        <td className="py-1 text-ink-dim">{visitor.reasons.map((reason) => t(`visitors.reason.${reason}` as Key)).join(', ')}</td>
      </tr>
      {open ? (
        <tr className="border-b border-space-800">
          <td colSpan={6} className="py-2 pl-2 text-ink-dim">
            <div className="break-all font-mono text-ink">{visitor.userAgent ?? t('visitors.list.noAgent')}</div>
            <div className="mt-1">
              {t('visitors.list.details', {
                id: visitor.visitor, first: when(visitor.firstSeen), steps: visitor.steps, last: visitor.lastStep ?? '—',
              })}
              {visitor.role ? ` · ${visitor.role}` : ''}
              {visitor.input ? ` · ${t('visitors.reason.input')}` : ''}
              {visitor.webdriver ? ` · ${t('visitors.reason.webdriver')}` : ''}
            </div>
          </td>
        </tr>
      ) : null}
    </>
  );
}

/** Список «признак — посетители»: первые десять, по убыванию. */
function Shares({ title, rows, rename = {} }: { title: string; rows: BlogShare[]; rename?: Record<string, string> }) {
  return (
    <div>
      <h3 className="mb-1 uppercase tracking-[0.2em] text-ink-dim">{title}</h3>
      {rows.length === 0 ? <p className="text-ink-faint">—</p> : (
        <table className="text-left">
          <tbody>
            {rows.slice(0, 10).map((row) => (
              <tr key={row.key} className="align-baseline">
                <td className="py-0.5 pr-3 text-right"><Figure accent="value">{row.visitors}</Figure></td>
                <td className="py-0.5 text-ink">{rename[row.key] ?? row.key}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

/** По дням — числами, а не графиком: при десятках посетителей график показывает шум. */
function Daily({ stats }: { stats: BlogStats }) {
  return (
    <div>
      <h3 className="mb-1 uppercase tracking-[0.2em] text-ink-dim">{t('visitors.daily')}</h3>
      <table className="text-left">
        <tbody>
          {stats.daily.slice(-14).reverse().map((row) => (
            <tr key={row.day} className="align-baseline">
              <td className="py-0.5 pr-3 text-ink-dim">{row.day}</td>
              <td className="py-0.5 pr-3 text-right"><Figure accent="value">{row.views}</Figure></td>
              <td className="py-0.5 text-ink-dim">{t('visitors.dayVisitors', { n: row.visitors })}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function when(iso: string): string {
  const date = new Date(iso);
  return `${date.toLocaleDateString()} ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`;
}

function seconds(value: number | undefined): string {
  if (value === undefined) {
    return '—';
  }
  return value < 60 ? t('visitors.sec', { n: value }) : t('visitors.min', { m: Math.floor(value / 60), s: value % 60 });
}
