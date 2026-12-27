import type { Account } from '../api/types';
import { readAccount } from './session';

/**
 * Ступени доступа — ролевая модель (25.10.2026, решение хозяина проекта). Здесь только ПОДСКАЗКА интерфейсу: что
 * погасить и что объяснить. Границу держит сервер (`AccessTier`, `AccessGuard`), и при расхождении прав он.
 */
export type AccessTier = 'FOUNDER' | 'CO_FOUNDER' | 'ALPHA_TESTER' | 'PLAYER' | 'NOVICE' | 'GUEST';

/** Галактики, открытые новичку, — те же, что `AccessTier.NOVICE_GALAXIES` на сервере. */
export const NOVICE_GALAXIES = ['SMALL', 'MEDIUM'];

/** Ступени «всё, кроме администрирования»: страницы прибора и свои наборы справочников. */
const EVERYTHING: AccessTier[] = ['FOUNDER', 'CO_FOUNDER', 'ALPHA_TESTER'];

export const currentTier = (): AccessTier | undefined => readAccount()?.account?.tier as AccessTier | undefined;

/**
 * Новичок ли за пультом. Ступень неизвестна (старый ответ сервера) — не новичок: гасить на догадке незачем, сервер
 * всё равно скажет. Гостя граница новичка не касается — его партию назначает сервер.
 */
export const isNovice = (): boolean => currentTier() === 'NOVICE';

/** Открыта ли галактика этого размера. */
export const galaxyAllowed = (code: string): boolean => !isNovice() || NOVICE_GALAXIES.includes(code);

/** Сохраняет ли запись проекты кораблей и порядки стройки в библиотеку. */
export const savesLibrary = (): boolean => !isNovice() && currentTier() !== 'GUEST';

/** Всё, кроме администрирования (администратор — отец-основатель по роли). */
export const hasEverything = (): boolean => {
  const tier = currentTier();
  return tier !== undefined && EVERYTHING.includes(tier);
};

/**
 * Ведёт ли запись хозяйство сервера — меню администратора: роль администратора или ступень отца-основателя
 * (25.10.2026, решение хозяина проекта: вся админка, кроме удаления). Как `AccountService.administers` на сервере.
 */
export const administers = (account: Account | null | undefined): boolean =>
  !!account && (account.role === 'ADMIN' || account.tier === 'FOUNDER');

/** Удалять (записи, партии, сохранения, связки баланса) — только роли администратора, не отцу-основателю. */
export const canDelete = (): boolean => readAccount()?.account?.role === 'ADMIN';
