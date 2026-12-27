import type { Battle } from '../../api/types';

/**
 * Вид гибели на поле — п. 8 (решение хозяина проекта 22.10.2026): обычная гибель — разлом на куски,
 * разбитый двигатель и самоподрыв — взрыв с ударной волной, чудища — каждое своей смертью.
 */
export type DeathKind = 'break' | 'blast' | 'amoeba' | 'crystal' | 'eel' | 'hydra' | 'dragon' | 'guardian';

const MONSTERS: DeathKind[] = ['amoeba', 'crystal', 'eel', 'hydra', 'dragon', 'guardian'];

/** Вид гибели по причине (`DESTROYED.cause` сервера) и телу: чудище — своим видом, корабль — разломом или взрывом. */
export const deathKind = (cause: string | undefined, hullCode: string | undefined): DeathKind => {
  const monster = hullCode?.endsWith('-body') ? hullCode.slice(0, -'-body'.length) : null;
  if (monster && (MONSTERS as string[]).includes(monster)) {
    return monster as DeathKind;
  }
  return cause === 'BLAST' || cause === 'SELF_DESTRUCT' ? 'blast' : 'break';
};

export type Verdict = 'victory' | 'defeat' | 'retreat' | 'draw';

/**
 * Исход боя глазами игрока — по полю, а не по строке сервера: кто остался, кто ушёл.
 * Свои живы, чужих нет — победа; своих нет, но кто-то ушёл отходом — отступление; своих нет вовсе —
 * поражение; живы обе стороны (бой упёрся в предел кругов) — ничья.
 */
export const verdictOf = (battle: Battle): Verdict => {
  const mineAlive = battle.ships.some((ship) => ship.yours && !ship.destroyed && !ship.retreated);
  const theirsAlive = battle.ships.some((ship) => !ship.yours && !ship.destroyed && !ship.retreated);
  const mineLeft = battle.ships.some((ship) => ship.yours && ship.retreated);
  if (mineAlive && !theirsAlive) {
    return 'victory';
  }
  if (!mineAlive && mineLeft) {
    return 'retreat';
  }
  if (!mineAlive) {
    return 'defeat';
  }
  return 'draw';
};
