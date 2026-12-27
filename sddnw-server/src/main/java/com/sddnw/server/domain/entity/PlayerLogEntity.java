package com.sddnw.server.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/**
 * Событие игрока из истории партии — строка журнала (п. 10, 21.12.2026).
 * <p>
 * Отчёт хода ({@code turn_report}) живёт один ход и переписывается следующим — историю по
 * ходам он не копит. Журнал копит: одно событие — одна строка, ход и порядок события внутри
 * хода заданы. События читаются сценой «Журнал» (поиск по типу и номеру хода, фильтры,
 * страницы по 10 ходов) и входят в файл реплея — журнал его неотъемлемая часть.
 * <p>
 * Событие хранится ключом с подстановками, а не готовой строкой: как и отчёт хода, журнал
 * собирается в строки при показе, на языке запроса — один и тот же журнал читается
 * по-русски и по-английски.
 * <p>
 * Строки живут, пока жива партия, и ещё 3 дня после её завершения: дольше журнал хранить
 * нечего (чистка {@code LogRetentionService}), а на выгрузку реплея и пересмотр только что
 * сыгранного этого хватает. При удалении партии строки уходят каскадом.
 */
/*
 * Индексы объявлены ЗДЕСЬ, а не только в миграции — по образцу turn_report: на H2 (балансовые
 * прогоны) схему строит Hibernate по сущностям, и без объявленных индексов выборки ходов
 * перебирали бы таблицу целиком; в Postgres Liquibase их уже создал.
 */
@Entity
@Table(name = "player_log",
    indexes = {
        @Index(name = "ix_player_log_read", columnList = "game_id, player_id, turn"),
        @Index(name = "ix_player_log_code", columnList = "game_id, player_id, code")
    })
public class PlayerLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "turn", nullable = false)
    private Integer turn;

    /** Порядок события внутри хода — отчёт хода складывает события по фазам, журнал повторяет. */
    @Column(name = "seq", nullable = false)
    private Integer seq;

    /** Вид события: POPULATION, BUILDING, SHIP, INCOME — по нему клиент красит строку. */
    @Column(name = "code", nullable = false)
    private String code;

    /** Ключ словаря сервера — как у отчёта хода. */
    @Column(name = "msg_key", nullable = false)
    private String msgKey;

    /** Подстановки к ключу тем же форматом, что и в отчёте хода (список строк в JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "args")
    private String args;

    @Column(name = "system_id")
    private UUID systemId;

    @Column(name = "planet_id")
    private UUID planetId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public UUID getGameId() {
        return gameId;
    }

    public void setGameId(UUID gameId) {
        this.gameId = gameId;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public void setPlayerId(UUID playerId) {
        this.playerId = playerId;
    }

    public Integer getTurn() {
        return turn;
    }

    public void setTurn(Integer turn) {
        this.turn = turn;
    }

    public Integer getSeq() {
        return seq;
    }

    public void setSeq(Integer seq) {
        this.seq = seq;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getMsgKey() {
        return msgKey;
    }

    public void setMsgKey(String msgKey) {
        this.msgKey = msgKey;
    }

    public String getArgs() {
        return args;
    }

    public void setArgs(String args) {
        this.args = args;
    }

    public UUID getSystemId() {
        return systemId;
    }

    public void setSystemId(UUID systemId) {
        this.systemId = systemId;
    }

    public UUID getPlanetId() {
        return planetId;
    }

    public void setPlanetId(UUID planetId) {
        this.planetId = planetId;
    }
}
