import { useEffect, useState } from 'react';
import { tf, useT } from '../i18n';
import { Figure } from './Figure';
import { figureLabelClass } from './accent';
import { useGameStore } from '../state/gameStore';
import { gameApi, GameApiError } from '../api/client';
import { galaxySizeName } from './planetLabels';
import { InviteLink } from './invite/InviteLink';
import { CompanionMark, EarlyBirdMark } from './EarlyBirdMark';
import { TierMark } from './TierMark';
import { RaceSetupFlow, type PlayerSetup } from './race/RaceSetupFlow';
import type { GameDetails, Player } from '../api/types';

interface LobbyProps {
  onStart: () => void;
  onLeave: () => void;
}

/**
 * Лобби — п. 3.2. Все, кто за столом, видят одно и то же: состав, статусы выбора и срок
 * автостарта. Создатель стартует, когда все ГОТОВЫ.
 *
 * Вход в партию идёт СРАЗУ, до выбора расы (20.12.2026, жалоба игрока): прежде расу выбирали
 * ДО входа, и создатель мог стартовать, пока второй выбирает, — тот оставался за бортом.
 * Теперь вошедший выбирает расу, знамя и имена здесь, кнопкой «Настроить империю», и,
 * закончив, помечается готовым. Неготовому даётся три минуты; по их истечении сервер
 * спрашивает, нужно ли ещё время (окно «Ещё выбираете?»), молчание в пятнадцать секунд
 * помечает игрока ушедшим — создатель вправе удалить молчащего из лобби.
 *
 * ПОДНЯТАЯ ИЗ СОХРАНЕНИЯ партия (п. 20) собирается тем же лобби: прежние игроки входят из
 * списка открытых и подтверждают готовность кнопкой «Готов» — империи за ними уже сыграны,
 * и выбор расы заново переписывал бы сыгранное. Молчун не выгоняется: его империю
 * принимает ИИ.
 */
export function Lobby({ onStart, onLeave }: LobbyProps) {
  const { t } = useT();
  const game = useGameStore((state) => state.game);
  const players = useGameStore((state) => state.players);
  const credentials = useGameStore((state) => state.credentials);
  const lastError = useGameStore((state) => state.lastError);
  const [now, setNow] = useState(() => Date.now());
  const [setup, setSetup] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const self = players.find((player) => player.id === credentials?.playerId);
  const isHost = credentials?.host === true;
  // Поднятая из сохранения партия (п. 20): стол уже занят сыгранными империями, и
  // выбирать в нём нечего — прежние игроки подтверждают готовность одной кнопкой.
  const restored = game?.restored === true;
  const humans = players.filter((player) => player.playerType === 'HUMAN');
  const unready = humans.filter((player) => !player.lobbyReady);
  const confirmAt = self?.lobbyConfirmAt && !self.lobbyReady && !self.lobbyAfk
    ? Date.parse(self.lobbyConfirmAt) : null;
  const confirmLeft = confirmAt !== null
    ? Math.max(0, Math.ceil((confirmAt + 15_000 - now) / 1000)) : null;

  // Отсчёт автостарта и вопроса «нужно ли ещё время» идёт секундами: лобби само
  // перечитывается раз в три, и без своей секунды цифры стояли бы на месте.
  useEffect(() => {
    if (!game?.autoStartAt && confirmAt === null) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [game?.autoStartAt, confirmAt]);

  if (!game || !credentials) {
    return null;
  }

  const apply = (details: GameDetails) =>
    useGameStore.getState().setLobby(details.game, details.players);
  const fail = (cause: unknown) =>
    setError(cause instanceof GameApiError ? cause.message : t('lobby.failed'));

  const saveSetup = async (value: PlayerSetup) => {
    setBusy(true);
    setError(null);
    try {
      apply(await gameApi.lobbySetup(game.id, credentials.accessToken, {
        playerName: value.playerName,
        homeStarName: value.homeStarName,
        raceName: value.raceName,
        raceTraits: value.raceTraits,
        raceCode: value.raceCode,
        banner: value.banner,
      }));
      setSetup(false);
    } catch (cause: unknown) {
      fail(cause);
    } finally {
      setBusy(false);
    }
  };

  // «Готов» поднятой партии (п. 20): пустой выбор. Империя, знамя и имя уже подняты
  // из слепка, и сервер пустые поля не трогает — помечается одна готовность.
  const ready = async () => {
    setBusy(true);
    setError(null);
    try {
      apply(await gameApi.lobbySetup(game.id, credentials.accessToken, {}));
    } catch (cause: unknown) {
      fail(cause);
    } finally {
      setBusy(false);
    }
  };

  const extend = async () => {
    setBusy(true);
    setError(null);
    try {
      apply(await gameApi.lobbyExtend(game.id, credentials.accessToken));
    } catch (cause: unknown) {
      fail(cause);
    } finally {
      setBusy(false);
    }
  };

  const kick = async (playerId: string) => {
    setBusy(true);
    setError(null);
    try {
      apply(await gameApi.lobbyKick(game.id, credentials.accessToken, playerId));
    } catch (cause: unknown) {
      fail(cause);
    } finally {
      setBusy(false);
    }
  };

  const aiSlots = game.totalPlayers - players.length;

  return (
    // Прокрутка, а не обрезка: у страницы overflow: hidden, и на невысоком окне список
    // игроков уходил бы за край. `my-auto` центрирует, пока помещается.
    <div className="flex h-full justify-center overflow-y-auto p-8">
      <div className="my-auto w-full max-w-2xl">
        <header className="mb-4">
          <h1 className="text-lg tracking-[0.25em] text-accent">{game.name}</h1>
          <p className={`mt-1 ${figureLabelClass('note')}`}>
            {tf('lobby.summary', { size: galaxySizeName(game.galaxySize), w: <Figure accent="note">{game.widthParsecs}</Figure>, h: <Figure accent="note">{game.heightParsecs}</Figure>, stars: <Figure accent="note">{game.starCount}</Figure> })}
          </p>
        </header>

        {lastError ? (
          <div className="mb-4 border border-red-800 bg-red-950/40 px-3 py-2 text-xs text-danger">
            {lastError}
          </div>
        ) : null}
        {error ? (
          <div className="mb-4 border border-red-800 bg-red-950/40 px-3 py-2 text-xs text-danger">
            {error}
          </div>
        ) : null}

        <section className="panel mb-4">
          <div className={`panel-title ${figureLabelClass('note')}`}>
            {tf('lobby.players', { have: <Figure accent="note">{players.length}</Figure>, max: <Figure accent="note">{game.maxHumanPlayers}</Figure>, total: <Figure accent="note">{game.totalPlayers}</Figure> })}
          </div>

          <ol className="space-y-1 text-sm">
            {players.map((player) => (
              <li key={player.id} className="flex items-baseline gap-3">
                <span className="w-6 text-ink-faint">{player.slot}.</span>
                <span
                  className="inline-block h-2 w-2 shrink-0"
                  style={{ backgroundColor: player.color }}
                />
                <span className={player.id === credentials?.playerId ? 'text-accent' : ''}>
                  {player.name}
                </span>
                <TierMark tier={player.tier} />
                {/* Венец ступени уже говорит «с нами с раннего доступа» — второй знак рядом лишний. */}
                <EarlyBirdMark on={player.earlyBird && !['FOUNDER', 'CO_FOUNDER'].includes(player.tier ?? '')} />
                <CompanionMark count={player.companions} />
                <span className="text-ink-faint">{player.raceName ?? player.raceCode}</span>
                {player.id === game.hostPlayerId ? (
                  <span className="text-10 uppercase tracking-widest text-ink-faint">{t('lobby.host')}</span>
                ) : null}
                <PlayerStatus player={player} />
                {isHost && player.id !== game.hostPlayerId && player.lobbyAfk ? (
                  <button type="button" className="link text-xs text-danger" disabled={busy}
                          title={restored ? t('lobby.kick.aiTitle') : t('lobby.kick.title')}
                          onClick={() => kick(player.id)}>
                    {restored ? t('lobby.kick.ai') : t('lobby.kick')}
                  </button>
                ) : null}
              </li>
            ))}

            {Array.from({ length: aiSlots }, (_, index) => (
              <li key={`ai-${index}`} className="flex items-baseline gap-3 text-ink-faint">
                <span className="w-6">{players.length + index + 1}.</span>
                <span className="inline-block h-2 w-2 shrink-0 bg-space-600" />
                <span>{t('lobby.free')}</span>
              </li>
            ))}
          </ol>
        </section>

        {/* Своё место за столом: выбрать империю можно и до старта, и пересмотрев готовое.
            Поднятая партия выбора не предлагает: её империи уже сыграны, и смена расы на
            середине партии переписывала бы то, что уже построено и исследовано (п. 20). */}
        {self?.playerType === 'HUMAN' ? (
          <div className="mb-4">
            {restored ? (
              !self.lobbyReady ? (
                <button type="button" className="link text-accent text-14" disabled={busy} onClick={ready}>
                  ▸ {t('lobby.readyNow')}
                </button>
              ) : null
            ) : self.lobbyReady ? (
              <button type="button" className="link text-12" disabled={busy} onClick={() => setSetup(true)}>
                {t('lobby.changeSetup')}
              </button>
            ) : (
              <button type="button" className="link text-accent text-14" disabled={busy} onClick={() => setSetup(true)}>
                ▸ {t('lobby.setup')}
              </button>
            )}
            {self.lobbyAfk ? (
              <p className="mt-2 text-13 text-warn">{t('lobby.afkSelf')}</p>
            ) : null}
          </div>
        ) : null}

        {/* Продолжение поднятой партии — с какого хода (п. 20): этим лобби отличается от
            нового стола, и игроку нужно видеть, ЧТО он продолжает. */}
        {restored ? (
          <p className="mb-4 text-13 text-ink-soft">
            {tf('lobby.restoredNote', { turn: <Figure accent="note">{game.turn}</Figure> })}
          </p>
        ) : null}

        {/* Вопрос сервера неготовому: молчание в пятнадцать секунд пометит ушедшим. */}
        {confirmLeft !== null ? (
          <div className="panel mb-4" role="dialog" aria-modal="true" aria-label={t('lobby.confirm.title')}>
            <div className="panel-title">{t('lobby.confirm.title')}</div>
            <p className="text-16 text-ink">
              {tf('lobby.confirm.text', { n: <Figure accent="note">{confirmLeft}</Figure> })}
            </p>
            <div className="mt-3 flex justify-end gap-4 text-14 uppercase tracking-[0.2em]">
              <button type="button" className="link" disabled={busy}
                      onClick={() => (restored ? ready() : setSetup(true))}>
                {restored ? t('lobby.readyNow') : t('lobby.confirm.setup')}
              </button>
              <button type="button" className="link text-ink-bright" disabled={busy} onClick={extend}>
                {t('lobby.confirm.extend')}
              </button>
            </div>
          </div>
        ) : null}

        <div className="flex gap-6">
          <button type="button" className="link text-accent"
                  disabled={!isHost || unready.length > 0}
                  title={unready.length > 0 ? t('lobby.waitReady') : undefined}
                  onClick={onStart}>
            ▸ {t('lobby.start')}
          </button>
          <button type="button" className="link" onClick={onLeave}>
            {t('lobby.leave')}
          </button>
        </div>

        {game.autoStartAt ? (
          /*
            Стол подбора — пункт 65: пустоту не показывают пустотой. Сколько ждать — числом, и что
            будет, если второй не придёт: создатель вправе начать с ИИ и сейчас.
          */
          <p className="mt-3 text-14 text-ink-soft">
            {players.length >= 2
              ? t('lobby.autoStart', { time: countdown(game.autoStartAt, now) })
              : t('lobby.autoStart.waiting', { time: countdown(game.autoStartAt, now) })}
          </p>
        ) : null}
        {isHost ? null : <p className="mt-3 text-11 text-ink-faint">{t('lobby.hostNote')}</p>}
        {/* Пригласить друга (пункт 15): ссылка за этот стол — гостю регистрация не нужна. */}
        <InviteLink className="mt-3 text-11" />
      </div>

      {setup ? (
        <RaceSetupFlow
          title={t('lobby.setup')}
          confirmLabel={t('lobby.setup')}
          playerName={self?.name ?? ''}
          homeStarName={''}
          raceName={''}
          raceTraits={[]}
          banner={null}
          takenColors={players.filter((player) => player.id !== self?.id).map((player) => player.color)}
          onConfirm={(value) => saveSetup(value)}
          onClose={() => setSetup(false)}
        />
      ) : null}
    </div>
  );
}

/** Статус игрока в лобби (20.12.2026): готов, выбирает или не отвечает — видно всем. */
function PlayerStatus({ player }: { player: Player }) {
  const { t } = useT();
  if (player.playerType !== 'HUMAN') {
    return null;
  }
  if (player.lobbyAfk) {
    return <span className="text-10 uppercase tracking-widest text-danger">{t('lobby.afk')}</span>;
  }
  if (player.lobbyReady) {
    return <span className="text-10 uppercase tracking-widest text-lamp">{t('lobby.ready')}</span>;
  }
  return <span className="text-10 uppercase tracking-widest text-ink-faint">{t('lobby.choosing')}</span>;
}

/** Сколько осталось до автостарта — «м:сс»; вышедший срок — ноль, стол стартует с ближайшим обходом. */
function countdown(at: string, now: number): string {
  const left = Math.max(0, Math.round((Date.parse(at) - now) / 1000));
  return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`;
}
