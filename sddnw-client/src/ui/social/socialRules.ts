/**
 * Давность онлайна соцблока (22.12.2026, слово хозяина проекта): «до 1 часа в минутах,
 * до 12 часов в часах, до 7 дней в днях, если больше — „больше недели“».
 *
 * Функция возвращает ВИД и ЧИСЛО, а не готовую строку: надпись собирает экран на языке
 * читателя (`tf`), и тесты проверяют счёт, а не переводы. Онлайн здесь не разбирается —
 * строку онлайн-игрока рисуют самой точкой статуса.
 */
import type { SocialPlayer, SocialTab } from '../../api/types';

export type LastSeenKind = 'MINUTES' | 'HOURS' | 'DAYS' | 'OVER_WEEK' | 'NEVER';

export function lastSeenKinds(
  player: Pick<SocialPlayer, 'lastSeen'>,
  now: number,
): { kind: LastSeenKind; n: number } {
  if (!player.lastSeen) {
    return { kind: 'NEVER', n: 0 };
  }
  const minutes = Math.max(0, Math.floor((now - Date.parse(player.lastSeen)) / 60_000));
  if (minutes < 60) {
    return { kind: 'MINUTES', n: Math.max(1, minutes) };
  }
  const hours = Math.floor(minutes / 60);
  if (hours < 12) {
    return { kind: 'HOURS', n: hours };
  }
  const days = Math.floor(hours / 24);
  if (days < 7) {
    return { kind: 'DAYS', n: days };
  }
  return { kind: 'OVER_WEEK', n: 0 };
}

/** Гость — подпись «Гость 4821»: имя гостя — номер, и «Гость» говорит роль записи. */
export const isGuest = (role: string): boolean => role === 'GUEST';

/** «Был(а) онлайн» строкой: онлайн-точка рисуется отдельно, это подпись статуса. */
export function lastSeenText(
  player: Pick<SocialPlayer, 'lastSeen'>,
  now: number,
  say: (kind: LastSeenKind, n: number) => string,
): string {
  const { kind, n } = lastSeenKinds(player, now);
  return say(kind, n);
}

/** Имена вкладок соцблока — по требованиям хозяина проекта (22.12.2026). */
export const SOCIAL_TABS: { code: SocialTab; labelKey: 'social.tab.friends' | 'social.tab.all' | 'social.tab.online' }[] = [
  { code: 'FRIENDS', labelKey: 'social.tab.friends' },
  { code: 'ALL', labelKey: 'social.tab.all' },
  { code: 'ONLINE', labelKey: 'social.tab.online' },
];
