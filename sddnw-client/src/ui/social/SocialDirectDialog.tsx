import { useEffect, useRef, useState } from 'react';
import { useT } from '../../i18n';
import { gameApi, GameApiError } from '../../api/client';
import type { DirectMessage, SocialPlayer } from '../../api/types';
import { isGuest } from './socialRules';

/**
 * Личная переписка с игроком (22.12.2026, требование хозяина): правый щелчок по строке
 * списка соцблока открывает этот диалог. История живёт год — вернувшийся через месяц
 * видит, о чём говорили; диалог тянет своим пульсом раз в пять секунд, как и панель.
 * <p>
 * Мьют действует и здесь: реплики замьюченного собеседника не приходят; свои при этом
 * видны по-прежнему — молчание не прячет от человека его же слова.
 */
export function SocialDirectDialog({ peer, onClose }: { peer: SocialPlayer; onClose: () => void }) {
  const { t } = useT();
  const [messages, setMessages] = useState<DirectMessage[]>([]);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const lastId = useRef<number | null>(null);
  const feed = useRef<HTMLDivElement | null>(null);

  const name = isGuest(peer.role)
    ? t('account.guest.name', { n: peer.name })
    : peer.name;

  const pull = async () => {
    try {
      const fresh = await gameApi.socialDirect(peer.id, lastId.current ?? undefined);
      setError(null);
      if (lastId.current === null) {
        // Первый приход — хвост истории: лента читается снизу вверх, старое сверху.
        setMessages(fresh);
        lastId.current = fresh.length > 0 ? fresh[fresh.length - 1].id : 0;
      } else {
        setMessages((current) => [...current, ...fresh]);
        if (fresh.length > 0) {
          lastId.current = fresh[fresh.length - 1].id;
        }
      }
    } catch {
      // Ошибка не рушит диалог: следующий пульс через несколько секунд попробует снова.
    }
  };

  // Пульс переписки, пока диалог открыт; Esc закрывает — как прочие окна игры.
  useEffect(() => {
    lastId.current = null;
    void pull();
    const timer = window.setInterval(() => void pull(), 5000);
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener('keydown', onKey);
    };
  }, [peer.id]);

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
      const sent = await gameApi.socialDirectSend(peer.id, text);
      setDraft('');
      setMessages((current) => [...current, sent]);
      if (lastId.current === null || sent.id > lastId.current) {
        lastId.current = sent.id;
      }
    } catch (cause: unknown) {
      setError(cause instanceof GameApiError ? cause.message : t('social.failed'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="fixed inset-0 z-30 flex items-center justify-center bg-space-950/70"
         onClick={onClose}>
      <div className="panel w-[30rem] max-w-[92vw] p-4" role="dialog" aria-label={t('social.dm.title')}
           onClick={(event) => event.stopPropagation()}>
        <div className="flex items-baseline justify-between gap-3">
          <span className="text-12 uppercase tracking-[0.2em] text-accent">
            {t('social.dm.title')}
          </span>
          <span className="min-w-0 flex-1 break-words text-16 text-ink-bright">{name}</span>
          <button type="button" className="link text-12" onClick={onClose}>✕</button>
        </div>

        {error ? <p className="mt-2 text-12 text-danger">{error}</p> : null}

        <div ref={feed} className="mt-2 h-64 overflow-y-auto pr-1 text-13 leading-tight">
          {messages.map((message) => (
            <p key={message.id}
               className={message.fromId === peer.id ? 'text-ink' : 'text-lamp'}>
              <span className="text-ink-faint">
                {message.fromId === peer.id ? name : t('social.dm.me')}{': '}
              </span>
              {message.text}
            </p>
          ))}
          {messages.length === 0 ? (
            <p className="text-12 text-ink-faint">{t('social.dm.empty')}</p>
          ) : null}
        </div>

        <div className="mt-2 flex items-baseline gap-2">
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
          <button type="button" className="link text-12 text-accent"
                  disabled={busy || !draft.trim()} onClick={() => void send()}>
            {t('social.chat.send')}
          </button>
        </div>
      </div>
    </div>
  );
}
