package com.sddnw.server.domain.save;

import com.sddnw.server.domain.enums.GalacticEvent;

/**
 * Действующее галактическое событие в слепке партии — п. 11.1 (23.10.2026, журнал, пункт 45): прежде чума, комета
 * на подлёте, шторм и прочее терялись при загрузке, и поднятая партия жила без начатых бед и удач.
 * <p>
 * Как и прочее в слепке, всё названо номерами: империя — местом, система — номером в списке систем, планета —
 * номером в списке планет своей системы. Пусто — событие касается всей галактики или цели такого рода у него нет.
 *
 * @param monster кто летит — у налёта чудища на подлёте; пусто у прочих событий и в слепках до этого поля
 */
public record GalacticEffectSnapshot(GalacticEvent kind, Integer ownerSlot, Integer systemIndex, Integer planetIndex,
                                     Integer startTurn, Integer endTurn,
                                     com.sddnw.server.domain.enums.SpaceMonster monster) {
}
