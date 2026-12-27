package com.sddnw.server.domain.entity;

import com.sddnw.server.domain.enums.GalacticEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Галактическое событие, которое длится — п. 11.1 (22.10.2026, перенос событий MOO II): чума, демографический бум,
 * комета на подлёте, гиперпространственный шторм, сверхновая, пространственно-временная аномалия, варп-зверь,
 * блокада угря. Прежде таких событий не было вовсе: партии негде было помнить «сколько ещё это длится».
 * <p>
 * Строка живёт, пока событие действует ({@code active}); на последнем ходу ({@code endTurn}) оно срабатывает или
 * кончается и гасится. Цель — империя, колония или система; пусто там, где событие касается всей галактики
 * (гиперпространственный шторм).
 */
@Entity
@Table(name = "galactic_effect",
    indexes = {
        @Index(name = "ix_galactic_effect_game", columnList = "game_id")
    })
public class GalacticEffectEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 32)
    private GalacticEvent kind;

    /** Чья беда или удача; пусто — всей галактики. */
    @Column(name = "player_id")
    private UUID playerId;

    @Column(name = "planet_id")
    private UUID planetId;

    @Column(name = "star_system_id")
    private UUID starSystemId;

    @Column(name = "start_turn", nullable = false)
    private Integer startTurn;

    /** Последний ход действия: на нём событие срабатывает (комета, сверхновая) или кончается. */
    @Column(name = "end_turn", nullable = false)
    private Integer endTurn;

    @Column(name = "active", nullable = false)
    private Boolean active = Boolean.TRUE;

    /** Кто летит — у налёта чудища на подлёте (журнал, пункт 45); пусто у прочих событий. */
    @Enumerated(EnumType.STRING)
    @Column(name = "monster_code", length = 16)
    private com.sddnw.server.domain.enums.SpaceMonster monster;

    public com.sddnw.server.domain.enums.SpaceMonster getMonster() {
        return monster;
    }

    public void setMonster(com.sddnw.server.domain.enums.SpaceMonster monster) {
        this.monster = monster;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getGameId() {
        return gameId;
    }

    public void setGameId(UUID gameId) {
        this.gameId = gameId;
    }

    public GalacticEvent getKind() {
        return kind;
    }

    public void setKind(GalacticEvent kind) {
        this.kind = kind;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public void setPlayerId(UUID playerId) {
        this.playerId = playerId;
    }

    public UUID getPlanetId() {
        return planetId;
    }

    public void setPlanetId(UUID planetId) {
        this.planetId = planetId;
    }

    public UUID getStarSystemId() {
        return starSystemId;
    }

    public void setStarSystemId(UUID starSystemId) {
        this.starSystemId = starSystemId;
    }

    public Integer getStartTurn() {
        return startTurn;
    }

    public void setStartTurn(Integer startTurn) {
        this.startTurn = startTurn;
    }

    public Integer getEndTurn() {
        return endTurn;
    }

    public void setEndTurn(Integer endTurn) {
        this.endTurn = endTurn;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}
