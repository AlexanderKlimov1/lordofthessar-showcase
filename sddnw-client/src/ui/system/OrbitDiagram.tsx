import { useRef, useState } from 'react';
import { bannerGlyph } from '../race/banners';
import { ShipDefs, ShipSprite } from '../ship/shipArt';
import type { Planet, StarSystem } from '../../api/types';
import { AsteroidRing, climateColor, planetImage, planetRadius } from './planetVisuals';
import { ORBITAL_WEAPONS, OrbitalWeaponSprite } from './buildingArt';
import { useGameStore } from '../../state/gameStore';
import { t, useT, type Key } from '../../i18n';
import { hoverOnly, justTouched } from '../touch';
import { climateName, planetSizeName } from '../planetLabels';

/**
 * Схема звёздной системы — п. 4.1, разметкой окна «Star System» MOO II.
 *
 * Пропорции сняты со скриншота оригинала и держатся на нём целиком:
 *
 *  • поле — прямоугольник 840 × 480; в оригинале 455 × 260, то же отношение 1,75;
 *  • звезда стоит ровно в его центре, и она маленькая: ярче планет, но мельче их;
 *  • орбиты — полные эллипсы, сплюснутые по вертикали в 0,53 раза: система показана
 *    под углом, а не сверху, и планета обходит звезду кругом;
 *  • радиус орбиты растёт с номером ровным шагом, но начинается не от нуля — в
 *    оригинале rx = 30,5 + 34·n при полуширине поля 227,5, отсюда доли ниже. Пятая
 *    орбита занимает 88% полуширины: дальше поля уже не остаётся, а орбит в игре
 *    как раз пять — п. 4.1;
 *  • планета по величине близка к шагу между орбитами: в MOO II это крупный шар,
 *    а не точка на нитке.
 *
 * Планета сидит на своей орбите под произвольным углом, как в оригинале, а не в ряд
 * с соседями. Угол считается от номера орбиты золотым углом (137,5°): соседние орбиты
 * расходятся больше чем на треть круга, и планеты не наезжают друг на друга. Начальный
 * поворот системы взят от её идентификатора — расстановка у каждой звезды своя и не
 * меняется между перерисовками.
 *
 * <b>Колония помечена флажком цвета хозяина</b> — слева сверху от планеты, как на схеме
 * системы оригинала (`docs/moo2/colonybase-target.png`: зелёный вымпел у Земли). Без него
 * заселённую планету было не отличить от свободной: снимок у обеих один и тот же. Флажок
 * ставится и заставе, и чужой колонии — своим цветом каждого: «чья планета» читается так же,
 * как название звезды на карте галактики.
 *
 * <b>Под колониями стоит число жителей с приростом</b> (21.12.2026, просьба хозяина
 * проекта): «12 · +4 тыс.» — как в оригинале, где у планеты с колонией видно её население.
 * Прирост — тем же форматом, что и сцена колонии и списка колоний (`colony.growthShort`);
 * знак у прироста и есть примета роста или убытка, отрицательный ещё и подсвечен. У чужой
 * колонии в тумане прироста нет — остаётся одно число.
 *
 * <b>Жителей между колониями системы носят тащением</b> (п. 8, 21.12.2026, решение хозяина
 * проекта «drag → диалог»): своя колония зажимается и тянется до другой своей колонии —
 * там открывается знакомое окно переноса (`TransferDialog`) с уже выбранной целью. Тарифы
 * те же, что в окне переноса из списка колоний: внутри системы жители идут сразу и без
 * грузовиков (правило MOO II). Кольцо вокруг цели подсвечивает только годную цель — цвет
 * тут не единственный признак: кольцо видно, только пока тащат, и исчезает при отпускании.
 * Клавиатуре тащение недоступно — ей остаётся перенос из списка колоний.
 *
 * Подписей имён у планет нет: в MOO II их тоже нет — планету называет карточка, которая
 * всплывает при наведении (`PlanetInfo`, `onHover`). Системной подсказки браузера у
 * планеты нет: она легла бы поверх карточки и повторила бы её первую строку.
 */

/** В какой половине поля стоит указатель — карточка планеты встаёт в ДРУГУЮ. */
export type FieldSide = 'left' | 'right';

/** Поле схемы в единицах viewBox; отношение сторон — как в оригинале. */
const FIELD_WIDTH = 840;
const FIELD_HEIGHT = 480;
const CENTER_X = FIELD_WIDTH / 2;
const CENTER_Y = FIELD_HEIGHT / 2;

/** Радиус первой орбиты и шаг до следующей — долями полуширины поля, как в оригинале. */
const ORBIT_BASE = 0.134 * CENTER_X;
const ORBIT_STEP = 0.1495 * CENTER_X;
/** Во сколько раз орбита сплюснута по вертикали — наклон системы к наблюдателю. */
const ORBIT_TILT = 0.53;
/** Золотой угол: им разводятся планеты соседних орбит. */
const GOLDEN_ANGLE = 137.5;

/** Звезда: искра вчетверо мельче планеты, вокруг — свечение и четыре луча. */
const STAR_CORE = 9;
const STAR_GLOW = 26;

const orbitRx = (orbit: number): number => ORBIT_BASE + ORBIT_STEP * orbit;

/** Поворот всей системы — от её идентификатора, чтобы у каждой звезды он был свой. */
const systemPhase = (id: string): number => {
  let hash = 0;
  for (let index = 0; index < id.length; index += 1) {
    hash = (hash * 31 + id.charCodeAt(index)) % 360;
  }
  return hash;
};

/** Где на схеме стоит планета — в единицах её `viewBox`. */
interface PlanetSpot {
  cx: number;
  cy: number;
}

/**
 * Перетаскивание жителей по схеме системы — п. 8 (21.12.2026). Задаётся сценой, а не
 * вычисляется здесь: зритель (`SpectateScreen`) той же схемой смотрит партию, и тащить
 * жителей в ней нельзя.
 */
export interface OrbitDrag {
  /** Можно ли зажать эту планету — своя колония, откуда есть кого везти. */
  canDrag: (planet: Planet) => boolean;
  /** Можно ли отпустить на этой планете — своя колония, не источник. */
  canDrop: (from: Planet, to: Planet) => boolean;
  /** Отпустили на годной цели — сцена открывает окно переноса. */
  drop: (from: Planet, to: Planet) => void;
}

export function OrbitDiagram({
  system,
  selectedPlanetId,
  onSelect,
  onOpen,
  onHover,
  ownerColor,
  drag,
}: {
  system: StarSystem;
  selectedPlanetId: string | null;
  onSelect: (planetId: string) => void;
  /** Двойной клик по планете — вход на экран управления колонией (п. 4.1). */
  onOpen: (planetId: string) => void;
  /**
   * Указатель пришёл на планету или ушёл с неё — п. 4.1: по нему всплывает и гаснет
   * карточка планеты. `side` — половина поля, где стоит указатель: карточка встаёт в
   * другую, чтобы не закрыть ту самую планету, на которую смотрят.
   */
  onHover?: (planetId: string | null, side: FieldSide) => void;
  /**
   * Цвет хозяина колонии. Без него цвет берётся у игроков партии за столом; зритель
   * (`SpectateScreen`) за столом не сидит и называет хозяев сам.
   */
  ownerColor?: (ownerId: string) => string | null;
  /** Тащение жителей — п. 8; без пропа (зритель) схемы просто не тащатся. */
  drag?: OrbitDrag;
}) {
  const phase = systemPhase(system.id);
  const players = useGameStore((state) => state.players);
  const colorOf = (planet: Planet): string | null => ownerColor
    ? ownerColor(planet.ownerPlayerId ?? '')
    : players.find((player) => player.id === planet.ownerPlayerId)?.color ?? null;
  useT();

  /*
    Тащение — п. 8. Нажатая колония запоминается до движения: пока не сдвинулась, это ещё
    щелчок, и планета разбирает его сама. Пошла за указателем — рисуем нить и кольцо цели,
    отпустилась над годной колонией — зовём `drag.drop`. Захват указателя (`setPointerCapture`)
    держит события при себе и за краем окна: тащат хоть до карты галактики, а «отпустил»
    всё равно придёт сюда, и тащение не повиснет.
  */
  const svgRef = useRef<SVGSVGElement | null>(null);
  const pressed = useRef<{ planet: Planet; x: number; y: number } | null>(null);
  const [dragged, setDragged] = useState<{ from: Planet; x: number; y: number; over: Planet | null } | null>(null);

  // Координаты указателя в единицах поля: схема ВПИСЫВАЕТСЯ в окно с сохранением пропорций
  // (`preserveAspectRatio`), и по бокам остаются поля — их и снимает пересчёт.
  const fieldPoint = (clientX: number, clientY: number): PlanetSpot => {
    const box = svgRef.current?.getBoundingClientRect();
    if (!box) {
      return { cx: CENTER_X, cy: CENTER_Y };
    }
    const scale = Math.min(box.width / FIELD_WIDTH, box.height / FIELD_HEIGHT);
    return {
      cx: (clientX - box.left - (box.width - FIELD_WIDTH * scale) / 2) / scale,
      cy: (clientY - box.top - (box.height - FIELD_HEIGHT * scale) / 2) / scale,
    };
  };

  const pressPlanet = drag
    ? (planet: Planet, event: React.PointerEvent) => {
        if (!drag.canDrag(planet)) {
          return;
        }
        pressed.current = { planet, x: event.clientX, y: event.clientY };
      }
    : undefined;

  return (
    /*
      Схема ВПИСЫВАЕТСЯ в отведённое поле, а не растягивает его. Прежде она считала свою
      высоту от ширины (`h-auto w-full`) и тем задавала высоту всему окну — окно от этого
      открывалось с полосой прокрутки. Теперь размер даёт поле, а `viewBox` с обычным
      `preserveAspectRatio` держит пропорции 1,75 внутри него: остаток ширины уходит в поля
      по краям, как у картины в раме.
    */
    <svg
      ref={svgRef}
      viewBox={`0 0 ${FIELD_WIDTH} ${FIELD_HEIGHT}`}
      className="h-full w-full"
      style={{ cursor: dragged ? 'grabbing' : undefined }}
      aria-label={t('orbit.aria', { name: system.name ?? '' })}
      onPointerMove={(event) => {
        const press = pressed.current;
        if (!press) {
          return;
        }
        // Порог отличает щелчок от тащения: не сдвинулась — пусть планета разбирает щелчок.
        // Захват указателя берётся только здесь, при начале тащения: возьми его раньше — и
        // простой щелчок доставался бы схеме, а не планете под ней.
        if (
          dragged === null
          && Math.hypot(event.clientX - press.x, event.clientY - press.y) < 6
        ) {
          return;
        }
        if (dragged === null) {
          svgRef.current?.setPointerCapture(event.pointerId);
        }
        const at = fieldPoint(event.clientX, event.clientY);
        setDragged({
          from: press.planet,
          x: at.cx,
          y: at.cy,
          over: planetAt(system.planets, phase, at.cx, at.cy),
        });
      }}
      onPointerUp={(event) => {
        const press = pressed.current;
        pressed.current = null;
        const active = dragged;
        setDragged(null);
        if (!press || !active) {
          return;
        }
        const at = fieldPoint(event.clientX, event.clientY);
        const over = planetAt(system.planets, phase, at.cx, at.cy);
        if (over && drag && drag.canDrop(press.planet, over)) {
          drag.drop(press.planet, over);
        }
      }}
      // Отозванный указатель (смена окна, второе касание) не «отпускает» тащение — его
      // просто снимают: ни нити, ни кольца, ни окна переноса.
      onPointerCancel={() => {
        pressed.current = null;
        setDragged(null);
      }}
    >
      <defs>
        <radialGradient id="star-core">
          <stop offset="0%" stopColor="#ffffff" />
          <stop offset="45%" stopColor={system.colorHex} />
          <stop offset="100%" stopColor={system.colorHex} stopOpacity="0" />
        </radialGradient>
        <ShipDefs />
      </defs>

      {/* Орбиты идут первыми: в оригинале планета перекрывает линию, а не наоборот. */}
      {system.planets.map((planet) => {
        const rx = orbitRx(planet.orbit);
        return (
          <ellipse
            key={planet.id}
            cx={CENTER_X}
            cy={CENTER_Y}
            rx={rx}
            ry={rx * ORBIT_TILT}
            fill="none"
            stroke={planet.id === selectedPlanetId ? '#7dd3fc' : '#243049'}
            strokeWidth={1}
            strokeDasharray="3 4"
          />
        );
      })}

      <Star color={system.colorHex} code={system.color} />

      {system.planets.map((planet) => (
        <PlanetOnOrbit
          key={planet.id}
          planet={planet}
          spot={goldenSpot(planet, phase)}
          selected={planet.id === selectedPlanetId}
          ownerColor={planet.ownerPlayerId ? colorOf(planet) : null}
          onSelect={onSelect}
          onOpen={onOpen}
          onHover={onHover}
          onPress={pressPlanet ? (event) => pressPlanet(planet, event) : undefined}
          grabbable={pressPlanet !== undefined && drag !== undefined && drag.canDrag(planet)}
        />
      ))}

      {/*
        Нить тащения поверх планет (п. 8): от зажатой колонии к указателю, а на годной
        цели — кольцо. События эта графика не ловит: под ней должна чувствоваться
        следующая планета.
      */}
      {dragged && drag ? (
        <g pointerEvents="none">
          <line
            x1={goldenSpot(dragged.from, phase).cx}
            y1={goldenSpot(dragged.from, phase).cy}
            x2={dragged.x}
            y2={dragged.y}
            stroke="#7dd3fc"
            strokeWidth={2}
            strokeDasharray="7 7"
            opacity={0.85}
          />
          {dragged.over && drag.canDrop(dragged.from, dragged.over) ? (
            <DropRing planet={dragged.over} phase={phase} />
          ) : null}
        </g>
      ) : null}
    </svg>
  );
}

/**
 * Кольцо на планете-цели тащения (п. 8): пунктирное и зелёное — чтобы не спутать со
 * скобками выбора (те прямые и голубые). Живёт, только пока тащат: знак «сюда можно
 * отпустить», а не «эта планета выбрана».
 */
function DropRing({ planet, phase }: { planet: Planet; phase: number }) {
  const { cx, cy } = goldenSpot(planet, phase);
  const radius = planetRadius(planet.size);
  return (
    <circle
      cx={cx}
      cy={cy}
      r={radius + 10}
      fill="none"
      stroke="#86efac"
      strokeWidth={2.5}
      strokeDasharray="4 6"
    />
  );
}

/**
 * Звезда системы. В MOO II она заметно мельче планет: центр отдан не ей, а орбитам,
 * и на месте звезды стоит белая искра с расходящимися лучами.
 */
function Star({ color, code }: { color: string; code: string }) {
  /*
    Подсказка о цвете звезды (09.10.2026, решение хозяина проекта) — пункт 132: цвет говорит о
    планетах (`StarColorOdds` на сервере), и сказать это стоит там, где на звезду смотрят. Атрибут `data-tip`
    рисует игровая подсказка (`GlobalTooltip`), а не браузер; невидимый круг пошире искры
    ловит наведение — сама искра в несколько точек.
  */
  // Цвет в словаре со строчной буквы («жёлтая») — подсказка начинается с заглавной.
  const title = t('star.tip.title', { colour: t(`star.colour.${code}` as Key) });
  const tip = `${title.charAt(0).toUpperCase()}${title.slice(1)}\n${t('star.tip.WHITE')}\n${t('star.tip.YELLOW')}\n${t('star.tip.RED')}`;
  return (
    <g data-tip={tip}>
      <circle cx={CENTER_X} cy={CENTER_Y} r={STAR_GLOW} fill="transparent" />
      <circle cx={CENTER_X} cy={CENTER_Y} r={STAR_GLOW} fill="url(#star-core)" opacity={0.55} />
      <path
        d={
          `M ${CENTER_X - STAR_GLOW} ${CENTER_Y} H ${CENTER_X + STAR_GLOW} ` +
          `M ${CENTER_X} ${CENTER_Y - STAR_GLOW} V ${CENTER_Y + STAR_GLOW}`
        }
        stroke={color}
        strokeWidth={1.5}
        opacity={0.7}
      />
      <circle cx={CENTER_X} cy={CENTER_Y} r={STAR_CORE} fill={color} />
    </g>
  );
}

/** Место планеты по золотому углу — там, где она стоит, если ей ничто не мешает. */
function goldenSpot(planet: Planet, phase: number): PlanetSpot {
  return spotAt(planet.orbit, phase + GOLDEN_ANGLE * planet.orbit);
}

function spotAt(orbit: number, degrees: number): PlanetSpot {
  const rx = orbitRx(orbit);
  const angle = (degrees * Math.PI) / 180;
  return { cx: CENTER_X + rx * Math.cos(angle), cy: CENTER_Y + rx * ORBIT_TILT * Math.sin(angle) };
}

/**
 * Планета под точкой поля — для тащения (п. 8): события «на планете» не годятся, нить
 * летит поверх и перехватывала бы наведение сама на себя. Пояс астероидов цель не
 * становится: колонии на нём не бывает, а целился бы весь эллипс.
 */
function planetAt(planets: Planet[], phase: number, x: number, y: number): Planet | null {
  let best: Planet | null = null;
  let bestDistance = Number.POSITIVE_INFINITY;
  for (const planet of planets) {
    if (planet.climate === 'ASTEROID_BELT') {
      continue;
    }
    const spot = goldenSpot(planet, phase);
    const distance = Math.hypot(x - spot.cx, y - spot.cy);
    if (distance <= planetRadius(planet.size) + 14 && distance < bestDistance) {
      best = planet;
      bestDistance = distance;
    }
  }
  return best;
}

function PlanetOnOrbit({
  planet,
  spot,
  selected,
  ownerColor,
  onSelect,
  onOpen,
  onHover,
  onPress,
  grabbable,
}: {
  planet: Planet;
  /** Где стоит планета — по золотому углу от номера орбиты. */
  spot: PlanetSpot;
  selected: boolean;
  /** Цвет хозяина планеты; пусто — планета ничья, и флажка нет. */
  ownerColor: string | null;
  onSelect: (planetId: string) => void;
  onOpen: (planetId: string) => void;
  onHover?: (planetId: string | null, side: FieldSide) => void;
  /** Зажатие планеты для тащения жителей — п. 8; пусто — планета не тащится. */
  onPress?: (event: React.PointerEvent) => void;
  /** Эту планету можно зажать — курсор «брать», а не «указывать». */
  grabbable: boolean;
}) {
  const rx = orbitRx(planet.orbit);
  const ry = rx * ORBIT_TILT;
  const { cx, cy } = spot;
  const radius = planetRadius(planet.size);
  const belt = planet.climate === 'ASTEROID_BELT';
  const image = planetImage(planet.climate, planet.id);
  /*
    Половина поля считается по УКАЗАТЕЛЮ, а не по центру планеты: пояс астероидов — это
    вся орбита целиком, и центра, по которому судить, у него нет. У клавиатуры указателя
    нет вовсе — там судит место самой планеты.
  */
  const sideOf = (clientX: number, target: Element): FieldSide => {
    const box = target.closest('svg')?.getBoundingClientRect();
    return box && clientX < box.left + box.width / 2 ? 'left' : 'right';
  };
  const ownSide: FieldSide = cx < CENTER_X ? 'left' : 'right';

  return (
    <g
      className={grabbable ? 'cursor-grab' : 'cursor-pointer'}
      // Чья колония — указке обучения: «двойной щелчок по своей планете» (26.10.2026).
      data-planet-owner={planet.colony ? planet.ownerPlayerId : undefined}
      // Зажатие — только начало тащения (п. 8): пока указатель не сдвинулся, это обычный
      // щелчок, и планета разбирает его как раньше.
      onPointerDown={onPress}
      onClick={(event) => {
        // Касание (пункт 60): наведения у пальца нет, и карточку планеты показывает само
        // касание — она остаётся, пока не коснулись другой планеты.
        if (justTouched()) {
          onHover?.(planet.id, sideOf(event.clientX, event.currentTarget));
        }
        onSelect(planet.id);
      }}
      onDoubleClick={() => onOpen(planet.id)}
      onMouseEnter={hoverOnly((event: React.MouseEvent<SVGGElement>) =>
        onHover?.(planet.id, sideOf(event.clientX, event.currentTarget)))}
      onMouseLeave={hoverOnly(() => onHover?.(null, ownSide))}
      onFocus={hoverOnly(() => onHover?.(planet.id, ownSide))}
      onBlur={hoverOnly(() => onHover?.(null, ownSide))}
      role="button"
      aria-label={`${planet.name} — ${planetSizeName(planet.size, planet.sizeLabel)}, ${climateName(planet.climate, planet.climateLabel)}`}
      tabIndex={0}
      onKeyDown={(event) => {
        if (event.key === 'Enter' || event.key === ' ') {
          onSelect(planet.id);
        }
      }}
    >
      {belt ? (
        <>
          <AsteroidRing
            cx={CENTER_X}
            cy={CENTER_Y}
            rx={rx}
            ry={ry}
            color={climateColor(planet.climate)}
            selected={selected}
          />
          {/* По россыпи камней не попасть мышью, поэтому целится сама орбита. */}
          <ellipse
            cx={CENTER_X}
            cy={CENTER_Y}
            rx={rx}
            ry={ry}
            fill="none"
            stroke="transparent"
            strokeWidth={22}
          />
        </>
      ) : image ? (
        /*
          Снимок настоящего тела — `planetImage`. Прозрачность за диском уже вырезана в самом
          файле, поэтому ни маски, ни `clipPath` здесь не нужно: квадрат снимка и есть
          кружок планеты.
        */
        <image
          href={image}
          x={cx - radius}
          y={cy - radius}
          width={radius * 2}
          height={radius * 2}
          preserveAspectRatio="xMidYMid meet"
        />
      ) : (
        <circle cx={cx} cy={cy} r={radius} fill={climateColor(planet.climate)} />
      )}

      {planet.homeworld ? (
        <circle cx={cx} cy={cy} r={radius + 5} fill="none" stroke="#ffd447" strokeWidth={1.5} />
      ) : null}

      {selected && !belt ? <SelectionBrackets cx={cx} cy={cy} radius={radius} /> : null}

      {ownerColor ? <OwnerFlag cx={cx} cy={cy} radius={belt ? 8 : radius} color={ownerColor} /> : null}
      {ownerColor && !belt && planet.defenceCodes && planet.defenceCodes.length > 0 ? (
        <DefenceMarks cx={cx} cy={cy} radius={radius} codes={planet.defenceCodes} color={ownerColor} />
      ) : null}
      {planet.ownerPlayerId && !belt ? (
        <PopulationMark cx={cx} cy={cy} radius={radius} planet={planet} />
      ) : null}
    </g>
  );
}

/**
 * Число жителей колонии под планетой и прирост — «12 · +4 тыс.» (21.12.2026): в оригинале у
 * планеты с колонией население видно прямо на схеме, и в нашей сцене системы решают одним
 * взглядом, где растут люди, не открывая карточку. Прирост — форматом сцен колонии
 * (`colony.growthShort`); минус подсвечен, но и без цвета знак читается — цвет не единственный
 * признак. Мышь подпись не ловит: щелчок остаётся планете.
 */
function PopulationMark({ cx, cy, radius, planet }: {
  cx: number; cy: number; radius: number; planet: Planet;
}) {
  const growth = planet.colony?.growthK;
  const population = planet.population ?? 0;
  const growthText = growth === undefined
    ? ''
    : ' · ' + t('colony.growthShort', { n: growth > 0 ? `+${growth}` : `${growth}` });
  return (
    <text
      x={cx}
      y={cy + radius + 15}
      textAnchor="middle"
      fontSize={14}
      fill={growth !== undefined && growth < 0 ? '#f87171' : '#d6dde8'}
      pointerEvents="none"
    >
      {`${population}${growthText}`}
    </text>
  );
}

/** Орбитальная лестница — старшая заменяет младших (OrbitalDefenceRules), рисуется одна. */
const ORBITAL_LADDER = ['star-fortress', 'battle-station', 'star-base'];
/**
 * Наземное оружие — батарея под планетой. Ракетная база и гарнизон истребителей — платформы на орбите
 * (22.10.2026, как в MOO II) и рисуются слева над планетой своими знаками ({@link OrbitalWeaponSprite}).
 */
const GROUND_WEAPONS = ['ground-batteries'];

/**
 * Оборона планеты у самой планеты — п. 8, п. 11 (15.10.2026, как в оригинале: звёздная база видна на
 * схеме системы глазом, а не только строкой в карточке). Коды приходят с сервера
 * (`Planet.defenceCodes`): у своей колонии — всё построенное, у чужой — то, что видно сквозь туман.
 * Старшая орбитальная платформа — рисунком своего корпуса справа от планеты, ракетная база и гарнизон
 * истребителей — платформами слева над ней, наземные батареи — батареей под ней, планетарный щит — светлым
 * кольцом вокруг диска. Мышь знаки не ловят.
 */
function DefenceMarks({ cx, cy, radius, codes, color }: {
  cx: number; cy: number; radius: number; codes: string[]; color: string;
}) {
  const orbital = ORBITAL_LADDER.find((code) => codes.includes(code));
  const ground = codes.some((code) => GROUND_WEAPONS.includes(code));
  const platforms = (ORBITAL_WEAPONS as readonly string[]).filter((code) => codes.includes(code));
  const platformScale = Math.max(0.6, radius / 40);
  const shield = codes.some((code) => code.startsWith('planetary-') && code.endsWith('-shield'));
  const station = Math.max(44, radius * 1.3);
  return (
    <g pointerEvents="none">
      {shield ? (
        <circle cx={cx} cy={cy} r={radius + 9} fill="none" stroke="#9fd8ff" strokeOpacity={0.75}
          strokeWidth={2.5} strokeDasharray="6 4" />
      ) : null}
      {orbital ? (
        <ShipSprite hullCode={orbital} hullSize={1} color={color}
          cx={cx + radius + station * 0.7} cy={cy - radius * 0.35} size={station} />
      ) : null}
      {platforms.map((code, i) => (
        <g key={code} transform={`translate(${cx - radius - 18 * platformScale} ${cy - radius * 0.6 + i * 22 * platformScale}) scale(${platformScale})`}>
          <OrbitalWeaponSprite code={code} />
        </g>
      ))}
      {ground ? (
        <ShipSprite hullCode="planetary-battery" hullSize={1} color={color}
          cx={cx + radius * 0.55} cy={cy + radius + 12} size={Math.max(22, radius * 0.6)} />
      ) : null}
    </g>
  );
}

/**
 * Флажок хозяина — древко слева сверху от планеты и вымпел, смотрящий вправо, как на схеме
 * системы оригинала. Вымпел — цветом империи, древко светлое: на тёмном поле оно и держит
 * флажок видимым, какого бы цвета ни была империя. Мышь флажок не ловит — щелчок остаётся
 * планете.
 */
function OwnerFlag({ cx, cy, radius, color }: { cx: number; cy: number; radius: number; color: string }) {
  // Знак знамени на вымпеле — пункт 168: хозяин читается и без цвета. На флажке он стоит
  // ВСЕГДА (09.10.2026, решение хозяина проекта): вымпел без знака читался пустым, а пестроты
  // на схеме системы, ради которой знаки на карте выключаемы (пункт 202), он не добавляет.
  const glyph = bannerGlyph(color);
  // Размер — в единицах поля 840 × 480, которое окно системы ужимает вдвое: мельче
  // тридцати единиц флажок терялся среди уголков выбора и кольца родного мира.
  const baseX = cx - radius * 0.85;
  const baseY = cy - radius * 0.2;
  const height = Math.max(34, radius * 1.6);
  const topY = baseY - height;
  const pennant = Math.max(24, radius * 1.1);
  return (
    <g pointerEvents="none">
      <line x1={baseX} y1={baseY} x2={baseX} y2={topY} stroke="#d6dde8" strokeWidth={2.5} />
      <polygon
        points={`${baseX},${topY} ${baseX + pennant},${topY + pennant * 0.36} ${baseX},${topY + pennant * 0.72}`}
        fill={color}
        stroke="#05070f"
        strokeWidth={1.2}
      />
      {glyph ? (
        <text x={baseX + pennant * 0.36} y={topY + pennant * 0.36} fontSize={pennant * 0.42}
              textAnchor="middle" dominantBaseline="central" fill="#05070f">
          {glyph}
        </text>
      ) : null}
    </g>
  );
}

/**
 * Выбранная планета в MOO II обведена не кольцом, а четырьмя уголками по краям —
 * так рамка не сливается с кружком планеты и с линией орбиты под ней.
 */
function SelectionBrackets({ cx, cy, radius }: { cx: number; cy: number; radius: number }) {
  const offset = radius + 9;
  const arm = 9;

  return (
    <g fill="none" stroke="#7dd3fc" strokeWidth={2}>
      {[
        [-1, -1],
        [1, -1],
        [-1, 1],
        [1, 1],
      ].map(([dx, dy]) => (
        <path
          key={`${dx} ${dy}`}
          d={
            `M ${cx + dx * offset} ${cy + dy * (offset - arm)} ` +
            `L ${cx + dx * offset} ${cy + dy * offset} ` +
            `L ${cx + dx * (offset - arm)} ${cy + dy * offset}`
          }
        />
      ))}
    </g>
  );
}
