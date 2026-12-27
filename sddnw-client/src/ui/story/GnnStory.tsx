import { t, useT, type Key } from '../../i18n';
import type { Story } from './storyEvents';

type GnnStoryData = Extract<Story, { kind: 'gnn' }>;

/** Переходы между заголовками — строки оригинала: «And elsewhere in the galaxy», «Also making headlines today»… */
const SEGUES: Key[] = ['story.gnn.segue.0', 'story.gnn.segue.1', 'story.gnn.segue.2'];

/**
 * Выпуск Галактических новостей — сцена MOO II (GNN, решение хозяина проекта 22.10.2026).
 *
 * Студия: ведущий за столом под знаком GNN, справа — экран студии с рейтингом империй (полоса — доля от
 * первого, цвет — флаг империи), внизу — эфир: заставка оригинала («You are tuned to GNN…») и заголовки,
 * сшитые его же переходами. Сцена ничего не решает — рассказывает, что творится в галактике, — поэтому
 * кнопка одна, как у прочих сюжетов. Снимка студии оригинала у проекта нет: она нарисована по описанию, и
 * ведущий — существо неопределённой расы, как и подобает галактической сети.
 */
export function GnnStory({ story }: { story: GnnStoryData }) {
  useT();
  return (
    <div className="relative flex min-h-0 flex-1 flex-col items-center justify-center gap-4 overflow-y-auto px-4 py-6">
      <div className="flex w-full max-w-5xl flex-col items-stretch gap-4 md:flex-row">
        <Studio />
        <section className="panel flex-1 border-2 border-space-600 bg-space-900/90" aria-label={t(`story.gnn.ranking.${story.axis}` as Key)}>
          <div className="panel-title">{t(`story.gnn.ranking.${story.axis}` as Key)}</div>
          <ol className="space-y-2">
            {story.ranking.map((place, index) => (
              <li key={place.name + index} className="grid grid-cols-[1.5rem_8rem_1fr] items-center gap-2 text-16">
                <span className="text-ink-dim">{index + 1}.</span>
                <span className="truncate" style={{ color: place.colour }}>{place.name}</span>
                <span className="h-3 bg-space-800" aria-hidden="true">
                  <span className="block h-3" style={{ width: `${Math.max(2, place.percent)}%`, background: place.colour }} />
                </span>
              </li>
            ))}
          </ol>
          <p className="mt-2 text-12 text-ink-dim">{t('story.gnn.rankingNote')}</p>
        </section>
      </div>
      <section className="panel w-full max-w-5xl">
        <p className="text-13 uppercase tracking-[0.25em] text-lamp">{t('story.gnn.title')}</p>
        <p className="mt-2 text-20 text-ink-bright">{t(`story.gnn.opening.${story.opening % 4}` as Key)}</p>
        {story.headlines.length === 0 ? (
          <p className="mt-3 text-16 text-ink-soft">{t('story.gnn.quiet')}</p>
        ) : (
          <ul className="mt-3 space-y-2">
            {story.headlines.map((headline, index) => (
              <li key={index} className="text-16 text-ink">
                {index > 0 ? <span className="text-ink-dim">{t(SEGUES[(index - 1) % SEGUES.length])} </span> : null}
                {headline}
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}

/** Студия GNN: знак сети, стол ведущего и сам ведущий. */
function Studio() {
  return (
    <svg viewBox="0 0 420 300" className="w-full max-w-md flex-none md:w-[26rem]" role="img" aria-label={t('story.gnn.studio')}>
      <defs>
        <linearGradient id="gnn-wall" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#0b1530" />
          <stop offset="1" stopColor="#16244a" />
        </linearGradient>
        <linearGradient id="gnn-desk" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#3a4a6e" />
          <stop offset="1" stopColor="#1b2540" />
        </linearGradient>
        <radialGradient id="gnn-head" cx="0.4" cy="0.35" r="0.7">
          <stop offset="0" stopColor="#b9d4a8" />
          <stop offset="1" stopColor="#5f8058" />
        </radialGradient>
      </defs>
      <rect width="420" height="300" fill="url(#gnn-wall)" />
      {/* Панели стены и свет студии. */}
      {[0, 1, 2, 3, 4, 5].map((index) => (
        <rect key={index} x={10 + index * 68} y="18" width="60" height="150" fill="#101d3d" stroke="#22345e" />
      ))}
      <ellipse cx="210" cy="20" rx="170" ry="10" fill="#fef3c7" opacity="0.08" />
      {/* Знак сети: кольцо с буквами. */}
      <g transform="translate(330 70)">
        <circle r="38" fill="#0b1530" stroke="#f59e0b" strokeWidth="4" />
        <ellipse rx="52" ry="14" fill="none" stroke="#fbbf24" strokeWidth="2" transform="rotate(-18)" />
        <text y="9" textAnchor="middle" fontSize="26" fontWeight="700" fill="#fde68a" fontFamily="sans-serif">GNN</text>
      </g>
      {/* Ведущий: большая голова, глаза-линзы, усики, костюм с галстуком. */}
      <g transform="translate(150 70)">
        <line x1="-18" y1="10" x2="-32" y2="-22" stroke="#9fbf8f" strokeWidth="3" />
        <line x1="18" y1="10" x2="32" y2="-22" stroke="#9fbf8f" strokeWidth="3" />
        <circle cx="-32" cy="-24" r="5" fill="#fbbf24" />
        <circle cx="32" cy="-24" r="5" fill="#fbbf24" />
        <ellipse cx="0" cy="40" rx="44" ry="50" fill="url(#gnn-head)" />
        <ellipse cx="-17" cy="34" rx="12" ry="9" fill="#0b1530" />
        <ellipse cx="17" cy="34" rx="12" ry="9" fill="#0b1530" />
        <circle cx="-14" cy="32" r="3" fill="#e0f2fe" />
        <circle cx="20" cy="32" r="3" fill="#e0f2fe" />
        <path d="M -14 66 Q 0 74 14 66" stroke="#2f4a2a" strokeWidth="3" fill="none" />
        <path d="M -60 150 Q -56 98 0 92 Q 56 98 60 150 Z" fill="#2a3352" />
        <path d="M -12 92 L 0 104 L 12 92 L 6 140 L -6 140 Z" fill="#f2f2f2" />
        <path d="M -4 100 L 4 100 L 6 130 L 0 138 L -6 130 Z" fill="#dc2626" />
      </g>
      {/* Стол ведущего с логотипом сети. */}
      <path d="M 40 210 L 260 210 L 280 290 L 20 290 Z" fill="url(#gnn-desk)" stroke="#53648c" />
      <rect x="40" y="200" width="220" height="12" fill="#53648c" />
      <text x="150" y="258" textAnchor="middle" fontSize="22" fontWeight="700" fill="#fbbf24" fontFamily="sans-serif" letterSpacing="6">GNN</text>
      {/* Бегущая строка внизу кадра. */}
      <rect x="0" y="282" width="420" height="18" fill="#7f1d1d" />
      <text x="8" y="295" fontSize="11" fill="#fde68a" fontFamily="sans-serif">GALACTIC NEWS NETWORK · LIVE</text>
    </svg>
  );
}
