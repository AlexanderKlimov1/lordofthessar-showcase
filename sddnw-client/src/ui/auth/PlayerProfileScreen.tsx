import { useEffect, useState } from 'react';

import { gameApi } from '../../api/client';
import type { AccountSummary, EntitlementRecord } from '../../api/types';
import { locale, t, useT, type Key } from '../../i18n';
import { useModalEscape } from '../useModalEscape';
import { TierMark } from '../TierMark';
import { GameHistoryScreen } from '../history/GameHistoryScreen';

/**
 * Профиль игрока для администратора и отца-основателя — клик по строке в «Учётных записях» (25.10.2026, решение
 * хозяина проекта). Только чтение: кто это, какая ступень и откуда она (история прав), и как он играет — та же
 * история партий, что игрок видит у себя в кабинете. Ступень меняется в самой таблице, а не здесь: одно место для
 * одного действия.
 */
export function PlayerProfileScreen({ account, onClose }: { account: AccountSummary; onClose: () => void }) {
  useT();
  useModalEscape(true, onClose);
  const [rights, setRights] = useState<EntitlementRecord[] | null>(null);

  useEffect(() => {
    gameApi.accountEntitlements(account.id).then(setRights).catch(() => setRights([]));
  }, [account.id]);

  const facts: { label: string; value: string }[] = [
    { label: t('requests.col.email'), value: account.email ?? account.login },
    { label: t('requests.col.role'), value: account.roleLabel },
    { label: t('requests.col.tier'), value: account.tierLabel ?? '—' },
    { label: t('requests.col.created'), value: when(account.createdAt) },
    { label: t('requests.col.confirmed'), value: account.confirmed ? t('requests.yes') : t('requests.pending') },
  ];

  return (
    <div className="fixed inset-0 z-[60] flex justify-center overflow-y-auto bg-space-950/95 px-4 py-6 text-14">
      <section className="panel my-auto w-full max-w-4xl">
        <div className="panel-title">
          {t('playerProfile.title')}: <span className="text-ink-bright">{account.name}</span>
          <TierMark tier={account.tier} />
        </div>

        <table className="mb-4">
          <tbody>
            {facts.map((fact) => (
              <tr key={fact.label}>
                <td className="py-0.5 pr-6 text-ink-dim">{fact.label}</td>
                <td className="py-0.5 text-ink">{fact.value}</td>
              </tr>
            ))}
          </tbody>
        </table>

        <div className="mb-1 text-ink-dim">{t('playerProfile.rights')}</div>
        {rights === null ? <p className="text-ink-faint">{t('requests.loading')}</p> : null}
        {rights !== null && rights.length === 0 ? <p className="text-ink-faint">{t('playerProfile.noRights')}</p> : null}
        {rights !== null && rights.length > 0 ? (
          <ul className="mb-4 space-y-0.5">
            {rights.map((right) => (
              <li key={right.id} className={right.active ? 'text-ink' : 'text-ink-faint'}>
                {t(`profile.entitlement.${right.kind}` as Key)}
                {' · '}
                {t('playerProfile.since', { date: when(right.startsAt) })}
                {right.endsAt ? ' · ' + t('playerProfile.until', { date: when(right.endsAt) }) : ''}
                {right.revokedAt ? ' · ' + t('playerProfile.revoked', { date: when(right.revokedAt) }) : ''}
                {right.note ? <span className="text-ink-dim"> · {right.note}</span> : null}
              </li>
            ))}
          </ul>
        ) : null}

        <div className="mb-1 text-ink-dim">{t('gameHistory.title')}</div>
        <GameHistoryScreen embedded accountId={account.id} onClose={onClose} />
      </section>
    </div>
  );
}

/** Дата по местным часам администратора. */
function when(moment: string): string {
  const date = new Date(moment);
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleDateString(locale() === 'ru' ? 'ru-RU' : 'en-GB');
}
