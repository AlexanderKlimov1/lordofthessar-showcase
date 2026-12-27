import { useEffect, useRef, useState } from 'react';
import { CELL, fieldShipSize } from './battleVisuals';
import { playExplosion } from '../../audio/battleSfx';
import type { DeathKind } from './battleOutcome';

export { deathKind, type DeathKind } from './battleOutcome';

/**
 * Гибель корабля — п. 8 (решение хозяина проекта 22.10.2026): у смерти три вида, и по полю видно, какой.
 *
 * * **Разлом** (`break`) — обычная гибель от выстрела: корпус разваливается на куски, они разлетаются
 *   и крутятся, вспышка мала, ударной волны нет — соседей такая гибель не задевает, и поле не должно
 *   обещать обратного.
 * * **Взрыв** (`blast`) — разбитый двигатель или самоподрыв: большой огненный шар и кольцо ударной
 *   волны ровно в радиус, на который взрыв бьёт соседей (`BattleRules.blastRadius`: клетка, у
 *   линкора и крупнее — две).
 * * **Чудища** гибнут каждое по-своему: амёба растекается каплями, кристалл раскалывается осколками,
 *   угорь гаснет разрядами, гидра лопается плазмой, дракон сгорает огненным шаром, Страж рвётся серией
 *   взрывов. Как они гибли в оригинале, источники не сохранили; вид выбран по природе существа.
 *
 * Обломки корабля — металл корпуса (градиент `sa-hull` из `ui/ship/shipArt.tsx`, он лежит в `<defs>`
 * поля боя) и пара кусков цвета стороны. Жребий кусков бросается один раз, при рождении. Анимация целиком
 * на CSS; по её концу обломки убираются.
 */

interface Look {
  /** Сколько кусков и какой они формы. */
  pieces: number;
  shape: 'shard' | 'blob' | 'plate' | 'spark';
  /** Цвета кусков по кругу; `hull` — металл корпуса, `side` — цвет стороны. */
  colors: string[];
  /** Огненный шар: цвет (градиент или краска) и размер в длинах корпуса; 0 — шара нет. */
  ball: string;
  ballScale: number;
  /** Кольцо ударной волны — в клетках радиуса; 0 — волны нет. */
  ring: number;
  ringColor: string;
  /** Сколько живёт гибель, мс; как далеко летят куски, в длинах корпуса. */
  lifetime: number;
  reach: number;
  /** Сколько вспышек подряд — серия взрывов Стража. */
  bursts: number;
}

const LOOKS: Record<Exclude<DeathKind, 'blast'>, Look> = {
  break: { pieces: 14, shape: 'plate', colors: ['hull', 'hull', 'hull', 'side'], ball: 'url(#sa-core)', ballScale: 0.3,
    ring: 0, ringColor: '#ffd9a0', lifetime: 1300, reach: 2.2, bursts: 1 },
  amoeba: { pieces: 16, shape: 'blob', colors: ['#86efac', '#4ade80', '#bbf7d0'], ball: '#4ade80', ballScale: 0.5,
    ring: 0, ringColor: '#86efac', lifetime: 1600, reach: 1.4, bursts: 1 },
  crystal: { pieces: 18, shape: 'shard', colors: ['#a5f3fc', '#67e8f9', '#e0f2fe'], ball: '#e0f2fe', ballScale: 0.4,
    ring: 1, ringColor: '#a5f3fc', lifetime: 1200, reach: 2.6, bursts: 1 },
  eel: { pieces: 12, shape: 'spark', colors: ['#93c5fd', '#e0f2fe', '#60a5fa'], ball: '#bfdbfe', ballScale: 0.45,
    ring: 1, ringColor: '#93c5fd', lifetime: 1100, reach: 2, bursts: 2 },
  hydra: { pieces: 16, shape: 'blob', colors: ['#f0abfc', '#c084fc', '#fbcfe8'], ball: '#e879f9', ballScale: 0.8,
    ring: 1, ringColor: '#f0abfc', lifetime: 1400, reach: 2, bursts: 1 },
  dragon: { pieces: 18, shape: 'plate', colors: ['#f97316', '#dc2626', '#fbbf24'], ball: 'url(#sa-core)', ballScale: 1.1,
    ring: 2, ringColor: '#fdba74', lifetime: 1500, reach: 2.4, bursts: 2 },
  guardian: { pieces: 24, shape: 'plate', colors: ['hull', 'hull', '#fde68a', '#f97316'], ball: 'url(#sa-core)', ballScale: 1.4,
    ring: 3, ringColor: '#fef3c7', lifetime: 2200, reach: 3, bursts: 4 },
};

/** Взрыв корабля: огненный шар и кольцо в радиус удара по соседям (у линкора и крупнее — две клетки). */
const blastLook = (hullSize: number): Look => ({
  pieces: 12, shape: 'plate', colors: ['hull', 'hull', 'side'], ball: 'url(#sa-core)', ballScale: 1.2,
  ring: hullSize >= 4 ? 2 : 1, ringColor: '#ffd9a0', lifetime: 1200, reach: 1.6, bursts: 1,
});

interface Piece {
  size: number;
  offsetX: number;
  offsetY: number;
  flyX: number;
  flyY: number;
  spin: number;
  delay: number;
}

export function ShipDebris({
  x,
  y,
  hullSize,
  color,
  kind = 'break',
  onDone,
}: {
  /** Клетка, в которой корабль стоял в момент гибели. */
  x: number;
  y: number;
  hullSize: number;
  color: string;
  kind?: DeathKind;
  onDone: () => void;
}) {
  const look = kind === 'blast' ? blastLook(hullSize) : LOOKS[kind];
  // Куски считаются один раз: пересчёт на каждой отрисовке дёргал бы их с места.
  const [pieces] = useState<Piece[]>(() => {
    const full = fieldShipSize(hullSize).length;
    return Array.from({ length: look.pieces }, () => {
      const angle = Math.random() * Math.PI * 2;
      const reach = full * look.reach * (0.5 + Math.random() * 0.8);
      return {
        size: Math.max(2, Math.round((full / 3) * (0.4 + Math.random() * 0.8))),
        offsetX: (Math.random() - 0.5) * full * 0.6,
        offsetY: (Math.random() - 0.5) * full * 0.6,
        flyX: Math.cos(angle) * reach,
        flyY: Math.sin(angle) * reach,
        spin: (Math.random() - 0.5) * (look.shape === 'blob' ? 120 : 720),
        delay: Math.random() * 120,
      };
    });
  });

  // Звук гибели — один раз, как и в выстреле: строгий режим зовёт эффект дважды.
  const sounded = useRef(false);
  useEffect(() => {
    if (!sounded.current) {
      sounded.current = true;
      playExplosion(x, kind === 'break' ? Math.max(1, hullSize - 1) : hullSize + (kind === 'blast' ? 1 : 0));
    }
  }, [x, hullSize, kind]);

  const total = look.lifetime + (look.bursts - 1) * 260;
  useEffect(() => {
    const timer = window.setTimeout(onDone, total + 150);
    return () => window.clearTimeout(timer);
  }, [onDone, total]);

  const centreX = x * CELL + CELL / 2;
  const centreY = y * CELL + CELL / 2;
  const length = fieldShipSize(hullSize).length;
  const paint = (index: number) => {
    const one = look.colors[index % look.colors.length];
    return one === 'hull' ? 'url(#sa-hull)' : one === 'side' ? color : one;
  };

  return (
    <g>
      {Array.from({ length: look.bursts }, (_, burst) => {
        // Серия вспышек (угорь, дракон, Страж): каждая — со сдвигом по месту и времени.
        const dx = burst === 0 ? 0 : (Math.sin(burst * 2.3) * length) / 2;
        const dy = burst === 0 ? 0 : (Math.cos(burst * 1.7) * length) / 2;
        const delay = burst * 260;
        return (
          <g key={burst}>
            {look.ring > 0 && burst === 0 ? (
              // Волна в радиус удара: шкала CSS растит круг в 2,2 раза, поэтому радиус задаётся меньшим.
              <circle
                cx={centreX}
                cy={centreY}
                r={(look.ring * CELL + CELL / 2) / 2.2}
                fill="none"
                stroke={look.ringColor}
                strokeWidth={kind === 'blast' ? 3 : 2}
                style={{
                  animation: `sddnw-shockwave ${look.lifetime}ms ease-out forwards`,
                  transformBox: 'fill-box',
                  transformOrigin: 'center',
                }}
              />
            ) : null}
            {look.ballScale > 0 ? (
              <circle
                cx={centreX + dx}
                cy={centreY + dy}
                r={length * look.ballScale * (burst === 0 ? 1 : 0.6)}
                fill={look.ball}
                opacity={look.ball.startsWith('url') ? 1 : 0.85}
                style={{
                  animation: `sddnw-fireball ${look.lifetime * 0.6}ms ${delay}ms ease-out both`,
                  transformBox: 'fill-box',
                  transformOrigin: 'center',
                }}
              />
            ) : null}
          </g>
        );
      })}
      {pieces.map((piece, index) => {
        const px = centreX + piece.offsetX;
        const py = centreY + piece.offsetY;
        const style = {
          // Точка вращения — сам кусок, иначе он крутился бы вокруг угла холста.
          transformOrigin: `${px}px ${py}px`,
          animation: `sddnw-debris ${look.lifetime}ms ${piece.delay}ms ease-out forwards`,
          // Куда лететь этому куску — в переменных, чтобы кадры анимации были общими.
          ['--fly-x' as string]: `${piece.flyX}px`,
          ['--fly-y' as string]: `${piece.flyY}px`,
          ['--spin' as string]: `${piece.spin}deg`,
        };
        if (look.shape === 'blob') {
          return <circle key={index} cx={px} cy={py} r={piece.size / 1.6} fill={paint(index)} style={style} />;
        }
        if (look.shape === 'spark') {
          return (
            <polyline key={index} fill="none" stroke={paint(index)} strokeWidth={1.5} style={style}
                      points={`${px},${py} ${px + piece.size},${py - piece.size / 2} ${px + piece.size / 2},${py + piece.size / 2} ${px + piece.size * 1.6},${py}`} />
          );
        }
        if (look.shape === 'shard') {
          return (
            <polygon key={index} fill={paint(index)} style={style}
                     points={`${px},${py - piece.size} ${px + piece.size / 3},${py + piece.size / 2} ${px - piece.size / 3},${py + piece.size / 3}`} />
          );
        }
        return (
          <polygon
            key={index}
            points={`${px - piece.size / 2},${py - piece.size / 3} ${px + piece.size / 2},${py - piece.size / 2} `
              + `${px + piece.size / 3},${py + piece.size / 2} ${px - piece.size / 3},${py + piece.size / 3}`}
            fill={paint(index)}
            style={style}
          />
        );
      })}
    </g>
  );
}
