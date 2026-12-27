import { useCallback, useRef, useState } from 'react';

/**
 * Перетаскивание окна за заголовок поверх сцены «Галактика» (21.12.2026, просьба хозяина
 * проекта): окно звёздной системы и диалоговые окна, стоящие поверх карты, тащатся мышью —
 * игроку нужно заглянуть под окно на карту, не закрывая его.
 *
 * Окно смещается ОТ СВОЕГО места: центральные модалки остаются по центру, а сдвиг
 * добавляется поверх (`transform: translate`). Ограничение — рамкой экрана: окно не
 * уводится ни за край, ни под правую панель до невозврата; клавиатуре иEsc окно
 * по-прежнему принадлежит.
 */
export function useWindowDrag() {
  const [offset, setOffset] = useState({ x: 0, y: 0 });
  const [dragging, setDragging] = useState(false);
  const press = useRef<{ x: number; y: number; ox: number; oy: number } | null>(null);

  /**
   * Обработчик зажатия на ЗАГОЛОВКЕ окна: тянется окно, а не его содержимое — кнопки и
   * поля заголовка работают как раньше.
   */
  const onHeaderPointerDown = useCallback((event: React.PointerEvent<HTMLElement>) => {
    // Только основная кнопка: правая у мыши — контекстное меню, касание вторым пальцем —
    // не окно тащит, а масштаб.
    if (event.button !== 0) {
      return;
    }
    press.current = {
      x: event.clientX,
      y: event.clientY,
      ox: offset.x,
      oy: offset.y,
    };
    setDragging(true);
    const move = (movement: PointerEvent) => {
      const held = press.current;
      if (!held) {
        return;
      }
      const next = {
        x: held.ox + movement.clientX - held.x,
        y: held.oy + movement.clientY - held.y,
      };
      // Окно не уводится за экран: за пределы видимости окно тащить незачем, а вернуть
      // его оттуда без стрелок было бы невозможно.
      const spanX = window.innerWidth / 2 - 80;
      const spanY = window.innerHeight / 2 - 40;
      setOffset({
        x: Math.max(-spanX, Math.min(spanX, next.x)),
        y: Math.max(-spanY, Math.min(spanY, next.y)),
      });
    };
    const release = () => {
      press.current = null;
      setDragging(false);
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', release);
      window.removeEventListener('pointercancel', release);
    };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', release);
    window.addEventListener('pointercancel', release);
  }, [offset.x, offset.y]);

  return { offset, dragging, onHeaderPointerDown };
}
