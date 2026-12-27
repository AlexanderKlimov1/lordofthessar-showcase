import { useEffect, useState } from 'react';

import { gameApi, GameApiError } from '../../api/client';
import type { AccountSummary, TierSeats } from '../../api/types';
import { SIDE_PANEL_EDGE_HEIGHT } from '../layout';
import { useModalEscape } from '../useModalEscape';
import { locale, t, tf, useT, type Key } from '../../i18n';
import { Figure } from '../Figure';
import { figureLabelClass } from '../accent';
import { ActionError } from '../feedback/ActionError';
import { canDelete } from '../../state/access';
import { TierMark } from '../TierMark';
import { PlayerProfileScreen } from './PlayerProfileScreen';

/**
 * Запросы на регистрацию — п. 3.1: страница администратора.
 *
 * <b>Зачем она есть.</b> Обычно игрок подтверждает почту сам, ссылкой из письма, и может
 * выслать письмо заново. Но письма может не быть вовсе: почтовый сервер не настроен, адрес
 * закрыт, письмо съел спам-фильтр. Тогда игрок остаётся с занятой почтой и закрытым
 * входом, и открыть запись может только тот, кто отвечает за сервер. Подтверждение отсюда
 * равносильно переходу по ссылке и гасит саму ссылку: подтверждать второй раз нечего.
 *
 * Страница, а не окошко: это про сервер, а не про партию, и открывается она из главного
 * меню — рядом с остальным, что смотрят до игры. Внутри партии ей делать нечего.
 *
 * Наверху — сами запросы, ради которых страница и заведена; ниже, отдельным списком, все
 * записи сервера: администратору нужно видеть и то, что уже открыто, иначе «этой почты
 * здесь нет» и «эта почта уже вошла» неразличимы.
 */
export function RegistrationRequestsScreen({ onClose, mode = 'requests' }: {
  onClose: () => void;
  /**
   * Модерация (07.10.2026, решение хозяина проекта): «Учётные записи» — поиск по всем
   * записям сервера, «Заявки» — только регистрации, ждущие ручного подтверждения.
   */
  mode?: 'search' | 'requests';
}) {
  const [query, setQuery] = useState('');
  const [accounts, setAccounts] = useState<AccountSummary[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  /**
   * Запись, у которой удаление уже взведено: второе нажатие сотрёт её. Возврата нет,
   * поэтому в два нажатия — так же, как удаление сохранений.
   */
  const [confirming, setConfirming] = useState<string | null>(null);

  /** Чей профиль открыт — клик по строке записи (25.10.2026). */
  const [profile, setProfile] = useState<AccountSummary | null>(null);

  /** Места ступеней (ролевая модель, 25.10.2026): у выбора ступени видно, сколько занято. */
  const [seats, setSeats] = useState<TierSeats[]>([]);

  useModalEscape(true, onClose);
  useT();

  useEffect(() => {
    gameApi.tierSeats().then(setSeats).catch(() => setSeats([]));
  }, []);

  useEffect(() => {
    let cancelled = false;
    gameApi
      .listAccounts()
      .then((loaded) => {
        if (!cancelled) {
          setAccounts(loaded);
        }
      })
      .catch((failure: unknown) => {
        if (!cancelled) {
          setAccounts([]);
          setError(failure instanceof GameApiError ? failure.message : t('requests.listFailed'));
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const confirm = (account: AccountSummary) => {
    setBusy(true);
    setError(null);
    setNotice(null);
    gameApi
      .confirmAccountByAdmin(account.id)
      .then((updated) => {
        setAccounts((current) =>
          (current ?? []).map((entry) => (entry.id === updated.id ? updated : entry)),
        );
        setNotice(t('requests.confirmed', { name: updated.name, login: updated.login }));
      })
      .catch((failure: unknown) =>
        setError(failure instanceof GameApiError ? failure.message : t('requests.confirmFailed')),
      )
      .finally(() => setBusy(false));
  };

  /**
   * Удаление записи — п. 3.1: первое нажатие взводит строку, второе стирает.
   *
   * Своя запись сервером не удаляется вовсе (администратор, удаливший себя, запирает
   * сервер), поэтому отказ показывается как есть — придумывать для него отдельную
   * проверку на клиенте значило бы завести второе место, где живёт то же правило.
   */
  const remove = (account: AccountSummary) => {
    if (confirming !== account.id) {
      setConfirming(account.id);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    gameApi
      .deleteAccountByAdmin(account.id)
      .then(() => {
        setAccounts((current) => (current ?? []).filter((entry) => entry.id !== account.id));
        setNotice(t('requests.deleted', { name: account.name, login: account.login }));
      })
      .catch((failure: unknown) =>
        setError(failure instanceof GameApiError ? failure.message : t('requests.deleteFailed')),
      )
      .finally(() => {
        setBusy(false);
        setConfirming(null);
      });
  };

  /** Модератор — да или нет (08.10.2026): переключается одним нажатием, как и снимается. */
  const changeRole = (account: AccountSummary) => {
    setBusy(true);
    setError(null);
    setNotice(null);
    gameApi
      .changeAccountRole(account.id, account.role === 'MODERATOR' ? 'PLAYER' : 'MODERATOR')
      .then((updated) => {
        setAccounts((current) => (current ?? []).map((entry) => (entry.id === updated.id ? updated : entry)));
        setNotice(t('accounts.role.changed', { name: updated.name, role: updated.roleLabel }));
      })
      .catch((failure: unknown) =>
        setError(failure instanceof GameApiError ? failure.message : t('accounts.role.failed')),
      )
      .finally(() => setBusy(false));
  };

  /**
   * Ступень доступа (ролевая модель, 25.10.2026): назначается руками, выбором из списка. Сервер отзывает прежнюю
   * ступень и держит места — сто сооснователей, десять альфа-тестеров.
   */
  const changeTier = (account: AccountSummary, tier: string) => {
    setBusy(true);
    setError(null);
    setNotice(null);
    gameApi
      .changeAccountTier(account.id, tier)
      .then((updated) => {
        setAccounts((current) => (current ?? []).map((entry) => (entry.id === updated.id ? updated : entry)));
        setNotice(t('accounts.tier.changed', { name: updated.name, tier: updated.tierLabel ?? tier }));
        return gameApi.tierSeats().then(setSeats);
      })
      .catch((failure: unknown) =>
        setError(failure instanceof GameApiError ? failure.message : t('accounts.tier.failed')),
      )
      .finally(() => setBusy(false));
  };

  const tierOption = (tier: string): string => {
    const name = tier === 'NOVICE' ? t('accounts.tier.novice') : t(`profile.entitlement.${tier}` as Key);
    const row = seats.find((one) => one.tier === tier);
    return row?.seats ? `${name} (${t('accounts.tier.seats', { taken: row.taken, seats: row.seats })})` : name;
  };

  const waiting = (accounts ?? []).filter((account) => !account.confirmed);
  const needle = query.trim().toLowerCase();
  const found = (accounts ?? []).filter((account) => needle === ''
    || [account.name, account.login, account.email ?? '', account.roleLabel]
      .some((value) => value.toLowerCase().includes(needle)));

  return (
    <div className="fixed inset-0 z-50 flex flex-col bg-space-900 text-xs">
      <header
        style={{ height: SIDE_PANEL_EDGE_HEIGHT }}
        className="relative flex flex-none items-center justify-center border-b border-space-700 px-3"
      >
        <span className="absolute left-3 uppercase tracking-[0.2em] text-ink-dim">
          {t('requests.admin')}
        </span>
        <span className="border border-space-600 bg-space-950 px-6 py-0.5 uppercase tracking-[0.3em] text-accent">
          {t(mode === 'search' ? 'accounts.search.title' : 'requests.title')}
        </span>
      </header>

      <div className="min-h-0 flex-1 overflow-auto px-4 py-3">
        {mode === 'requests' ? (
          <p className="mb-3 max-w-4xl leading-relaxed text-ink-dim">
            {t('requests.intro')}
          </p>
        ) : (
          <input
            type="search"
            autoFocus
            className="field mb-3 w-full max-w-md"
            placeholder={t('accounts.search.placeholder')}
            value={query}
            onChange={(event) => setQuery(event.target.value)}
          />
        )}

        {accounts === null ? <p className="text-ink-dim">{t('requests.loading')}</p> : null}
        {error ? <ActionError className="mb-2" message={error} /> : null}
        {notice ? <p className="mb-2 text-accent">{notice}</p> : null}

        {accounts !== null && mode === 'requests' ? (
          <section className="mb-6">
            <div className={`panel-title mb-2 ${figureLabelClass('note')}`}>
              {t('requests.waiting')}
              {waiting.length > 0 ? (
                <Figure accent="note" tone="warn" className="ml-2">{waiting.length}</Figure>
              ) : null}
            </div>

            {waiting.length === 0 ? (
              <p className="text-ink-faint">
                {t('requests.none')}
              </p>
            ) : (
              <table className="w-full max-w-4xl">
                <thead>
                  <tr className="text-left text-ink-faint">
                    <th className="pb-2 font-normal">{t('requests.col.name')}</th>
                    <th className="pb-2 font-normal">{t('requests.col.email')}</th>
                    <th className="pb-2 font-normal">{t('requests.col.applied')}</th>
                    <th className="pb-2 font-normal" />
                  </tr>
                </thead>
                <tbody>
                  {waiting.map((account) => (
                    <tr key={account.id} className="border-t border-space-700 text-ink hover:bg-space-800">
                      <td className="py-1">{account.name}</td>
                      <td className="py-1 text-ink-dim">{account.email ?? account.login}</td>
                      <td className="py-1 text-ink-dim">{applied(account.createdAt)}</td>
                      <td className="py-1 text-right">
                        <span className="flex justify-end gap-3">
                          <button
                            type="button"
                            disabled={busy}
                            className="link disabled:opacity-40"
                            onClick={() => confirm(account)}
                          >
                            {t('requests.confirm')}
                          </button>
                          {/*
                            Отказ по заявке — то же удаление записи: подтверждать брошенную
                            регистрацию незачем, а висеть в очереди она будет вечно. Удаление — только
                            роли администратора, не отцу-основателю (25.10.2026).
                          */}
                          {canDelete() ? <button
                            type="button"
                            disabled={busy}
                            className={
                              'link disabled:opacity-40 ' +
                              (confirming === account.id ? 'text-danger' : '')
                            }
                            onClick={() => remove(account)}
                          >
                            {confirming === account.id ? t('load.delete.confirm') : t('load.delete')}
                          </button> : null}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        ) : null}

        {accounts !== null && mode === 'search' && found.length === 0 ? (
          <p className="text-ink-faint">{t('accounts.search.none')}</p>
        ) : null}
        {accounts !== null && mode === 'search' && found.length > 0 ? (
          <section>
            <div className="panel-title mb-2">
              {t('requests.all')}<span className="ml-2 text-ink-faint">{found.length}</span>
            </div>
            <table className="w-full max-w-4xl">
              <thead>
                <tr className="text-left text-ink-faint">
                  <th className="pb-2 font-normal">{t('requests.col.name')}</th>
                  <th className="pb-2 font-normal">{t('requests.col.email')}</th>
                  <th className="pb-2 font-normal">{t('requests.col.role')}</th>
                  <th className="pb-2 font-normal">{t('requests.col.tier')}</th>
                  <th className="pb-2 font-normal">{t('requests.col.created')}</th>
                  <th className="pb-2 font-normal">{t('requests.col.confirmed')}</th>
                  <th className="pb-2 font-normal" />
                </tr>
              </thead>
              <tbody>
                {found.map((account) => (
                  <tr
                    key={account.id}
                    className="cursor-pointer border-t border-space-700 text-ink hover:bg-space-800"
                    title={t('playerProfile.open')}
                    onClick={(event) => {
                      // Клик по выбору ступени и по кнопкам — их действие, а не переход в профиль.
                      if (!(event.target as HTMLElement).closest('button, select, a, input')) {
                        setProfile(account);
                      }
                    }}
                  >
                    <td className="py-1">
                      <button type="button" className="link text-left" onClick={() => setProfile(account)}>
                        {account.name}
                      </button>
                      <TierMark tier={account.tier} />
                    </td>
                    <td className="py-1 text-ink-dim">{account.email ?? account.login}</td>
                    <td className="py-1 text-ink-dim">
                      {account.roleLabel}
                      {/* Модератор (08.10.2026): назначает и снимает администратор, только у игроков. */}
                      {account.role === 'PLAYER' || account.role === 'MODERATOR' ? (
                        <button
                          type="button"
                          disabled={busy}
                          className="link ml-2 disabled:opacity-40"
                          onClick={() => changeRole(account)}
                        >
                          {t(account.role === 'MODERATOR' ? 'accounts.role.unmake' : 'accounts.role.make')}
                        </button>
                      ) : null}
                    </td>
                    <td className="py-1 text-ink-dim">
                      {/* Гостю и администратору ступень не назначают: гостя сперва регистрируют, администратор —
                          отец-основатель по роли. */}
                      {account.role === 'GUEST' || account.role === 'ADMIN' ? (
                        account.tierLabel ?? '—'
                      ) : (
                        <select
                          className="field py-0"
                          disabled={busy}
                          value={account.tier ?? 'NOVICE'}
                          aria-label={t('requests.col.tier')}
                          onChange={(event) => changeTier(account, event.target.value)}
                        >
                          {TIERS.map((tier) => (
                            <option key={tier} value={tier}>{tierOption(tier)}</option>
                          ))}
                        </select>
                      )}
                    </td>
                    <td className="py-1 text-ink-dim">{applied(account.createdAt)}</td>
                    <td className={`py-1 ${account.confirmed ? 'text-ink-dim' : 'text-warn'}`}>
                      {account.confirmed ? t('requests.yes') : t('requests.pending')}
                    </td>
                    <td className="py-1 text-right">
                      {/* Администратора не удаляет никто (миграция 152): кнопки у его строки нет. */}
                      {account.role === 'ADMIN' || !canDelete() ? null : (
                        <button
                          type="button"
                          disabled={busy}
                          className={
                            'link disabled:opacity-40 ' +
                            (confirming === account.id ? 'text-danger' : '')
                          }
                          onClick={() => remove(account)}
                        >
                          {confirming === account.id ? t('load.delete.confirm') : t('load.delete')}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        ) : null}
      </div>

      {profile ? <PlayerProfileScreen account={profile} onClose={() => setProfile(null)} /> : null}

      <footer
        style={{ height: SIDE_PANEL_EDGE_HEIGHT }}
        className="flex flex-none items-center justify-between border-t border-space-600 bg-space-800 px-3 uppercase tracking-[0.2em] text-ink"
      >
        <button type="button" className="link" onClick={onClose}>
          {t('requests.back')}
        </button>
        <span className={`normal-case tracking-normal ${figureLabelClass('value')}`}>
          {tf('requests.waitingCount', { n: <Figure accent="value">{waiting.length}</Figure> })}
        </span>
      </footer>
    </div>
  );
}

/** Ступени, которые назначает администратор, — от старшей к младшей, как `AccessTier` на сервере. */
const TIERS = ['FOUNDER', 'CO_FOUNDER', 'ALPHA_TESTER', 'PLAYER', 'NOVICE'];

/**
 * Когда подана заявка. Дата и время местные: администратор смотрит на свои часы, а
 * сервер отдаёт отметку со смещением.
 */
function applied(createdAt: string): string {
  const moment = new Date(createdAt);
  return Number.isNaN(moment.getTime()) ? '—' : moment.toLocaleString(locale() === 'ru' ? 'ru-RU' : 'en-GB');
}
