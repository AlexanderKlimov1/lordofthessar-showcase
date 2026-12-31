/**
 * Процедурные портреты лидеров — 27.12.2026, слово хозяина «установи эти картинки в игру».
 *
 * Лицо собирается векторными слоями — звёздный фон, мундир со знаками различия, голова,
 * расовые черты — и детерминировано кодом лидера: тот же лидер всегда получает тот же
 * портрет, новые лидеры получают своё лицо без правок здесь. Оригинальных рисунков тут
 * нет ни одного: всё нарисовано с нуля, как когда-то тема с гитарами (tools/render_theme.py).
 *
 * Образцы утверждались хозяином на странице leader-portrait-samples.html: десять расовых
 * лидеров со своими чертами («Провидица илуни» с кристаллом, «Кибернавт синтаров» с металлом
 * и линзой...) и шестеро человеческих с настроенными видами. Остальные человеческие лидеры
 * получают лица из тех же деталей — кожа, причёска, головной убор — по зерну своего кода.
 * Разметка выходит строкой: она целиком наша, без внешнего ввода, и вставляется в <svg>
 * одним куском — разбирать её в JSX-элементы стоило бы такту без пользы.
 */

/** Для портрета от лидера нужно ровно три поля. */
export interface LeaderPortraitRef {
  code: string;
  kind: string;
  experience: number;
}

/* ---- детерминированный шум: тот же код лидера — тот же портрет ---- */

function hash(s: string): number {
  let h = 1779033703 ^ s.length;
  for (let i = 0; i < s.length; i++) {
    h = Math.imul(h ^ s.charCodeAt(i), 3432918353);
    h = (h << 13) | (h >>> 19);
  }
  return h >>> 0;
}

function mulberry32(seed: number): () => number {
  let a = seed >>> 0;
  return function () {
    a |= 0;
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const GOLD = '#c9a44a';
const GOLD_D = '#8a6a2a';
const UNIFORM = { COLONY: '#1d3a3f', SHIP: '#1c2740' } as const;

function uniformColor(kind: string): string {
  return kind === 'SHIP' ? UNIFORM.SHIP : UNIFORM.COLONY;
}

/**
 * Знаки различия по опыту — пороги из справочника (leaders.json, ranks). Гaluнов на груди
 * не длиннее пяти: шестой ранг корабельных (лорд-адмирал) отличит имя под портретом.
 */
export function rankMarks(kind: string, experience: number): number {
  const thresholds = kind === 'SHIP' ? [0, 60, 150, 300, 500, 1000] : [0, 60, 150, 300, 500];
  let marks = 0;
  for (const threshold of thresholds) {
    if (experience >= threshold) {
      marks++;
    }
  }
  return Math.min(marks, 5);
}

/* ---- общий каркас: фон, шея, плечи со знаками различия ---- */

function bg(code: string, r: () => number): string {
  let dots = '';
  for (const [x, y] of [[14, 16], [83, 24], [25, 82], [91, 70], [64, 9], [8, 52]]) {
    if (r() < 0.55) {
      dots += `<circle cx="${x}" cy="${y}" r="${(0.45 + r() * 0.5).toFixed(2)}" fill="#aab6d0" opacity="${(0.35 + r() * 0.3).toFixed(2)}"/>`;
    }
  }
  return `<defs><radialGradient id="bg-${code}" cx="50%" cy="38%" r="78%">`
    + '<stop offset="0%" stop-color="#141b2e"/><stop offset="100%" stop-color="#04060c"/></radialGradient></defs>'
    + `<rect width="100" height="100" fill="url(#bg-${code})"/>${dots}`;
}

function neck(skin: string, shade: string): string {
  return `<path d="M44,52 L44,74 L56,74 L56,52 Z" fill="${skin}"/>`
    + `<path d="M50,52 L50,74 L56,74 L56,52 Z" fill="${shade}" opacity="0.25"/>`;
}

function shoulders(color: string, kind: string, rank: number, wide = false): string {
  const L = wide ? 9 : 14;
  const Rt = wide ? 91 : 86;
  let marks = '';
  if (kind === 'SHIP') {
    for (let i = 0; i < rank; i++) {
      marks += `<rect x="19" y="${(84 - i * 3.2).toFixed(1)}" width="11" height="1.7" rx="0.85" fill="${GOLD}"/>`;
    }
  } else {
    for (let i = 0; i < rank; i++) {
      marks += `<circle cx="${(22 + i * 4.6).toFixed(1)}" cy="86" r="1.5" fill="#c6d0e2"/>`;
    }
  }
  return `<path d="M${L},100 C${L + 4},78 36,70 50,70 C64,70 ${Rt - 4},78 ${Rt},100 Z" fill="${color}"/>`
    + `<path d="M39,72.5 C47,76.5 53,76.5 61,72.5" stroke="${GOLD_D}" stroke-width="1.1" fill="none" opacity="0.9"/>`
    + marks;
}

/* ---- человеческая основа: лицо, глаза, брови, нос, рот ---- */

function face(skin: string, sh: string, square: boolean): string {
  const jaw = square
    ? 'M50,23 C60.5,23 67.5,29.5 67.5,41 C67.5,49 64.5,57 58.5,62 C55.5,64 44.5,64 41.5,62 C35.5,57 32.5,49 32.5,41 C32.5,29.5 39.5,23 50,23 Z'
    : 'M50,23 C60,23 67,30 67,41 C67,50 62,58.5 50,63.5 C38,58.5 33,50 33,41 C33,30 40,23 50,23 Z';
  return `<path d="${jaw}" fill="${skin}"/>`
    + `<path d="M50,23 C60,23 67,30 67,41 C67,50 62,58.5 50,63.5 Z" fill="${sh}" opacity="0.18"/>`
    + '<path d="M36.5,35 C35,44 36.5,53 42,59.5" stroke="#ffffff" stroke-width="1.1" opacity="0.16" fill="none"/>';
}

function brows(color: string, thick: boolean): string {
  const w = thick ? 2.4 : 1.4;
  return `<path d="M40,40.1 Q43.6,38.3 47.2,39.9" stroke="${color}" stroke-width="${w}" fill="none" stroke-linecap="round"/>`
    + `<path d="M52.8,39.9 Q56.4,38.3 60,40.1" stroke="${color}" stroke-width="${w}" fill="none" stroke-linecap="round"/>`;
}

function eyes(iris: string, narrow: boolean): string {
  const w = narrow ? 2.0 : 2.6;
  return `<ellipse cx="43.6" cy="44" rx="${w}" ry="1.7" fill="#e8eef4"/>`
    + `<circle cx="43.6" cy="44" r="1.15" fill="${iris}"/>`
    + '<circle cx="44.2" cy="43.5" r="0.38" fill="#fff" opacity="0.9"/>'
    + `<ellipse cx="56.4" cy="44" rx="${w}" ry="1.7" fill="#e8eef4"/>`
    + `<circle cx="56.4" cy="44" r="1.15" fill="${iris}"/>`
    + '<circle cx="57" cy="43.5" r="0.38" fill="#fff" opacity="0.9"/>';
}

function nose(sh: string): string {
  return '<path d="M49.4,45.5 C48.4,49.5 47.7,52.6 49.7,53.6" stroke="' + sh
    + '" stroke-width="1.1" opacity="0.55" fill="none" stroke-linecap="round"/>';
}

function mouthShape(kind: 'plain' | 'flat' | 'smile', color: string): string {
  const path = kind === 'flat'
    ? 'M46.6,57.6 L53.4,57.6'
    : kind === 'smile'
      ? 'M46.4,57.2 Q50,59 53.6,57.2'
      : 'M46.4,57.2 Q50,59 53.6,57.2';
  return `<path d="${path}" stroke="${color}" stroke-width="1.3" fill="none" stroke-linecap="round"/>`;
}

const HAIR_TOP = 'M31.5,40 C31.5,20 40,13.5 50,13.5 C60,13.5 68.5,20 68.5,40 C68.5,33 60,29 50,29 C40,29 31.5,33 31.5,40 Z';
const HAIR_LOCKS = 'M31.5,40 C30,52 31.5,64 33.5,72 L40.5,67 C38,60 36.5,50 37.5,42 Z M68.5,40 C70,52 68.5,64 66.5,72 L59.5,67 C62,60 63.5,50 62.5,42 Z';

/** Вид человеческого лидера: набор деталей, из которых собран портрет. */
interface HumanLook {
  skin: string;
  shade: string;
  square: boolean;
  hair: 'short' | 'long' | 'wild' | 'bald' | 'tufts';
  hairColor: string;
  headgear: 'cap' | 'bandana' | 'hood' | null;
  capBand: string;
  capBadge: 'gold' | 'dark' | null;
  /** Седые виски из-под фуражки — цвет или ничего. */
  temples: string | null;
  goggles: boolean;
  eyepatch: boolean;
  strap: boolean;
  cheekScar: boolean;
  browScar: boolean;
  earring: boolean;
  stubble: boolean;
  brooch: boolean;
  smudges: boolean;
  brows: string;
  browsThick: boolean;
  iris: string;
  narrow: boolean;
  mouth: 'plain' | 'flat' | 'smile';
  mouthColor: string;
  /** null — мундир по роду службы. */
  uniform: string | null;
}

function humanPortrait(ref: LeaderPortraitRef, look: HumanLook): string {
  const r = mulberry32(hash(ref.code));
  const rank = rankMarks(ref.kind, ref.experience);
  const uniform = look.uniform ?? uniformColor(ref.kind);
  let art = bg(ref.code, r) + neck(look.skin, look.shade) + shoulders(uniform, ref.kind, rank);
  if (look.headgear === 'hood') {
    art += '<path fill-rule="evenodd" d="M50,8 C67,8 77,22 76,42 C75,58 69,72 60,78 L60,80 L40,80 L40,78 C31,72 25,58 24,42 C23,22 33,8 50,8 Z'
      + ' M50,20 C61,20 68,29 68,41 C68,51 62,60.5 50,63.5 C38,60.5 32,51 32,41 C32,29 39,20 50,20 Z" fill="#20263a"/>';
  }
  art += face(look.skin, look.shade, look.square);
  if (look.hair === 'short') {
    art += `<path d="${HAIR_TOP}" fill="${look.hairColor}"/>`;
  } else if (look.hair === 'long') {
    art += `<path d="${HAIR_TOP}" fill="${look.hairColor}"/><path d="${HAIR_LOCKS}" fill="${look.hairColor}"/>`
      + '<path d="M50,15 L50,28" stroke="' + look.hairColor + '" stroke-width="0.8" opacity="0.6"/>'
      + `<path d="M50,15.5 C39,16 34,26 33,34 C41,27 46,25 50,25 C54,25 59,27 67,34 C66,26 61,16 50,15.5 Z" fill="${look.hairColor}" opacity="0.85"/>`;
  } else if (look.hair === 'wild') {
    art += `<path d="${HAIR_TOP}" fill="${look.hairColor}"/>`
      + `<path d="M38,20 L36,12.5 L42.5,17.5 Z M50,13.5 L49,6.5 L54.5,12.5 Z M62,20 L64,12.5 L57.5,17.5 Z" fill="${look.hairColor}"/>`;
  } else if (look.hair === 'tufts') {
    art += `<path d="M33,42 C33,50 34,56 36,60 L39,55 C37,50 36,45 36.5,42 Z" fill="${look.hairColor}"/>`
      + `<path d="M67,42 C67,50 66,56 64,60 L61,55 C63,50 64,45 63.5,42 Z" fill="${look.hairColor}"/>`;
  } else {
    art += '<path d="M38,26 C41,24 47,23.5 50,25" stroke="#ffffff" stroke-width="1.2" opacity="0.14" fill="none"/>';
  }
  if (look.temples) {
    art += `<path d="M34,36.5 L34,42 L37.5,40 Z" fill="${look.temples}"/>`
      + `<path d="M66,36.5 L66,42 L62.5,40 Z" fill="${look.temples}"/>`;
  }
  if (look.headgear === 'cap') {
    art += '<path d="M32,35 C32,23.5 40,17.5 50,17.5 C60,17.5 68,23.5 68,35 L68,37 L32,37 Z" fill="#141b2b"/>'
      + `<rect x="32" y="33.6" width="36" height="3.4" fill="${look.capBand}"/>`;
    if (look.capBadge === 'gold') {
      art += `<circle cx="50" cy="30.5" r="2.6" fill="${GOLD}"/>`;
    } else if (look.capBadge === 'dark') {
      art += `<circle cx="50" cy="32.5" r="2" fill="${GOLD_D}"/>`;
    }
  } else if (look.headgear === 'bandana') {
    art += '<path d="M33.5,37 C40,31 60,31 66.5,37 L66.5,42 C60,37 40,37 33.5,42 Z" fill="#7a2430"/>'
      + '<path d="M66,40 L74,44 L69,37 Z" fill="#6a1f2a"/>'
      + '<path d="M71,42 C74,48 74,54 72,58 L69.5,54 C70.5,50 70,46 68.5,43 Z" fill="#7a2430"/>';
  } else if (look.headgear === 'hood') {
    art += '<path d="M50,20 C61,20 68,29 68,41 C68,51 62,60.5 50,63.5" stroke="#3a4258" stroke-width="1.2" fill="none"/>'
      + '<path d="M32,41 C32,29 39,20 50,20 L50,30 C43,30 38,34 36,42 Z" fill="#000000" opacity="0.18"/>';
  }
  if (look.strap) {
    art += '<path d="M33.5,41.5 L67,37.5" stroke="#14181f" stroke-width="1.6"/>';
  }
  if (look.goggles) {
    art += '<path d="M33,32.5 C40,27 60,27 67,32.5" stroke="#2a3038" stroke-width="3" fill="none"/>'
      + '<circle cx="42.5" cy="30.8" r="5.6" fill="#22303c" stroke="#46586e" stroke-width="1.4"/>'
      + '<circle cx="57.5" cy="30.8" r="5.6" fill="#22303c" stroke="#46586e" stroke-width="1.4"/>'
      + '<circle cx="44.3" cy="29.2" r="1" fill="#9fb6c9" opacity="0.85"/><circle cx="59.3" cy="29.2" r="1" fill="#9fb6c9" opacity="0.85"/>';
  }
  art += brows(look.brows, look.browsThick) + eyes(look.iris, look.narrow) + nose(look.shade)
    + mouthShape(look.mouth, look.mouthColor);
  if (look.browScar) {
    art += '<path d="M45.5,40.5 L46.6,44.5" stroke="#8a5a42" stroke-width="1.1"/>';
  }
  if (look.cheekScar) {
    art += '<path d="M55.5,38.5 C57,44 57.5,50 56.5,54.5" stroke="#a06a5a" stroke-width="1.3" fill="none"/>';
  }
  if (look.eyepatch) {
    art += '<ellipse cx="43.6" cy="44" rx="3.7" ry="2.9" fill="#14181f"/>';
  }
  if (look.stubble) {
    art += '<path d="M39.5,55 C42,62.5 58,62.5 60.5,55 L60.5,57.5 C58,65.5 42,65.5 39.5,57.5 Z" fill="#3a2a1e" opacity="0.45"/>';
  }
  if (look.smudges) {
    art += '<circle cx="60" cy="51" r="0.7" fill="#5a4a3a" opacity="0.4"/><circle cx="61.8" cy="53.2" r="0.6" fill="#5a4a3a" opacity="0.4"/>';
  }
  if (look.earring) {
    art += `<circle cx="62.8" cy="55.5" r="1.4" fill="none" stroke="${GOLD}" stroke-width="1"/>`;
  }
  if (look.brooch) {
    art += `<circle cx="50" cy="67" r="1.8" fill="${GOLD}"/>`;
  }
  return art;
}

/* ---- настроенные образы, утверждённые на странице образцов ---- */

const TUNED_HUMANS: Record<string, HumanLook> = {
  ailis: {
    skin: '#f0cfae', shade: '#cfa87f', square: false, hair: 'long', hairColor: '#5a3320',
    headgear: null, capBand: GOLD_D, capBadge: null, temples: null, goggles: false,
    eyepatch: false, strap: false, cheekScar: false, browScar: false, earring: false,
    stubble: false, brooch: false, smudges: false, brows: '#4a2f1d', browsThick: false,
    iris: '#2f6f6a', narrow: false, mouth: 'plain', mouthColor: '#a86a5a', uniform: '#1d3a3f',
  },
  'black-razor': {
    skin: '#d8a878', shade: '#b0824f', square: true, hair: 'bald', hairColor: '#2b2320',
    headgear: 'cap', capBand: '#2a3346', capBadge: 'dark', temples: null, goggles: false,
    eyepatch: false, strap: false, cheekScar: false, browScar: true, earring: false,
    stubble: true, brooch: false, smudges: false, brows: '#3a2a1d', browsThick: true,
    iris: '#3f4a5f', narrow: true, mouth: 'flat', mouthColor: '#7a4a3a', uniform: '#232b33',
  },
  dalan: {
    skin: '#e0b28a', shade: '#bd8d64', square: true, hair: 'bald', hairColor: '#5a4a3a',
    headgear: 'cap', capBand: GOLD_D, capBadge: 'gold', temples: '#b8bec8', goggles: false,
    eyepatch: false, strap: false, cheekScar: false, browScar: false, earring: false,
    stubble: false, brooch: false, smudges: false, brows: '#5a4a3a', browsThick: true,
    iris: '#4a5a3a', narrow: false, mouth: 'smile', mouthColor: '#8a5a44', uniform: '#1c2740',
  },
  karg: {
    skin: '#c98d63', shade: '#a06a49', square: true, hair: 'tufts', hairColor: '#2e2118',
    headgear: 'bandana', capBand: GOLD_D, capBadge: null, temples: null, goggles: false,
    eyepatch: true, strap: true, cheekScar: true, browScar: false, earring: true,
    stubble: false, brooch: false, smudges: false, brows: '#2e2118', browsThick: true,
    iris: '#3a3a2a', narrow: false, mouth: 'smile', mouthColor: '#7a4a3a', uniform: '#252028',
  },
  gizmo: {
    skin: '#e8b98f', shade: '#c49169', square: false, hair: 'wild', hairColor: '#4a3421',
    headgear: null, capBand: GOLD_D, capBadge: null, temples: null, goggles: true,
    eyepatch: false, strap: false, cheekScar: false, browScar: false, earring: false,
    stubble: false, brooch: false, smudges: true, brows: '#4a3421', browsThick: true,
    iris: '#6a5a2a', narrow: false, mouth: 'smile', mouthColor: '#8a5a44', uniform: '#23303c',
  },
  dantos: {
    skin: '#c98d63', shade: '#a06a49', square: true, hair: 'bald', hairColor: '#2e2118',
    headgear: 'hood', capBand: GOLD_D, capBadge: null, temples: null, goggles: false,
    eyepatch: false, strap: false, cheekScar: false, browScar: false, earring: false,
    stubble: false, brooch: true, smudges: false, brows: '#2e2118', browsThick: true,
    iris: '#2f3a4a', narrow: true, mouth: 'flat', mouthColor: '#7a4a3a', uniform: '#20263a',
  },
};

/* ---- остальным человеческим — лицо из тех же деталей по зерну кода ---- */

const SKINS: Array<[string, string]> = [
  ['#f0cfae', '#cfa87f'],
  ['#e8b98f', '#c49169'],
  ['#c98d63', '#a06a49'],
  ['#d8a878', '#b0824f'],
];
const HAIR_COLORS = ['#2b2320', '#4a3421', '#5a3320', '#7a4a22', '#4e5a6e'];
const IRISES = ['#26314a', '#3f5a2a', '#5a3a1f', '#2f6f6a'];

function genericHumanLook(code: string): HumanLook {
  const r = mulberry32(hash(code));
  const [skin, shade] = SKINS[Math.floor(r() * SKINS.length)];
  const gearRoll = r();
  const headgear = gearRoll < 0.5 ? null : gearRoll < 0.65 ? 'cap' : gearRoll < 0.8 ? 'bandana' : 'hood';
  const hairRoll = r();
  const hair = headgear !== null
    ? 'tufts'
    : hairRoll < 0.4 ? 'short' : hairRoll < 0.65 ? 'long' : hairRoll < 0.85 ? 'wild' : 'bald';
  return {
    skin,
    shade,
    square: r() < 0.6,
    hair,
    hairColor: HAIR_COLORS[Math.floor(r() * HAIR_COLORS.length)],
    headgear,
    capBand: '#2a3346',
    capBadge: 'dark',
    temples: null,
    goggles: false,
    eyepatch: false,
    strap: false,
    cheekScar: r() < 0.2,
    browScar: false,
    earring: false,
    stubble: r() < 0.3,
    brooch: false,
    smudges: false,
    brows: '#3a2a1d',
    browsThick: r() < 0.5,
    iris: IRISES[Math.floor(r() * IRISES.length)],
    narrow: false,
    mouth: 'plain',
    mouthColor: '#8a5a44',
    uniform: null,
  };
}

/* ---- расовые живописцы: черты с утверждённой страницы образцов ---- */

function elerian(ref: LeaderPortraitRef): string {
  const skin = '#ded7ea', sh = '#b0a6c8', hair = '#cfd3e0';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(skin, sh) + shoulders('#3a2f5a', ref.kind, rankMarks(ref.kind, ref.experience))
    + `<path d="${HAIR_TOP}" fill="${hair}"/><path d="${HAIR_LOCKS}" fill="${hair}"/>`
    + face(skin, sh, false) + brows('#aeb2c4', false)
    + '<ellipse cx="43.6" cy="44" rx="2.9" ry="1.9" fill="#f2eefa"/>'
    + '<circle cx="43.6" cy="44" r="1.25" fill="#7f5fc8"/><circle cx="44.2" cy="43.5" r="0.4" fill="#fff" opacity="0.9"/>'
    + '<ellipse cx="56.4" cy="44" rx="2.9" ry="1.9" fill="#f2eefa"/>'
    + '<circle cx="56.4" cy="44" r="1.25" fill="#7f5fc8"/><circle cx="57" cy="43.5" r="0.4" fill="#fff" opacity="0.9"/>'
    + nose(sh) + '<path d="M47,56.6 Q50,57.8 53,56.6" stroke="#8a7aa0" stroke-width="1.2" fill="none" stroke-linecap="round"/>'
    + '<circle cx="50" cy="30" r="3.4" fill="#9f7fe8" opacity="0.3"/>'
    + '<path d="M50,26.6 L52.8,30 L50,33.4 L47.2,30 Z" fill="#b79ff0"/>'
    + '<path d="M50,28 L51.3,30 L50,32 L48.7,30 Z" fill="#e8e0ff" opacity="0.9"/>'
    + '<path d="M38,50 Q40,52.5 43,53.2" stroke="#c8bce8" stroke-width="1.2" opacity="0.35" fill="none"/>'
    + '<path d="M62,50 Q60,52.5 57,53.2" stroke="#c8bce8" stroke-width="1.2" opacity="0.35" fill="none"/>';
}

function klackon(ref: LeaderPortraitRef): string {
  const chitin = '#56683a', dark = '#3c4a28';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck('#4a5a34', dark) + shoulders('#2e3a26', ref.kind, rankMarks(ref.kind, ref.experience))
    + '<path d="M50,16 C61,16 69,27 69,40 C69,53 61,62 50,62 C39,62 31,53 31,40 C31,27 39,16 50,16 Z" fill="' + chitin + '"/>'
    + `<path d="M50,16 C61,16 69,27 69,40 C69,53 61,62 50,62 Z" fill="${dark}" opacity="0.4"/>`
    + `<path d="M36,26 C42,22.5 58,22.5 64,26" stroke="${dark}" stroke-width="1.6" fill="none"/>`
    + `<path d="M34.5,33 C42,29.5 58,29.5 65.5,33" stroke="${dark}" stroke-width="1.4" fill="none"/>`
    + `<path d="M33.5,40 C42,36.5 58,36.5 66.5,40" stroke="${dark}" stroke-width="1.2" fill="none"/>`
    + '<path d="M46,17 C44,10 40,6 36,4.2" stroke="#7a8a5a" stroke-width="1.3" fill="none"/><circle cx="36" cy="4.2" r="1.4" fill="#7a8a5a"/>'
    + '<path d="M54,17 C56,10 60,6 64,4.2" stroke="#7a8a5a" stroke-width="1.3" fill="none"/><circle cx="64" cy="4.2" r="1.4" fill="#7a8a5a"/>'
    + '<ellipse cx="41.5" cy="43" rx="5.2" ry="7" fill="#1c2612" stroke="#7a9a4a" stroke-width="0.8"/>'
    + '<circle cx="40" cy="40" r="0.7" fill="#8aa85a" opacity="0.6"/><circle cx="43" cy="44" r="0.7" fill="#8aa85a" opacity="0.6"/><circle cx="41" cy="47" r="0.7" fill="#8aa85a" opacity="0.6"/>'
    + '<ellipse cx="58.5" cy="43" rx="5.2" ry="7" fill="#1c2612" stroke="#7a9a4a" stroke-width="0.8"/>'
    + '<circle cx="57" cy="40" r="0.7" fill="#8aa85a" opacity="0.6"/><circle cx="60" cy="44" r="0.7" fill="#8aa85a" opacity="0.6"/><circle cx="58" cy="47" r="0.7" fill="#8aa85a" opacity="0.6"/>'
    + '<path d="M47.5,58 L52.5,58" stroke="#25301a" stroke-width="1.2"/>'
    + '<path d="M44,59.5 C42.5,65.5 44.5,71 48.5,73.5" stroke="#7a8a5a" stroke-width="2.4" fill="none"/>'
    + '<path d="M56,59.5 C57.5,65.5 55.5,71 51.5,73.5" stroke="#7a8a5a" stroke-width="2.4" fill="none"/>';
}

function gnolam(ref: LeaderPortraitRef): string {
  const skin = '#d09a6a', sh = '#a8704a';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(skin, sh) + shoulders('#5a4520', ref.kind, rankMarks(ref.kind, ref.experience))
    + '<path d="M50,26 C61,26 67,33 67,42 C67,51 61,58 50,58 C39,58 33,51 33,42 C33,33 39,26 50,26 Z" fill="' + skin + '"/>'
    + `<path d="M50,26 C61,26 67,33 67,42 C67,51 61,58 50,58 Z" fill="${sh}" opacity="0.2"/>`
    + '<path d="M35,38 C35,33 38,31 42,32.5" stroke="#6a4a2a" stroke-width="2.6" fill="none" stroke-linecap="round"/>'
    + '<path d="M58,32.5 C62,31 65,33 65,38" stroke="#6a4a2a" stroke-width="2.6" fill="none" stroke-linecap="round"/>'
    + '<ellipse cx="43.6" cy="44" rx="2.2" ry="1.6" fill="#e8eef4"/><circle cx="43.6" cy="44" r="1" fill="#3a2a1a"/>'
    + '<ellipse cx="56.4" cy="44" rx="2.2" ry="1.6" fill="#e8eef4"/><circle cx="56.4" cy="44" r="1" fill="#3a2a1a"/>'
    + '<path d="M47,44.5 C45.8,50 46.6,55 50,56.5 C53.4,55 54.2,50 53,44.5 C52,43 48,43 47,44.5 Z" fill="#c08a5a"/>'
    + '<circle cx="48.4" cy="54" r="0.5" fill="#5a3a20"/><circle cx="51.6" cy="54" r="0.5" fill="#5a3a20"/>'
    + '<path d="M46.8,58.8 Q50,60 53.2,58.8" stroke="#8a5a3a" stroke-width="1.3" fill="none" stroke-linecap="round"/>'
    + '<path d="M33.5,40 C33,48 34,54 36.5,58 L40.5,54.5 C38.5,50 38,45 38.5,40 Z" fill="#6a4a2a"/>'
    + '<path d="M66.5,40 C67,48 66,54 63.5,58 L59.5,54.5 C61.5,50 62,45 61.5,40 Z" fill="#6a4a2a"/>'
    + `<path d="M39,72 C47,76 53,76 61,72" stroke="${GOLD}" stroke-width="1.2" fill="none" opacity="0.9"/>`;
}

function psilon(ref: LeaderPortraitRef): string {
  const skin = '#d8d2c2', sh = '#b4ad9a';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck('#c8c2b2', sh) + shoulders('#1d4a4a', ref.kind, rankMarks(ref.kind, ref.experience))
    + '<path d="M50,9 C63,9 72.5,21 72.5,35 C72.5,46 67,54.5 59,57.5 L59,62 L41,62 L41,57.5 C33,54.5 27.5,46 27.5,35 C27.5,21 37,9 50,9 Z" fill="' + skin + '"/>'
    + `<path d="M50,9 C63,9 72.5,21 72.5,35 C72.5,46 67,54.5 59,57.5 L59,62 L50,62 Z" fill="${sh}" opacity="0.2"/>`
    + `<path d="M37,32 Q50,29.5 63,32" stroke="${sh}" stroke-width="1.1" fill="none" opacity="0.6"/>`
    + `<path d="M38.5,38.5 Q50,36 61.5,38.5" stroke="${sh}" stroke-width="1.1" fill="none" opacity="0.6"/>`
    + '<ellipse cx="46" cy="50" rx="2.1" ry="1.5" fill="#eef0ea"/><circle cx="46" cy="50" r="1" fill="#5a6a4a"/>'
    + '<ellipse cx="54" cy="50" rx="2.1" ry="1.5" fill="#eef0ea"/><circle cx="54" cy="50" r="1" fill="#5a6a4a"/>'
    + '<path d="M43,46.6 Q46,45.4 47.6,46.6" stroke="#a8a08a" stroke-width="1.2" fill="none" stroke-linecap="round"/>'
    + '<path d="M52.4,46.6 Q54,45.4 57,46.6" stroke="#a8a08a" stroke-width="1.2" fill="none" stroke-linecap="round"/>'
    + `<path d="M49.6,51.5 C49,53.5 48.6,55 50,55.6" stroke="${sh}" stroke-width="1" opacity="0.5" fill="none"/>`
    + '<path d="M47,58 L53,58" stroke="#8a8068" stroke-width="1.1" stroke-linecap="round"/>';
}

function sakkra(ref: LeaderPortraitRef): string {
  const hide = '#4c7a3c', dark = '#35582a', belly = '#6a9a52';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(hide, dark) + shoulders('#3c4a2a', ref.kind, rankMarks(ref.kind, ref.experience))
    + `<ellipse cx="50" cy="36" rx="17" ry="15" fill="${hide}"/>`
    + `<path d="M50,21 C52,30 52,40 50,50 C48,40 48,30 50,21 Z" fill="${dark}"/>`
    + `<path d="M42,21 L44.5,9 L47,21 Z" fill="${dark}"/><path d="M47,18.5 L50,5.5 L53,18.5 Z" fill="${dark}"/><path d="M53,21 L55.5,9 L58,21 Z" fill="${dark}"/>`
    + `<path d="M36,31 q3,-2.5 6,0 M43,30 q3,-2.5 6,0 M50,29.5 q3,-2.5 6,0 M57,30 q3,-2.5 6,0" stroke="${dark}" stroke-width="1" fill="none" opacity="0.55"/>`
    + `<path d="M37,26 C42,23.5 46,24 48,26.2 M52,26.2 C54,24 58,23.5 63,26" stroke="${dark}" stroke-width="2.2" fill="none"/>`
    + '<ellipse cx="42" cy="35" rx="3.2" ry="2.6" fill="#d8c04a"/><ellipse cx="42" cy="35" rx="0.85" ry="2.4" fill="#1a1a0e"/>'
    + '<ellipse cx="58" cy="35" rx="3.2" ry="2.6" fill="#d8c04a"/><ellipse cx="58" cy="35" rx="0.85" ry="2.4" fill="#1a1a0e"/>'
    + `<path d="M50,38 C57,40 61,46 61,52 C61,58.5 56,63 50,63 C44,63 39,58.5 39,52 C39,46 43,40 50,38 Z" fill="${belly}"/>`
    + '<path d="M46.5,46 l-1.6,3.2 M53.5,46 l1.6,3.2" stroke="#2a3a20" stroke-width="1.2"/>'
    + '<path d="M50,52 L50,54" stroke="#2a3a20" stroke-width="1.1"/>'
    + '<path d="M46,55.5 l1.3,2.4 l1.3,-2.4 Z M51.4,55.5 l1.3,2.4 l1.3,-2.4 Z" fill="#e8e8d8"/>';
}

function meklar(ref: LeaderPortraitRef): string {
  const metal = '#8a93a0', dark = '#232a36';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(dark, '#161c26') + shoulders('#2a3340', ref.kind, rankMarks(ref.kind, ref.experience))
    + '<path d="M50,23 C60.5,23 67.5,29.5 67.5,41 C67.5,49 64.5,57 58.5,62 C55.5,64 44.5,64 41.5,62 C35.5,57 32.5,49 32.5,41 C32.5,29.5 39.5,23 50,23 Z" fill="' + dark + '"/>'
    + `<path d="M50,23 C39.5,23 32.5,29.5 32.5,41 C32.5,49 35.5,57 41.5,62 C44,63.7 47,64 50,64 Z" fill="${metal}"/>`
    + '<path d="M50,22.5 L50,64" stroke="#39424e" stroke-width="1.4"/>'
    + '<circle cx="38" cy="30" r="1.1" fill="#4a525e"/><circle cx="35" cy="40" r="1.1" fill="#4a525e"/><circle cx="37.5" cy="50" r="1.1" fill="#4a525e"/>'
    + '<ellipse cx="44.5" cy="44" rx="1.9" ry="1.5" fill="#c6d0da"/><circle cx="44.5" cy="44" r="0.9" fill="#3f4a55"/>'
    + '<circle cx="56" cy="44" r="5" fill="#5fe8d8" opacity="0.25"/>'
    + '<circle cx="56" cy="44" r="4.2" fill="#101820" stroke="#4a5a66" stroke-width="1.2"/>'
    + '<circle cx="56" cy="44" r="2" fill="#5fe8d8"/><circle cx="57" cy="42.8" r="0.6" fill="#eafffb"/>'
    + '<path d="M40,56 v4 M43,56.5 v4 M46,57 v3.6" stroke="#39424e" stroke-width="1.1"/>'
    + '<rect x="63.5" y="36" width="3" height="5" rx="0.8" fill="#4a525e"/>'
    + '<path d="M65,36 L65,28" stroke="#4a525e" stroke-width="1.2"/><circle cx="65" cy="27" r="1.4" fill="#ffb84a"/>'
    + '<path d="M44,62 C44,68 43,72 42,76 M50,64 L50,76 M56,62 C56,68 57,72 58,76" stroke="#39424e" stroke-width="1.3" fill="none"/>'
    + '<circle cx="42" cy="76" r="1.2" fill="#4a525e"/><circle cx="50" cy="76" r="1.2" fill="#4a525e"/><circle cx="58" cy="76" r="1.2" fill="#4a525e"/>';
}

function mrrshan(ref: LeaderPortraitRef): string {
  const fur = '#c99a52', dark = '#96682e', muzzle = '#e8cfa0';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(fur, dark) + shoulders('#5a2a2a', ref.kind, rankMarks(ref.kind, ref.experience))
    + `<path d="M36.5,26 L31.5,7.5 L47,19 Z" fill="${fur}"/><path d="M37.8,23.6 L34.8,12 L44,19.6 Z" fill="#d8a884"/>`
    + `<path d="M63.5,26 L68.5,7.5 L53,19 Z" fill="${fur}"/><path d="M62.2,23.6 L65.2,12 L56,19.6 Z" fill="#d8a884"/>`
    + `<ellipse cx="50" cy="37.5" rx="16" ry="15.5" fill="${fur}"/>`
    + `<path d="M50,22 C58,22 66,30 66,38 C66,46 61,52 50,53 Z" fill="${dark}" opacity="0.3"/>`
    + `<path d="M40,24.5 C43,26.5 45,29 45.5,32" stroke="${dark}" stroke-width="1.8" fill="none"/>`
    + `<path d="M50,22.5 L50,28" stroke="${dark}" stroke-width="1.8"/>`
    + `<path d="M60,24.5 C57,26.5 55,29 54.5,32" stroke="${dark}" stroke-width="1.8" fill="none"/>`
    + '<ellipse cx="43.5" cy="39.5" rx="2.7" ry="2.2" fill="#d8b44a"/><ellipse cx="43.5" cy="39.5" rx="0.8" ry="2.5" fill="#1a120a"/>'
    + '<ellipse cx="56.5" cy="39.5" rx="2.7" ry="2.2" fill="#d8b44a"/><ellipse cx="56.5" cy="39.5" rx="0.8" ry="2.5" fill="#1a120a"/>'
    + '<path d="M58,33.5 L60.5,44" stroke="#7a4030" stroke-width="1.2"/>'
    + `<ellipse cx="50" cy="47.5" rx="8.5" ry="7" fill="${muzzle}"/>`
    + '<path d="M47.8,44.6 L52.2,44.6 L50,47.6 Z" fill="#8a4a3a"/>'
    + '<path d="M50,47.6 L50,50.2 M50,50.2 C47.6,51.8 45.8,51.4 44.4,50.6 M50,50.2 C52.4,51.8 54.2,51.4 55.6,50.6" stroke="#7a4030" stroke-width="1.1" fill="none" stroke-linecap="round"/>'
    + `<path d="M42.5,48 L31,46.5 M42.8,50 L32,50.5 M57.5,48 L69,46.5 M57.2,50 L68,50.5" stroke="${muzzle}" stroke-width="0.7" opacity="0.65"/>`;
}

function bulrathi(ref: LeaderPortraitRef): string {
  const fur = '#6a4a30', dark = '#4a3018', muzzle = '#8a6a4a';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(fur, dark) + shoulders('#3a2a1a', ref.kind, rankMarks(ref.kind, ref.experience), true)
    + `<circle cx="33.5" cy="25" r="5.2" fill="${fur}"/><circle cx="33.5" cy="25" r="2.6" fill="${muzzle}"/>`
    + `<circle cx="66.5" cy="25" r="5.2" fill="${fur}"/><circle cx="66.5" cy="25" r="2.6" fill="${muzzle}"/>`
    + `<ellipse cx="50" cy="38" rx="18.5" ry="17" fill="${fur}"/>`
    + `<path d="M50,21 C60,21 68.5,29 68.5,38 C68.5,46 64,53 50,54.5 Z" fill="${dark}" opacity="0.3"/>`
    + `<path d="M39,32.6 C43,30.8 47,31 48.5,33 M51.5,33 C53,31 57,30.8 61,32.6" stroke="${dark}" stroke-width="2.6" fill="none" stroke-linecap="round"/>`
    + '<circle cx="43" cy="36" r="1.7" fill="#1a120c"/><circle cx="44" cy="35.4" r="0.4" fill="#fff" opacity="0.8"/>'
    + '<circle cx="57" cy="36" r="1.7" fill="#1a120c"/><circle cx="58" cy="35.4" r="0.4" fill="#fff" opacity="0.8"/>'
    + `<path d="M35,45.5 L32.5,57" stroke="${dark}" stroke-width="1.2" opacity="0.7"/>`
    + `<ellipse cx="50" cy="49" rx="9.5" ry="7.5" fill="${muzzle}"/>`
    + '<path d="M46.5,45.5 C46.5,43.5 53.5,43.5 53.5,45.5 C53.5,47.5 51.8,48.6 50,48.6 C48.2,48.6 46.5,47.5 46.5,45.5 Z" fill="#241a12"/>'
    + '<path d="M45,52.5 Q50,54.5 55,52.5" stroke="#3a281a" stroke-width="1.3" fill="none"/>'
    + '<path d="M46.8,53.2 l1,2.6 l1,-2.6 Z M51.2,53.2 l1,2.6 l1,-2.6 Z" fill="#e8e4d8"/>';
}

function trilarian(ref: LeaderPortraitRef): string {
  const skin = '#7fcab8', sh = '#5aa08c';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(skin, sh) + shoulders('#1a4a52', ref.kind, rankMarks(ref.kind, ref.experience))
    + '<path d="M50,6 C46.5,13 44.5,19 45.5,26 L54.5,26 C55.5,19 53.5,13 50,6 Z" fill="#a8e8d8" opacity="0.85"/>'
    + `<path d="M50,9 L50,25 M47,14 L47.6,25 M53,14 L52.4,25" stroke="${sh}" stroke-width="0.9"/>`
    + `<ellipse cx="50" cy="40" rx="15.5" ry="16.5" fill="${skin}"/>`
    + `<path d="M50,23.5 C58.5,23.5 65.5,31 65.5,40 C65.5,48 60,55.5 50,56.5 Z" fill="${sh}" opacity="0.22"/>`
    + '<path d="M38,36.8 C39.6,35.4 41.6,35.4 43,36.6 M57,36.6 C58.4,35.4 60.4,35.4 62,36.8" stroke="#46887a" stroke-width="1.2" fill="none"/>'
    + '<circle cx="44" cy="42" r="3.1" fill="#12262c"/><circle cx="45" cy="41" r="0.9" fill="#cfeef0"/>'
    + '<circle cx="56" cy="42" r="3.1" fill="#12262c"/><circle cx="57" cy="41" r="0.9" fill="#cfeef0"/>'
    + '<ellipse cx="50" cy="48.5" rx="5.2" ry="4.4" fill="#a8ded0" opacity="0.5"/>'
    + '<path d="M47.5,52.5 Q50,53.5 52.5,52.5" stroke="#46887a" stroke-width="1.1" fill="none" stroke-linecap="round"/>'
    + '<path d="M36.5,48 q-1.6,2.4 -1.2,5 M38.5,49 q-1.4,2.4 -1,5" stroke="#46887a" stroke-width="1.1" fill="none"/>'
    + '<path d="M63.5,48 q1.6,2.4 1.2,5 M61.5,49 q1.4,2.4 1,5" stroke="#46887a" stroke-width="1.1" fill="none"/>'
    + '<path d="M39,46 C38,50 38.6,54 40.6,56.6" stroke="#c8f0e4" stroke-width="1.1" opacity="0.5" fill="none"/>';
}

function alkari(ref: LeaderPortraitRef): string {
  const feather = '#4a708f', dark = '#33526a';
  return bg(ref.code, mulberry32(hash(ref.code)))
    + neck(feather, dark) + shoulders('#26364a', ref.kind, rankMarks(ref.kind, ref.experience))
    + `<path d="M46,17 C40,10 33,7 27,8 C31,11 34,15 36,20 Z" fill="${dark}"/>`
    + `<path d="M52,15.5 C50,8 45,3.5 39,3 C43,7 45,11 46,16 Z" fill="${feather}"/>`
    + `<path d="M58,17 C60,10 65,6 71,5.5 C67,9.5 64,14 62,19 Z" fill="${dark}"/>`
    + `<ellipse cx="50" cy="36" rx="15" ry="14.5" fill="${feather}"/>`
    + `<path d="M50,21.5 C58.5,21.5 65,28.5 65,36 C65,43 60.5,49.5 50,51 Z" fill="${dark}" opacity="0.3"/>`
    + '<path d="M50,36 C54.5,36.5 57,40.5 57,45.5 C57,52 54,58 50,59.5 C46,58 43,52 43,45.5 C43,40.5 45.5,36.5 50,36 Z" fill="#d8a44a"/>'
    + '<path d="M50,37.5 L50,58" stroke="#b88430" stroke-width="1"/>'
    + '<path d="M43,50 C44.5,54.5 47,57.8 50,59.2 C53,57.8 55.5,54.5 57,50 C55,56 52.5,60 50,61 C47.5,60 45,56 43,50 Z" fill="#b88430" opacity="0.45"/>'
    + '<path d="M39.5,35.5 C41.5,34 44.5,34 46.5,35.5 C44.5,37.7 41.5,37.7 39.5,35.5 Z" fill="#e8c34a"/><circle cx="43" cy="35.8" r="1.05" fill="#1a140a"/>'
    + '<path d="M53.5,35.5 C55.5,34 58.5,34 60.5,35.5 C58.5,37.7 55.5,37.7 53.5,35.5 Z" fill="#e8c34a"/><circle cx="57" cy="35.8" r="1.05" fill="#1a140a"/>'
    + `<path d="M34,43 q2.5,-1.8 5,0 M34,47 q2.5,-1.8 5,0 M61,43 q-2.5,-1.8 -5,0 M61,47 q-2.5,-1.8 -5,0" stroke="${dark}" stroke-width="0.9" fill="none" opacity="0.6"/>`
    + `<path d="M46.5,79 L50,76 L53.5,79" stroke="${GOLD}" stroke-width="1.4" fill="none"/>`;
}

/** Расовые лидеры справочника — по коду, их всего десять, по одному на расу. */
const RACIAL: Record<string, (ref: LeaderPortraitRef) => string> = {
  cassandra: elerian,
  claw: klackon,
  grogg: gnolam,
  kirsus: psilon,
  tyranous: sakkra,
  sparky: meklar,
  mukirr: mrrshan,
  grak: bulrathi,
  aquasarrious: trilarian,
  altos: alkari,
};

/**
 * Разметка портрета без тега <svg>: фон, мундир со знаками различия, голова, черты.
 * Значок рода службы эмблема рисует поверх сама — он в углу, не в портрете.
 */
export function leaderPortraitArt(ref: LeaderPortraitRef): string {
  const racial = RACIAL[ref.code];
  if (racial) {
    return racial(ref);
  }
  const tuned = TUNED_HUMANS[ref.code] ?? genericHumanLook(ref.code);
  return humanPortrait(ref, tuned);
}
