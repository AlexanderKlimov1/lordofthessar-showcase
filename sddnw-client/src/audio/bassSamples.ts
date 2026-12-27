/**
 * Сэмплы баса — Growlybass (Karoryfer Samples, CC0).
 *
 * Пульс баса синтезировался приглушённой пилой и в записи полной темы слышался мотором
 * синтезатора (замечание хозяина проекта 19.12.2026). Теперь его играет записанная
 * струна. Устройство — как у рояля (`pianoSamples.ts`): сэмплы берутся по АДРЕСУ, в git
 * их нет (их скачивает `tools/fetch_guitar.py`), промежуточные ноты — сдвигом высоты
 * ближайшей записанной. Не нашлись — пульс играет прежней пилой.
 *
 * Ниже ре-бемоль большой октавы сэмплов нет: соло баса, которое уходит туда, играет
 * прежней физической моделью струны (`stringBuffer`) — она ниже не теряет характера.
 */

/** Записанная нота (MIDI) → имя файла. */
const RECORDED: [number, string][] = [
  [37, 'db2'], [40, 'e2'], [42, 'gb2'], [45, 'a2'],
  [48, 'c3'], [51, 'eb3'], [54, 'gb3'], [57, 'a3'],
  [60, 'c4'], [63, 'eb4'], [66, 'gb4'], [69, 'a4'], [72, 'c5'],
];

export interface BassSamples {
  /** Записанная нота, ближайшая к нужной, и во сколько раз ускорить её воспроизведение. */
  pick(note: number): { buffer: AudioBuffer; rate: number } | null;
}

const loading = new WeakMap<BaseAudioContext, Promise<BassSamples>>();

/** Загружает сэмплы в контекст звука — один раз на контекст. */
export function loadBassSamples(ctx: BaseAudioContext): Promise<BassSamples> {
  let promise = loading.get(ctx);
  if (!promise) {
    promise = (async () => {
      const buffers = new Map<number, AudioBuffer>();
      await Promise.all(RECORDED.map(async ([note, name]) => {
        try {
          const response = await fetch(`/audio/bass/${name}.wav`);
          if (!response.ok) {
            return;
          }
          buffers.set(note, await ctx.decodeAudioData(await response.arrayBuffer()));
        } catch {
          // Нет файла или не разобрался — эта нота возьмётся у соседей.
        }
      }));
      const recorded = [...buffers.keys()].sort((a, b) => a - b);
      return {
        pick(note: number) {
          if (recorded.length === 0 || note < RECORDED[0][0]) {
            return null;
          }
          const nearest = recorded.reduce((best, candidate) =>
            (Math.abs(candidate - note) < Math.abs(best - note) ? candidate : best), recorded[0]);
          return { buffer: buffers.get(nearest)!, rate: 2 ** ((note - nearest) / 12) };
        },
      };
    })();
    loading.set(ctx, promise);
  }
  return promise;
}
