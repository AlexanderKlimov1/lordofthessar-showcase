package com.sddnw.server.repository;

import com.sddnw.server.domain.entity.GalacticEffectEntity;
import com.sddnw.server.domain.enums.GalacticEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Действующие галактические события — п. 11.1 ({@link GalacticEffectEntity}). */
public interface GalacticEffectRepository extends JpaRepository<GalacticEffectEntity, UUID> {

    /** Всё, что действует в партии: одна выборка на ход. */
    List<GalacticEffectEntity> findAllByGameIdAndActiveTrueOrderByStartTurnAscKindAsc(UUID gameId);

    /** Действует ли в партии событие этого рода — гиперпространственный шторм для вылета флота. */
    boolean existsByGameIdAndKindAndActiveTrue(UUID gameId, GalacticEvent kind);

    List<GalacticEffectEntity> findAllByGameIdAndKindAndActiveTrue(UUID gameId, GalacticEvent kind);
}
