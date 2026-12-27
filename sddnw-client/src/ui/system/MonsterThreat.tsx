import { useEffect, useState } from 'react';
import type { MonsterThreat as Threat } from '../../api/types';
import { gameApi } from '../../api/client';
import { useGameStore } from '../../state/gameStore';
import { t, useT } from '../../i18n';

/**
 * Чудище налёта на подлёте к колонии — п. 11.1 (23.10.2026, журнал, пункт 45): строка со знаком над жителями экрана
 * колонии, сколько ходов осталось и что делать — поставить в систему флот сильнее чудища, а от дракона ещё и
 * откупиться (500 gc). Спрашивается при открытии экрана и каждый ход: чудище не лежит в карте.
 */
export function MonsterThreat({ planetId, own }: { planetId: string; own: boolean }) {
  useT();
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const setLobby = useGameStore((state) => state.setLobby);
  const [threats, setThreats] = useState<Threat[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!game || !credentials || !own) {
      return;
    }
    let alive = true;
    gameApi.getThreats(game.id, credentials.accessToken)
      .then((found) => alive && setThreats(found))
      .catch(() => undefined);
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [game?.id, game?.turn, planetId, own]);

  const threat = threats.find((one) => one.planetId === planetId);
  if (!game || !credentials || !threat) {
    return null;
  }
  const bribe = () => {
    setBusy(true);
    setError(null);
    gameApi.bribeMonster(game.id, threat.effectId, credentials.accessToken)
      .then(async (left) => {
        setThreats(left);
        const details = await gameApi.getGame(game.id);
        setLobby(details.game, details.players);
      })
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border border-warn px-3 py-1 text-14 text-warn" role="status">
      <span>
        ⚠ {t('colony.monster.approach', { monster: threat.monsterLabel, n: threat.turnsLeft })}
      </span>
      {threat.bribe ? (
        <button type="button" className="link text-ink-bright" disabled={busy} onClick={bribe}>
          {t('colony.monster.bribe', { n: threat.bribe })}
        </button>
      ) : null}
      {error ? <span className="text-danger">{error}</span> : null}
    </div>
  );
}
