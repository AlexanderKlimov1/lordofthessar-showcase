import { useState } from 'react';
import type { Battle, BattleShip } from '../../api/types';
import { shipLabel, sideColor } from './battleVisuals';
import { ShipPicture } from '../ship/shipArt';
import { t, tf, useT } from '../../i18n';
import { Figure } from '../Figure';
import { ACCENTS, figureLabelClass } from '../accent';

/**
 * Нижняя полоса тактического боя — п. 8, полоса окна боя MOO II
 * (`docs/moo2/battle.png`).
 *
 * Пять сегментов слева направо, как в оригинале: карточка корабля, чей ход; его оружие и
 * особые модули вкладками; кнопки хода сеткой; ящик систем числами; мини-карта поля.
 * Больше на полосе нет ничего, и это правило самого оригинала: **всё, что нужно в бою,
 * стоит внизу**, а поле остаётся полем.
 *
 * Прежде у сцены были заголовок, полоса очереди, полоса сил сторон и журнал во всю
 * правую треть экрана — четыре ряда служебного текста вокруг поля. Полоса заменила их
 * все: очередь видна по тому, чей корабль сейчас в карточке, силы сторон — в мини-карте,
 * а журнал ушёл за поле (его показывает сама сцена).
 */
export function BattleBar({
  battle,
  ship,
  mine,
  busy,
  demo,
  weaponRows,
  onToggleWeapon,
  onPass,
  onAuto,
  auto,
  onQuick,
  onRetreat,
  onSelfDestruct,
  boarding,
  onBoard,
  onScan,
  scanMode,
  onOptions,
  onClose,
}: {
  battle: Battle;
  /** Корабль, чей ход; пусто — бой кончился. */
  ship: BattleShip | null;
  /** Ход этого игрока: только тогда кнопки и работают. */
  mine: boolean;
  busy: boolean;
  demo: boolean;
  /** Включённые строки оружия корабля, чей ход; пусто — корабля нет. */
  weaponRows: number[] | null;
  /** Включить или выключить строку оружия — только в свой ход. */
  onToggleWeapon: (row: number) => void;
  onPass: () => void;
  /** Кнопка AUTO оригинала — переключатель (22.10.2026): компьютер ходит за игрока, бой виден по шагам. */
  onAuto: () => void;
  /** Режим AUTO включён. */
  auto: boolean;
  /** Быстрый бой (Quick Combat): компьютер досчитывает бой до конца разом и показывает итог. */
  onQuick: () => void;
  onRetreat: () => void;
  /** Самоподрыв — п. 8: гарантированный взрыв своего корабля по воле игрока. */
  onSelfDestruct: () => void;
  /** Включённый режим — абордаж или рейд — и переключатель его (п. 8, кнопка BOARD оригинала). */
  boarding: 'BOARD' | 'RAID' | null;
  onBoard: (mode: 'BOARD' | 'RAID') => void;
  onScan: () => void;
  /** Режим осмотра включён (п. 13): кнопка подсвечена и ждёт клика по кораблю на поле. */
  scanMode: boolean;
  onOptions: () => void;
  onClose: () => void;
}) {
  useT();
  return (
    /*
      На узком окне полоса ПЕРЕНОСИТСЯ (`flex-wrap`), а не сжимает оружие: прочие сегменты
      фиксированной ширины, и колонка оружия (`flex-1`) сжималась до нуля — выбрать стволы
      перед залпом было нельзя. Так же устроена нижняя полоса карты (правила проекта).
    */
    <footer className="flex flex-none flex-wrap gap-2 border-t-2 border-space-700 bg-space-900/50 p-2">
      <ShipCard ship={ship} mine={mine} demo={demo} />
      <Loadout ship={ship} rows={weaponRows} canChoose={mine && !busy && !ship?.fired}
               onToggle={onToggleWeapon} />
      <Actions
        mine={mine}
        busy={busy}
        demo={demo}
        over={battle.state !== 'IN_PROGRESS'}
        canScan={ship !== null}
        scanMode={scanMode}
        onPass={onPass}
        onAuto={onAuto}
        auto={auto}
        onQuick={onQuick}
        onRetreat={onRetreat}
        canRetreat={ship !== null && !ship.platform && !ship.immobile && !ship.engineWrecked}
        onSelfDestruct={onSelfDestruct}
        boarding={boarding}
        canBoard={(ship?.marines ?? 0) > 0}
        onBoard={onBoard}
        onScan={onScan}
        onOptions={onOptions}
        onClose={onClose}
      />
      <Systems ship={ship} />
      <MiniMap battle={battle} />
    </footer>
  );
}

/** Рамка сегмента полосы: у всех пяти она одна. */
function Segment({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <section className={`flex flex-col border border-space-700 bg-space-950/60 ${className ?? ''}`}>
      {children}
    </section>
  );
}

/** Плашка названия сегмента — как «Systems» в оригинале. */
function Plaque({ children }: { children: React.ReactNode }) {
  return (
    <span className="truncate border-b border-space-800 bg-space-900/60 px-2 py-0.5 text-center text-13 text-accent">
      {children}
    </span>
  );
}

/**
 * Карточка корабля, чей ход, — левый сегмент полосы.
 *
 * Имя плашкой сверху, под ней силуэт, внизу полоски состояния делениями: щит, броня,
 * прочность. Деления, а не числа, — как в оригинале: в бою важно «сколько осталось от
 * целого», а точные числа стоят рядом, в ящике систем.
 */
function ShipCard({ ship, mine, demo }: { ship: BattleShip | null; mine: boolean; demo: boolean }) {
  if (!ship) {
    return (
      <Segment className="w-40 flex-none">
        <Plaque>{t('battle.bar.noShip')}</Plaque>
      </Segment>
    );
  }
  return (
    <Segment className="w-40 flex-none">
      <Plaque>{shipLabel(ship)}</Plaque>
      <div className="flex min-h-0 flex-1 items-center justify-center bg-space-950 p-1">
        {/* Тот же рисунок корпуса, что на поле боя (`ui/ship/shipArt.tsx`). */}
        <ShipPicture hullCode={ship.hullCode} hullSize={ship.hullSize} color={sideColor(ship)}
                     size={56} label={ship.hullName} />
      </div>
      <span className="truncate px-2 text-12 text-ink-dim">
        {demo ? ship.ownerName : mine ? t('battle.bar.yourTurn') : t('battle.bar.theirTurn')}
      </span>
      {/* Своё — на виду (пункт 98): проект, собранный самим игроком, назван так прямо в бою. */}
      {!demo && ship.yours && ship.crafted ? (
        <span className="truncate px-2 text-12 text-lamp">✎ {t('battle.bar.yourDesign')}</span>
      ) : null}
      {/*
        Сделан ли залп этим кораблём: стрелять он может раз за ход, и без этой строки
        игрок узнавал бы об этом отказом сервера. Остаток хода стоит рядом, в ящике систем.
      */}
      <span className="truncate px-2 text-12 text-ink-faint">
        {ship.fired ? t('battle.bar.fired') : t('battle.bar.ready')}
      </span>
      {/* Пехота на борту — ею берут на абордаж и ею же отбиваются (п. 8). */}
      <span className="truncate px-2 text-12 text-ink-faint">
        {ship.captured
          ? t('battle.bar.capturedMarines', { n: ship.marines })
          : t('battle.bar.marines', { n: ship.marines })}
      </span>
      <div className="space-y-0.5 p-1">
        <Bar value={ship.shield} max={Math.max(ship.maxShield ?? ship.shield, 1)} color="#7dd3fc" />
        <Bar value={ship.armour} max={Math.max(ship.maxArmour, 1)} color="#fbbf24" />
        <Bar value={ship.structure} max={Math.max(ship.maxStructure, 1)} color="#f87171" />
      </div>
    </Segment>
  );
}

/**
 * Полоска состояния делениями — как в оригинале, где прочность и броня показаны рядами
 * цветных квадратиков. Делений всегда двадцать: длина полоски не должна прыгать от того,
 * сколько у корабля брони.
 */
function Bar({ value, max, color }: { value: number; max: number; color: string }) {
  const filled = Math.round((Math.max(0, value) / Math.max(1, max)) * 20);
  return (
    <span className="flex gap-px">
      {Array.from({ length: 20 }, (_, index) => (
        <span
          key={index}
          className="h-1.5 flex-1"
          style={{ background: index < filled ? color : '#16203a' }}
        />
      ))}
    </span>
  );
}

/**
 * Оружие и особые модули корабля — второй сегмент, вкладки `WEAPONS | SPECIALS`
 * оригинала.
 *
 * <b>Строка оружия — переключатель</b> (п. 8, как в оригинале): в свой ход щелчок включает
 * или выключает строку, и залп идёт только включёнными стволами. Включённая строка
 * помечена квадратом и ярче, выключенная — тусклая; дальность строки стоит рядом, потому
 * что от неё зависит, что покажет прицел на поле.
 *
 * Список у разведчика пуст, и это не поломка: вспомогательный корабль оружия не несёт
 * вовсе — так и в оригинале, где на кадре у Scout обе вкладки пусты.
 */
function Loadout({ ship, rows, canChoose, onToggle }: {
  ship: BattleShip | null;
  rows: number[] | null;
  canChoose: boolean;
  onToggle: (row: number) => void;
}) {
  const [tab, setTab] = useState<'WEAPON' | 'SPECIAL'>('WEAPON');
  const weapons = ship?.weapons ?? [];
  const specials = ship?.specials ?? [];
  return (
    <Segment className="min-w-64 flex-1">
      <span className="flex border-b border-space-800 text-13">
        <Tab active={tab === 'WEAPON'} onClick={() => setTab('WEAPON')}>
          {t('battle.bar.weapons')}
        </Tab>
        <Tab active={tab === 'SPECIAL'} onClick={() => setTab('SPECIAL')}>
          {t('battle.bar.specials')}
        </Tab>
      </span>
      <div className="min-h-0 flex-1 overflow-y-auto px-2 py-1 text-13 leading-snug">
        {tab === 'WEAPON' ? (
          weapons.length === 0 ? (
            <p className="text-ink-faint">{t('battle.bar.none')}</p>
          ) : (
            weapons.map((weapon, index) => {
              const live = weapon.count - weapon.wrecked > 0;
              const on = live && (rows === null || rows.includes(index));
              return (
              <button
                key={`${weapon.name}-${index}`}
                type="button"
                disabled={!canChoose || !live}
                aria-pressed={on}
                title={t(on ? 'battle.bar.weaponOn.title' : 'battle.bar.weaponOff.title')}
                onClick={() => onToggle(index)}
                // Строка — одна ступень `note` на все числа: полоса боя плотная, кегль 13–14.
                // Выключенная строка остаётся погашенной: это состояние, а не ступень.
                className={'flex w-full items-baseline gap-1 truncate text-left disabled:cursor-default '
                  + (on ? figureLabelClass('note') : `${ACCENTS.note.type} text-ink-off`)
                  + (canChoose && live ? ' hover:bg-space-800' : '')}
              >
                <span className={`inline-block h-2.5 w-2.5 flex-none border ${
                  on ? 'border-accent bg-accent' : 'border-space-600'}`} />
                <Figure accent="note">{Math.max(0, weapon.count - weapon.wrecked)}</Figure>{' '}
                · {weapon.name} ·{' '}
                <span>
                  {tf('battle.bar.damage', { n: <Figure accent="note">{weapon.damage}</Figure> })}
                </span>
                {weapon.range !== undefined ? (
                  <span>
                    {' · '}
                    {tf('battle.bar.range', { n: <Figure accent="note">{weapon.range}</Figure> })}
                  </span>
                ) : null}
                {weapon.modifications.length > 0 ? (
                  <span> · {weapon.modifications.join(', ')}</span>
                ) : null}
                {/* Выбитые гнёзда — п. 8: ствол на корабле есть, а стрелять им уже нечем. */}
                {weapon.wrecked > 0 ? (
                  <span className="text-danger">
                    {' · '}
                    {tf('battle.bar.wrecked', { n: <Figure accent="note" tone="danger">{weapon.wrecked}</Figure> })}
                  </span>
                ) : null}
              </button>
              );
            })
          )
        ) : specials.length === 0 ? (
          <p className="text-ink-faint">{t('battle.bar.none')}</p>
        ) : (
          specials.map((special) => (
            <p key={special} className="truncate text-ink">
              {special}
            </p>
          ))
        )}
      </div>
    </Segment>
  );
}

function Tab({
  active,
  onClick,
  children,
}: {
  active: boolean;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`flex-1 px-2 py-0.5 uppercase tracking-[0.15em] ${
        active ? 'bg-space-800 text-accent' : 'text-ink-dim hover:text-ink'
      }`}
    >
      {children}
    </button>
  );
}

/**
 * Кнопки хода — средний сегмент. В оригинале их шесть сеткой два на три
 * (`AUTO`, `SCAN`, `BOARD`, `RETREAT`, `WAIT`, `DONE`) и `OPTIONS` под ними.
 *
 * У нас: осмотр, отход, «готов», настройки, абордаж и рейд, `AUTO` — переключатель, при котором
 * компьютер ходит за игрока и бой рисуется по шагам (22.10.2026), — «быстрый бой» (Quick Combat:
 * досчитать бой разом и показать итог) и самоподрыв. `WAIT` (пропустить очередь и вернуться в конце
 * круга) механики в игре нет, и кнопки, которая ничего не делает, тоже нет.
 *
 * **Самоподрыв спрашивает подтверждения** (п. 8): это единственная кнопка боя, которая
 * уничтожает свой корабль наверняка, и промах по ней стоил бы дредноута. Второе нажатие
 * той же кнопки и есть подтверждение — окошка ради одной строки не заводим.
 */
function Actions({
  mine,
  busy,
  demo,
  over,
  canScan,
  scanMode,
  onPass,
  onAuto,
  auto,
  onQuick,
  onRetreat,
  canRetreat,
  onSelfDestruct,
  boarding,
  canBoard,
  onBoard,
  onScan,
  onOptions,
  onClose,
}: {
  mine: boolean;
  busy: boolean;
  demo: boolean;
  over: boolean;
  canScan: boolean;
  /** Режим осмотра включён (п. 13): кнопка подсвечена, ждёт клика по кораблю на поле. */
  scanMode: boolean;
  onPass: () => void;
  onAuto: () => void;
  auto: boolean;
  onQuick: () => void;
  onRetreat: () => void;
  /** Кораблю есть чем уйти: не платформа и не обездвижен. */
  canRetreat: boolean;
  onSelfDestruct: () => void;
  boarding: 'BOARD' | 'RAID' | null;
  canBoard: boolean;
  onBoard: (mode: 'BOARD' | 'RAID') => void;
  onScan: () => void;
  onOptions: () => void;
  onClose: () => void;
}) {
  const [arming, setArming] = useState(false);
  // Пока включён AUTO, ходит компьютер: свои кнопки хода гаснут, остаётся сам переключатель.
  const busyNow = demo || !mine || busy || over || auto;
  return (
    <Segment className="w-56 flex-none">
      <div className="grid grid-cols-2 gap-1 p-1">
        <Action onClick={onScan} danger={scanMode} disabled={!canScan && !scanMode}>
          {scanMode ? t('battle.action.scanPick') : t('battle.action.scan')}
        </Action>
        {/*
          Отход — приказ ЭТОМУ кораблю (п. 8): он разворачивается и уйдёт в свой следующий ход.
          Неподвижному и платформе уходить нечем — кнопка гаснет, а не отказывает после нажатия.
        */}
        <Action onClick={onRetreat}
                disabled={busyNow || !canRetreat}>
          {t('battle.action.retreat')}
        </Action>
        <Action onClick={onPass} disabled={busyNow}>
          {t('battle.action.done')}
        </Action>
        <Action onClick={onOptions}>{t('battle.action.options')}</Action>
        {/*
          Абордаж и рейд — п. 8, кнопка BOARD оригинала («to either raid or attempt to capture»):
          включают выбор цели, и щелчок по чужому кораблю в досягаемости отправляет на него
          пехоту. Повторное нажатие выбор снимает.
        */}
        <Action danger={boarding === 'BOARD'} disabled={busyNow || !canBoard} onClick={() => onBoard('BOARD')}>
          {boarding === 'BOARD' ? t('battle.action.boardPick') : t('battle.action.board')}
        </Action>
        <Action danger={boarding === 'RAID'} disabled={busyNow || !canBoard} onClick={() => onBoard('RAID')}>
          {boarding === 'RAID' ? t('battle.action.raidPick') : t('battle.action.raid')}
        </Action>
        {/*
          AUTO оригинала — переключатель (решение хозяина проекта 22.10.2026): компьютер ходит за игрока,
          и бой рисуется по шагам, не дожидаясь нажатий; второе нажатие возвращает управление. Включить
          можно и не в свой ход — компьютер подхватит со следующего. Быстрый бой досчитывает всё разом.
        */}
        <Action danger={auto} onClick={onAuto} disabled={demo || over}>
          {auto ? t('battle.action.autoOn') : t('battle.action.auto')}
        </Action>
        <Action onClick={onQuick} disabled={busyNow}>
          {t('battle.action.quick')}
        </Action>
        <span className="col-span-2">
          <Action
            wide
            danger={arming}
            disabled={busyNow}
            onClick={() => {
              if (arming) {
                setArming(false);
                onSelfDestruct();
              } else {
                setArming(true);
              }
            }}
          >
            {arming ? t('battle.action.selfDestructConfirm') : t('battle.action.selfDestruct')}
          </Action>
        </span>
        <span className="col-span-2">
          <Action onClick={onClose} wide>
            {over ? t('common.closeEsc') : t('battle.minimize')}
          </Action>
        </span>
      </div>
    </Segment>
  );
}

function Action({
  children,
  onClick,
  disabled,
  wide,
  danger,
}: {
  children: React.ReactNode;
  onClick: () => void;
  disabled?: boolean;
  wide?: boolean;
  /** Взведённая кнопка самоподрыва: красным, чтобы второе нажатие не было случайным. */
  danger?: boolean;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className={
        'border bg-space-900 py-1 text-13 uppercase tracking-[0.15em] '
        + (danger ? 'border-danger text-danger ' : 'border-space-600 ')
        + (disabled ? 'text-ink-off' : danger ? '' : 'text-ink hover:border-space-500 hover:text-accent ')
        + (wide ? ' w-full' : '')
      }
    >
      {children}
    </button>
  );
}

/**
 * Ящик систем — четвёртый сегмент, `Systems` оригинала: двигатель, щит, компьютер,
 * прочность, броня, а внизу отдельной парой скорость и остаток хода.
 *
 * Названия систем приходят с сервера вместе с кораблём: на поле корабль хранится числами,
 * а чем он собран — знает его проект.
 */
function Systems({ ship }: { ship: BattleShip | null }) {
  return (
    <Segment className="w-52 flex-none">
      <Plaque>{t('battle.systems')}</Plaque>
      {ship ? (
        <dl className="flex-1 space-y-0.5 px-2 py-1">
          <Row
            label={ship.engineName ?? t('battle.systems.drive')}
            value={ship.speed}
            wrecked={ship.engineWrecked}
          />
          {/*
            У системы, которой на корабле нет, числа не показываем вовсе: в оригинале
            там стоит просто «No Shields», без нуля справа. Ноль читался бы как значение.
          */}
          <Row
            label={ship.shieldName ?? t('battle.systems.noShield')}
            value={ship.shieldName ? ship.shield : null}
            wrecked={ship.shieldWrecked}
          />
          <Row
            label={ship.computerName ?? t('battle.systems.noComputer')}
            value={ship.computerName ? ship.attack : null}
            wrecked={ship.computerWrecked}
          />
          <Row label={t('battle.systems.structure')} value={ship.structure} />
          <Row label={ship.armourName ?? t('battle.systems.armour')} value={ship.armour} />
          <span className="block pt-1">
            <Row label={t('battle.systems.maxSpeed')} value={ship.speed} />
            <Row label={t('battle.systems.remaining')} value={ship.moveLeft} />
          </span>
        </dl>
      ) : null}
    </Segment>
  );
}

/**
 * Строка ящика систем; разбитая перечёркнута и подписана — п. 8.
 *
 * Перечёркнутого мало: зачёркнутую строку легко принять за «этого у корабля нет», а
 * разница велика — разбитый двигатель значит, что корабль уже никуда не уйдёт.
 */
function Row({
  label,
  value,
  wrecked,
}: {
  label: string;
  value: number | null;
  wrecked?: boolean;
}) {
  return (
    <div className="flex justify-between gap-2">
      <dt className={'truncate ' + (wrecked ? `${ACCENTS.note.type} text-danger line-through` : figureLabelClass('note'))}>
        {label}
      </dt>
      <dd className={'flex-none ' + (wrecked ? `${ACCENTS.note.type} text-danger` : '')}>
        {wrecked ? t('battle.systems.wrecked') : value === null ? '' : <Figure accent="note">{value}</Figure>}
      </dd>
    </div>
  );
}

/**
 * Мини-карта поля — правый сегмент: всё поле целиком точками, свои и чужие своими
 * цветами, корабль, чей ход, — кольцом.
 *
 * В оригинале она показывает и то, какая часть поля видна на экране; у нас поле влезает
 * целиком, поэтому рамки видимости нет, зато есть силы сторон числами — их раньше
 * показывала своя полоса сверху, а смотреть на них нужно ровно тогда, когда смотришь на
 * расстановку.
 */
function MiniMap({ battle }: { battle: Battle }) {
  const alive = battle.ships.filter((ship) => !ship.destroyed && !ship.retreated);
  return (
    <Segment className="w-56 flex-none">
      <svg viewBox={`0 0 ${battle.width} ${battle.height}`} className="min-h-0 flex-1 bg-space-950">
        {alive.map((ship) => (
          <g key={ship.id}>
            <rect
              x={ship.x}
              y={ship.y}
              width={1}
              height={1}
              fill={sideColor(ship)}
              fillOpacity={0.9}
            />
            {ship.id === battle.currentShipId ? (
              <circle
                cx={ship.x + 0.5}
                cy={ship.y + 0.5}
                r={1.4}
                fill="none"
                stroke="#fde68a"
                strokeWidth={0.4}
              />
            ) : null}
          </g>
        ))}
      </svg>
      <span className={'flex justify-between border-t border-space-800 px-2 py-0.5 ' + figureLabelClass('note')}>
        <span className="truncate">
          <span className="text-accent">{battle.attackerName}</span>{' '}
          <Figure accent="note">{battle.attackerPower}</Figure>
        </span>
        <span className="truncate">
          <Figure accent="note">{battle.defenderPower}</Figure>{' '}
          <span className="text-danger">{battle.defenderName}</span>
        </span>
      </span>
    </Segment>
  );
}
