import type { Battle } from '../../api/types';
import { useModalEscape } from '../useModalEscape';
import { t, useT } from '../../i18n';
import { Figure } from '../Figure';
import { verdictOf, type Verdict } from './battleOutcome';

/** Гибель корабля за бой: чей, с какой причиной и от чьего удара (`DESTROYED` сервера). */
export interface BattleDeath {
  shipId: string;
  text: string;
  cause?: string;
  /** Корабль, чей удар или взрыв стал последним; пусто — свой взрыв, самоподрыв. */
  by?: string;
}

/**
 * Почему бой проигран — короткая сводка по тому, что сервер уже прислал: силы сторон, кто убил больше
 * всего своих и сколько унесли взрывы. Победителю сводка не нужна — её и не пишем.
 */
const reasons = (battle: Battle, peak: BattlePeak, deaths: BattleDeath[], verdict: Verdict): string[] => {
  if (verdict === 'victory') {
    return [];
  }
  const lines: string[] = [];
  // Силы — наибольшие за бой: к концу у разбитой стороны их ноль, и сравнение ничего бы не сказало.
  const yours = battle.yourSide === 'ATTACKER' ? peak.attacker : peak.defender;
  const theirs = battle.yourSide === 'ATTACKER' ? peak.defender : peak.attacker;
  if (yours > 0 && theirs > yours) {
    lines.push(t('battle.result.reason.power', { theirs, yours }));
  }
  const own = deaths.filter((death) => battle.ships.find((ship) => ship.id === death.shipId)?.yours);
  const blasts = own.filter((death) => death.cause === 'BLAST' || death.cause === 'BLAST_HIT').length;
  const killers = new Map<string, number>();
  own.filter((death) => death.by && death.cause === 'SHOT')
    .forEach((death) => killers.set(death.by!, (killers.get(death.by!) ?? 0) + 1));
  const [top, count] = [...killers.entries()].sort((a, b) => b[1] - a[1])[0] ?? [];
  const killer = top ? battle.ships.find((ship) => ship.id === top) : undefined;
  if (killer && count) {
    lines.push(t('battle.result.reason.killer', { name: killer.designName, n: count }));
  }
  if (blasts > 0) {
    lines.push(t('battle.result.reason.blasts', { n: blasts }));
  }
  if (verdict === 'retreat') {
    lines.push(t('battle.result.reason.retreat'));
  }
  if (verdict === 'draw') {
    lines.push(t('battle.result.reason.draw'));
  }
  return lines;
};

/**
 * Итог боя — модальное окно с одной кнопкой «Ок» (решение хозяина проекта 22.10.2026): кто победил,
 * сколько потеряно своих, сколько уничтожено чужих, и коротко — почему бой проигран. Встаёт, когда
 * отыграли последние залпы и взрывы; «Ок» закрывает бой.
 */
/** Наибольшая сила сторон за бой — сервер присылает силу уцелевших, и к концу она падает. */
export interface BattlePeak {
  attacker: number;
  defender: number;
}

export function BattleResult({ battle, peak, deaths, onOk }: {
  battle: Battle;
  peak: BattlePeak;
  deaths: BattleDeath[];
  onOk: () => void;
}) {
  useT();
  useModalEscape(true, onOk);
  const verdict = verdictOf(battle);
  const yourName = battle.yourSide === 'ATTACKER' ? battle.attackerName : battle.defenderName;
  const theirName = battle.yourSide === 'ATTACKER' ? battle.defenderName : battle.attackerName;
  const lost = battle.ships.filter((ship) => ship.yours && ship.destroyed).length;
  const killed = battle.ships.filter((ship) => !ship.yours && ship.destroyed).length;
  const gone = battle.ships.filter((ship) => ship.yours && ship.retreated).length;
  const ownDeaths = deaths.filter((death) => battle.ships.find((ship) => ship.id === death.shipId)?.yours);
  const monster = battle.ships.find((ship) => ship.monster);
  const monsterLeft = monster && !monster.destroyed && monster.maxStructure > 0
    ? Math.round((100 * (monster.structure + monster.armour)) / (monster.maxStructure + monster.maxArmour))
    : null;
  const why = reasons(battle, peak, deaths, verdict);
  const winner = verdict === 'victory' ? yourName : verdict === 'draw' ? null : theirName;
  return (
    <div className="fixed inset-0 z-[70] flex items-center justify-center bg-black/60 p-4" role="dialog" aria-modal="true"
         aria-label={t('battle.result.title')}>
      <div className="panel w-full max-w-lg">
        <div className="panel-title">{t('battle.result.title')} · {battle.systemName}</div>
        <p className={`text-22 ${verdict === 'victory' ? 'text-good' : verdict === 'draw' ? 'text-ink-bright' : 'text-danger'}`}>
          {t(`battle.result.${verdict}`)}
        </p>
        {winner ? <p className="mt-1 text-16 text-ink">{t('battle.result.winner', { name: winner })}</p> : null}
        <dl className="mt-3 grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 text-16">
          <dt className="text-ink-soft">{t('battle.result.lost')}</dt>
          <dd><Figure accent="value" tone={lost > 0 ? 'danger' : undefined}>{lost}</Figure></dd>
          <dt className="text-ink-soft">{t('battle.result.killed')}</dt>
          <dd><Figure accent="value">{killed}</Figure></dd>
          {gone > 0 ? (
            <>
              <dt className="text-ink-soft">{t('battle.result.retreated')}</dt>
              <dd><Figure accent="value">{gone}</Figure></dd>
            </>
          ) : null}
        </dl>
        {monster ? (
          <p className="mt-2 text-14 text-lamp">
            {monsterLeft === null ? t('battle.losses.monsterSlain') : t('battle.losses.monsterLeft', { n: monsterLeft })}
          </p>
        ) : null}
        {why.length > 0 ? (
          <div className="mt-3">
            <p className="text-13 text-ink-dim">{t('battle.result.why')}</p>
            <ul className="mt-1 space-y-0.5 text-14 text-ink">
              {why.map((line, index) => <li key={index}>· {line}</li>)}
            </ul>
          </div>
        ) : null}
        {ownDeaths.length > 0 ? (
          <ul className="mt-3 max-h-32 space-y-0.5 overflow-y-auto text-13 text-danger">
            {ownDeaths.map((death, index) => <li key={index}>✕ {death.text}</li>)}
          </ul>
        ) : null}
        <div className="mt-4 flex justify-end">
          <button type="button" autoFocus className="border border-space-600 bg-space-900 px-8 py-1 text-14 uppercase tracking-[0.2em] text-ink hover:text-accent"
                  onClick={onOk}>
            {t('battle.result.ok')}
          </button>
        </div>
      </div>
    </div>
  );
}
