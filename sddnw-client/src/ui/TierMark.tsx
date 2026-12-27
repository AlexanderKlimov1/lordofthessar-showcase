import { t, useT, type Key } from '../i18n';
import { useGameStore } from '../state/gameStore';

/**
 * Знак ступени доступа рядом с именем игрока — ролевая модель (25.10.2026, решение хозяина проекта: «иконки для
 * каждой роли в соответствии с её уровнем»).
 *
 * Знаки — одно семейство, и уровень читается ФОРМОЙ, а не только цветом (правило «цвет не единственный признак»):
 * гость — пустой кружок, новичок — одна нашивка, игрок — две, альфа-тестер — четырёхлучевая звезда, сооснователь —
 * венец контуром, отец-основатель — венец залитый, с камнем. Венец — из знака игры: сооснователю обещан «знак
 * основателя», и он тот же, только не залит. Название ступени — в подсказке и для чтеца экрана.
 */
const TIER_CLASS: Record<string, string> = {
  GUEST: 'text-ink-faint',
  NOVICE: 'text-ink-soft',
  PLAYER: 'text-ink',
  ALPHA_TESTER: 'text-accent',
  CO_FOUNDER: 'text-lamp',
  FOUNDER: 'text-lamp',
};

function Shape({ tier }: { tier: string }) {
  switch (tier) {
    case 'GUEST':
      return <circle cx="6" cy="6" r="3" fill="none" stroke="currentColor" strokeWidth="1.2" />;
    case 'NOVICE':
      return <path d="M2.5 7.5 L6 4 L9.5 7.5" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" />;
    case 'PLAYER':
      return (
        <path
          d="M2.5 6 L6 2.5 L9.5 6 M2.5 9.5 L6 6 L9.5 9.5"
          fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"
        />
      );
    case 'ALPHA_TESTER':
      return <path d="M6 0.8 L7.3 4.7 L11.2 6 L7.3 7.3 L6 11.2 L4.7 7.3 L0.8 6 L4.7 4.7 Z" fill="currentColor" />;
    case 'CO_FOUNDER':
      return (
        <path
          d="M1.5 9.5 L1 3.5 L3.8 5.8 L6 2 L8.2 5.8 L11 3.5 L10.5 9.5 Z"
          fill="none" stroke="currentColor" strokeWidth="1.2" strokeLinejoin="round"
        />
      );
    case 'FOUNDER':
      return (
        <>
          <path d="M1.5 9.5 L1 3.5 L3.8 5.8 L6 2 L8.2 5.8 L11 3.5 L10.5 9.5 Z" fill="currentColor" />
          <circle cx="6" cy="7.4" r="1.1" className="fill-space-950" />
        </>
      );
    default:
      return null;
  }
}

/** Знак по ступени; без ступени (ИИ, старый ответ сервера) — ничего. */
export function TierMark({ tier, className = '' }: { tier: string | undefined | null; className?: string }) {
  useT();
  if (!tier || !TIER_CLASS[tier]) {
    return null;
  }
  const label = t(`tier.name.${tier}` as Key);
  return (
    <span className={`ml-1 inline-flex align-baseline ${TIER_CLASS[tier]} ${className}`} title={label}>
      <svg viewBox="0 0 12 12" width="0.8em" height="0.8em" role="img" aria-label={label}>
        <Shape tier={tier} />
      </svg>
    </span>
  );
}

/** Знак ступени игрока партии по его месту — для экранов, где известен только playerId. */
export function PlayerTierMark({ playerId, className }: { playerId: string | undefined; className?: string }) {
  const tier = useGameStore((state) => state.players.find((player) => player.id === playerId)?.tier);
  return <TierMark tier={tier} className={className} />;
}

/** Ступени по порядку — от младшей к старшей, для справки «что значат знаки». */
export const TIERS_ASCENDING = ['GUEST', 'NOVICE', 'PLAYER', 'ALPHA_TESTER', 'CO_FOUNDER', 'FOUNDER'];
