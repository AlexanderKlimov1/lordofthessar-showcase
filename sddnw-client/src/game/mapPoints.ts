/**
 * Где на странице звезда или флот карты — для указки обучения (26.10.2026): курсор обучения показывает, куда
 * щёлкнуть, и звёзды с флотами живут не в DOM, а на холсте Phaser. Сцена галактики регистрирует здесь свой
 * пересчёт мировых координат в пиксели страницы, React спрашивает. Нет сцены или объекта — {@code null}.
 */
export type MapPointKind = 'star' | 'fleet';

export interface PagePoint {
  x: number;
  y: number;
}

type Locator = (kind: MapPointKind, id: string) => PagePoint | null;

let locator: Locator | null = null;

export const setMapLocator = (next: Locator | null): void => {
  locator = next;
};

export const mapPoint = (kind: MapPointKind, id: string): PagePoint | null => locator?.(kind, id) ?? null;
