import { useCallback, useEffect, useMemo, useState, type KeyboardEvent, type ReactNode } from 'react';
import type {
  Planet, SpectatableGame, SpectatorEmpire, SpectatorFleet, SpectatorFrame, SpectatorPlanet, SpectatorStar,
  StarColor, StarSystem,
} from '../../api/types';
import { gameApi, GameApiError } from '../../api/client';
import { useModalEscape } from '../useModalEscape';
import { t, tf, useT } from '../../i18n';
import { Figure } from '../Figure';
import { climateName, galaxySizeName, mineralsName, planetSizeName } from '../planetLabels';
import { ownerGlyph } from '../glyphs';
import { OrbitDiagram } from '../system/OrbitDiagram';

/**
 * Режим зрителя — field-backlog, пункт 59: новинку перенимают, когда видят, как в неё играют
 * другие. Список партий, чей создатель разрешил зрителей, и партия со стороны: вся галактика без
 * тумана войны, но на несколько ходов позади — то, что видит зритель, уже прошло, и разведчиком
 * для кого-то за столом он не станет (правило сервера, `SpectatorService`).
 * <p>
 * Карта своя, рисунком SVG, а не сценой Phaser: сцена галактики собрана вокруг империи игрока —
 * её флоты, разведанное, прицел, — а у зрителя империи нет.
 * <p>
 * <b>Видно всё, править нечего</b> (21.10.2026, решение хозяина проекта): звезда, флот и строка
 * империи открываются щелчком в боковой панели — система схемой орбит того же рисунка, что у
 * игрока (`OrbitDiagram`), с планетами и колониями целиком, флот — составом по проектам, империя —
 * числами летописи, колониями и флотами. Кнопок действия здесь нет ни одной: у зрителя нет места
 * за столом, и сервер отдаёт ему только кадр для чтения.
 */
export function SpectateScreen({ onClose }: { onClose: () => void }) {
  useT();
  const [games, setGames] = useState<SpectatableGame[] | null>(null);
  const [watching, setWatching] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useModalEscape(watching === null, onClose, true);

  useEffect(() => {
    if (watching !== null) return;
    gameApi.spectatableGames().then(setGames).catch(() => setFailed(true));
  }, [watching]);

  if (watching !== null) {
    return <SpectatorView gameId={watching} onBack={() => setWatching(null)} />;
  }

  return (
    <div className="fixed inset-0 z-50 flex justify-center overflow-y-auto bg-space-950/95 px-4 py-6">
      <section className="panel my-auto w-full max-w-3xl">
        <div className="panel-title">{t('spectate.title')}</div>
        <p className="mb-3 text-14 text-ink-dim">{t('spectate.what')}</p>
        {failed ? <p className="text-14 text-ink-faint">{t('spectate.unavailable')}</p> : null}
        {!games && !failed ? <p className="text-14 text-ink-dim">{t('info.infoLoading')}</p> : null}
        {games && games.length === 0 ? <p className="text-16 text-ink-soft">{t('spectate.empty')}</p> : null}
        {games && games.length > 0 ? (
          <ul className="space-y-2">
            {games.map((game) => {
              const refusal = game.yours
                ? t('spectate.yours')
                : game.viewTurn === undefined ? t('spectate.young') : null;
              return (
                <li key={game.id} className="flex items-baseline justify-between gap-3 border-b border-space-700 pb-2">
                  <span>
                    <span className="text-16 text-ink">{game.name}</span>
                    <span className="ml-3 text-13 text-ink-dim">
                      {t('spectate.row', {
                        galaxy: galaxySizeName(game.galaxySize),
                        empires: game.empires,
                        humans: game.humans,
                        turn: game.turn,
                      })}
                    </span>
                  </span>
                  <button type="button" className="link text-14" disabled={refusal !== null}
                          title={refusal ?? undefined} onClick={() => setWatching(game.id)}>
                    {refusal ?? t('spectate.watch', { turn: game.viewTurn ?? 0 })}
                  </button>
                </li>
              );
            })}
          </ul>
        ) : null}
        <div className="mt-4 flex justify-end">
          <button type="button" className="link" onClick={onClose}>{t('common.close')}</button>
        </div>
      </section>
    </div>
  );
}

/** Сколько миллисекунд между вопросами о свежем кадре: ход партии длится минуты, не секунды. */
const REFRESH_MS = 20_000;

const STAR_HEX: Record<string, string> = { RED: '#ff4b3e', WHITE: '#f2f5ff', YELLOW: '#ffd447' };

/**
 * Что зритель рассматривает. Флот опознаётся номером, а у кадра, записанного до 21.10.2026,
 * номера нет — тогда местом в списке кадра.
 */
type Pick =
  | { kind: 'star'; id: string; planetId?: string }
  | { kind: 'fleet'; key: string }
  | { kind: 'empire'; slot: number };

const fleetKey = (fleet: SpectatorFleet, index: number): string => fleet.id ?? `#${index}`;

/** Всё, что панели нужно знать о кадре, чтобы назвать звезду, хозяина и флот. */
interface FrameIndex {
  frame: SpectatorFrame;
  starById: Map<string, SpectatorStar>;
  empireBySlot: Map<number, SpectatorEmpire>;
  colorOf: Map<number, string>;
  fleets: { fleet: SpectatorFleet; key: string }[];
}

function SpectatorView({ gameId, onBack }: { gameId: string; onBack: () => void }) {
  useT();
  const [frame, setFrame] = useState<SpectatorFrame | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pick, setPick] = useState<Pick | null>(null);
  useModalEscape(true, onBack, true);
  // Esc сперва закрывает рассматриваемое, а уже потом уводит к списку партий.
  useModalEscape(pick !== null, () => setPick(null));

  const load = useCallback(() => {
    gameApi.spectate(gameId)
      .then((next) => {
        setFrame(next);
        setError(null);
      })
      .catch((cause) => setError(cause instanceof GameApiError ? cause.message : String(cause)));
  }, [gameId]);

  useEffect(() => {
    load();
    const timer = window.setInterval(load, REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [load]);

  const index = useMemo<FrameIndex | null>(() => {
    if (!frame) return null;
    const colorOf = new Map<number, string>();
    frame.empires.forEach((empire) => colorOf.set(empire.slot, empire.color ?? '#c9d1dc'));
    return {
      frame,
      starById: new Map(frame.stars.map((star) => [star.id, star])),
      empireBySlot: new Map(frame.empires.map((empire) => [empire.slot, empire])),
      colorOf,
      fleets: frame.fleets.map((fleet, at) => ({ fleet, key: fleetKey(fleet, at) })),
    };
  }, [frame]);

  return (
    <div className="fixed inset-0 z-50 flex flex-col bg-space-950 p-3">
      <div className="mb-2 flex flex-wrap items-baseline justify-between gap-3">
        <span className="text-18 text-ink-bright">{frame?.name ?? t('spectate.title')}</span>
        {frame ? (
          <span className="text-14 text-ink-soft">
            {tf('spectate.turnOf', {
              turn: <Figure accent="value">{frame.turn}</Figure>,
              game: <Figure accent="value">{frame.gameTurn}</Figure>,
            })}
          </span>
        ) : null}
        <button type="button" className="link text-14" onClick={onBack}>{t('spectate.back')}</button>
      </div>
      {error ? <p className="text-14 text-warn">! {error}</p> : null}
      {index ? (
        <div className="flex min-h-0 flex-1 flex-col gap-3 lg:flex-row">
          {/* На узком окне панель уходит под карту, и карта держит хотя бы полэкрана. */}
          <div className="min-h-[55vh] flex-1 lg:min-h-0">
            <SpectatorMap index={index} pick={pick} onPick={setPick} />
          </div>
          <aside className="w-full shrink-0 overflow-y-auto lg:w-[26rem]">
            {pick ? (
              <button type="button" className="link mb-2 text-14" onClick={() => setPick(null)}>
                {t('spectate.toEmpires')}
              </button>
            ) : null}
            <PickPanel index={index} pick={pick} onPick={setPick} />
            <p className="mt-3 text-12 text-ink-faint">{t('spectate.readOnly')}</p>
            <p className="mt-1 text-12 text-ink-faint">{t('spectate.delayNote')}</p>
          </aside>
        </div>
      ) : null}
    </div>
  );
}

/** Боковая панель: то, что выбрано, или, пока ничего не выбрано, империи по мощи. */
function PickPanel({ index, pick, onPick }: { index: FrameIndex; pick: Pick | null; onPick: (pick: Pick) => void }) {
  if (pick?.kind === 'star') {
    const star = index.starById.get(pick.id);
    if (star) return <StarPanel index={index} star={star} planetId={pick.planetId} onPick={onPick} />;
  }
  if (pick?.kind === 'fleet') {
    const found = index.fleets.find((row) => row.key === pick.key);
    if (found) return <FleetPanel index={index} fleet={found.fleet} onPick={onPick} />;
  }
  if (pick?.kind === 'empire') {
    const empire = index.empireBySlot.get(pick.slot);
    if (empire) return <EmpirePanel index={index} empire={empire} onPick={onPick} />;
  }
  return <EmpireTable index={index} onPick={onPick} />;
}

/** Имя империи с её знаком: хозяин читается не только цветом. */
function EmpireName({ index, slot }: { index: FrameIndex; slot: number }) {
  const empire = index.empireBySlot.get(slot);
  const color = index.colorOf.get(slot);
  return (
    <span>
      <span aria-hidden className="mr-1" style={{ color }}>{ownerGlyph(color) || '■'}</span>
      {empire?.name ?? '?'}
    </span>
  );
}

/** Строка-ссылка панели: щелчок открывает звезду, флот или империю. */
function PickLink({ onClick, children }: { onClick: () => void; children: ReactNode }) {
  return <button type="button" className="link text-left" onClick={onClick}>{children}</button>;
}

function EmpireTable({ index, onPick }: { index: FrameIndex; onPick: (pick: Pick) => void }) {
  const ranked = useMemo(
    () => [...index.frame.empires].sort((a, b) => (b.might ?? -1) - (a.might ?? -1) || a.slot - b.slot),
    [index],
  );
  return (
    <>
      <p className="mb-1 text-13 text-ink-dim">{t('spectate.empires')}</p>
      <table className="w-full text-left text-13">
        <thead className="text-ink-faint">
          <tr>
            <th className="py-1 pr-2">{t('spectate.col.empire')}</th>
            <th className="py-1 pr-2 text-right">{t('spectate.col.colonies')}</th>
            <th className="py-1 text-right">{t('spectate.col.might')}</th>
          </tr>
        </thead>
        <tbody>
          {ranked.map((empire) => (
            <tr key={empire.slot} className={empire.alive ? 'text-ink' : 'text-ink-off line-through'}>
              <td className="py-1 pr-2">
                <PickLink onClick={() => onPick({ kind: 'empire', slot: empire.slot })}>
                  <EmpireName index={index} slot={empire.slot} />
                </PickLink>
                <span className="ml-1 text-ink-faint">
                  {empire.ai ? t('spectate.ai') : t('spectate.human')}
                </span>
              </td>
              <td className="py-1 pr-2 text-right">{empire.colonies}</td>
              <td className="py-1 text-right">{empire.might ?? '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="mt-3 text-13 text-ink-soft">{t('spectate.pickHint')}</p>
    </>
  );
}

/**
 * Система для схемы орбит игрока. Поля, которых у зрителя нет (подписи сервера, доли еды и
 * производства), схеме не нужны: она рисует орбиту, размер, климат, хозяина и оборону.
 */
const asSystem = (star: SpectatorStar, planets: SpectatorPlanet[]): StarSystem => ({
  id: star.id,
  name: star.name,
  x: star.x,
  y: star.y,
  color: (star.starColor ?? 'WHITE') as StarColor,
  colorHex: STAR_HEX[star.starColor ?? ''] ?? '#f2f5ff',
  special: star.special ?? false,
  planets: planets.map((planet): Planet => ({
    id: planet.id,
    orbit: planet.orbit,
    name: planet.name,
    size: planet.size,
    sizeLabel: planetSizeName(planet.size),
    climate: planet.climate,
    climateLabel: climateName(planet.climate),
    populationMultiplierPercent: 0,
    colonizable: planet.maxPopulation > 0,
    foodPerFarmer: 0,
    gravity: planet.gravity,
    gravityLabel: '',
    gravityPenaltyPercent: 0,
    minerals: planet.minerals,
    mineralsLabel: mineralsName(planet.minerals),
    productionPerWorker: 0,
    maxPopulation: planet.maxPopulation,
    population: planet.population,
    ownerPlayerId: planet.ownerSlot === undefined ? undefined : String(planet.ownerSlot),
    homeworld: planet.homeworld,
    colonyBaseReady: false,
    defenceCodes: planet.defenceCodes,
  })),
  explored: true,
  scanned: true,
  occupied: false,
  monster: star.monsterLabel,
  monsterHull: star.monsterHull,
});

function StarPanel({ index, star, planetId, onPick }: {
  index: FrameIndex; star: SpectatorStar; planetId?: string; onPick: (pick: Pick) => void;
}) {
  const planets = star.planets;
  const system = useMemo(() => asSystem(star, planets ?? []), [star, planets]);
  const here = index.fleets.filter((row) => row.fleet.systemId === star.id);
  // Пока планету не выбрали, панель показывает первую колонию: ради неё звезду обычно и открывают.
  const selected = planets?.find((planet) => planet.id === planetId)
    ?? planets?.find((planet) => planet.ownerSlot !== undefined)
    ?? planets?.[0];
  return (
    <section>
      <p className="text-16 text-ink-bright">{star.name}</p>
      <p className="text-13 text-ink-soft">
        {star.owners.length === 0 ? t('spectate.star.free') : tf('spectate.star.owners', {
          list: star.owners.map((slot, at) => (
            <span key={slot}>{at > 0 ? ', ' : null}<EmpireName index={index} slot={slot} /></span>
          )),
        })}
      </p>
      {star.monster ? (
        <p className="text-13 text-warn">
          {tf('spectate.star.monster', {
            name: star.monsterLabel ?? star.monster,
            n: <Figure accent="value">{star.monsterStrength ?? '?'}</Figure>,
          })}
        </p>
      ) : null}

      {planets === undefined ? <p className="mt-2 text-13 text-ink-faint">{t('spectate.oldFrame')}</p> : null}
      {planets && planets.length === 0 ? <p className="mt-2 text-13 text-ink-dim">{t('spectate.star.noPlanets')}</p> : null}
      {planets && planets.length > 0 ? (
        <>
          <div className="mt-2 h-48 border border-space-700 bg-space-950/60">
            <OrbitDiagram
              system={system}
              selectedPlanetId={selected?.id ?? null}
              onSelect={(id) => onPick({ kind: 'star', id: star.id, planetId: id })}
              onOpen={(id) => onPick({ kind: 'star', id: star.id, planetId: id })}
              ownerColor={(owner) => (owner === '' ? null : index.colorOf.get(Number(owner)) ?? null)}
            />
          </div>
          <p className="mt-1 text-12 text-ink-faint">{t('spectate.star.diagram')}</p>
          <p className="mt-2 text-13 text-ink-dim">{t('spectate.star.planets')}</p>
          <ul className="text-13">
            {planets.map((planet) => (
              <li key={planet.id}>
                <PickLink onClick={() => onPick({ kind: 'star', id: star.id, planetId: planet.id })}>
                  <span className={planet.id === selected?.id ? 'text-ink-bright' : 'text-ink'}>
                    {planet.id === selected?.id ? '▸ ' : ''}{planet.name}
                  </span>
                </PickLink>
                {planet.ownerSlot !== undefined ? (
                  <span className="ml-2 text-ink-soft"><EmpireName index={index} slot={planet.ownerSlot} /></span>
                ) : null}
              </li>
            ))}
          </ul>
          {selected ? <PlanetCard index={index} planet={selected} /> : null}
        </>
      ) : null}

      <p className="mt-3 text-13 text-ink-dim">{t('spectate.star.fleets')}</p>
      {here.length === 0 ? <p className="text-13 text-ink-faint">{t('spectate.star.noFleets')}</p> : (
        <ul className="text-13">
          {here.map((row) => (
            <li key={row.key}>
              <PickLink onClick={() => onPick({ kind: 'fleet', key: row.key })}>
                <FleetTitle index={index} fleet={row.fleet} />
              </PickLink>
              <span className="ml-2 text-ink-soft">{t('spectate.empire.ships', { n: row.fleet.ships })}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

/** Планета без тумана: то же, что игрок видит о своей колонии, но без рычагов. */
function PlanetCard({ index, planet }: { index: FrameIndex; planet: SpectatorPlanet }) {
  const colony = planet.ownerSlot !== undefined;
  return (
    <div className="mt-2 border border-space-700 px-3 py-2 text-13 leading-snug">
      <p className={planet.homeworld ? 'text-accent' : 'text-ink-bright'}>
        {planet.name}
        {planet.homeworld ? <span className="ml-1 text-ink-soft">({t('spectate.planet.homeworld')})</span> : null}
      </p>
      <p className="text-ink">
        {planetSizeName(planet.size)} {climateName(planet.climate)} {mineralsName(planet.minerals)}
        {planet.gravity !== 'NORMAL' && !planet.homeworld ? `, ${t(`planet.gravity.${planet.gravity}`)}` : null}
      </p>
      {planet.findLabel ? <p className="text-accent">{t('planet.find')}: {planet.findLabel}</p> : null}
      {colony ? (
        <p className="text-ink-soft">
          {tf('spectate.planet.colony', { empire: <EmpireName index={index} slot={planet.ownerSlot!} /> })}
        </p>
      ) : null}
      <p className="text-ink">
        {planet.maxPopulation <= 0 && !colony ? t('planet.uninhabitable') : colony
          ? tf('planet.population', {
            n: <Figure accent="value">{planet.population}</Figure>,
            max: <Figure accent="value">{planet.maxPopulation}</Figure>,
          })
          : tf('planet.unsettled', { n: <Figure accent="value">{planet.maxPopulation}</Figure> })}
      </p>
      {colony && planet.farmers !== undefined ? (
        <p className="text-ink-soft">
          {tf('spectate.planet.jobs', {
            farmers: <Figure accent="value">{planet.farmers}</Figure>,
            workers: <Figure accent="value">{planet.workers ?? 0}</Figure>,
            scientists: <Figure accent="value">{planet.scientists ?? 0}</Figure>,
          })}
        </p>
      ) : null}
      {colony && planet.projectLabel ? (
        <p className="text-ink-soft">{t('spectate.planet.project', { name: planet.projectLabel })}</p>
      ) : null}
      {colony ? (
        <p className="text-ink-dim">
          {planet.buildingNames && planet.buildingNames.length > 0
            ? t('spectate.planet.buildings', { list: planet.buildingNames.join(' · ') })
            : t('planet.noBuildings')}
        </p>
      ) : null}
    </div>
  );
}

function FleetTitle({ index, fleet }: { index: FrameIndex; fleet: SpectatorFleet }) {
  const empire = index.empireBySlot.get(fleet.slot)?.name ?? '?';
  const color = index.colorOf.get(fleet.slot);
  return (
    <span>
      <span aria-hidden className="mr-1" style={{ color }}>{fleet.armed ? '▶' : '▷'}</span>
      {fleet.name ?? t('spectate.fleet.unnamed', { empire })}
    </span>
  );
}

function FleetPanel({ index, fleet, onPick }: { index: FrameIndex; fleet: SpectatorFleet; onPick: (pick: Pick) => void }) {
  const star = (id?: string) => (id ? index.starById.get(id) : undefined);
  const starLink = (id?: string): ReactNode => {
    const found = star(id);
    return found
      ? <PickLink onClick={() => onPick({ kind: 'star', id: found.id })}>{found.name}</PickLink>
      : '?';
  };
  return (
    <section className="text-13">
      <p className="text-16 text-ink-bright"><FleetTitle index={index} fleet={fleet} /></p>
      <p className="text-ink-soft">
        <PickLink onClick={() => onPick({ kind: 'empire', slot: fleet.slot })}>
          <EmpireName index={index} slot={fleet.slot} />
        </PickLink>
      </p>
      <p className="text-ink">
        {fleet.systemId
          ? tf('spectate.fleet.at', { star: starLink(fleet.systemId) })
          : tf('spectate.fleet.route', {
            from: starLink(fleet.originId),
            to: starLink(fleet.targetId),
            turn: <Figure accent="value">{fleet.arrivalTurn ?? '?'}</Figure>,
          })}
      </p>
      <p className="text-ink">{t('spectate.fleet', { n: fleet.ships })}</p>
      {fleet.composition === undefined ? <p className="mt-2 text-ink-faint">{t('spectate.oldFrame')}</p> : (
        <table className="mt-2 w-full text-left">
          <tbody>
            {fleet.composition.map((row, at) => (
              <tr key={at} className="border-b border-space-800">
                <td className="py-1 pr-2 text-ink">
                  {/* Проект, названный по корпусу («Фрегат»), корпусом не повторяется. */}
                  {row.hullLabel && row.hullLabel !== row.design
                    ? t('spectate.fleet.row', { design: row.design, hull: row.hullLabel }) : row.design}
                  {row.armed ? null : <span className="ml-1 text-ink-faint">— {t('spectate.fleet.unarmed')}</span>}
                </td>
                <td className="py-1 text-right"><Figure accent="value">{row.ships}</Figure></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

function EmpirePanel({ index, empire, onPick }: {
  index: FrameIndex; empire: SpectatorEmpire; onPick: (pick: Pick) => void;
}) {
  const stars = index.frame.stars.filter((star) => star.owners.includes(empire.slot));
  const fleets = index.fleets.filter((row) => row.fleet.slot === empire.slot);
  const rows: [string, ReactNode][] = [
    [t('spectate.col.might'), empire.might ?? '—'],
    [t('spectate.empire.colonies'), empire.colonies],
    [t('spectate.empire.population'), Math.round(empire.populationK / 1000)],
    [t('spectate.empire.production'), empire.production ?? '—'],
    [t('spectate.empire.research'), empire.research ?? '—'],
    [t('spectate.empire.technologies'), empire.technologies ?? '—'],
    [t('spectate.empire.fleetPower'), empire.fleetPower ?? '—'],
    [t('spectate.empire.credits'), empire.credits ?? '—'],
  ];
  return (
    <section className="text-13">
      <p className="text-16 text-ink-bright"><EmpireName index={index} slot={empire.slot} /></p>
      <p className="text-ink-soft">
        {empire.raceName ? `${empire.raceName} ` : ''}{empire.ai ? t('spectate.ai') : t('spectate.human')}
      </p>
      <table className="mt-2 w-full text-left">
        <tbody>
          {rows.map(([label, value]) => (
            <tr key={label} className="border-b border-space-800">
              <td className="py-1 pr-2 text-ink-soft">{label}</td>
              <td className="py-1 text-right"><Figure accent="value">{value}</Figure></td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="mt-3 text-ink-dim">{t('spectate.empire.colonies')}</p>
      <ul>
        {stars.map((star) => (
          <li key={star.id}>
            <PickLink onClick={() => onPick({ kind: 'star', id: star.id })}>{star.name}</PickLink>
          </li>
        ))}
      </ul>
      <p className="mt-3 text-ink-dim">{t('spectate.empire.fleets')}</p>
      <ul>
        {fleets.map((row) => (
          <li key={row.key}>
            <PickLink onClick={() => onPick({ kind: 'fleet', key: row.key })}>
              <FleetTitle index={index} fleet={row.fleet} />
            </PickLink>
            <span className="ml-2 text-ink-soft">{t('spectate.empire.ships', { n: row.fleet.ships })}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** Enter и пробел на значке карты — то же, что щелчок: карту можно пройти и клавиатурой. */
const pressed = (action: () => void) => (event: KeyboardEvent) => {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault();
    event.stopPropagation();
    action();
  }
};

/** Галактика со стороны: звёзды цветом хозяев, флоты треугольниками — полными у боевых. */
function SpectatorMap({ index, pick, onPick }: {
  index: FrameIndex; pick: Pick | null; onPick: (pick: Pick) => void;
}) {
  const { frame, starById, colorOf } = index;
  const pad = 1.5;
  // Флоты одной системы раскладываются веером, иначе стоят друг на друге.
  const placed = useMemo(() => {
    const perSystem = new Map<string, number>();
    return index.fleets.map(({ fleet, key }) => {
      if (fleet.systemId) {
        const star = starById.get(fleet.systemId);
        if (!star) return null;
        const at = perSystem.get(fleet.systemId) ?? 0;
        perSystem.set(fleet.systemId, at + 1);
        return { fleet, key, x: star.x + 0.55, y: star.y - 0.35 + at * 0.45, from: null, to: null };
      }
      const from = fleet.originId ? starById.get(fleet.originId) : undefined;
      const to = fleet.targetId ? starById.get(fleet.targetId) : undefined;
      if (!from || !to) return null;
      const span = Math.max(1, (fleet.arrivalTurn ?? frame.turn) - (fleet.departureTurn ?? frame.turn));
      const share = Math.min(1, Math.max(0, (frame.turn - (fleet.departureTurn ?? frame.turn)) / span));
      return { fleet, key, x: from.x + (to.x - from.x) * share, y: from.y + (to.y - from.y) * share, from, to };
    }).filter((row): row is NonNullable<typeof row> => row !== null);
  }, [index, frame, starById]);
  const pickedStar = pick?.kind === 'star' ? starById.get(pick.id) : undefined;
  const pickedFleet = pick?.kind === 'fleet' ? placed.find((row) => row.key === pick.key) : undefined;

  return (
    <svg viewBox={`${-pad} ${-pad} ${frame.widthParsecs + pad * 2} ${frame.heightParsecs + pad * 2}`}
         className="h-full w-full" style={{ background: '#05070f' }} role="group"
         aria-label={t('spectate.mapLabel', { turn: frame.turn })}>
      {placed.filter((row) => row.to).map((row) => (
        <line key={'route' + row.key} x1={row.x} y1={row.y} x2={row.to!.x} y2={row.to!.y}
              stroke={colorOf.get(row.fleet.slot)} strokeWidth={0.06} strokeDasharray="0.25 0.2" opacity={0.7} />
      ))}
      {frame.stars.map((star) => {
        const owners = star.owners;
        const open = () => onPick({ kind: 'star', id: star.id });
        return (
          <g key={star.id} role="button" tabIndex={0} aria-label={star.name}
             className="group cursor-pointer outline-none" onClick={open} onKeyDown={pressed(open)}>
            {/* Невидимый круг побольше — чтобы в звезду было легко попасть и пальцем. Он же — рамка
                фокуса с клавиатуры: рамка браузера в SVG меряется единицами карты и раздувается в
                белое пятно на полгалактики. */}
            <circle cx={star.x} cy={star.y} r={0.9} fill="transparent" strokeWidth={0.06}
                    className="group-focus-visible:stroke-[#f2f5ff]" />
            {owners.length > 0 ? (
              <circle cx={star.x} cy={star.y} r={star.special ? 0.75 : 0.55} fill="none"
                      stroke={colorOf.get(owners[0])} strokeWidth={0.14}
                      strokeDasharray={owners.length > 1 ? '0.3 0.15' : undefined} />
            ) : null}
            <circle cx={star.x} cy={star.y} r={star.special ? 0.42 : 0.26}
                    fill={STAR_HEX[star.starColor ?? ''] ?? '#f2f5ff'} />
            {star.monster ? (
              <text x={star.x - 0.55} y={star.y - 0.45} fontSize={0.6} fill="#ff4b3e">◆</text>
            ) : null}
            <text x={star.x} y={star.y + 1.05} fontSize={0.5} textAnchor="middle"
                  fill={owners.length > 0 ? colorOf.get(owners[0]) : '#8a8f9c'}>
              {star.name}
              {owners.map((slot) => ownerGlyph(colorOf.get(slot))).join('')}
            </text>
          </g>
        );
      })}
      {pickedStar ? (
        <circle cx={pickedStar.x} cy={pickedStar.y} r={1.0} fill="none" stroke="#f2f5ff"
                strokeWidth={0.08} strokeDasharray="0.2 0.12" pointerEvents="none" />
      ) : null}
      {placed.map((row) => {
        const color = colorOf.get(row.fleet.slot);
        const size = 0.32;
        const points = `${row.x - size},${row.y - size * 0.8} ${row.x + size},${row.y} ${row.x - size},${row.y + size * 0.8}`;
        const open = () => onPick({ kind: 'fleet', key: row.key });
        return (
          <polygon key={'fleet' + row.key} points={points} role="button" tabIndex={0}
                   className="cursor-pointer outline-none focus-visible:stroke-[#f2f5ff]"
                   aria-label={t('spectate.fleet', { n: row.fleet.ships })}
                   fill={row.fleet.armed ? color : 'none'} stroke={color} strokeWidth={0.07}
                   pointerEvents="all" onClick={open} onKeyDown={pressed(open)}
                   data-tip={t('spectate.fleet', { n: row.fleet.ships })} />
        );
      })}
      {pickedFleet ? (
        <circle cx={pickedFleet.x} cy={pickedFleet.y} r={0.5} fill="none" stroke="#f2f5ff"
                strokeWidth={0.06} pointerEvents="none" />
      ) : null}
    </svg>
  );
}
