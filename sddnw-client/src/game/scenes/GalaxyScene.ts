import { ownerGlyph } from '../../ui/glyphs';
import Phaser from 'phaser';
import type { FleetGroup, ForeignFleet, GalaxyMap, Player, StarSystem } from '../../api/types';
import { t } from '../../i18n';
import { gameEvents, type ScreenCourse } from '../../events/gameEvents';
import { MAP_INSET_ATTRIBUTE, sidePanelWidthPx } from '../../ui/layout';
import { STAR_TEXTURE_SIZE, ensureDustTexture, ensureStarTexture } from './starArt';
import { ensureMonsterTexture } from './monsterArt';
import { setMapLocator, type MapPointKind, type PagePoint } from '../mapPoints';

/**
 * Высота поля галактики в мировых пикселях — опорное поле Huge: 27 парсеков.
 * Ширина берётся из пропорций окна карты, поэтому поле любого размера галактики
 * занимает свободную от панелей область целиком: меняется не размер окна, а плотность
 * звёзд в нём.
 */
const WORLD_HEIGHT = 1600;

/** Радиус звезды на экране — п. 11.3. Держится постоянным на любом масштабе. */
const STAR_RADIUS = 3;

/** Цвет звезды под курсором: подсвеченная звезда белеет, как и прежде. */
const STAR_HOVER_HEX = '#ffffff';

/**
 * Насколько дальние звёзды фона отстают от карты при протяжке: они «дальше» звёзд игры,
 * и лёгкий параллакс это показывает. Ноль — фон стоит, единица — едет вместе с картой.
 */
const DUST_PARALLAX = 0.25;

/** Глубина фона дальних звёзд: над заливкой поля, под кольцами и звёздами. */
const DUST_DEPTH = 0.5;

/**
 * Радиус зоны клика: сама звезда слишком мелкая, чтобы попадать по ней курсором. 12, а не 9
 * (field-backlog, пункт 172): цель не мельче пальца — 24 точки поперёк. Звезда держит
 * экранный размер при любом масштабе, поэтому и зона на экране одна и та же.
 */
const HIT_RADIUS = 12;

/** Отступ подписи под звездой в экранных пикселях. */
const LABEL_OFFSET = 6;

/**
 * Значок флота — треугольник высотой FLEET_SIZE у звезды, где флот стоит (п. 8).
 * Треугольник взят не случайно: круг на карте — звезда, и второй круг рядом читался бы
 * спутником, а не кораблями. Смотрит он ВПРАВО, как в оригинале, и у флота без оружия
 * (колониальный корабль, застава, транспорт) он полый: по карте сразу видно, где стоит
 * сила, а где беззащитный груз.
 */
// 14, а не 9 (backlog-promo, пункт 28): девятипиксельный треугольник у подписи звезды новичок
// не находил вовсе, хотя обучение посылало его именно туда.
const FLEET_SIZE = 14;

/** Куда от звезды отходит значок флота, экранные пиксели: вправо и вверх. */
const FLEET_OFFSET = 12;

/** Радиус зоны клика по значку флота: шире самого значка — по нему попадают с первого раза. */
const FLEET_HIT_RADIUS = 14;

/**
 * Во сколько раз ужат значок сторожа: текстура нарисована вдвое крупнее показа, чтобы на
 * экране с плотными пикселями силуэт чудища не мылился.
 */
const MONSTER_ICON_SCALE = 0.5;

/** Глубина значка флота: выше звезды и её колец, ниже подписей. */
const FLEET_DEPTH = 3.5;

/**
 * Линия к системе назначения — п. 8. Зелёная сплошная, если топлива хватит, красная
 * пунктирная, если нет.
 *
 * Пока курсор не подведён к звезде, линии нет вовсе: она вела бы в пустоту и говорила бы
 * о цели, которой ещё не выбрано.
 */
const COURSE_REACHABLE = 0x4ade80;
const COURSE_UNREACHABLE = 0xf87171;

/** Толщина линии курса и длина штриха с промежутком — в экранных пикселях. */
const COURSE_WIDTH = 1;
const COURSE_DASH = 6;
const COURSE_GAP = 5;

/** Глубина линии курса: поверх звёзд, под значками флотов. */
const COURSE_DEPTH = 3.2;

/**
 * Кегль подписи звезды в экранных пикселях для самой разреженной галактики (Small).
 *
 * 27, а не 18 (30.09.2026, решение хозяина проекта): по названиям на карте ищут, куда
 * слать флот, а мелкая подпись поверх пыли дальних звёзд читалась с трудом. Подписей,
 * которым не хватит места, от этого станет больше — раскладка (`layoutLabels`) их прячет,
 * а приближение карты возвращает.
 */
const LABEL_FONT_SIZE = 27;

/**
 * Насколько подпись мельче опорного кегля. Окно карты одно на все размеры галактики,
 * поэтому чем крупнее галактика, тем гуще в нём звёзды и тем меньше места под названия.
 */
const LABEL_FONT_SCALE: Record<string, number> = {
  HUGE: 0.7,
  LARGE: 0.8,
  MEDIUM: 0.9,
};

/** Зазор между соседними подписями в экранных пикселях: вплотную они читаются как одна. */
const LABEL_GAP = 3;

/**
 * Куда подпись сдвигается, если под звездой её место занято: доли собственной ширины
 * вбок и целые высоты строки вниз. Порядок — от лучшего варианта к худшему, поэтому
 * подпись отходит от звезды только когда центральное место занято.
 */
const LABEL_SHIFTS = [0, -0.35, 0.35, -0.7, 0.7];
const LABEL_ROWS = [0, 1, 2];

/** Глубина подписи и её же под курсором: подсвеченная должна лечь поверх соседних. */
const LABEL_DEPTH = 4;
const LABEL_HOVER_DEPTH = 6;

const MAX_ZOOM = 5;

/**
 * Отступ звёзд от края поля — внутри самого поля, а не вокруг него.
 *
 * Раньше на столько же расширялась область камеры, и при масштабе «вся галактика» вокруг
 * поля оставались чёрные полосы: камера показывала больше, чем занимает поле. Теперь поле
 * занимает окно карты целиком, а от края его берегутся сами звёзды — крайняя звезда стоит
 * не в нулевом парсеке экрана, и её подпись не срезается краем окна.
 */
const STAR_MARGIN = 24;

/**
 * Полоса справа, которую карта не занимает: там во всю высоту экрана стоит SidePanel.
 * Ровно ширина панели, без зазора: зазор был чёрной полосой между картой и панелью.
 *
 * Спрашивается КАЖДЫЙ РАЗ, а не запоминается числом: ширина панели растёт вместе с
 * размером текста (п. 11.1), а смена масштаба шлёт сцене то же событие, что и смена
 * размера окна, — запомненное значение оставило бы карту под панелью.
 */
const sidePanelInset = (): number => sidePanelWidthPx();

/** Предельный интервал между кликами по одной звезде, который считается двойным. */
const DOUBLE_CLICK_MS = 320;

/**
 * Допуск смещения курсора в пикселях, до которого нажатие ещё считается кликом.
 * Панорама карты идёт тем же указателем, и без допуска протяжка, закончившаяся
 * на звезде, срабатывала бы как клик по ней.
 */
const CLICK_DRAG_TOLERANCE = 4;

/**
 * Движок помечен на уничтожение. Свойство существует в рантайме Phaser,
 * но отсутствует в его файле типов, поэтому читаем его через узкий каст.
 */
const isBeingDestroyed = (game: Phaser.Game): boolean =>
  (game as Phaser.Game & { pendingDestroy?: boolean }).pendingDestroy === true;

/** Особая звезда и занятые системы подписываются в первую очередь — их названия важнее прочих. */
const labelPriority = (view: LabeledStarView): number => {
  if (view.system.special) {
    return 0;
  }
  return view.ownerRing ? 1 : 2;
};

interface StarView {
  system: StarSystem;
  /** Звезда рисунком (`starArt`): объёмное ядро, ореол и лучи крестом. */
  star: Phaser.GameObjects.Image;
  /** Подпись есть только у разведанной системы: у остальных названия нет. */
  label: Phaser.GameObjects.Text | null;
  ownerRing: Phaser.GameObjects.Arc | null;
  specialRing: Phaser.GameObjects.Arc | null;
  /** Кольцо сторожа: систему стережёт чудище — п. 11.1. */
  monsterRing: Phaser.GameObjects.Arc | null;
  /** Значок сторожа — рисунок его тела слева сверху от звезды; только у разведанной. */
  monsterIcon: Phaser.GameObjects.Image | null;
  /** Флажок метки наставника (пункт 184): справа сверху, цветом лампы — «сюда стоит посмотреть». */
  markFlag: Phaser.GameObjects.Text | null;
  /**
   * Метка сканера: в неразведанной системе кто-то есть — п. 15.
   *
   * Сканеры показывают присутствие, но не состав: звезда остаётся безымянной, а метка
   * говорит только «там кто-то есть». Разведать систему может лишь флот.
   */
  scannerRing: Phaser.GameObjects.Arc | null;
  /** Подпись убрана раскладкой: на этом масштабе она перекрыла бы соседнюю. */
  hiddenByLayout: boolean;
}

/** Звезда с подписью: раскладка названий работает только с такими. */
interface LabeledStarView extends StarView {
  label: Phaser.GameObjects.Text;
}

const isLabeled = (view: StarView): view is LabeledStarView => view.label !== null;

/** Значок флота на карте и сам флот, состав которого откроется по нажатию. */
interface FleetView {
  fleet: FleetGroup;
  icon: Phaser.GameObjects.Triangle;
  /** Знак знамени у значка — пункт 168: чей флот, видно и без цвета. */
  badge: Phaser.GameObjects.Text | null;
  /** Ходов до цели у летящего флота — подпись под значком (12.10.2026). */
  eta: Phaser.GameObjects.Text | null;
}

/**
 * Карта галактики — п. 11.3.
 *
 * Прямоугольное поле без границ ячеек: звёзды стоят в случайных клетках,
 * координаты приходят с сервера в парсеках и переводятся в пиксели так, чтобы поле любого
 * размера галактики занимало всё окно карты — свободную от панелей область экрана.
 * Звезда — светящийся шарик радиусом 4 пикселя одного из трёх цветов с ореолом и
 * лучами крестом, как в оригинале (`starArt.ts`), рядом подпись с названием реальной
 * звезды. Под звёздами — пыль дальних звёзд, фон, который с картой не масштабируется.
 *
 * Сцена ничего не знает про React: команды приходят через {@link gameEvents},
 * ответы уходят туда же.
 */
/** Заливка поля галактики — и фона движка за его краем (см. `shiftView`). */
const FIELD_COLOR = 0x080c18;
/** Сколько длится сдвиг карты из-под окна флота и возврат её на место, мс. */
const SHIFT_MS = 300;

export class GalaxyScene extends Phaser.Scene {
  static readonly KEY = 'galaxy';

  private stars: StarView[] = [];
  private starsById = new Map<string, StarView>();
  /** Порядок раскладки подписей: кто раньше в списке, тот и занимает место. */
  private labelOrder: LabeledStarView[] = [];
  private field: Phaser.GameObjects.Rectangle | null = null;
  /**
   * Дальние звёзды фона — плитка, приколотая к окну карты, а не к миру: при приближении
   * пылинки не должны расти в кляксы, они «бесконечно далеко». С картой фон едет лишь
   * параллаксом (`DUST_PARALLAX`).
   */
  private dust: Phaser.GameObjects.TileSprite | null = null;
  private selectionRing: Phaser.GameObjects.Arc | null = null;
  /** Значки флотов игрока: по одному на систему — флот в системе у игрока один. */
  private fleetViews: FleetView[] = [];
  /** Чужие флоты под глазами и сканерами — п. 15: значок цвета хозяина, без щелчка. */
  private foreignViews: {
    fleet: ForeignFleet;
    icon: Phaser.GameObjects.Triangle;
    color: number;
    badge: Phaser.GameObjects.Text | null;
    eta: Phaser.GameObjects.Text | null;
  }[] = [];
  /** Знак своего знамени — у значков своих флотов (пункт 168). */
  private fleetGlyph = '';
  private foreignHint: Phaser.GameObjects.Text | null = null;
  private playerColors = new Map<string, string>();
  private playerNames = new Map<string, string>();
  /** Флоты, присланные React'ом: держим их, чтобы перерисовать после смены карты. */
  private fleets: FleetGroup[] = [];
  /** Цвет расы игрока — им и рисуются его корабли. */
  private fleetColor = 0x7fd4ff;
  /** Ход партии: по нему считается, какую часть пути прошёл летящий флот — п. 8. */
  private turn = 1;
  /** Линия к системе назначения и линии уже отданных приказов — п. 8. */
  private courseLine: Phaser.GameObjects.Graphics | null = null;
  /** Флот, которому выбирают цель; null — прицел снят. */
  private targetingFleetId: string | null = null;
  /** Куда флоты империи долетают: по этому списку линия и красится. */
  private reachableSystemIds = new Set<string>();
  /** Звезда под курсором: к ней тянется линия, пока включён прицел. */
  private hoveredSystemId: string | null = null;
  /** Карта текущей партии: по ней поле пересчитывается при каждой смене окна. */
  private map: GalaxyMap | null = null;
  /** Выделенная система: кольцо выделения переставляется вместе со звёздами. */
  private selectedSystemId: string | null = null;
  /** Последний клик по звезде — для распознавания двойного. */
  private lastClick: { systemId: string; at: number } | null = null;
  /** Пройденный указателем путь с момента нажатия. */
  private dragDistance = 0;
  private worldWidth = 0;
  private worldHeight = 0;
  /** Пикселей на один парсек по каждой оси: поле растягивается на всё окно карты. */
  private pxPerParsecX = 1;
  private pxPerParsecY = 1;
  /** Кегль подписи для текущего размера галактики. */
  private labelFontSize = LABEL_FONT_SIZE;
  private labelsVisible = true;
  /** Нижняя граница масштаба — «вся галактика»; считается в fitToScreen под размер окна. */
  private minZoom = 1;
  /**
   * Насколько карта сдвинута из-под окна «флот в пути» (`map:shift`), в мировых единицах;
   * нули — не сдвинута. На столько же расширены границы камеры: при масштабе «вся
   * галактика» поле накрывает окно карты впритык, и без этого сдвигать было бы некуда.
   */
  private shift = { x: 0, y: 0 };
  private unsubscribe: Array<() => void> = [];

  constructor() {
    super(GalaxyScene.KEY);
  }

  create(): void {
    // StrictMode в dev создаёт движок, тут же уничтожает его и создаёт заново.
    // Phaser при этом продолжает загрузку уже уничтоженного движка, и его сцена
    // создаётся после того, как React успел всё почистить. Подписывать такую сцену
    // на общую шину нельзя: отложенный destroy незагрузившегося движка не выполнится,
    // и её обработчики останутся висеть навсегда.
    if (isBeingDestroyed(this.game)) {
      return;
    }

    // Фон движка — цвет поля: за край поля камера заходит только сдвигом из-под окна флота
    // (`shiftView`), и полоса за краем должна читаться продолжением космоса, а не дырой.
    this.cameras.main.setBackgroundColor(FIELD_COLOR);
    this.dust = this.add
      .tileSprite(0, 0, 1, 1, ensureDustTexture(this))
      .setScrollFactor(0)
      .setDepth(DUST_DEPTH);
    this.placeDust();
    this.installCameraControls();
    this.installUiListeners();
    gameEvents.emit('scene:ready', undefined);
  }

  /** Полная перерисовка карты по данным сервера. */
  private renderMap(map: GalaxyMap, players: Player[]): void {
    this.clearMap();

    this.map = map;
    this.labelFontSize = LABEL_FONT_SIZE * (LABEL_FONT_SCALE[map.galaxySize] ?? 1);

    // Прямоугольное поле галактики: заливка без сетки и без границ ячеек.
    // Размеры ставит rebuildWorld — они зависят от свободного под карту места.
    // Рамки у поля нет: его край совпадает с краем окна карты, и рамка читалась бы
    // не границей галактики, а лишней линией вдоль панелей.
    this.field = this.add.rectangle(0, 0, 1, 1, FIELD_COLOR).setOrigin(0, 0);
    this.rebuildWorld();

    const colorByPlayer = new Map(players.map((player) => [player.id, player.color]));
    this.playerColors = colorByPlayer;
    this.playerNames = new Map(players.map((player) => [player.id, player.name]));

    for (const system of map.systems) {
      this.stars.push(this.createStar(system, colorByPlayer.get(system.ownerPlayerId ?? ''),
        ownerColors(system, colorByPlayer)));
    }
    this.starsById = new Map(this.stars.map((view) => [view.system.id, view]));

    // Приоритет подписей: особая звезда, затем занятые системы, затем остальные сверху вниз.
    // Порядок постоянный, поэтому при зуме и панораме пропадают и возвращаются
    // одни и те же подписи, а не случайные.
    this.labelOrder = this.stars.filter(isLabeled).sort(
      (a, b) =>
        labelPriority(a) - labelPriority(b) || a.star.y - b.star.y || a.star.x - b.star.x,
    );

    this.selectionRing = this.add
      .circle(0, 0, STAR_RADIUS + 6)
      .setStrokeStyle(1.5, 0x7fd4ff)
      .setVisible(false)
      .setDepth(5);

    // Один слой на все линии: и на прицел, и на пути уже отправленных флотов. Линий
    // единицы, и перерисовать их дешевле, чем держать объект на каждую.
    this.courseLine = this.add.graphics().setDepth(COURSE_DEPTH);

    this.renderFleets();
    this.renderForeignFleets();
    this.fitToScreen();

    gameEvents.emit('map:rendered', {
      systems: map.systems.length,
      planets: map.systems.reduce((total, system) => total + system.planets.length, 0),
    });
  }

  private createStar(system: StarSystem, ownerColor: string | undefined, labelColors: string[]): StarView {
    const x = STAR_MARGIN + system.x * this.pxPerParsecX;
    const y = STAR_MARGIN + system.y * this.pxPerParsecY;

    // Кольцо владельца рисуем под звездой, чтобы не перекрывать её.
    const ownerRing = ownerColor
      ? this.add
          .circle(x, y, STAR_RADIUS + 3)
          .setStrokeStyle(1.5, Phaser.Display.Color.HexStringToColor(ownerColor).color)
          .setDepth(1)
      : null;

    const starKey = ensureStarTexture(this, system.colorHex, STAR_RADIUS + 1);
    const hoverKey = ensureStarTexture(this, STAR_HOVER_HEX, STAR_RADIUS + 1);
    const star = this.add.image(x, y, starKey).setDepth(3);

    // Orion выделяем ободком: это специальная звезда, а не владение игрока (п. 4.2.1).
    const specialRing = system.special
      ? this.add.circle(x, y, STAR_RADIUS + 5).setStrokeStyle(1, 0xffd447, 0.8).setDepth(2)
      : null;

    /*
      Систему стережёт чудище — п. 11.1. Это ГЛАВНОЕ, что нужно знать о звезде, глядя на
      карту: пока сторож жив, там нельзя ни поселиться, ни поставить заставу, а флот,
      вошедший туда, примет бой на подлёте. Кольцо красное и толстое — заметнее прочих.

      Сервер присылает сторожа только для РАЗВЕДАННОЙ системы (и всевидящей расе — везде),
      поэтому путать его с тусклым кольцом сканера нельзя: то бывает лишь у неразведанных.
      До прихода разведчика звезда выглядит обычной — так и задумано.
    */
    const monsterRing = system.monster
      ? this.add.circle(x, y, STAR_RADIUS + 5).setStrokeStyle(2, 0xf87171, 0.9).setDepth(2)
      : null;

    /*
      Значок сторожа — п. 11.1: кольцо говорит «здесь опасно», а значок — КТО стережёт.
      Амёбу флот среднего размера снимет, дракон его съест, и решают, лететь ли, глядя на
      звезду. Приходит он вместе с именем чудища, то есть только к разведанной системе (и
      всевидящей расе). Стоит слева сверху: справа от звезды — значок флота.
    */
    const monsterIcon = system.monsterHull
      ? this.add.image(x, y, '__DEFAULT').setOrigin(1.15, 1.05).setDepth(2.5)
          .setScale(MONSTER_ICON_SCALE / this.cameras.main.zoom)
      : null;
    if (monsterIcon && system.monsterHull) {
      ensureMonsterTexture(this, system.monsterHull, (key) => {
        if (monsterIcon.active) {
          monsterIcon.setTexture(key);
        }
      });
    }

    // Метка наставника (пункт 184): какая — сказано на правой панели, здесь — где.
    const marked = this.map?.mentorMarks?.some((mark) => mark.systemId === system.id) ?? false;
    const markFlag = marked
      ? this.add.text(x, y, '⚑', { fontFamily: 'Consolas, monospace', fontSize: '20px', color: '#f5b85c' })
          .setOrigin(-0.4, 1.1).setDepth(2.6).setScale(1 / this.cameras.main.zoom)
      : null;

    // Сканеры видят чужое присутствие в неразведанной системе — п. 15: пунктирного круга
    // в Phaser нет, поэтому метка это тусклое красноватое кольцо. Что именно там —
    // колония или флот, чей — неизвестно: за этим нужно послать корабли.
    const scannerRing =
      !system.explored && system.occupied
        ? this.add.circle(x, y, STAR_RADIUS + 4).setStrokeStyle(1, 0xf87171, 0.7).setDepth(2)
        : null;

    // Неразведанная система — безымянная точка: названия сервер не присылает, подписывать
    // нечем. Подпись появится вместе с разведкой, при следующей загрузке карты.
    // Знаки знамён хозяев перед названием — пункт 168: чья звезда, читается и без цвета.
    // Включаемые — пункт 202: пока особая возможность выключена, ownerGlyph отдаёт пусто.
    const glyphs = labelColors.map(ownerGlyph).filter(Boolean).join('');
    // Неразведанная, но с известным хозяином (знакомство, сканер — п. 15) подписывается тоже:
    // чья звезда — видно, а что в ней — нет.
    const label = system.explored || (system.knownOwners?.length ?? 0) > 0
      ? this.add
          .text(x, y + STAR_RADIUS + LABEL_OFFSET, glyphs ? `${glyphs} ${system.name ?? ''}` : system.name ?? '', {
            fontFamily: 'Consolas, monospace',
            fontSize: `${this.labelFontSize}px`,
            color: system.special ? '#ffd447' : '#93a3c4',
          })
          .setOrigin(0.5, 0)
          .setDepth(LABEL_DEPTH)
          .setVisible(this.labelsVisible)
      : null;
    // Подпись цветом хозяев колоний системы — п. 11.3, как в оригинале: чья звезда, видно по
    // имени, не приглядываясь к кольцу.
    const paintLabel = () => {
      if (label) {
        paintOwners(label, system.special ? '#ffd447' : '#93a3c4', labelColors);
      }
    };
    paintLabel();

    const view: StarView = {
      system,
      star,
      label,
      ownerRing,
      specialRing,
      monsterRing,
      monsterIcon,
      markFlag,
      scannerRing,
      hiddenByLayout: false,
    };

    star
      .setInteractive(
        new Phaser.Geom.Circle(STAR_TEXTURE_SIZE / 2, STAR_TEXTURE_SIZE / 2, HIT_RADIUS),
        Phaser.Geom.Circle.Contains,
      )
      .on('pointerover', () => {
        this.hoveredSystemId = system.id;
        this.drawCourses();
        star.setTexture(hoverKey);
        label?.setColor('#ffffff');
        // Подпись, убранную раскладкой, под курсором показываем: иначе на плотной
        // карте до названия было бы не добраться, не приблизив её.
        label?.setDepth(LABEL_HOVER_DEPTH).setVisible(this.labelsVisible);
        gameEvents.emit('system:hovered', { system });
      })
      .on('pointerout', () => {
        if (this.hoveredSystemId === system.id) {
          this.hoveredSystemId = null;
          this.drawCourses();
        }
        star.setTexture(starKey);
        paintLabel();
        label?.setDepth(LABEL_DEPTH).setVisible(this.labelsVisible && !view.hiddenByLayout);
        gameEvents.emit('system:hovered', { system: null });
      })
      .on('pointerup', (pointer: Phaser.Input.Pointer) => {
        // Протяжку карты, закончившуюся на звезде, кликом не считаем. Отпускание над окном поверх карты — тоже.
        if (this.dragDistance > CLICK_DRAG_TOLERANCE || !this.onCanvas(pointer)) {
          return;
        }
        this.handleStarClick(system);
      });

    return view;
  }

  /**
   * Значки флотов: треугольник у каждой звезды, где стоит флот игрока — п. 8.
   *
   * Перерисовываются целиком: флоты приходят с сервера списком, и после конца хода в нём
   * меняется всё сразу — где-то построили корабль, где-то флот улетел или погиб. Десяток
   * значков дешевле пересоздать, чем сводить разницу.
   *
   * Флот в неразведанной системе значка не получает: её на карте ещё нет как системы,
   * и ставить значок было бы некуда.
   */
  private renderFleets(): void {
    this.fleetViews.forEach((view) => {
      view.icon.destroy();
      view.badge?.destroy();
      view.eta?.destroy();
    });
    this.fleetViews = [];

    for (const fleet of this.fleets) {
      const star = this.starsById.get(fleet.starSystemId);
      if (!star) {
        continue;
      }
      // Вооружён — есть хоть один корабль с оружием: то же правило, что у сетки экрана флота
      // (`fleetShips.isCombat`).
      const armed = fleet.composition.some((ship) => ship.ships > 0 && ship.weapons.length > 0);
      const icon = this.add
        .triangle(0, 0, 0, 0, FLEET_SIZE, FLEET_SIZE / 2, 0, FLEET_SIZE, this.fleetColor, armed ? 1 : 0)
        .setStrokeStyle(1.5, this.fleetColor)
        .setDepth(FLEET_DEPTH)
        .setInteractive(
          new Phaser.Geom.Circle(FLEET_SIZE / 2, FLEET_SIZE / 2, FLEET_HIT_RADIUS),
          Phaser.Geom.Circle.Contains,
        );

      icon
        .on('pointerover', () => icon.setFillStyle(0xffffff, armed ? 1 : 0).setStrokeStyle(1.5, 0xffffff))
        .on('pointerout', () => icon.setFillStyle(this.fleetColor, armed ? 1 : 0).setStrokeStyle(1.5, this.fleetColor))
        .on('pointerup', (pointer: Phaser.Input.Pointer) => {
          // Протяжку карты, закончившуюся на значке, кликом не считаем — как и у звезды; отпускание над окном — тоже.
          if (this.dragDistance > CLICK_DRAG_TOLERANCE || !this.onCanvas(pointer)) {
            return;
          }
          gameEvents.emit('fleet:selected', { fleetId: fleet.id, course: this.screenCourse(fleet) });
        });

      this.fleetViews.push({
        fleet, icon, badge: this.glyphBadge(this.fleetGlyph, this.fleetColor),
        eta: this.etaLabel(fleet.targetSystemId, fleet.arrivalTurn, this.fleetColor),
      });
    }

    this.positionFleets();
  }

  /**
   * Ставит значки флотов рядом со звёздами.
   *
   * Отступ от звезды экранный, а не мировой: звёзды держат постоянный размер на любом
   * масштабе, и значок, отодвинутый на мировые пиксели, при приближении уехал бы от своей
   * звезды на пол-экрана.
   */
  /**
   * Чужие флоты — п. 8, п. 15, туман войны: сервер присылает только те, что игрок видит
   * (своими глазами и сканерами). Значок — тот же треугольник, но цвета хозяина и носом
   * ВЛЕВО, у звезды снизу: свой и чужой флот у одной звезды не должны сливаться. Щелчка нет —
   * приказывать чужому флоту нечем; наведение говорит, чей он, сколько в нём кораблей и, у
   * летящего, куда и к какому ходу он прибудет.
   */
  private renderForeignFleets(): void {
    this.foreignViews.forEach((view) => {
      view.icon.destroy();
      view.badge?.destroy();
      view.eta?.destroy();
    });
    this.foreignViews = [];
    for (const fleet of this.map?.foreignFleets ?? []) {
      if (!this.starsById.get(fleet.starSystemId)) {
        continue;
      }
      const ownerColor = this.playerColors.get(fleet.ownerPlayerId) ?? '#f87171';
      const color = Phaser.Display.Color.HexStringToColor(ownerColor).color;
      const icon = this.add
        .triangle(0, 0, FLEET_SIZE, 0, 0, FLEET_SIZE / 2, FLEET_SIZE, FLEET_SIZE, color, fleet.armed ? 1 : 0)
        .setStrokeStyle(1.5, color)
        .setDepth(FLEET_DEPTH)
        .setInteractive(
          new Phaser.Geom.Circle(FLEET_SIZE / 2, FLEET_SIZE / 2, FLEET_HIT_RADIUS),
          Phaser.Geom.Circle.Contains,
        );
      icon
        .on('pointerover', () => this.showForeignHint(fleet, icon))
        .on('pointerout', () => {
          this.foreignHint?.destroy();
          this.foreignHint = null;
        });
      this.foreignViews.push({
        fleet, icon, color, badge: this.glyphBadge(ownerGlyph(ownerColor), color),
        eta: this.etaLabel(fleet.targetSystemId, fleet.arrivalTurn, color),
      });
    }
    this.positionFleets();
  }

  /** Подпись чужого флота при наведении: хозяин, корабли, у летящего — цель и ход прибытия. */
  private showForeignHint(fleet: ForeignFleet, icon: Phaser.GameObjects.Triangle): void {
    this.foreignHint?.destroy();
    const owner = this.playerNames.get(fleet.ownerPlayerId) ?? '?';
    const target = fleet.targetSystemId ? this.starsById.get(fleet.targetSystemId) : undefined;
    const text = target && fleet.arrivalTurn !== undefined
      ? t('map.foreignFleetFlying', {
        owner, ships: fleet.ships,
        target: target.system.name ?? t('fleetOrder.unexplored'), turn: fleet.arrivalTurn,
      })
      : t('map.foreignFleet', { owner, ships: fleet.ships });
    const inverse = 1 / this.cameras.main.zoom;
    this.foreignHint = this.add
      .text(icon.x + FLEET_SIZE * inverse, icon.y, text, {
        fontFamily: 'monospace', fontSize: '14px', color: '#e2e8f0', backgroundColor: '#05070fcc',
        padding: { x: 4, y: 2 },
      })
      .setScale(inverse)
      .setDepth(FLEET_DEPTH + 1);
  }

  /**
   * Знак знамени у значка флота — пункт 168: треугольник флота у всех один, и без знака хозяин
   * читался только цветом. Мышь знак не ловит — щелчок остаётся значку.
   */
  private glyphBadge(glyph: string, color: number): Phaser.GameObjects.Text | null {
    if (!glyph) {
      return null;
    }
    return this.add
      .text(0, 0, glyph, {
        fontFamily: 'Segoe UI Symbol, DejaVu Sans, sans-serif',
        fontSize: `${FLEET_SIZE}px`,
        color: Phaser.Display.Color.IntegerToColor(color).rgba,
      })
      .setOrigin(0, 0.5)
      .setDepth(FLEET_DEPTH);
  }

  /**
   * Ходов до цели у летящего флота — подпись под значком (12.10.2026, решение хозяина проекта):
   * прежде срок читался только в окне флота, и чтобы узнать, когда подойдёт подкрепление или
   * враг, приходилось открывать каждый флот. У чужого флота — только когда сканер знает срок.
   * Мышь подпись не ловит: щелчок остаётся значку.
   */
  private etaLabel(targetSystemId: string | undefined, arrivalTurn: number | undefined,
                   color: number): Phaser.GameObjects.Text | null {
    if (!targetSystemId || arrivalTurn === undefined) {
      return null;
    }
    return this.add
      .text(0, 0, String(Math.max(1, arrivalTurn - this.turn)), {
        fontFamily: 'monospace',
        fontSize: `${FLEET_SIZE}px`,
        fontStyle: 'bold',
        color: Phaser.Display.Color.IntegerToColor(color).rgba,
        stroke: '#05070f',
        strokeThickness: 3,
      })
      .setOrigin(0, 0.5)
      .setDepth(FLEET_DEPTH);
  }

  private positionFleets(): void {
    const inverse = 1 / this.cameras.main.zoom;
    for (const view of this.foreignViews) {
      const star = this.starsById.get(view.fleet.starSystemId);
      if (!star) {
        continue;
      }
      const flight = this.foreignPoint(view.fleet);
      view.icon
        .setScale(inverse)
        .setPosition(
          (flight?.x ?? star.star.x) - (FLEET_OFFSET + FLEET_SIZE) * inverse,
          (flight?.y ?? star.star.y) + FLEET_OFFSET * inverse - FLEET_SIZE * inverse / 2,
        );
      // Знак — с внешней стороны значка: чужой флот смотрит носом влево.
      view.badge?.setScale(inverse).setPosition(view.icon.x - 2 * inverse, view.icon.y + FLEET_SIZE * inverse / 2);
      // Срок — слева от значка, снаружи: чужой флот смотрит носом влево, а под ним название звезды.
      view.eta?.setOrigin(1, 0.5).setScale(inverse).setPosition(
        view.icon.x - (view.badge ? FLEET_SIZE + 4 : 3) * inverse, view.icon.y + FLEET_SIZE * inverse / 2);
    }
    for (const view of this.fleetViews) {
      const star = this.starsById.get(view.fleet.starSystemId);
      if (!star) {
        continue;
      }
      const flight = this.flightPoint(view.fleet);
      view.icon
        .setScale(inverse)
        .setPosition(
          (flight?.x ?? star.star.x) + FLEET_OFFSET * inverse,
          (flight?.y ?? star.star.y) - FLEET_OFFSET * inverse,
        );
      view.badge?.setScale(inverse)
        .setPosition(view.icon.x + (FLEET_SIZE + 2) * inverse, view.icon.y + FLEET_SIZE * inverse / 2);
      // Срок — справа от значка, за знаком знамени: под значком стоит название звезды и закрыло бы его.
      view.eta?.setScale(inverse).setPosition(
        view.icon.x + (FLEET_SIZE + 3 + (view.badge ? FLEET_SIZE : 0)) * inverse, view.icon.y + FLEET_SIZE * inverse / 2);
    }
    this.drawCourses();
  }

  /**
   * Путь летящего флота на экране — от значка до цели, в пикселях страницы.
   *
   * Нужен окну «флот в пути»: карта у нас вписана в экран целиком, и окно в углу, как в
   * оригинале, легко ложится на ту самую звезду, куда флот летит. Канвас растянут на всю
   * страницу (`Scale.RESIZE`), поэтому пиксели камеры и есть пиксели страницы.
   */
  private screenCourse(fleet: FleetGroup): ScreenCourse | undefined {
    const camera = this.cameras.main;
    const screen = (x: number, y: number) => ({
      x: camera.x + (x - camera.worldView.x) * camera.zoom,
      y: camera.y + (y - camera.worldView.y) * camera.zoom,
    });
    if (!fleet.targetSystemId) {
      // Стоящий флот: «путь» — сама его звезда, и окно флота встаёт подальше от неё, как
      // на `docs/moo2/fleet-dialog.png` (флот у Sol наверху — окно слева внизу).
      const home = this.starsById.get(fleet.starSystemId);
      if (!home) {
        return undefined;
      }
      const at = screen(home.star.x, home.star.y);
      return { from: at, to: at };
    }
    const point = this.flightPoint(fleet);
    const to = this.starsById.get(fleet.targetSystemId);
    if (!point || !to) {
      return undefined;
    }
    return { from: screen(point.x, point.y), to: screen(to.star.x, to.star.y) };
  }

  /**
   * Где сейчас летящий флот — п. 8: точка на прямой между системой вылета и целью.
   *
   * Сервер шлёт маршрут и сроки, а не координаты: положение считается по номерам ходов,
   * и на карте флот идёт равномерно. У стоящего флота полёта нет — возвращается null,
   * и значок остаётся у своей звезды.
   */
  /** Где сейчас летящий чужой флот — то же правило, что у своего. */
  private foreignPoint(fleet: ForeignFleet): { x: number; y: number } | null {
    return this.flightPoint({
      starSystemId: fleet.starSystemId, targetSystemId: fleet.targetSystemId,
      departureTurn: fleet.departureTurn, arrivalTurn: fleet.arrivalTurn,
    } as FleetGroup);
  }

  private flightPoint(fleet: FleetGroup): { x: number; y: number } | null {
    if (!fleet.targetSystemId || fleet.departureTurn === undefined || fleet.arrivalTurn === undefined) {
      return null;
    }
    const from = this.starsById.get(fleet.starSystemId);
    const to = this.starsById.get(fleet.targetSystemId);
    if (!from || !to) {
      return null;
    }
    const total = Math.max(1, fleet.arrivalTurn - fleet.departureTurn);
    const passed = Phaser.Math.Clamp((this.turn - fleet.departureTurn) / total, 0, 1);
    return {
      x: from.star.x + (to.star.x - from.star.x) * passed,
      y: from.star.y + (to.star.y - from.star.y) * passed,
    };
  }

  /**
   * Включает или снимает прицел — п. 8. Пока он включён, нажатие по звезде задаёт цель
   * полёта, а не выделяет систему.
   */
  private setTargeting(fleetId: string | null, reachable: Set<string>): void {
    this.targetingFleetId = fleetId;
    this.reachableSystemIds = reachable;
    this.drawCourses();
  }

  /**
   * Рисует линии курсов — п. 8: путь выбираемый и пути уже отправленных флотов.
   *
   * Линия выбираемого курса тянется от значка флота к звезде под курсором: зелёная
   * сплошная, если топлива хватит, и красная пунктирная, если нет. Пока курсор не над
   * звездой, она серая и идёт за ним — иначе непонятно, чего от игрока ждут.
   *
   * Толщина и штрих задаются в экранных пикселях, а линия живёт в мире: делим на зум,
   * иначе на приближении тонкая линия становилась бы жирной полосой.
   */
  private drawCourses(): void {
    const line = this.courseLine;
    if (!line) {
      return;
    }
    line.clear();

    const inverse = 1 / this.cameras.main.zoom;
    const width = COURSE_WIDTH * inverse;

    // Уже отданные приказы: путь от системы вылета до цели, пунктиром цвета расы.
    for (const fleet of this.fleets) {
      const to = fleet.targetSystemId ? this.starsById.get(fleet.targetSystemId) : undefined;
      const point = this.flightPoint(fleet);
      if (!to || !point) {
        continue;
      }
      line.lineStyle(width, this.fleetColor, 0.5);
      this.dashedLine(line, point.x, point.y, to.star.x, to.star.y, inverse);
    }
    // Курсы чужих флотов, замеченных сканерами, — цветом хозяина: куда идёт враг, видно
    // по самой карте (правило оригинала: сканер показывает цель и срок).
    for (const view of this.foreignViews) {
      const to = view.fleet.targetSystemId ? this.starsById.get(view.fleet.targetSystemId) : undefined;
      const point = this.foreignPoint(view.fleet);
      if (!to || !point) {
        continue;
      }
      line.lineStyle(width, view.color, 0.45);
      this.dashedLine(line, point.x, point.y, to.star.x, to.star.y, inverse);
    }

    if (!this.targetingFleetId) {
      return;
    }

    const fleet = this.fleets.find((group) => group.id === this.targetingFleetId);
    const from = fleet ? (this.flightPoint(fleet) ?? this.starsById.get(fleet.starSystemId)?.star) : null;
    if (!from) {
      return;
    }

    // Цель — звезда под курсором. Нет звезды — нет и линии: тянуть её за курсором значит
    // обещать полёт в пустое место карты.
    const hovered = this.hoveredSystemId ? this.starsById.get(this.hoveredSystemId) : undefined;
    if (!hovered) {
      return;
    }
    const target = { x: hovered.star.x, y: hovered.star.y };

    if (this.reachableSystemIds.has(hovered.system.id)) {
      // Долетит: сплошная зелёная — приказ можно отдавать.
      line.lineStyle(width, COURSE_REACHABLE, 0.9);
      line.lineBetween(from.x, from.y, target.x, target.y);
      return;
    }
    // Не долетит: пунктирная красная — топлива не хватит даже от ближайшей колонии.
    line.lineStyle(width, COURSE_UNREACHABLE, 0.9);
    this.dashedLine(line, from.x, from.y, target.x, target.y, inverse);
  }

  /**
   * Пунктирная линия: в Phaser её нет, поэтому рисуем штрихами. Длина штриха экранная —
   * на любом масштабе пунктир выглядит одинаково.
   */
  private dashedLine(
    line: Phaser.GameObjects.Graphics,
    fromX: number,
    fromY: number,
    toX: number,
    toY: number,
    inverse: number,
  ): void {
    const dash = COURSE_DASH * inverse;
    const gap = COURSE_GAP * inverse;
    const length = Math.hypot(toX - fromX, toY - fromY);
    if (length < 1) {
      return;
    }
    const stepX = (toX - fromX) / length;
    const stepY = (toY - fromY) / length;
    for (let at = 0; at < length; at += dash + gap) {
      const end = Math.min(at + dash, length);
      line.lineBetween(
        fromX + stepX * at,
        fromY + stepY * at,
        fromX + stepX * end,
        fromY + stepY * end,
      );
    }
  }

  /**
   * Одиночный клик выделяет систему, двойной — открывает её экран.
   *
   * Неразведанную систему открыть нельзя: сервер не прислал ни названия, ни планет,
   * и показывать в её экране нечего.
   *
   * Время берём из performance.now(), а не из часов сцены: они идут от игрового
   * цикла, а он останавливается, когда вкладка не отрисовывается.
   */
  private handleStarClick(system: StarSystem): void {
    // Прицел перехватывает нажатие целиком: игрок выбирает не систему для просмотра, а
    // цель полёта — п. 8. Недостижимую выбрать тоже можно: откажет сервер, и игрок
    // услышит причину, а не молчание карты.
    if (this.targetingFleetId) {
      const fleetId = this.targetingFleetId;
      this.setTargeting(null, this.reachableSystemIds);
      gameEvents.emit('fleet:target-picked', { fleetId, systemId: system.id });
      return;
    }

    const at = performance.now();
    // Неразведанную систему тоже открываем — п. 15: её экран пуст, но именно оттуда
    // в неё отправляется шпион.
    const isDoubleClick =
      this.lastClick?.systemId === system.id && at - this.lastClick.at <= DOUBLE_CLICK_MS;

    this.select(system.id);
    gameEvents.emit('system:selected', { system });

    if (isDoubleClick) {
      // Сбрасываем историю, иначе третий клик подряд открыл бы экран повторно.
      this.lastClick = null;
      gameEvents.emit('system:opened', { system });
      return;
    }

    this.lastClick = { systemId: system.id, at };
  }

  /**
   * Шаг выбора стрелкой — field-backlog, пункт 171: к ближайшей звезде, лежащей в сторону
   * стрелки (в конусе ±60°), и камера идёт следом. Ничего не выбрано — первая стрелка выбирает
   * звезду в середине вида: стрелка не должна молчать.
   */
  private step(dx: number, dy: number): void {
    const centre = this.cameras.main.midPoint;
    const from = (this.selectedSystemId && this.starsById.get(this.selectedSystemId))
      || [...this.stars].sort((a, b) => Math.hypot(a.star.x - centre.x, a.star.y - centre.y)
        - Math.hypot(b.star.x - centre.x, b.star.y - centre.y))[0];
    if (!from) {
      return;
    }
    if (!this.selectedSystemId) {
      this.focusAndSelect(from.system.id);
      return;
    }
    let best: StarView | null = null;
    let bestScore = Infinity;
    for (const view of this.stars) {
      if (view === from) {
        continue;
      }
      const vx = view.star.x - from.star.x;
      const vy = view.star.y - from.star.y;
      const distance = Math.hypot(vx, vy);
      const along = (vx * dx + vy * dy) / distance;
      // Конус ±60° вокруг направления: cos 60° = 0,5.
      if (along < 0.5) {
        continue;
      }
      // Ближе и прямее — лучше: отклонение от оси удлиняет путь.
      const score = distance * (2 - along);
      if (score < bestScore) {
        bestScore = score;
        best = view;
      }
    }
    if (best) {
      this.focusAndSelect(best.system.id);
    }
  }

  private focusAndSelect(systemId: string): void {
    const view = this.starsById.get(systemId);
    if (!view) {
      return;
    }
    this.cameras.main.pan(view.star.x, view.star.y, 200, 'Sine.easeInOut');
    this.select(systemId);
    gameEvents.emit('system:selected', { system: view.system });
  }

  /** Enter — пункт 171: в прицеле выбранная звезда становится целью, иначе открывается её система. */
  private activate(): void {
    const view = this.selectedSystemId ? this.starsById.get(this.selectedSystemId) : undefined;
    if (!view) {
      return;
    }
    if (this.targetingFleetId) {
      const fleetId = this.targetingFleetId;
      this.setTargeting(null, this.reachableSystemIds);
      gameEvents.emit('fleet:target-picked', { fleetId, systemId: view.system.id });
      return;
    }
    gameEvents.emit('system:opened', { system: view.system });
  }

  /** Пробел — пункт 171: свой флот у выбранной звезды, как щелчок по его значку. */
  private fleetHere(): void {
    const fleet = this.fleets.find((group) => group.starSystemId === this.selectedSystemId && !group.targetSystemId)
      ?? this.fleets.find((group) => group.starSystemId === this.selectedSystemId);
    if (fleet) {
      gameEvents.emit('fleet:selected', { fleetId: fleet.id, course: this.screenCourse(fleet) });
    }
  }

  private select(systemId: string | null): void {
    this.selectedSystemId = systemId;
    const view = systemId ? this.starsById.get(systemId) : undefined;
    if (!this.selectionRing) {
      return;
    }
    if (!view) {
      this.selectionRing.setVisible(false);
      return;
    }
    this.selectionRing.setPosition(view.star.x, view.star.y).setVisible(true);
  }

  /** Показывает галактику целиком — в свободной от панелей части экрана. */
  private fitToScreen(): void {
    if (!this.map) {
      return;
    }
    this.rebuildWorld();
    this.applyZoom(Math.min(this.minZoom, MAX_ZOOM));
    this.cameras.main.centerOn(this.worldWidth / 2, this.worldHeight / 2);
  }

  /**
   * Растягивает поле галактики на всё окно карты и раскладывает в нём звёзды.
   *
   * Поле повторяет пропорции окна, поэтому при масштабе «вся галактика» оно занимает
   * его целиком — до полосы, отведённой карточке системы. Координаты звёзд переводятся
   * из парсеков своим множителем по каждой оси, так что галактика любого размера заполняет
   * одно и то же окно, отличаясь только плотностью звёзд.
   */
  private rebuildWorld(): void {
    const map = this.map;
    if (!map) {
      return;
    }
    this.applyHudInsets();
    const camera = this.cameras.main;

    this.worldHeight = WORLD_HEIGHT;
    this.worldWidth = WORLD_HEIGHT * (camera.width / camera.height);
    // Парсеки раскладываются не на всё поле, а на его внутреннюю часть: по краям
    // остаётся STAR_MARGIN, чтобы крайняя звезда с подписью не упиралась в край окна.
    this.pxPerParsecX = (this.worldWidth - STAR_MARGIN * 2) / map.widthParsecs;
    this.pxPerParsecY = (this.worldHeight - STAR_MARGIN * 2) / map.heightParsecs;

    this.field?.setSize(this.worldWidth, this.worldHeight);
    this.placeDust();
    for (const view of this.stars) {
      const x = STAR_MARGIN + view.system.x * this.pxPerParsecX;
      const y = STAR_MARGIN + view.system.y * this.pxPerParsecY;
      view.star.setPosition(x, y);
      view.ownerRing?.setPosition(x, y);
      view.specialRing?.setPosition(x, y);
      view.monsterRing?.setPosition(x, y);
      view.monsterIcon?.setPosition(x, y);
      view.markFlag?.setPosition(x, y);
      view.scannerRing?.setPosition(x, y);
    }
    this.positionFleets();
    this.select(this.selectedSystemId);

    // Границы камеры — ровно поле: за его край карту не увести, и чёрному фону движка
    // взяться неоткуда ни на каком масштабе. Сдвиг из-под окна флота при этом забывается:
    // поле разложено заново, и прежние мировые единицы сдвига в нём ничего не значат.
    this.shift = { x: 0, y: 0 };
    camera.setBounds(0, 0, this.worldWidth, this.worldHeight);
    // Дальше «всей галактики» не отдаляем: карта только уменьшалась бы в окне, а подписи
    // держат постоянный экранный размер, и части звёзд переставало хватать места.
    // Берётся больший из двух масштабов: при нём поле накрывает окно по обеим сторонам
    // (пропорции у них общие, так что стороны сходятся, а `max` страхует от округления).
    this.minZoom = Math.max(
      camera.width / this.worldWidth,
      camera.height / this.worldHeight,
    );
  }

  /**
   * Растягивает фон дальних звёзд на окно карты при любом масштабе.
   *
   * Объект с `scrollFactor(0)` не едет за камерой, но масштаб камеры его всё равно
   * увеличивает — вокруг середины окна. Поэтому плитка стоит в середине окна, размером в
   * окно и с обратным масштабом: на экране она ровно накрывает карту, а пылинка остаётся
   * пикселем.
   */
  private placeDust(): void {
    const camera = this.cameras.main;
    this.dust
      ?.setPosition(camera.width / 2, camera.height / 2)
      .setSize(camera.width, camera.height)
      .setScale(1 / camera.zoom);
  }

  /** Параллакс фона: плитка сдвигается на долю экранного сдвига карты. */
  update(): void {
    const camera = this.cameras.main;
    this.dust?.setTilePosition(
      camera.scrollX * camera.zoom * DUST_PARALLAX,
      camera.scrollY * camera.zoom * DUST_PARALLAX,
    );
  }

  /**
   * Сжимает область камеры до свободного от панелей места. Панели непрозрачны и лежат
   * поверх канваса, поэтому иначе полосы карты под ними — вместе с подписями звёзд —
   * оказывались не видны. Справа полоса под панель состояния вычитается всегда: окно
   * галактики одно и то же независимо от того, что происходит в панели.
   */
  private applyHudInsets(): void {
    let top = 0;
    let bottom = 0;
    for (const element of document.querySelectorAll(`[${MAP_INSET_ATTRIBUTE}]`)) {
      const rect = element.getBoundingClientRect();
      if (element.getAttribute(MAP_INSET_ATTRIBUTE) === 'top') {
        top = Math.max(top, rect.bottom);
      } else {
        bottom = Math.max(bottom, this.scale.height - rect.top);
      }
    }

    this.cameras.main.setViewport(
      0,
      top,
      Math.max(1, this.scale.width - sidePanelInset()),
      Math.max(1, this.scale.height - top - bottom),
    );
  }

  /**
   * Сдвигает карту на экране — `map:shift`: окно «флот в пути» выводит путь флота из-под
   * себя. Сдвиг плавный: скачок карты под рукой читался бы сбоем, а не жестом.
   */
  private shiftView(dx: number, dy: number): void {
    const camera = this.cameras.main;
    this.shift = { x: this.shift.x + dx / camera.zoom, y: this.shift.y + dy / camera.zoom };
    this.boundShift();
    camera.pan(
      camera.worldView.centerX - dx / camera.zoom,
      camera.worldView.centerY - dy / camera.zoom,
      SHIFT_MS, 'Sine.easeInOut', true,
    );
  }

  /**
   * Возвращает сдвинутую карту — `map:shift-back`. Возвращается сумма сдвигов от того
   * места, где карта сейчас, а не прежний вид целиком: протяжку, сделанную игроком при
   * открытом окне, отменять незачем. Прежние границы ставятся, когда карта доехала: иначе
   * камера упёрлась бы в них на полпути и дёрнулась.
   */
  private shiftBack(): void {
    if (this.shift.x === 0 && this.shift.y === 0) {
      return;
    }
    const camera = this.cameras.main;
    const back = this.shift;
    this.shift = { x: 0, y: 0 };
    const halfWidth = camera.worldView.width / 2;
    const halfHeight = camera.worldView.height / 2;
    camera.pan(
      Phaser.Math.Clamp(camera.worldView.centerX + back.x, halfWidth, this.worldWidth - halfWidth),
      Phaser.Math.Clamp(camera.worldView.centerY + back.y, halfHeight, this.worldHeight - halfHeight),
      SHIFT_MS, 'Sine.easeInOut', true,
      (_camera: Phaser.Cameras.Scene2D.Camera, progress: number) => {
        if (progress === 1) {
          this.boundShift();
        }
      },
    );
  }

  /** Границы камеры — поле, расширенное на сдвиг со всех сторон. */
  private boundShift(): void {
    const x = Math.abs(this.shift.x);
    const y = Math.abs(this.shift.y);
    this.cameras.main.setBounds(-x, -y, this.worldWidth + x * 2, this.worldHeight + y * 2);
  }

  private zoomBy(delta: number): void {
    const camera = this.cameras.main;
    this.applyZoom(Phaser.Math.Clamp(camera.zoom * (1 + delta), this.minZoom, MAX_ZOOM));
  }

  /**
   * Ставит масштаб камеры и компенсирует его для звёзд и подписей.
   *
   * По п. 11.3 звезда — круг радиусом 3 пикселя, поэтому её экранный размер не должен
   * зависеть от зума: объекты масштабируются обратно, а подпись отодвигается на
   * постоянное экранное расстояние.
   */
  private applyZoom(zoom: number): void {
    const camera = this.cameras.main;
    camera.setZoom(zoom);

    const inverse = 1 / zoom;
    for (const view of this.stars) {
      view.star.setScale(inverse);
      view.ownerRing?.setScale(inverse);
      view.specialRing?.setScale(inverse);
      view.monsterRing?.setScale(inverse);
      view.monsterIcon?.setScale(MONSTER_ICON_SCALE * inverse);
      view.markFlag?.setScale(inverse);
      view.scannerRing?.setScale(inverse);
      view.label?.setScale(inverse);
    }
    this.selectionRing?.setScale(inverse);
    this.placeDust();
    this.positionFleets();
    this.layoutLabels();

    gameEvents.emit('camera:changed', { zoom });
  }

  /**
   * Раскладывает подписи: каждая идёт строго под своей звездой и целиком лежит
   * внутри прямоугольника галактики. Подписи не пересекаются — та, которой не хватило
   * свободного места, убирается до следующего приближения карты.
   *
   * Название всегда под звездой: над звезду подпись не переносится никогда. Если место
   * прямо под звездой занято, подпись сдвигается вбок или на строку ниже — так подписи
   * находятся почти всем звёздам даже на самом мелком масштабе.
   *
   * Подписи держат постоянный экранный размер, поэтому в мировых координатах они тем
   * крупнее, чем дальше отодвинута камера: пересчитывать раскладку нужно на каждом зуме.
   */
  private layoutLabels(): void {
    const placed: Phaser.Geom.Rectangle[] = [];
    const starPoints = this.stars.map((view) => ({ x: view.star.x, y: view.star.y }));

    for (const view of this.labelOrder) {
      const bounds = this.placeLabel(view, placed, starPoints);
      const hidden = bounds === null;

      view.hiddenByLayout = hidden;
      view.label.setVisible(this.labelsVisible && !hidden);
      if (bounds) {
        view.label.setPosition(bounds.centerX, bounds.y);
        placed.push(bounds);
      }
    }
  }

  /**
   * Ищет подписи свободное место под её звездой: сначала прямо под ней, потом со сдвигом
   * вбок, потом строкой ниже. Подпись не должна перекрывать соседние подписи и чужие
   * звёзды и не должна выходить за прямоугольник галактики.
   *
   * @returns прямоугольник в мировых координатах или null, если места не нашлось
   */
  private placeLabel(
    view: LabeledStarView,
    placed: Phaser.Geom.Rectangle[],
    starPoints: Array<{ x: number; y: number }>,
  ): Phaser.Geom.Rectangle | null {
    const inverse = 1 / this.cameras.main.zoom;
    const width = view.label.displayWidth + LABEL_GAP * 2 * inverse;
    const height = view.label.displayHeight + LABEL_GAP * inverse;
    const halfWidth = width / 2;
    const firstTop = view.star.y + (STAR_RADIUS + LABEL_OFFSET) * inverse;

    for (const row of LABEL_ROWS) {
      const top = firstTop + row * height;
      // Ниже поля подпись не опускаем, и следующие строки тем более не поместятся.
      if (top + height > this.worldHeight) {
        break;
      }

      for (const shift of LABEL_SHIFTS) {
        // У крайних звёзд подпись сдвигается вдоль края поля, но за него не выходит.
        const centerX = Phaser.Math.Clamp(
          view.star.x + shift * width,
          Math.min(halfWidth, this.worldWidth / 2),
          Math.max(halfWidth, this.worldWidth - halfWidth),
        );
        const bounds = new Phaser.Geom.Rectangle(centerX - halfWidth, top, width, height);

        const busy =
          placed.some((other) => Phaser.Geom.Rectangle.Overlaps(other, bounds)) ||
          starPoints.some((point) => bounds.contains(point.x, point.y));
        if (!busy) {
          return bounds;
        }
      }
    }

    return null;
  }

  /**
   * Отпущена ли кнопка над самой картой, а не над окном поверх неё (26.10.2026). Phaser слушает отпускание мыши на
   * всей странице и ищет под ним звёзды по координатам — сквозь окно системы. Двойной щелчок по планете в окне
   * системы, под которой на карте лежала звезда, переключал окно на эту звезду.
   */
  private onCanvas(pointer: Phaser.Input.Pointer): boolean {
    const target = pointer.event?.target;
    return !target || target === this.game.canvas;
  }

  private installCameraControls(): void {
    const camera = this.cameras.main;

    this.input.on('pointerdown', () => {
      this.dragDistance = 0;
    });

    /*
      Щипок двумя пальцами — field-backlog, пункт 60: масштаб карты меняется колесом мыши, а у
      планшета колеса нет, и приблизить карту было нечем. Второй палец Phaser по умолчанию не
      слушает (`addPointer`). Пока на экране два пальца, карта не таскается — иначе щипок
      заодно возил бы её рывками за тем пальцем, что сдвинулся первым.
    */
    this.input.addPointer(1);
    let pinchSpan: number | null = null;
    this.input.on('pointerup', () => {
      pinchSpan = null;
    });

    this.input.on('pointermove', (pointer: Phaser.Input.Pointer) => {
      if (!pointer.isDown) {
        return;
      }
      const first = this.input.pointer1;
      const second = this.input.pointer2;
      if (first.isDown && second.isDown) {
        const span = Phaser.Math.Distance.Between(first.x, first.y, second.x, second.y);
        if (pinchSpan !== null && pinchSpan > 0) {
          this.applyZoom(Phaser.Math.Clamp(camera.zoom * (span / pinchSpan), this.minZoom, MAX_ZOOM));
        }
        pinchSpan = span;
        // Щипок — не щелчок: отпущенный палец не должен выбрать звезду под собой.
        this.dragDistance = Number.MAX_SAFE_INTEGER;
        return;
      }
      pinchSpan = null;
      const dx = pointer.x - pointer.prevPosition.x;
      const dy = pointer.y - pointer.prevPosition.y;
      this.dragDistance += Math.hypot(dx, dy);
      camera.scrollX -= dx / camera.zoom;
      camera.scrollY -= dy / camera.zoom;
    });

    this.input.on(
      'wheel',
      (_pointer: Phaser.Input.Pointer, _over: unknown, _dx: number, dy: number) => {
        this.zoomBy(dy > 0 ? -0.12 : 0.12);
      },
    );

    this.scale.on('resize', () => this.fitToScreen());
  }

  /**
   * Снимает подписки сцены с общей шины. Вызывается из React при размонтировании:
   * иначе обработчики уничтоженной сцены остаются висеть и продолжают выполняться
   * на каждой команде интерфейса.
   */
  detachUiListeners(): void {
    this.unsubscribe.forEach((off) => off());
    this.unsubscribe = [];
    setMapLocator(null);
  }

  /**
   * Звезда или флот в пикселях страницы — указке обучения (26.10.2026, `game/mapPoints.ts`). Камера считает от
   * угла холста, поэтому к ней прибавляется место холста на странице. Объект за краем видимой карты — {@code null}:
   * показывать туда нечем.
   */
  private pagePoint(kind: MapPointKind, id: string): PagePoint | null {
    const world = kind === 'star'
      ? this.starsById.get(id)?.star
      : this.fleetViews.find((view) => view.fleet.id === id)?.icon;
    if (!world) {
      return null;
    }
    const camera = this.cameras.main;
    if (!camera.worldView.contains(world.x, world.y)) {
      return null;
    }
    const canvas = this.game.canvas.getBoundingClientRect();
    return {
      x: canvas.left + camera.x + (world.x - camera.worldView.x) * camera.zoom,
      y: canvas.top + camera.y + (world.y - camera.worldView.y) * camera.zoom,
    };
  }

  /** Подписка на команды React → Phaser. */
  private installUiListeners(): void {
    setMapLocator((kind, id) => this.pagePoint(kind, id));
    this.unsubscribe = [
      gameEvents.on('map:load', ({ map, players }) => this.renderMap(map, players)),
      gameEvents.on('map:fit', () => this.fitToScreen()),
      gameEvents.on('map:shift', ({ dx, dy }) => this.shiftView(dx, dy)),
      gameEvents.on('map:shift-back', () => this.shiftBack()),
      gameEvents.on('map:fleets', ({ fleets, color, turn }) => {
        this.fleets = fleets;
        this.turn = turn;
        this.fleetColor = Phaser.Display.Color.HexStringToColor(color).color;
        this.fleetGlyph = ownerGlyph(color);
        this.renderFleets();
      }),
      gameEvents.on('fleet:targeting', ({ fleetId, reachableSystemIds }) =>
        this.setTargeting(fleetId, new Set(reachableSystemIds))),
      gameEvents.on('map:focus-system', ({ systemId }) => {
        const view = this.starsById.get(systemId);
        if (!view) {
          return;
        }
        this.cameras.main.pan(view.star.x, view.star.y, 300, 'Sine.easeInOut');
        this.select(systemId);
      }),
      gameEvents.on('map:toggle-labels', ({ visible }) => {
        this.labelsVisible = visible;
        this.stars.forEach((view) => view.label?.setVisible(visible && !view.hiddenByLayout));
      }),
      gameEvents.on('map:select-system', ({ systemId }) => this.select(systemId)),
      gameEvents.on('map:step', ({ dx, dy }) => this.step(dx, dy)),
      gameEvents.on('map:activate', () => this.activate()),
      gameEvents.on('map:fleet-here', () => this.fleetHere()),
      gameEvents.on('map:clear-selection', () => this.select(null)),
    ];

    // Подстраховка на штатное завершение сцены. На события Phaser полагаться нельзя:
    // если game.destroy() приходит во время загрузки движка, отложенный destroy уже
    // не выполняется и ни SHUTDOWN, ни DESTROY не приходят вовсе.
    this.events.once(Phaser.Scenes.Events.SHUTDOWN, () => this.detachUiListeners());
    this.events.once(Phaser.Scenes.Events.DESTROY, () => this.detachUiListeners());
  }

  private clearMap(): void {
    this.fleetViews.forEach((view) => {
      view.icon.destroy();
      view.badge?.destroy();
      view.eta?.destroy();
    });
    this.fleetViews = [];
    this.foreignViews.forEach((view) => {
      view.icon.destroy();
      view.badge?.destroy();
      view.eta?.destroy();
    });
    this.foreignViews = [];
    this.foreignHint?.destroy();
    this.foreignHint = null;
    this.stars.forEach((view) => {
      view.star.destroy();
      view.label?.destroy();
      view.ownerRing?.destroy();
      view.specialRing?.destroy();
      view.monsterRing?.destroy();
      view.monsterIcon?.destroy();
      view.markFlag?.destroy();
      view.scannerRing?.destroy();
    });
    this.stars = [];
    this.labelOrder = [];
    this.starsById.clear();
    this.selectedSystemId = null;
    this.field?.destroy();
    this.field = null;
    this.selectionRing?.destroy();
    this.selectionRing = null;
    this.courseLine?.destroy();
    this.courseLine = null;
    this.hoveredSystemId = null;
  }
}

/**
 * Цвета хозяев планет системы — п. 11.3, по порядку орбит и без повторов: колония и застава
 * одинаково делают звезду «чьей». Чужой, о ком сервер ничего не прислал (нет в списке
 * игроков), не красит — цвета у него нет.
 */
function ownerColors(system: StarSystem, colorByPlayer: Map<string, string>): string[] {
  const colors: string[] = [];
  // Неразведанная система с известным хозяином — п. 15: планет нет, хозяева пришли списком.
  for (const owner of system.knownOwners ?? []) {
    const color = colorByPlayer.get(owner);
    if (color && !colors.includes(color)) {
      colors.push(color);
    }
  }
  for (const planet of system.planets) {
    const color = planet.ownerPlayerId ? colorByPlayer.get(planet.ownerPlayerId) : undefined;
    if (color && !colors.includes(color)) {
      colors.push(color);
    }
  }
  return colors;
}

/**
 * Красит подпись звезды: ничьей — прежним цветом, одного хозяина — его цветом, нескольких —
 * названием, поделённым на равные доли по цвету каждого. Доли — заливкой с жёсткими
 * границами, а не отдельными надписями: подпись остаётся одним объектом, и раскладка
 * подписей (`layoutLabels`) меряет её так же, как любую другую.
 */
function paintOwners(label: Phaser.GameObjects.Text, fallback: string, colors: string[]): void {
  if (colors.length === 0) {
    label.setColor(fallback);
    return;
  }
  if (colors.length === 1) {
    label.setColor(colors[0]);
    return;
  }
  const gradient = label.context.createLinearGradient(0, 0, label.width, 0);
  colors.forEach((color, index) => {
    gradient.addColorStop(index / colors.length, color);
    gradient.addColorStop((index + 1) / colors.length, color);
  });
  label.setFill(gradient);
}
