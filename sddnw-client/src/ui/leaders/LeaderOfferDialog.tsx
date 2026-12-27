import { useEffect, useState } from 'react';
import type { Leader, Leaders } from '../../api/types';
import { gameApi, GameApiError } from '../../api/client';
import { useGameStore } from '../../state/gameStore';
import { useModalEscape } from '../useModalEscape';
import { t, useT } from '../../i18n';
import { LeaderEmblem } from './LeaderEmblem';
import { LeaderDetails } from './LeadersScreen';

/**
 * Лидер предлагает службу — окно MOO II («X offers his services for N BC»: «Нанять» и «Не сейчас»), решение хозяина
 * проекта 22.10.2026. Прежде предложение появлялось молча, в окне «Лидеры», и его не замечали.
 * <p>
 * Открывается само после итогов хода, на каждое новое предложение по одному. «Не сейчас» и Esc закрывают окно, не
 * отвечая: с 07.12.2026 отказ не прогоняет лидера — предложение остаётся в окне «Лидеры» до своего срока, так что
 * кнопка и говорит «не сейчас», а не «отказать». Нанять нельзя, когда не хватает денег или все места этого рода
 * заняты, — кнопка гаснет и говорит почему.
 */
export function LeaderOfferDialog({ leaderId, onClose }: { leaderId: string; onClose: () => void }) {
  useT();
  useModalEscape(true, onClose);
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const setLobby = useGameStore((state) => state.setLobby);
  const [leaders, setLeaders] = useState<Leaders | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!game || !credentials) {
      return;
    }
    gameApi.getLeaders(game.id, credentials.accessToken)
      .then(setLeaders)
      .catch(() => onClose());
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [leaderId]);

  const offer: Leader | undefined = leaders?.offers.find((one) => one.id === leaderId);
  useEffect(() => {
    // Предложение уже не висит (нанят, отказано, истёк срок) — окну показывать нечего.
    if (leaders && !offer) {
      onClose();
    }
  }, [leaders, offer, onClose]);
  if (!game || !credentials || !leaders || !offer) {
    return null;
  }
  const affordable = offer.hireCost <= leaders.credits;
  const postsFull = offer.kind === 'COLONY'
    ? leaders.colony.length >= leaders.colonySlots
    : leaders.ship.length >= leaders.shipSlots;
  const act = (action: Promise<Leaders>) => {
    setBusy(true);
    setError(null);
    action
      .then(async () => {
        // Наём списывает из казны сразу — верхняя панель должна показать это сразу, а не после хода.
        const details = await gameApi.getGame(game.id);
        setLobby(details.game, details.players);
        onClose();
      })
      .catch((cause: unknown) => setError(cause instanceof GameApiError ? cause.message : t('leaders.failed')))
      .finally(() => setBusy(false));
  };
  return (
    <div className="fixed inset-0 z-[58] flex items-center justify-center bg-black/60 p-4" role="dialog" aria-modal="true"
         aria-label={t('leaders.offer.title')}>
      <div className="panel w-full max-w-2xl">
        <div className="panel-title">{t('leaders.offer.title')}</div>
        <div className="flex gap-4">
          <div className="w-24 flex-none"><LeaderEmblem leader={offer} /></div>
          <div className="min-w-0 flex-1">
            <p className="text-20 text-ink-bright">
              {t('leaders.offer.text', { name: offer.name, title: offer.title, n: offer.hireCost })}
            </p>
            <div className="mt-2 text-13"><LeaderDetails leader={offer} turn={game.turn} /></div>
          </div>
        </div>
        {error ? <p className="mt-2 text-13 text-danger">{error}</p> : null}
        <div className="mt-4 flex items-center justify-end gap-4 text-14 uppercase tracking-[0.2em]">
          {/* «Не сейчас» ничего не отправляет серверу: отказ больше не прогоняет лидера
              (07.12.2026), предложение ждёт в окне «Лидеры» до своего срока. */}
          <button type="button" className="link" disabled={busy} onClick={onClose}>
            {t('leaders.later')}
          </button>
          <button type="button" className="link text-ink-bright" autoFocus
                  disabled={busy || !affordable || postsFull}
                  title={postsFull ? t('leaders.postsFull')
                    : affordable ? t('leaders.hire.title') : t('leaders.notEnough', { n: offer.hireCost - leaders.credits })}
                  onClick={() => act(gameApi.hireLeader(game.id, credentials.accessToken, offer.id))}>
            {t('leaders.hire', { n: offer.hireCost })}
          </button>
        </div>
        {!affordable || postsFull ? (
          <p className="mt-2 text-right text-12 text-warn">
            {postsFull ? t('leaders.postsFull') : t('leaders.notEnough', { n: offer.hireCost - leaders.credits })}
          </p>
        ) : null}
      </div>
    </div>
  );
}
