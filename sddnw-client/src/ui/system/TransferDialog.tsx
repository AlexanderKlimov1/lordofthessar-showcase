import { useState } from 'react';
import { gameApi } from '../../api/client';
import type { Planet } from '../../api/types';
import { selectSelf, useGameStore } from '../../state/gameStore';
import { FREIGHTERS_PER_COLONIST, foodFreightersNeeded } from './colonyRules';
import { useModalEscape } from '../useModalEscape';
import { useWindowDrag } from '../useWindowDrag';
import { tf, useT } from '../../i18n';
import { Figure } from '../Figure';
import { figureLabelClass } from '../accent';
import { ActionError } from '../feedback/ActionError';

/**
 * Перевозка жителей в другую свою колонию — п. 4.1.1.
 *
 * **Внутри своей системы грузовики не нужны, и жители переходят сразу** — правило
 * оригинала. Поэтому диалог смотрит на выбранную колонию: пока она в своей системе,
 * предел ставит только население, а грузовики не упоминаются вовсе.
 *
 * **Между системами** грузовой флот резервируется из расчёта **один грузовик на единицу
 * населения**: пока рейс в пути, эти грузовики не возят еду. Поэтому диалог показывает,
 * сколько грузовиков свободно и сколько займёт отправка, — иначе игрок узнавал бы о
 * нехватке только из ошибки сервера. Жители сходят с колонии-отправителя сразу, а на
 * новую планету — когда ход посчитается.
 *
 * Колонию нельзя оставить без населения — последнего жителя увезти не дадут.
 *
 * **Сцена системы приводит сюда перетаскиванием** (п. 8, 21.12.2026): зажатая своя колония
 * тащится по схеме до другой своей колонии — и окно открывается с уже выбранной целью
 * (`presetTargetId`), игроку остаётся назвать число жителей. Тарифы не менялись и здесь:
 * как в MOO II, внутри системы жители идут сразу и без грузовиков.
 */
export function TransferDialog({
  from,
  presetTargetId,
  onClose,
}: {
  from: Planet;
  /**
   * Цель, выбранная до окна перетаскиванием на схеме системы (п. 8): игрок уже указал её
   * мышью, и выбирать заново то же самое — лишний щелчок. Пусто — как прежде, цель
   * выбирает список.
   */
  presetTargetId?: string;
  onClose: () => void;
}) {
  const game = useGameStore((state) => state.game);
  const credentials = useGameStore((state) => state.credentials);
  const map = useGameStore((state) => state.map);
  const self = useGameStore(selectSelf);
  const updatePlanet = useGameStore((state) => state.updatePlanet);
  const setLobby = useGameStore((state) => state.setLobby);
  const setMap = useGameStore((state) => state.setMap);

  // Цель из перетаскивания стоит в списке на общих правах: проверить её можно сразу, а
  // передумать — выбрать любую другую в том же списке.
  const [target, setTarget] = useState(presetTargetId ?? '');
  const [count, setCount] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useModalEscape(true, onClose);
  // Окно тащится за заголовок (21.12.2026, просьба хозяина проекта): схема с планетами
  // остаётся видна под ним.
  const drag = useWindowDrag();
  const { t } = useT();

  /*
    Свободные грузовики — те же, что разрешит сервер (п. 18, 21.12.2026): из всех
    вычитаются занятые рейсами и РЕЗЕРВ ПОДВОЗА еды голодающим — сервер его больше не
    отдаёт пассажирам, и окно обещает ровно столько, сколько можно отправить без отказа.
  */
  const free = Math.max(0, (self?.freighters ?? 0) - (self?.freightersReserved ?? 0)
    - foodFreightersNeeded((map?.systems ?? [])
      .flatMap((system) => system.planets)
      .filter((planet) => planet.colony && planet.ownerPlayerId === self?.id)
      .map((planet) => planet.colony!)));
  const maxByPopulation = Math.max(0, from.population - 1);

  // Свои колонии, кроме этой: везти жителей можно только к себе.
  const colonies = (map?.systems ?? [])
    .flatMap((system) => system.planets.map((planet) => ({ system, planet })))
    .filter(({ planet }) => planet.ownerPlayerId === self?.id && planet.id !== from.id);

  // Система отправителя — по ней и видно, нужен ли грузовой флот этой отправке.
  const fromSystemId = (map?.systems ?? []).find((system) =>
    system.planets.some((planet) => planet.id === from.id),
  )?.id;
  const chosen = colonies.find((entry) => entry.planet.id === target) ?? null;
  const sameSystem = chosen !== null && chosen.system.id === fromSystemId;
  // В своей системе жители переходят сразу, и место на планете назначения спрашивается тоже
  // сразу (`transfer.noRoom`) — тем же правилом, что у переноса щелчками в списке колоний
  // (`ColoniesScreen.tripRefusal`). Прежде окно этого не знало и доводило до отказа (пункт 76).
  const room = chosen ? Math.max(0, (chosen.planet.colony?.maxPopulation ?? 0) - chosen.planet.population) : 0;
  // Между системами житель занимает пять грузовиков — правило MOO II (21.10.2026).
  const limit = sameSystem
    ? Math.min(maxByPopulation, room)
    : Math.min(maxByPopulation, Math.floor(free / FREIGHTERS_PER_COLONIST));

  const send = () => {
    if (!game || !credentials || !target || count <= 0) {
      return;
    }
    setBusy(true);
    setError(null);
    gameApi
      .transferPopulation(game.id, from.id, credentials.accessToken, target, count)
      .then(async (planet) => {
        updatePlanet(planet);
        if (sameSystem) {
          // Внутри системы изменились обе колонии сразу, а ответ приходит один: карту
          // берём свежей, иначе колония назначения осталась бы с прежним населением.
          setMap(await gameApi.getMap(game.id, credentials.accessToken));
        } else {
          /*
            Рейс занял грузовики подвоза, и прирост на колониях уже другой — голод виден
            сразу, а не только в итогах хода (п. 6, 21.12.2026). Грузовики — состояние
            игрока, и их берём составом партии, а приросты — картой.
          */
          const [details, freshMap] = await Promise.all([
            gameApi.getGame(game.id),
            gameApi.getMap(game.id, credentials.accessToken),
          ]);
          setLobby(details.game, details.players);
          setMap(freshMap);
        }
        onClose();
      })
      .catch((failure: Error) => setError(failure.message))
      .finally(() => setBusy(false));
  };

  return (
    <div className="absolute inset-0 z-50 flex items-center justify-center bg-space-950/90 p-6">
      <div
        className="panel flex w-full max-w-lg flex-col"
        style={{ transform: `translate(${drag.offset.x}px, ${drag.offset.y}px)` }}
      >
        <h2
          className={`border-b border-space-700 pb-2 text-sm uppercase tracking-[0.3em] text-ink-bright touch-none select-none ${drag.dragging ? 'cursor-grabbing' : 'cursor-grab'}`}
          onPointerDown={drag.onHeaderPointerDown}
        >
          {t('transfer.title', { name: from.name })}
        </h2>

        <p className={'mt-3 ' + figureLabelClass('note')}>
          {sameSystem ? (
            <>
              {t('transfer.sameSystem')}
            </>
          ) : (
            <>
              {t('transfer.between.1')} <Figure accent="note">{free}</Figure>{' '}
              {tf('transfer.between.2', { n: <Figure accent="note">{self?.freighters ?? 0}</Figure> })}
            </>
          )}
        </p>

        {colonies.length === 0 ? (
          <p className="mt-3 text-11 text-ink-dim">
            {t('transfer.nowhere')}
          </p>
        ) : (
          <div className="mt-3 flex flex-col gap-2 text-11">
            <label className="flex items-center gap-2">
              <span className="w-28 text-ink-faint">{t('transfer.to')}</span>
              <select
                className="flex-1 border border-space-700 bg-space-900 px-1 py-0.5 text-ink"
                value={target}
                onChange={(event) => setTarget(event.target.value)}
              >
                <option value="">{t('transfer.choose')}</option>
                {colonies.map(({ system, planet }) => (
                  <option key={planet.id} value={planet.id}>
                    {planet.name} · {system.name ?? t('transfer.unknownSystem')}
                    {system.id === fromSystemId ? t('transfer.ownSystem') : ''} · {t('transfer.colonists')}{' '}
                    {planet.population}
                  </option>
                ))}
              </select>
            </label>

            <label className="flex items-center gap-2">
              <span className="w-28 text-ink-faint">{t('transfer.colonists')}</span>
              <input
                type="number"
                min={1}
                max={Math.max(1, limit)}
                value={count}
                disabled={limit <= 0}
                className="w-20 border border-space-700 bg-space-900 px-1 py-0.5 text-ink"
                onChange={(event) =>
                  setCount(Math.max(1, Math.min(limit, Number(event.target.value) || 1)))
                }
              />
              <span className={figureLabelClass('note')}>
                {sameSystem ? t('transfer.noFreightersNeeded') : tf('transfer.takesFreighters', { n: <Figure accent="note">{count * FREIGHTERS_PER_COLONIST}</Figure> })}{t('transfer.upTo')}{' '}
                <Figure accent="note">{limit}</Figure>
                {limit === maxByPopulation ? '' : t('transfer.noMoreFreighters')}
              </span>
            </label>
          </div>
        )}

        {error ? <ActionError className="mt-2 text-11" message={error} /> : null}

        <div className="mt-4 flex items-center justify-between border-t border-space-700 pt-2 text-xs">
          <button type="button" className="link-quiet" onClick={onClose}>
            {t('common.closeEsc')}
          </button>
          <button
            type="button"
            className="link-quiet text-accent disabled:cursor-not-allowed disabled:text-ink-off"
            disabled={busy || !target || limit <= 0 || count > limit}
            title={sameSystem && room <= 0 && chosen ? t('colonies.noRoom', { name: chosen.planet.name, room }) : undefined}
            onClick={send}
          >
            {t('transfer.send')}
          </button>
        </div>
      </div>
    </div>
  );
}
