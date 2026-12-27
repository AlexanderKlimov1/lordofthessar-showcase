import { useState } from 'react';

import { readAccount, restoreAccount } from '../../state/session';
import { AuthScreen } from '../auth/AuthScreen';
import { IssuesPage } from './IssuesPage';
import { t, useT } from '../../i18n';

/** Открыт ли трекер: адрес `/issues` или `/issues/42` (сервер отдаёт по нему ту же сборку, `ClientPageController`). */
export const isIssuesPath = (): boolean => /^\/issues(\/\d+)?\/?$/.test(window.location.pathname);

/**
 * Трекер задач вместо игры — по адресу `/issues` (25.10.2026). Сначала вход, как и в игру: смотрят и заводят задачи
 * только зарегистрированные. Гостю — короткое объяснение и дорога в игру.
 */
export function IssuesApp() {
  useT();
  const [session, setSession] = useState(() => restoreAccount());
  if (!session) {
    return <AuthScreen onAuthorized={() => setSession(readAccount())} />;
  }
  if (session.account.role === 'GUEST') {
    return (
      <div className="fixed inset-0 flex items-center justify-center bg-space-950 p-4 text-ink">
        <section className="panel max-w-md">
          <p className="mb-3">{t('issues.guest')}</p>
          <a className="link" href="/">{t('issues.toGame')}</a>
        </section>
      </div>
    );
  }
  return <IssuesPage />;
}
