import type { Key } from '../../i18n';
import type { GameState } from '../../state/gameStore';

/**
 * Шаги обучения — п. 3: что новичок делает в первый час и в каком порядке.
 *
 * <b>Шаг закрывается СОСТОЯНИЕМ ПАРТИИ, а не нажатием «дальше».</b> Подсказка, которую
 * пролистывают кнопкой, читается по диагонали и ничему не учит: игрок доходит до конца
 * списка, не сделав ни одного из названных действий. Здесь же следующая подсказка
 * появляется ровно тогда, когда предыдущее действие СДЕЛАНО, — и пока оно не сделано,
 * текст никуда не девается.
 *
 * Отсюда и требование к шагу: у него должна быть примета, видимая из состояния клиента.
 * Если для нового шага такой приметы нет, шага быть не должно — иначе обучение
 * застрянет на нём навсегда.
 *
 * Порядок — не «от простого к сложному», а по нужде: сперва то, без чего ход проходит
 * впустую (наука без цели теряет очки), потом то, без чего партия не двигается
 * (закончить ход), и лишь затем расселение.
 */
export interface TutorialStep {
  /**
   * Ключи заголовка и текста — ЯВНЫЕ, а не собранные из имени шага.
   *
   * Собранный ключ (`tutorial.${id}.title`) не проверяется ничем: опечатка выходит не
   * ошибкой сборки, а пустой подсказкой в игре. Здесь же тип ключа — это перечень
   * словаря, и промах ловится на месте.
   */
  title: Key;
  text: Key;
  /**
   * Другой текст, когда игрок начал иначе (backlog-promo, пункт 26): у гостя колониальный
   * корабль есть с первого хода, и шаг «изучите и постройте его» велел бы делать сделанное.
   */
  textFor?: (state: GameState) => Key | null;
  /** Шаг сделан — по состоянию партии, а не по нажатию. */
  done: (state: GameState) => boolean;
  /**
   * Выход из выбора — field-backlog, пункт 124: одной строкой, какая автоматика снимает это
   * решение с игрока. Только в партии обучения; автоматика сама не включается — меняется лишь
   * то, что о ней знают.
   */
  exit?: Key;
  /**
   * Действия шага по одному щелчку — 26.10.2026, решение хозяина проекта: «вести по первым шагам, показывая
   * мышкой, как сделать то или иное действие, и номера шагов». Шаг — цель («выбрать науку»), действия — путь к
   * ней («открыть „Науку“» → «выбрать технологию»). Текущее — первое уместное и ещё не сделанное; сделанность
   * действия смотрит на то, что открыто сейчас, поэтому закрыл окно — указка вернётся к его открытию.
   */
  actions: TutorialAction[];
}

/** Куда показывает указка: элемент страницы (первый найденный из списка) или звезда и флот на карте. */
export type TutorialTarget =
  | { dom: (state: GameState) => string[] }
  | { star: (state: GameState) => string | null }
  | { fleet: (state: GameState) => string | null };

export interface TutorialAction {
  text: Key;
  target?: TutorialTarget;
  /** Жест указки: щелчок или двойной щелчок (звезда и планета открываются двойным). */
  gesture?: 'click' | 'double';
  /** Уместно ли действие сейчас; пусто — всегда. */
  when?: (state: GameState) => boolean;
  /** Сделано ли — по тому, что открыто сейчас; у последнего действия шага обычно пусто: его закрывает сам шаг. */
  done?: (state: GameState) => boolean;
}

/** Текущее действие шага: первое уместное и не сделанное; все сделаны — последнее уместное (ждём шага). */
export const currentAction = (step: TutorialStep, state: GameState): TutorialAction | null => {
  const fitting = step.actions.filter((action) => action.when?.(state) ?? true);
  return fitting.find((action) => !(action.done?.(state) ?? false)) ?? fitting[fitting.length - 1] ?? null;
};

/** Родная звезда игрока. */
const homeStar = (state: GameState): string | null =>
  state.players.find((player) => player.id === state.credentials?.playerId)?.homeSystemId ?? null;

/** Открыто ли что-то поверх карты: тогда по звёздам не щёлкнуть. */
const mapCovered = (state: GameState): boolean =>
  state.overlay !== 'none' || state.openedSystem !== null || state.openedColonyId !== null;

/** Свой стоящий флот, лучше у родной звезды. */
const idleFleet = (state: GameState): string | null => {
  const idle = (state.fleet?.fleets ?? []).filter((fleet) => !fleet.targetSystemId);
  return (idle.find((fleet) => fleet.starSystemId === homeStar(state)) ?? idle[0])?.id ?? null;
};

/** Ближайшая к родной неразведанная звезда — первая цель полёта. */
const nearestDark = (state: GameState): string | null => {
  const home = state.map?.systems.find((system) => system.id === homeStar(state));
  if (!home || !state.map) {
    return null;
  }
  const dark = state.map.systems.filter((system) => !system.explored);
  dark.sort((a, b) => Math.hypot(a.x - home.x, a.y - home.y) - Math.hypot(b.x - home.x, b.y - home.y));
  return dark[0]?.id ?? null;
};

/** Корабль заложен: в стройке или очереди какой-нибудь своей колонии стоит проект корабля. */
const shipQueued = (state: GameState): boolean => {
  const mine = state.credentials?.playerId;
  return (state.map?.systems ?? []).some((system) => system.planets.some((planet) =>
    planet.ownerPlayerId === mine && planet.colony != null
    && ((planet.colony.projectCode ?? '').startsWith('SHIP:')
      || (planet.colony.queue ?? []).some((project) => project.code.startsWith('SHIP:')))));
};

const dom = (...selectors: string[]) => ({ dom: () => selectors });

/** Путь к своей колонии: закрыть лишнее окно, двойной щелчок по звезде, двойной — по планете. */
const toColony = (until: (state: GameState) => boolean): TutorialAction[] => [
  {
    text: 'tutorial.act.closeResearch',
    target: dom('[data-tutorial="close-research"]'),
    when: (state) => state.overlay === 'research' && !until(state),
    done: (state) => state.overlay !== 'research',
  },
  {
    text: 'tutorial.act.openHome',
    target: { star: homeStar },
    gesture: 'double',
    when: (state) => !until(state),
    done: (state) => state.openedSystem !== null || state.openedColonyId !== null,
  },
  {
    text: 'tutorial.act.openPlanet',
    target: { dom: (state) => [`[data-planet-owner="${state.credentials?.playerId ?? ''}"]`] },
    gesture: 'double',
    when: (state) => !until(state),
    done: (state) => state.openedColonyId !== null,
  },
];

/** Закрыть окна колонии и системы — перед ходом и полётом. */
const closeWindows: TutorialAction[] = [
  {
    text: 'tutorial.act.closeColony',
    target: dom('[data-tutorial="close-colony"]'),
    when: (state) => state.openedColonyId !== null,
    done: (state) => state.openedColonyId === null,
  },
  {
    text: 'tutorial.act.closeSystem',
    target: dom('[data-tutorial="close-system"]'),
    when: (state) => state.openedSystem !== null,
    done: (state) => state.openedSystem === null,
  },
  {
    text: 'tutorial.act.closeResearch',
    target: dom('[data-tutorial="close-research"]'),
    when: (state) => state.overlay === 'research',
    done: (state) => state.overlay !== 'research',
  },
];

/** Сколько колоний у самого игрока: по ним видно, расселился он или нет. */
const ownColonies = (state: GameState): number => {
  const mine = state.credentials?.playerId;
  if (!mine || !state.map) {
    return 0;
  }
  return state.map.systems.reduce(
    (count, system) =>
      count
      + system.planets.filter(
        (planet) => planet.colony != null && planet.ownerPlayerId === mine,
      ).length,
    0,
  );
};

export const TUTORIAL_STEPS: TutorialStep[] = [
  /*
    Наука первой: до выбора цели очки исследований этого хода деваются некуда, и это
    единственная строка правой панели, которая прямо говорит «не выбрано» — а новичок
    читает её как название, а не как упрёк.
  */
  {
    title: 'tutorial.research.title',
    text: 'tutorial.research.text',
    done: (state) => Boolean(state.research?.optionCode),
    actions: [
      {
        text: 'tutorial.act.openScience',
        target: dom('[data-tutorial="open-science"]'),
        done: (state) => state.overlay === 'research',
      },
      {
        text: 'tutorial.act.pickTech',
        target: dom('[data-tutorial="research-advice"]', '[data-tutorial="research-recommended"]'),
        when: (state) => state.overlay === 'research',
      },
    ],
  },
  /*
    Колония: до неё добираются двойным щелчком дважды подряд (звезда, потом планета), и
    сам собой этот путь не находится — на карте ничто про него не говорит.
  */
  {
    title: 'tutorial.colony.title',
    text: 'tutorial.colony.text',
    exit: 'tutorial.exit.autoBuild',
    done: (state) => state.openedColonyId !== null,
    actions: toColony(() => false),
  },
  /*
    Ход: без него не происходит ничего вовсе. Стоит третьим, а не первым, нарочно — ход,
    законченный до выбора науки и до взгляда на колонию, проходит впустую.
  */
  {
    title: 'tutorial.turn.title',
    text: 'tutorial.turn.text',
    exit: 'tutorial.exit.research',
    done: (state) => (state.game?.turn ?? 1) > 1,
    actions: [
      ...closeWindows,
      { text: 'tutorial.act.endTurn', target: dom('[data-tutorial="end-turn"]'), when: (state) => !mapCovered(state) },
    ],
  },
  /*
    Корабль: галактика остаётся тёмной, пока в неё не прилетят, — разведывают только
    корабли (п. 15).
  */
  {
    title: 'tutorial.ship.title',
    text: 'tutorial.ship.text',
    done: (state) => (state.fleet?.fleets.length ?? 0) > 0,
    actions: [
      ...toColony(shipQueued),
      {
        text: 'tutorial.act.openBuild',
        target: dom('[data-tutorial="colony-build"]'),
        when: (state) => !shipQueued(state) && state.openedColonyId !== null,
        done: () => document.querySelector('[data-tutorial="build-ship"], [data-build-screen]') !== null,
      },
      {
        text: 'tutorial.act.pickShip',
        target: dom('[data-tutorial="build-ship"]'),
        when: (state) => !shipQueued(state) && state.openedColonyId !== null,
      },
      ...closeWindows.map((action) => ({ ...action, when: (state: GameState) => shipQueued(state) && (action.when?.(state) ?? true) })),
      {
        text: 'tutorial.act.waitShip',
        target: dom('[data-tutorial="end-turn"]'),
        when: (state) => shipQueued(state) && !mapCovered(state),
      },
    ],
  },
  /*
    Полёт: флот, построенный и оставленный у родной звезды, не даёт ничего. Шаг закрыт,
    когда хоть один флот получил курс.
  */
  {
    title: 'tutorial.fly.title',
    text: 'tutorial.fly.text',
    done: (state) => (state.fleet?.fleets ?? []).some((fleet) => Boolean(fleet.targetSystemId)),
    actions: [
      ...closeWindows,
      {
        text: 'tutorial.act.pickFleet',
        target: { fleet: idleFleet },
        when: (state) => !mapCovered(state),
        done: (state) => state.targetingFleetId !== null,
      },
      {
        text: 'tutorial.act.pickStar',
        target: { star: nearestDark },
        when: (state) => state.targetingFleetId !== null,
      },
    ],
  },
  /*
    Вторая колония — последняя цель обучения: с ней игрок прошёл всю петлю игры (наука →
    стройка → полёт → расселение) и дальше учится сам.
  */
  {
    title: 'tutorial.colonise.title',
    text: 'tutorial.colonise.text',
    textFor: (state) => (state.fleet?.fleets ?? []).some((fleet) =>
      fleet.composition.some((ship) => ship.role === 'COLONY'))
      ? 'tutorial.colonise.textShip'
      : null,
    done: (state) => ownColonies(state) > 1,
    actions: [
      ...closeWindows,
      {
        text: 'tutorial.act.colonise',
        target: {
          fleet: (state) => (state.fleet?.fleets ?? []).find((fleet) => !fleet.targetSystemId
            && fleet.composition.some((ship) => ship.role === 'COLONY'))?.id ?? null,
        },
        when: (state) => !mapCovered(state),
      },
    ],
  },
];
