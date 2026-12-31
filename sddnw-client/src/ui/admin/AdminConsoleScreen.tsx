import { useEffect, useState } from 'react';
import { gameApi } from '../../api/client';
import type { LiveStats as LiveStatsData, RegistrationHealth } from '../../api/types';
import { locale, t, useT } from '../../i18n';
import type { MenuScreen } from '../../state/session';
import { Figure } from '../Figure';
import { OverlayFrame } from '../OverlayFrame';
import { useModalEscape } from '../useModalEscape';

/**
 * Пульт администратора (29.12.2026, макет хозяина «тихий пульт»): первый экран — игроковой
 * сцены, и всё, что видит только персонал, уходит из её панели за ТИХУЮ ССЫЛКУ у имени
 * («Пульт (N)» с числом ждущих). Прежде те же 13 строк жили двумя раскрывающимися группами
 * прямо в «Новой игре», и игроковое ядро — партии, обучение, сохранения — тонуло в
 * хозяйственном. Панель «Живая игра» остаётся на сцене (field-backlog, пункт 45): числа
 * живой игры — не только для пульта, а здесь лишь строка-сводка, чтобы пульт читался
 * целиком, не заставляя возвращаться.
 * <p>
 * Экран запоминается общим состоянием меню ({@code state/session.ts}) и переживает
 * перезагрузку, как прочие экраны. Пункты открывают те же экраны, что и раньше, — пульт
 * замещает группы, а не переучивает.
 */
export function AdminConsoleScreen({
  onClose,
  onOpen,
  onStartDemo,
  onTestGame,
  demoBusy,
  mailHealth,
  waitingAccounts,
  waitingProblems,
}: {
  onClose: () => void;
  /** Открыть прочий экран меню — пульт при этом закрывается сам, как и было из групп. */
  onOpen: (screen: MenuScreen) => void;
  /** Демонстрационный бой — запускает его сцена меню, у неё живут сцена и занятость. */
  onStartDemo: () => void;
  /** Тестовая партия — выбор расы из сцены меню (настройки назначает сервер). */
  onTestGame: () => void;
  demoBusy: boolean;
  /** Плашка почты, если письмо не ходит: пульт — её место, панель новой игры чиста. */
  mailHealth: RegistrationHealth | null;
  /** Сколько ждёт решения — числа у пунктов модерации. */
  waitingAccounts: number;
  waitingProblems: number;
}) {
  const [live, setLive] = useState<LiveStatsData | null>(null);
  useEffect(() => {
    let cancelled = false;
    gameApi
      .liveStats()
      .then((stats) => {
        if (!cancelled) {
          setLive(stats);
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, []);
  useModalEscape(true, onClose);
  useT();

  return (
    <OverlayFrame title={t('menu.console')} onClose={onClose} width="max-w-3xl">
      {mailHealth?.status === 'DOWN' ? (
        <div className="mb-3 border border-red-800 bg-red-950/40 px-3 py-2 text-12 text-danger" role="alert">
          <div className="font-semibold">
            <span aria-hidden className="mr-1">⚠</span>
            {t('menu.mailDown', { since: new Date(mailHealth.since).toLocaleString(locale()) })}
          </div>
          {mailHealth.reason ? <div className="mt-1 break-words text-ink-soft">{mailHealth.reason}</div> : null}
          <div className="mt-1 text-ink-soft">{t('menu.mailDown.fix')}</div>
        </div>
      ) : null}

      {/*
        Сводка живой игры строкой — панель с теми же числами остаётся на первом экране:
        пульт самодостаточен, но повторять список последних партий здесь незачем.
      */}
      {live ? (
        <p className="mb-3 text-13 text-ink-soft">
          {t('live.week')} <Figure accent="value">{live.weekGames}</Figure>
          {' · '}
          {t('live.online')} <Figure accent="value" tone={live.onlineNow >= live.publicThreshold ? 'good' : 'warn'}>
            {live.onlineNow}
          </Figure>
        </p>
      ) : null}

      <div className="grid gap-x-5 md:grid-cols-2">
        <ConsoleHeading>{t('menu.moderation')}</ConsoleHeading>
        <ConsoleButton onClick={() => onOpen('accounts')}>{t('menu.accounts')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('requests')} badge={waitingAccounts}>{t('menu.requests')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('problems')} badge={waitingProblems}>{t('menu.problems')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('visitors')}>{t('menu.visitors')}</ConsoleButton>

        <ConsoleHeading>{t('console.demo')}</ConsoleHeading>
        <ConsoleButton disabled={demoBusy} onClick={onStartDemo}>
          {demoBusy ? t('menu.demo.busy') : t('menu.demo')}
        </ConsoleButton>
        <ConsoleButton onClick={() => onOpen('milkyway')}>{t('menu.milkyway')}</ConsoleButton>
        {/* Сверка формул с оригиналом: тестовая партия задаётся выбором расы, отсюда вход. */}
        <ConsoleButton tip={t('menu.testGame.hint')} onClick={onTestGame}>{t('menu.testGame')}</ConsoleButton>

        <ConsoleHeading>{t('console.design')}</ConsoleHeading>
        <ConsoleButton onClick={() => onOpen('costs')}>{t('menu.costs')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('balance')}>{t('menu.balance')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('orionometer')}>{t('menu.orionometer')}</ConsoleButton>
        <ConsoleButton onClick={() => onOpen('soundlab')}>{t('menu.soundlab')}</ConsoleButton>
      </div>
    </OverlayFrame>
  );
}

/** Оправа пункта пульта — та же, что у пунктов главного меню: одна семья кнопок. */
const CONSOLE_BUTTON_CLASS = 'flex w-full items-center justify-between gap-3 border border-space-600 '
  + 'bg-space-950/60 px-4 py-2 text-left text-15 transition-colors hover:border-accent hover:text-accent '
  + 'disabled:cursor-not-allowed disabled:text-ink-off';

function ConsoleButton({ children, onClick, tip, badge, disabled }: {
  children: React.ReactNode;
  onClick: () => void;
  tip?: string;
  /** Сколько ждёт решения — число справа. */
  badge?: number;
  disabled?: boolean;
}) {
  return (
    <button type="button" title={tip} disabled={disabled} className={CONSOLE_BUTTON_CLASS} onClick={onClick}>
      {children}
      {badge ? <Figure accent="note" tone="warn">{badge}</Figure> : null}
    </button>
  );
}

/** Подраздел пульта — подпись на всю ширину сетки, а не пункт. */
function ConsoleHeading({ children }: { children: React.ReactNode }) {
  return (
    <div className="pt-2 text-11 uppercase tracking-[0.25em] text-ink-faint md:col-span-2">
      {children}
    </div>
  );
}
