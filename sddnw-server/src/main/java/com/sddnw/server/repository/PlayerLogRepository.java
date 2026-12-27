package com.sddnw.server.repository;

import com.sddnw.server.domain.entity.PlayerLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * История событий игрока по ходам — сцена «Журнал» (п. 10, 21.12.2026).
 * <p>
 * Поиск журнала всегда по партии и игроку; сужения — тип события и номер хода. Ходы
 * выбираются списком (их сотни, не миллионы), события — только ходов страницы.
 */
public interface PlayerLogRepository extends JpaRepository<PlayerLogEntity, Long> {

    /** Ходы, у которых есть события — от свежих к старым: журнал листают с последнего. */
    @Query("""
            select distinct log.turn from PlayerLogEntity log
            where log.gameId = :game and log.playerId = :player
            order by log.turn desc
            """)
    List<Integer> turns(@Param("game") UUID gameId, @Param("player") UUID playerId);

    /** Ходы, где встречается заданный тип событий, — отбор по типу (п. 10). */
    @Query("""
            select distinct log.turn from PlayerLogEntity log
            where log.gameId = :game and log.playerId = :player and log.code in :codes
            order by log.turn desc
            """)
    List<Integer> turnsOfCodes(@Param("game") UUID gameId, @Param("player") UUID playerId,
                               @Param("codes") Collection<String> codes);

    /** События заданных ходов — порядок события внутри хода задаётся при записи (seq). */
    List<PlayerLogEntity> findByGameIdAndPlayerIdAndTurnInOrderByTurnDescSeqAsc(
            UUID gameId, UUID playerId, Collection<Integer> turns);

    /** Типы событий игрока — для выбора фильтров сцены. */
    @Query("""
            select distinct log.code from PlayerLogEntity log
            where log.gameId = :game and log.playerId = :player
            """)
    List<String> codes(@Param("game") UUID gameId, @Param("player") UUID playerId);

    /** Журнал игрока целиком — файл реплея носит журнал с собой (п. 10). */
    List<PlayerLogEntity> findByGameIdAndPlayerIdOrderByTurnAscSeqAsc(UUID gameId, UUID playerId);

    /** Журнал партии целиком, всех игроков — файл реплея (п. 10): порядок ходов и событий. */
    List<PlayerLogEntity> findByGameIdOrderByTurnAscSeqAsc(UUID gameId);

    /**
     * Уборка истории партии — 3 дня после завершения (п. 10). Отдельный модифицирующий
     * запрос, а не deleteAll: строк у партии тысячи, и перебор по одной был бы милосерден
     * только базе.
     */
    @Modifying
    @Query("delete from PlayerLogEntity log where log.gameId = :game")
    int deleteByGameId(@Param("game") UUID gameId);
}
