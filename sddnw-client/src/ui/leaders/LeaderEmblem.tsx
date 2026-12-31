import type { Leader } from '../../api/types';
import { leaderPortraitArt } from './leaderPortraits';

/**
 * Знак лидера — портрет, нарисованный кодом (27.12.2026, слово хозяина «установи эти
 * картинки в игру»). Прежде лидер опознавался монограммой из первых букв имени: портретов
 * не было вовсе. Теперь {@link leaderPortraits} собирает лицо из векторных слоёв — фон,
 * мундир со знаками различия, голова, расовые черты — детерминированно по коду лидера,
 * так что тот же лидер всегда получает то же лицо, а новые лидеры — своё без правок.
 *
 * Род службы виден сразу: колониальный лидер отмечен кругом (система, планеты),
 * корабельный — треугольником (тем же значком, каким флот помечен на карте галактики).
 * Значок в углу поверх портрета: род и лицо нужны оба.
 */
export function LeaderEmblem({ leader }: { leader: Leader }) {
  // Разметку рисует наш генератор из кода лидера — внешнего ввода в ней нет, имя идёт
  // только в aria-label атрибутом JSX (React его экранирует), так что вставка строки
  // одним куском здесь безопасна и дешевле разбора в JSX-элементы.
  const art = leaderPortraitArt(leader);
  return (
    <span className="relative flex h-full w-full items-center justify-center">
      <svg
        viewBox="0 0 100 100"
        className="h-full w-full"
        role="img"
        aria-label={leader.name}
        dangerouslySetInnerHTML={{ __html: art }}
      />
      <svg
        viewBox="0 0 12 12"
        className="absolute bottom-0 right-0 h-[1em] w-[1em] text-accent"
        aria-hidden="true"
      >
        {leader.kind === 'COLONY' ? (
          <circle cx={6} cy={6} r={4} fill="none" stroke="currentColor" strokeWidth={1.6} />
        ) : (
          <path d="M6 2 L10 10 L2 10 Z" fill="none" stroke="currentColor" strokeWidth={1.6} />
        )}
      </svg>
    </span>
  );
}
