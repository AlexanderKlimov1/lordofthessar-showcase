import { useEffect, useMemo, useRef, useState } from 'react';
import { useT, tf } from '../../i18n';
import { gameApi, GameApiError } from '../../api/client';
import type { SocialMessage, SocialPlayer, SocialTab } from '../../api/types';
import { Figure } from '../Figure';
import { figureLabelClass } from '../accent';
import { SOCIAL_TABS, isGuest, lastSeenKinds } from './socialRules';
import { SocialDirectDialog } from './SocialDirectDialog';

/**
 * Соцблок входной сцены (22.12.2026, требование хозяина проекта): список игроков с
 * онлайн-статусами, друзья, мьют и чат — слева от космонавта, чтобы каждый онлайн видел
 * каждого онлайн ещё до партии.
 *
 * <b>Один пульс на всё.</b> Панель спрашивает состояние раз в несколько секунд одним
 * запросом — список выбранной вкладки и новые сообщения; сам вопрос и есть «действие»
 * онлайн-окна: закрытая страница перестаёт спрашивать, и через три минуты игрок честно
 * уходит в офлайн (SocialRules на сервере).
 *
 * <b>Вкладки.</b> «Друзья» — по умолчанию. «Все» — друзья сверху независимо от онлайна,
 * прочие — только пока онлайн. «Игроки онлайн» — все в сети, друзья сверху, но только
 * пока сами онлайн. Сортировку делает сервер — она одна на всех.
 *
 * <b>Чат</b> под списком: реплики замьюченных не приходят вовсе («не получать от него
 * сообщения»), реплики друзей подсвечены. Отправленное встаёт в ленту сразу — ответ
 * сервера уже несёт реплику.
 */
export function SocialPanel() {
  const { t } = useT();
  const [tab, setTab] = useState<SocialTab>('FRIENDS');
  const [players, setPlayers] = useState<SocialPlayer[]>([]);
  const [messages, setMessages] = useState<SocialMessage[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  // Личная переписка (22.12.2026): правый щелчок по строке открывает диалог.
  const [dmPlayer, setDmPlayer] = useState<SocialPlayer | null>(null);
  const lastId = useRef<number | null>(null);
  const feed = useRef<HTMLDivElement | null>(null);

  const refresh = async () => {
    try {
      const state = await gameApi.socialState(tab, lastId.current ?? undefined);
      setError(null);
      setPlayers(state.players);
      setNow(Date.now());
      if (lastId.current === null) {
        setMessages(state.messages);
      } else {
        setMessages((current) => [...current, ...state.messages]);
      }
      if (state.messages.length > 0) {
        lastId.current = state.messages[state.messages.length - 1].id;
      } else if (lastId.current === null && state.messages.length === 0) {
        lastId.current = 0;
      }
    } catch (cause: unknown) {
      // Ошибка не рушит панель: следующий пульс через несколько секунд попробует снова.
      if (cause instanceof GameApiError) {
        setError(cause.message);
      }
    }
  };

  // Пульс панели: пока меню открыто, экран живой. Таб меняет список — сброс сообщений
  // не нужен: чат общий для вкладок.
  useEffect(() => {
    void refresh();
    const timer = window.setInterval(() => void refresh(), 5000);
    return () => window.clearInterval(timer);
  }, [tab]);

  // Лента читается снизу вверх: новое — прийти и показаться.
  useEffect(() => {
    if (feed.current) {
      feed.current.scrollTop = feed.current.scrollHeight;
    }
  }, [messages]);

  const send = async () => {
    const text = draft.trim();
    if (!text || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const sent = await gameApi.socialChat(text);
      setDraft('');
      setMessages((current) => [...current, sent]);
      lastId.current = sent.id;
    } catch (cause: unknown) {
      setError(cause instanceof GameApiError ? cause.message : t('social.failed'));
    } finally {
      setBusy(false);
    }
  };

  const toggleFriend = async (player: SocialPlayer) => {
    setBusy(true);
    setError(null);
    try {
      await gameApi.socialFriend(player.id, !player.friend);
      await refresh();
    } catch (cause: unknown) {
      setError(cause instanceof GameApiError ? cause.message : t('social.failed'));
    } finally {
      setBusy(false);
    }
  };

  const toggleMute = async (player: SocialPlayer) => {
    setBusy(true);
    setError(null);
    try {
      await gameApi.socialMute(player.id, !player.muted);
      // Мьют убирает из ленты уже полученные реплики нового молчальника: их не должны
      // приносить ни после, ни до — сообщения экран тоже покажет честно.
      if (!player.muted) {
        setMessages((current) => current.filter((one) => one.authorId !== player.id));
      }
      await refresh();
    } catch (cause: unknown) {
      setError(cause instanceof GameApiError ? cause.message : t('social.failed'));
    } finally {
      setBusy(false);
    }
  };

  const onlineCount = useMemo(
    () => players.filter((player) => player.online).length,
    [players],
  );

  return (
    <div className="flex w-full min-w-0 flex-col gap-2 lg:h-[calc(100vh-8rem)] lg:w-[19rem] lg:flex-none">
      {/* Вкладки списка: «Друзья» по умолчанию — требование хозяина проекта. */}
      <div className="flex items-baseline gap-3">
        {SOCIAL_TABS.map(({ code, labelKey }) => (
          <button
            key={code}
            type="button"
            disabled={busy}
            className={'link text-12 uppercase tracking-[0.2em] '
              + (tab === code ? 'text-accent' : 'text-ink-dim')}
            onClick={() => setTab(code)}
          >
            {t(labelKey)}
          </button>
        ))}
      </div>

      {error ? (
        <p className="text-12 text-danger">{error}</p>
      ) : null}

      {/* Список игроков: прокрутка на месте, панель не растягивает меню. */}
      <ol className="min-h-0 flex-1 space-y-1 overflow-y-auto pr-1 text-13">
        {players.map((player) => (
          <li key={player.id}
              className="flex items-baseline gap-2"
              /*
                Правый щелчок открывает личную переписку (22.12.2026, требование хозяина):
                работает у всякой строки — и онлайн, и офлайн, — ведь ответить можно и
                тому, кто зайдёт вечером. Собственное меню браузера при этом гасится.
              */
              onContextMenu={(event) => {
                event.preventDefault();
                setDmPlayer(player);
              }}
              title={t('social.row.title')}>
            {/* Онлайн — точка себе в цвет: состояние видно без чтения подписи. */}
            <span
              className={'shrink-0 text-10 leading-tight '
                + (player.online ? 'text-good' : 'text-ink-off')}
              title={player.online ? t('social.online') : undefined}
            >
              ●
            </span>
            <span className={'min-w-0 flex-1 break-words leading-tight ' + (player.friend ? 'text-lamp' : 'text-ink')}>
              {isGuest(player.role)
                ? tf('account.guest.name', { n: <Figure accent="value">{player.name}</Figure> })
                : player.name}
            </span>
            {/* Давность: «5 минут назад»; у онлайн-игрока вместо неё пусто — точка уже сказала. */}
            {!player.online ? (
              <span className="shrink-0 text-10 leading-tight text-ink-faint">
                <LastSeen player={player} now={now} />
              </span>
            ) : null}
            <button
              type="button"
              className="link shrink-0 text-10 leading-tight"
              disabled={busy}
              title={player.friend ? t('social.friend.remove') : t('social.friend.add')}
              onClick={() => void toggleFriend(player)}
            >
              {player.friend ? '−' : '+'}
            </button>
            <button
              type="button"
              className={'link shrink-0 text-10 leading-tight ' + (player.muted ? 'text-warn' : '')}
              disabled={busy}
              title={player.muted ? t('social.mute.remove') : t('social.mute.add')}
              onClick={() => void toggleMute(player)}
            >
              {player.muted ? '🔇' : '🔕'}
            </button>
          </li>
        ))}
        {players.length === 0 ? (
          <li className={`text-12 ${figureLabelClass('note')}`}>{t(`social.empty.${tab}`)}</li>
        ) : null}
      </ol>

      <p className="text-10 text-ink-faint">
        {tf('social.onlineCount', { n: <Figure accent="note">{onlineCount}</Figure> })}
      </p>

      {/* Чат: лента снизу вверх, поле ввода под ней. Заголовок «Общий» отличает ленту
          от личных переписок — у тех заголовок с именем собеседника. */}
      <div className="text-10 uppercase tracking-[0.2em] text-ink-dim">
        {t('social.chat.general')}
      </div>
      <div
        ref={feed}
        className="panel min-h-[6rem] flex-1 basis-24 overflow-y-auto px-2 py-1 text-12 leading-tight"
      >
        {messages.map((message) => (
          <p key={message.id} className={message.fromFriend ? 'text-lamp' : 'text-ink-soft'}>
            <span className="text-ink-faint">
              {isGuest(message.authorRole)
                ? t('account.guest.name', { n: message.authorName })
                : message.authorName}
              {': '}
            </span>
            {message.text}
          </p>
        ))}
        {messages.length === 0 ? (
          <p className={`text-12 ${figureLabelClass('note')}`}>{t('social.chat.empty')}</p>
        ) : null}
      </div>

      <div className="flex items-baseline gap-2">
        <input
          value={draft}
          maxLength={300}
          disabled={busy}
          placeholder={t('social.chat.placeholder')}
          className="min-w-0 flex-1 border-b border-space-600 bg-transparent pb-0.5 text-13 text-ink outline-none focus:border-accent"
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === 'Enter') {
              event.preventDefault();
              void send();
            }
          }}
        />
        <button type="button" className="link text-12 text-accent" disabled={busy || !draft.trim()}
                onClick={() => void send()}>
          {t('social.chat.send')}
        </button>
      </div>

      {dmPlayer ? (
        <SocialDirectDialog peer={dmPlayer} onClose={() => setDmPlayer(null)} />
      ) : null}
    </div>
  );
}

/** «N минут назад» / «N ч» / «N дн» / «больше недели» — словами читателя (22.12.2026). */
function LastSeen({ player, now }: { player: SocialPlayer; now: number }) {
  const { t } = useT();
  const { kind, n } = lastSeenKinds(player, now);
  if (kind === 'MINUTES') {
    return <>{tf('social.seen.minutes', { n: <Figure accent="note">{n}</Figure> })}</>;
  }
  if (kind === 'HOURS') {
    return <>{tf('social.seen.hours', { n: <Figure accent="note">{n}</Figure> })}</>;
  }
  if (kind === 'DAYS') {
    return <>{tf('social.seen.days', { n: <Figure accent="note">{n}</Figure> })}</>;
  }
  if (kind === 'NEVER') {
    return <>{t('social.seen.never')}</>;
  }
  return <>{t('social.seen.overWeek')}</>;
}
