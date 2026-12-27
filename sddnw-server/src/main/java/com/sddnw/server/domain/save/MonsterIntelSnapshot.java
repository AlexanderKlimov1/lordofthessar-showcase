package com.sddnw.server.domain.save;

import com.sddnw.server.domain.enums.SpaceMonster;

/**
 * Память о стороже системы в слепке партии — п. 11.1, п. 15; система названа номером.
 * Пустой сторож — в последний раз его там не было.
 *
 * @param fullStrength полная сила такого чудища, когда слепок снимали: сила меряется составом
 *                     (22.10.2026), и подъём переводит запомненную рану в нынешнюю меру. У слепков
 *                     прежних версий поля нет — пусто, мера прежняя
 */
public record MonsterIntelSnapshot(Integer systemIndex, SpaceMonster monster, Integer strength, Integer seenTurn,
                                   Integer fullStrength) {
}
