import type { TurnReport } from '../api/types';

/** Ключ разведки флотом на свободном поиске — тот же, что у сервера (`FleetService.explore`). */
const AUTO_EXPLORED = 'turn.fleet.exploredAuto';

/** Код события разведки в отчёте хода — тот же, что у сервера. */
const EXPLORATION = 'EXPLORATION';

/**
 * Системы, которые флот разведал на этом ходу, — п. 15, по порядку событий; пусто, если разведки не было.
 *
 * Разведка это событие места: флот пришёл туда, где ещё не бывали, и сервер записал в событие саму систему.
 * Открыть её игроку нужно сразу — ради этого корабль и посылали, а искать по карте, какая из звёзд перестала быть
 * безымянной, ему негде. Все, а не первая (25.10.2026, решение хозяина проекта: «как при клике мышью на
 * систему»): экраны открываются по очереди, следующий — когда закрыт прежний.
 *
 * Разведку флота на приказе «разведывать самим» экран не открывает (field-backlog, пункт 164): приказ и значит
 * «не хочу следить сам», и находки такой разведки остаются строками итогов. Узнаётся она ключом события.
 */
export const exploredSystemIds = (report: TurnReport | null): string[] => {
  const scouted = new Set(report?.events
    .filter((event) => event.key === AUTO_EXPLORED && event.systemId)
    .map((event) => event.systemId));
  const ids = (report?.events ?? [])
    .filter((event) => event.code === EXPLORATION && event.systemId && !scouted.has(event.systemId))
    .map((event) => event.systemId as string);
  return [...new Set(ids)];
};
