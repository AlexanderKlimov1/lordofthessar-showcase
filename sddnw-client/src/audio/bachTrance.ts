/**
 * «Фуга ре минор в трансе» — опыт для Звуковой мастерской: тема фуги из Токкаты и фуги ре
 * минор (BWV 565) под транс-ритм. Решение хозяина проекта — попробовать отдельным треком,
 * заставку не трогая.
 *
 * **Ноты — Баха, без правки.** Тема фуги целиком из шестнадцатых: после шестнадцатой паузы
 * каждая нота мелодии чередуется с повторяющимся «ля» (`r16 a' g a f a e a d a cis a …`).
 * Это повторяющееся ля — скрипичный приём «педали на открытой струне», и именно оно звучит
 * как арпеджиатор: отсюда «транс». Если педаль убрать, остаётся мелодия из четырёх
 * тетрахордов (соль-фа-ми-ре, до♯-ре-ми-фа, ре-ми-фа-соль, ми-фа-соль-ля) — её и поёт брейк
 * длинными нотами, чтобы после него возвращение педали ударило сильнее. Второй голос
 * вступает, как в фуге, ответом на квинту выше (педаль ми, ля минор).
 *
 * Произведение в общественном достоянии (Бах умер в 1750 году), поэтому ноты взяты как есть;
 * звук синтезирован здесь же — чужих записей в треке нет.
 *
 * **Гармония — от транса, а не от Баха:** круг i–VI–VII–V (Dm–B♭–C–A) по два такта, и тема
 * над ним не меняется. До♯ темы над B♭ и до-бекар ответа над A — проходящие шестнадцатые,
 * так и задумано: в трансе мелодия-ostinato всегда трётся о сменяющиеся басы. Над A пэд берёт
 * пустую квинту, чтобы не спорить с до-бекаром ответа.
 *
 * Форма (такты 4/4 при 136 в минуту, всего 64 такта, около двух минут): вступление органом,
 * нарастание с бочкой и катящимся басом, основная часть, брейк, дроп с удвоением темы октавой
 * выше, концовка. Ритм ровный, а «дыхание» дают пэд и бас, приседающие от каждой бочки.
 */

import { loadPianoSamples, type PianoSamples } from './pianoSamples';

const BPM = 136;
const STEP = 60 / BPM / 4;
const STEPS_PER_BAR = 16;

/** Тема фуги: 32 шестнадцатых, `null` — пауза. Педаль ля (69) и мелодия под ней. */
const SUBJECT: (number | null)[] = (() => {
  const line = [67, 65, 64, 62, 61, 62, 64, 65, 62, 64, 65, 67, 64, 65, 67];
  const notes: (number | null)[] = [null, 69];
  line.forEach((note) => notes.push(note, 69));
  return notes;
})();

/** Ответ на квинту выше — так второй голос вступает в самой фуге (педаль ми, ля минор). */
const ANSWER = SUBJECT.map((note) => (note === null ? null : note + 7));

/** Мелодия без педали — для брейка: восьмыми, по ноте на две шестнадцатых. */
const LINE_OF = (cycle: (number | null)[]) =>
  cycle.filter((note, index): note is number => note !== null && index % 2 === 0);

interface Chord {
  bass: number;
  pad: number[];
}

/** Круг гармонии: по циклу темы (два такта) на аккорд. */
const CHORDS: Chord[] = [
  { bass: 38, pad: [50, 57, 62, 65] }, // Dm
  { bass: 34, pad: [50, 58, 62, 65] }, // B♭
  { bass: 36, pad: [52, 55, 60, 64] }, // C
  { bass: 33, pad: [52, 57, 64, 69] }, // A — пустая квинта: ответ поёт до-бекар
];

type Part = 'intro' | 'build' | 'main' | 'breakdown' | 'drop' | 'outro';

/** Форма: часть и сколько в ней тактов. */
const FORM: [Part, number][] = [
  ['intro', 8],
  ['build', 8],
  ['main', 16],
  ['breakdown', 8],
  ['drop', 16],
  ['outro', 8],
];

/**
 * Рояль на переднем плане (решение хозяина проекта: фуга — фоном, впереди — что-то медленное
 * и спокойное на рояле). Ноты — длительностями в долях, над тем же кругом аккордов; фраза —
 * восемь тактов, по циклу темы на аккорд. Первая фраза спокойная, вторая выше и светлее — она
 * звучит там, где фон гуще (нарастание, основная часть, дроп). Звуки мелодии — тоны аккорда,
 * чтобы долгая нота не тёрлась о пэд: трение оставлено шестнадцатым фуги.
 */
type Melody = [number, number][];

const PHRASE_CALM: Melody[] = [
  [[69, 2], [74, 2], [77, 3], [76, 1]], // Dm: ля — ре — фа…ми
  [[74, 4], [72, 2], [74, 2]], // B♭: ре — до, ре
  [[76, 2], [79, 2], [77, 2], [76, 2]], // C: ми, соль, фа, ми
  [[76, 3], [74, 1], [76, 4]], // A: ми…ре, ми
];

const PHRASE_HIGH: Melody[] = [
  [[74, 2], [77, 2], [81, 3], [79, 1]], // Dm: ре, фа, ля…соль
  [[77, 4], [74, 2], [77, 2]], // B♭: фа — ре, фа
  [[79, 2], [76, 2], [72, 2], [76, 2]], // C: соль, ми, до, ми
  [[76, 4], [76, 2], [69, 2]], // A: ми — ми, ля
];

/** Последний цикл пьесы: мелодия приходит на ре, левая рука — на ре-минорный аккорд. */
const PHRASE_END: Melody = [[76, 4], [74, 4]];

/** Левая рука: бас, квинта и октава аккорда — разложено и на педали. */
const LEFT_HAND: number[] = [50, 46, 48, 45];

/** Какой фразой рояль отвечает каждой части, по восьмитактовым фразам. */
const PIANO_PLAN: Record<Part, ('calm' | 'high')[]> = {
  intro: ['calm'],
  build: ['high'],
  main: ['calm', 'high'],
  breakdown: ['calm'],
  drop: ['high', 'calm'],
  outro: ['calm'],
};

/** Громкость рояля на выходе: он впереди, фуга — фоном. */
const PIANO_LEVEL = 2.2;
/** Фуга фоном: её общий уровень и потолок яркости. */
const FUGUE_LEVEL = 0.45;
const FUGUE_CUTOFF = 2600;

export const BACH_TRANCE_BARS = FORM.reduce((sum, [, bars]) => sum + bars, 0);
export const BACH_TRANCE_SECONDS = BACH_TRANCE_BARS * STEPS_PER_BAR * STEP;

function frequency(note: number): number {
  return 440 * 2 ** ((note - 69) / 12);
}

function partAt(bar: number): { part: Part; barInPart: number; partBars: number } {
  let start = 0;
  for (const [part, bars] of FORM) {
    if (bar < start + bars) {
      return { part, barInPart: bar - start, partBars: bars };
    }
    start += bars;
  }
  return { part: 'outro', barInPart: 0, partBars: 1 };
}

export class BachTrance {
  private readonly ctx: BaseAudioContext;
  private readonly master: GainNode;
  /** Пэд и бас приседают от бочки — это «дыхание» транса. */
  private readonly ducked: GainNode;
  private readonly reverb: ConvolverNode;
  private readonly echo: GainNode;
  private readonly noise: AudioBuffer;
  /** Тема фуги и орган — фоном: тише, темнее и дальше в зале. */
  private readonly fugue: GainNode;
  private piano: PianoSamples | null = null;
  private timer: number | null = null;
  private nextStep = 0;
  private nextTime = 0;

  constructor(ctx: BaseAudioContext, output: AudioNode) {
    this.ctx = ctx;
    const glue = ctx.createDynamicsCompressor();
    glue.threshold.value = -16;
    glue.ratio.value = 4;
    glue.attack.value = 0.005;
    glue.release.value = 0.2;
    this.master = ctx.createGain();
    this.master.gain.value = 0.7;
    this.master.connect(glue);
    glue.connect(output);

    this.ducked = ctx.createGain();
    this.ducked.connect(this.master);

    this.reverb = ctx.createConvolver();
    this.reverb.buffer = this.impulse(2.8);
    const wet = ctx.createGain();
    wet.gain.value = 0.35;
    this.reverb.connect(wet);
    wet.connect(this.master);

    // Эхо на пунктирную восьмую — тема с ним множится и плывёт, как у трансового арпеджиатора.
    this.echo = ctx.createGain();
    const delay = ctx.createDelay(1);
    delay.delayTime.value = STEP * 3;
    const feedback = ctx.createGain();
    feedback.gain.value = 0.38;
    const tone = ctx.createBiquadFilter();
    tone.type = 'lowpass';
    tone.frequency.value = 3000;
    this.echo.connect(delay);
    delay.connect(tone);
    tone.connect(feedback);
    feedback.connect(delay);
    const echoOut = ctx.createGain();
    echoOut.gain.value = 0.5;
    tone.connect(echoOut);
    echoOut.connect(this.master);
    echoOut.connect(this.reverb);

    this.fugue = ctx.createGain();
    this.fugue.gain.value = FUGUE_LEVEL;
    const dark = ctx.createBiquadFilter();
    dark.type = 'lowpass';
    dark.frequency.value = FUGUE_CUTOFF;
    const far = ctx.createGain();
    far.gain.value = 0.6;
    this.fugue.connect(dark);
    dark.connect(this.master);
    dark.connect(far);
    far.connect(this.reverb);

    this.noise = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate);
    const data = this.noise.getChannelData(0);
    for (let index = 0; index < data.length; index += 1) {
      data[index] = Math.random() * 2 - 1;
    }
  }

  /** Сэмплы рояля: без них передний план молчал бы. Ждать перед `start` и отрисовкой. */
  async ready(): Promise<void> {
    this.piano ??= await loadPianoSamples(this.ctx);
  }

  /** Живое звучание: планировщик с запасом, как у музыки сцен. Играет один раз, до конца. */
  start(): void {
    if (this.timer !== null || !(this.ctx instanceof AudioContext)) {
      return;
    }
    this.nextStep = 0;
    this.nextTime = this.ctx.currentTime + 0.1;
    const tick = () => {
      while (this.nextTime < this.ctx.currentTime + 0.15 && this.nextStep < BACH_TRANCE_BARS * STEPS_PER_BAR) {
        this.playStep(this.nextStep, this.nextTime);
        this.nextStep += 1;
        this.nextTime += STEP;
      }
    };
    tick();
    this.timer = window.setInterval(tick, 25);
  }

  /**
   * Отрисовка в файл: ноты ставятся по тактам, на остановках самой отрисовки. Поставленные
   * разом, все узлы пьесы (тысячи) жили бы в графе с первой секунды, и браузер считал бы их
   * каждый квант — отрисовка шла медленнее самой музыки.
   */
  scheduleOffline(ctx: OfflineAudioContext, startTime = 0.05): void {
    const barSeconds = STEPS_PER_BAR * STEP;
    const scheduleBar = (bar: number) => {
      for (let step = bar * STEPS_PER_BAR; step < (bar + 1) * STEPS_PER_BAR; step += 1) {
        this.playStep(step, startTime + step * STEP);
      }
    };
    scheduleBar(0);
    for (let bar = 1; bar < BACH_TRANCE_BARS; bar += 1) {
      const at = startTime + bar * barSeconds - 0.2;
      void ctx.suspend(Math.floor(at * ctx.sampleRate / 128) * 128 / ctx.sampleRate).then(() => {
        scheduleBar(bar);
        void ctx.resume();
      });
    }
  }

  stop(): void {
    if (this.timer !== null) {
      window.clearInterval(this.timer);
      this.timer = null;
    }
    const now = this.ctx.currentTime;
    this.master.gain.cancelScheduledValues(now);
    this.master.gain.setValueAtTime(this.master.gain.value, now);
    this.master.gain.linearRampToValueAtTime(0, now + 0.3);
    window.setTimeout(() => this.master.disconnect(), 400);
  }

  private playStep(step: number, time: number): void {
    const bar = Math.floor(step / STEPS_PER_BAR);
    const inBar = step % STEPS_PER_BAR;
    const { part, barInPart, partBars } = partAt(bar);
    const cycleStep = step % 32;
    const cycle = Math.floor(step / 32) % 4;
    const chord = CHORDS[cycle];
    const theme = cycle < 2 ? SUBJECT : ANSWER;
    const progress = (barInPart * STEPS_PER_BAR + inBar) / (partBars * STEPS_PER_BAR);
    const drums = part === 'build' || part === 'main' || part === 'drop' || (part === 'outro' && barInPart < 4);
    const full = part === 'main' || part === 'drop';

    // Ударные.
    if (drums && inBar % 4 === 0) {
      this.kick(time);
    }
    if (drums && inBar % 4 === 2) {
      this.hat(time, full ? 0.16 : 0.1, full ? 0.12 : 0.04);
    }
    if (full && inBar % 2 === 1) {
      this.hat(time, 0.05, 0.03);
    }
    if (full && (inBar === 4 || inBar === 12)) {
      this.clap(time);
    }
    // Дробь и шум перед дропом — последние четыре такта брейка.
    if (part === 'breakdown' && barInPart >= 4) {
      const density = barInPart >= 7 ? 1 : barInPart >= 6 ? 2 : 4;
      if (inBar % density === 0) {
        this.snare(time, 0.05 + 0.2 * progress);
      }
    }
    if ((part === 'breakdown' && barInPart === 4 || part === 'build' && barInPart === 4) && inBar === 0) {
      this.riser(time, 4 * STEPS_PER_BAR * STEP);
    }
    if ((part === 'main' || part === 'drop') && barInPart === 0 && inBar === 0) {
      this.crash(time);
    }

    // Аккорд и бас — раз в цикл темы.
    if (cycleStep === 0) {
      // Последний цикл отдаёт свой второй такт тонике финала.
      const length = (part === 'outro' && barInPart >= partBars - 2 ? 16 : 32) * STEP;
      const padLevel = part === 'intro' ? 0.05 + 0.05 * progress
        : part === 'breakdown' ? 0.16 : part === 'outro' ? 0.12 * (1 - progress) + 0.03 : 0.11;
      this.pad(chord.pad, time, length, padLevel, part === 'breakdown' || part === 'intro' ? 1400 + 2000 * progress : 2600);
    }
    // Последний такт — тоника, чтобы пьеса кончалась, а не обрывалась.
    if (part === 'outro' && barInPart === partBars - 1 && inBar === 0) {
      this.pad([50, 57, 62, 65, 69], time, 6, 0.14, 2000);
    }
    if (cycleStep === 0) {
      this.pianoCycle(time, part, barInPart, partBars, cycle);
    }
    if (drums && part !== 'outro' && inBar % 4 !== 0) {
      // Катящийся бас: три шестнадцатых после каждой бочки.
      this.bass(chord.bass, time, STEP * 0.9, part === 'build' ? 0.12 + 0.1 * progress : 0.22);
    }

    // Тема.
    if (part === 'breakdown') {
      const line = LINE_OF(theme);
      if (cycleStep % 2 === 0) {
        const note = line[cycleStep / 2];
        if (note !== undefined) {
          this.lead(note, time, STEP * 1.9, 0.11, 1800 + 2500 * progress, true);
        }
      }
      return;
    }
    const note = theme[cycleStep];
    if (note === null) {
      return;
    }
    switch (part) {
      case 'intro':
        this.organ(note, time, STEP * 0.95, 0.06 + 0.06 * progress);
        break;
      case 'build':
        this.lead(note, time, STEP * 0.9, 0.09, 900 + 2600 * progress, false);
        break;
      case 'main':
        this.lead(note, time, STEP * 0.9, 0.1, 3800, false);
        break;
      case 'drop':
        this.lead(note, time, STEP * 0.9, 0.1, 4500, false);
        this.lead(note + 12, time, STEP * 0.9, 0.06, 5000, true);
        break;
      case 'outro':
        this.organ(note, time, STEP * 0.95, 0.12 * (1 - progress) + 0.02);
        break;
    }
  }

  /**
   * Рояль на цикл темы (два такта): мелодия своей фразы и разложенный аккорд левой руки.
   * Педаль меняется со сменой аккорда — звуки цикла тянутся до его конца и гаснут вместе.
   */
  private pianoCycle(time: number, part: Part, barInPart: number, partBars: number, cycle: number): void {
    const beat = STEP * 4;
    const pedalUp = time + 32 * STEP + 0.15;
    const last = part === 'outro' && barInPart >= partBars - 2;
    const plan = PIANO_PLAN[part];
    const phrase = plan[Math.min(plan.length - 1, Math.floor(barInPart / 8))] === 'high' ? PHRASE_HIGH : PHRASE_CALM;
    const melody = last ? PHRASE_END : phrase[cycle];
    // Вступление и концовка тише: рояль входит и уходит, а не обрывается.
    const swell = part === 'intro' ? 0.8 : part === 'outro' ? 0.85 : 1;
    let at = time;
    melody.forEach(([note, beats], index) => {
      const accent = index === 0 ? 0.68 : 0.58;
      this.pianoNote(note, at, accent * swell, last && index === melody.length - 1 ? 6 : pedalUp - at);
      at += beats * beat;
    });
    const root = LEFT_HAND[cycle];
    const left = last ? [[root, 0], [root + 7, 2], [50, 4], [57, 5], [62, 6]] : [[root, 0], [root + 7, 2], [root + 12, 4], [root + 7, 6]];
    left.forEach(([note, beats]) => {
      const start = time + beats * beat;
      const hold = last && beats >= 4 ? 6 : (last ? time + 16 * STEP + 0.1 : pedalUp) - start;
      this.pianoNote(note, start, (beats === 0 ? 0.5 : 0.38) * swell, hold);
    });
  }

  /** Нота рояля из сэмплов: тише удар — темнее звук; демпфер гасит её через `hold` секунд. */
  private pianoNote(note: number, time: number, velocity: number, hold: number): void {
    const sample = this.piano?.pick(note);
    if (!sample) {
      return;
    }
    const ctx = this.ctx;
    const source = ctx.createBufferSource();
    source.buffer = sample.buffer;
    source.playbackRate.value = sample.rate;
    const tone = ctx.createBiquadFilter();
    tone.type = 'lowpass';
    tone.frequency.value = 1500 + velocity * velocity * 14000;
    const gain = ctx.createGain();
    const level = velocity ** 1.5 * PIANO_LEVEL;
    const natural = sample.buffer.duration / sample.rate;
    const end = time + Math.min(hold, natural);
    gain.gain.setValueAtTime(level, time);
    gain.gain.setValueAtTime(level, Math.max(time, end - 0.3));
    gain.gain.linearRampToValueAtTime(0, end);
    const pan = ctx.createStereoPanner();
    pan.pan.value = Math.max(-0.3, Math.min(0.3, (note - 62) / 50));
    const room = ctx.createGain();
    room.gain.value = 0.35;
    source.connect(tone);
    tone.connect(gain);
    gain.connect(pan);
    pan.connect(this.master);
    pan.connect(room);
    room.connect(this.reverb);
    source.start(time);
    source.stop(end + 0.02);
  }

  // --- Голоса -------------------------------------------------------------------------------

  /** Ведущий голос: пучок пил с быстрым фильтром — «щипок» трансового арпеджиатора. */
  private lead(note: number, time: number, length: number, level: number, cutoff: number, wide: boolean): void {
    const ctx = this.ctx;
    const filter = ctx.createBiquadFilter();
    filter.type = 'lowpass';
    filter.Q.value = 4;
    filter.frequency.setValueAtTime(cutoff, time);
    filter.frequency.exponentialRampToValueAtTime(Math.max(300, cutoff * 0.25), time + length * (wide ? 1.2 : 0.8));
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(0, time);
    gain.gain.linearRampToValueAtTime(level, time + 0.004);
    gain.gain.setTargetAtTime(level * 0.35, time + 0.01, length * 0.6);
    gain.gain.setTargetAtTime(0, time + length, 0.03);
    const pan = ctx.createStereoPanner();
    // Педальное ля и мелодия разведены по сторонам: так слышно, что это два голоса в одном.
    pan.pan.value = note % 12 === 9 || note % 12 === 4 ? -0.25 : 0.25;
    filter.connect(gain);
    gain.connect(pan);
    pan.connect(this.fugue);
    pan.connect(this.echo);
    const detunes = wide ? [-12, -5, 5, 12] : [-6, 6];
    const sources = detunes.map((cents) => {
      const osc = ctx.createOscillator();
      osc.type = 'sawtooth';
      osc.frequency.value = frequency(note);
      osc.detune.value = cents;
      osc.connect(filter);
      return osc;
    });
    const end = time + length + 0.2;
    sources.forEach((osc) => {
      osc.start(time);
      osc.stop(end);
    });
  }

  /** Орган вступления: сумма гармоник, как регистры 8′, 4′ и 2⅔′ — отсылка к инструменту Баха. */
  private organ(note: number, time: number, length: number, level: number): void {
    const ctx = this.ctx;
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(0, time);
    gain.gain.linearRampToValueAtTime(level, time + 0.01);
    gain.gain.setValueAtTime(level, time + length - 0.01);
    gain.gain.linearRampToValueAtTime(0, time + length);
    gain.connect(this.fugue);
    [[1, 1], [2, 0.5], [3, 0.3], [4, 0.2]].forEach(([multiple, weight]) => {
      const osc = ctx.createOscillator();
      osc.type = 'sine';
      osc.frequency.value = frequency(note) * multiple;
      const partial = ctx.createGain();
      partial.gain.value = weight;
      osc.connect(partial);
      partial.connect(gain);
      osc.start(time);
      osc.stop(time + length + 0.02);
    });
  }

  /** Пэд: пять расстроенных пил на голос — «суперпила» транса, через приседание. */
  private pad(notes: number[], time: number, length: number, level: number, cutoff: number): void {
    const ctx = this.ctx;
    const filter = ctx.createBiquadFilter();
    filter.type = 'lowpass';
    filter.frequency.value = cutoff;
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(0, time);
    gain.gain.linearRampToValueAtTime(level / notes.length, time + 0.25);
    gain.gain.setValueAtTime(level / notes.length, time + length - 0.1);
    gain.gain.linearRampToValueAtTime(0, time + length + 0.3);
    filter.connect(gain);
    gain.connect(this.ducked);
    gain.connect(this.reverb);
    notes.forEach((note) => {
      [-18, -8, 0, 8, 18].forEach((cents, index) => {
        const osc = ctx.createOscillator();
        osc.type = 'sawtooth';
        osc.frequency.value = frequency(note);
        osc.detune.value = cents;
        const pan = ctx.createStereoPanner();
        pan.pan.value = (index - 2) * 0.3;
        osc.connect(pan);
        pan.connect(filter);
        osc.start(time);
        osc.stop(time + length + 0.4);
      });
    });
  }

  private bass(note: number, time: number, length: number, level: number): void {
    const ctx = this.ctx;
    const filter = ctx.createBiquadFilter();
    filter.type = 'lowpass';
    filter.frequency.setValueAtTime(900, time);
    filter.frequency.exponentialRampToValueAtTime(200, time + length);
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(level, time);
    gain.gain.exponentialRampToValueAtTime(0.001, time + length);
    filter.connect(gain);
    gain.connect(this.ducked);
    const saw = ctx.createOscillator();
    saw.type = 'sawtooth';
    saw.frequency.value = frequency(note);
    const sub = ctx.createOscillator();
    sub.type = 'sine';
    sub.frequency.value = frequency(note);
    saw.connect(filter);
    sub.connect(gain);
    [saw, sub].forEach((osc) => {
      osc.start(time);
      osc.stop(time + length + 0.02);
    });
  }

  /** Бочка: синус с падающей высотой. Она же сажает пэд и бас — приседание. */
  private kick(time: number): void {
    const ctx = this.ctx;
    const osc = ctx.createOscillator();
    osc.frequency.setValueAtTime(150, time);
    osc.frequency.exponentialRampToValueAtTime(45, time + 0.12);
    const gain = ctx.createGain();
    // Мягче, чем в танцевальном треке: впереди рояль, и ритм только держит движение.
    gain.gain.setValueAtTime(0.5, time);
    gain.gain.exponentialRampToValueAtTime(0.001, time + 0.4);
    osc.connect(gain);
    gain.connect(this.master);
    osc.start(time);
    osc.stop(time + 0.42);
    const duck = this.ducked.gain;
    duck.setValueAtTime(0.25, time);
    duck.linearRampToValueAtTime(1, time + STEP * 3.5);
  }

  private hat(time: number, length: number, level: number): void {
    this.noiseHit(time, length, level, 'highpass', 8000, 0.2);
  }

  private clap(time: number): void {
    this.noiseHit(time, 0.18, 0.13, 'bandpass', 1500, 0.4);
    this.noiseHit(time + 0.012, 0.15, 0.09, 'bandpass', 1500, 0.4);
  }

  private snare(time: number, level: number): void {
    this.noiseHit(time, 0.1, level, 'bandpass', 2200, 0.25);
  }

  private crash(time: number): void {
    this.noiseHit(time, 2.2, 0.12, 'highpass', 5000, 0.6);
  }

  private noiseHit(time: number, length: number, level: number, type: BiquadFilterType, cutoff: number, room: number): void {
    const ctx = this.ctx;
    const source = ctx.createBufferSource();
    source.buffer = this.noise;
    const filter = ctx.createBiquadFilter();
    filter.type = type;
    filter.frequency.value = cutoff;
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(level, time);
    gain.gain.exponentialRampToValueAtTime(0.001, time + length);
    source.connect(filter);
    filter.connect(gain);
    gain.connect(this.master);
    if (room > 0) {
      const send = ctx.createGain();
      send.gain.value = room;
      gain.connect(send);
      send.connect(this.reverb);
    }
    source.start(time, Math.random() * 0.5);
    source.stop(time + length + 0.05);
  }

  /** Подъём шума с открывающимся фильтром — ожидание дропа. */
  private riser(time: number, length: number): void {
    const ctx = this.ctx;
    const source = ctx.createBufferSource();
    source.buffer = this.noise;
    source.loop = true;
    const filter = ctx.createBiquadFilter();
    filter.type = 'bandpass';
    filter.Q.value = 2;
    filter.frequency.setValueAtTime(300, time);
    filter.frequency.exponentialRampToValueAtTime(9000, time + length);
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(0.001, time);
    gain.gain.exponentialRampToValueAtTime(0.12, time + length);
    gain.gain.linearRampToValueAtTime(0, time + length + 0.05);
    source.connect(filter);
    filter.connect(gain);
    gain.connect(this.master);
    gain.connect(this.reverb);
    source.start(time);
    source.stop(time + length + 0.1);
  }

  /** Зал: стереошум с экспоненциальным спадом — своя реверберация, без файлов. */
  private impulse(seconds: number): AudioBuffer {
    const rate = this.ctx.sampleRate;
    const length = Math.floor(rate * seconds);
    const buffer = this.ctx.createBuffer(2, length, rate);
    for (let channel = 0; channel < 2; channel += 1) {
      const data = buffer.getChannelData(channel);
      for (let index = 0; index < length; index += 1) {
        data[index] = (Math.random() * 2 - 1) * (1 - index / length) ** 3;
      }
    }
    return buffer;
  }
}
