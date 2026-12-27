package com.sddnw.server.dto;

import java.util.List;
import java.util.UUID;

/**
 * Партия глазами зрителя — field-backlog, пункт 59: вся галактика без тумана войны, но на
 * {@code turn}, а не на нынешнем ходу партии ({@code gameTurn}).
 * <p>
 * Свой ответ, а не карта игрока ({@code GalaxyMapDto}): та собрана из глаз одной империи — «ваши»
 * флоты, разведанное, туман, — а у зрителя своей империи нет. Зритель видит ВСЁ, что видно со
 * стороны всевидящему: системы с планетами и колониями, флоты с составом, чудищ с их силой
 * (21.10.2026: прежде кадр знал только хозяев звёзд и число кораблей, и провалиться в систему
 * было нельзя). Править и писать игрокам зрителю нечем — у него нет места за столом.
 * <p>
 * <b>Кадр хранится один на ход, а смотрят его на двух языках</b>, поэтому в базе лежат коды, а
 * подписи (поля {@code …Label}, названия построек и кораблей) дописываются при чтении, на языке
 * зрителя ({@code SpectatorService.frame}). Кадр, записанный до 21.10.2026, этих полей не
 * знает — они пусты, пока его не сменит новый (не дольше отставания).
 */
public record SpectatorFrameDto(
        UUID gameId,
        String name,
        Integer turn,
        Integer gameTurn,
        Integer widthParsecs,
        Integer heightParsecs,
        List<EmpireDto> empires,
        List<StarDto> stars,
        List<FleetDto> fleets) {

    /**
     * Империя со стороны: мощь — первая линия графика «Инфо» ({@code EmpireMightRules}) на
     * последнем замере летописи; оттуда же производство, наука, число технологий, сила флота
     * и казна.
     */
    public record EmpireDto(Integer slot, String name, String raceName, String color, Boolean ai,
                            Integer colonies, Integer populationK, Integer might, Boolean alive,
                            Integer production, Integer research, Integer technologies,
                            Integer fleetPower, Integer credits) {
    }

    /**
     * Звезда: чьи у неё колонии ({@code owners} — места империй), кто её сторожит и с какой
     * силой, и планеты. {@code monsterLabel} — имя чудища на языке зрителя.
     */
    public record StarDto(UUID id, String name, Double x, Double y, String starColor, Boolean special,
                          List<Integer> owners, String monster, Integer monsterStrength, String monsterHull,
                          String monsterLabel, List<PlanetDto> planets) {
    }

    /**
     * Планета без тумана: недра, тяжесть, находка и колония целиком — население, занятия жителей,
     * постройки и стройка. Коды переводит клиент (размер, климат, недра, тяжесть) или сервер при
     * чтении ({@code findLabel}, {@code buildingNames}, {@code projectLabel}).
     *
     * @param projectDesign имя проекта корабля, который строит колония, — как хранится в базе
     */
    public record PlanetDto(UUID id, Integer orbit, String name, String size, String climate, String minerals,
                            String gravity, String find, String findLabel, Integer ownerSlot, Integer population,
                            Integer maxPopulation, Boolean homeworld, Integer farmers, Integer workers,
                            Integer scientists, List<String> buildings, List<String> buildingNames,
                            List<String> defenceCodes, String project, String projectDesign, String projectLabel) {
    }

    /**
     * Флот: чей, где стоит или откуда и куда летит, сколько кораблей и есть ли оружие. Летящий —
     * с {@code originId}, {@code targetId} и ходами вылета и прибытия: зритель рисует его на пути.
     * {@code composition} — корабли по проектам.
     */
    public record FleetDto(Integer slot, UUID systemId, UUID originId, UUID targetId,
                           Integer departureTurn, Integer arrivalTurn, Integer ships, Boolean armed,
                           UUID id, String name, List<ShipsDto> composition) {
    }

    /** Корабли одного проекта во флоте; {@code hullLabel} — корпус на языке зрителя. */
    public record ShipsDto(String design, String hull, String hullLabel, String role, Boolean armed, Integer ships) {
    }
}
