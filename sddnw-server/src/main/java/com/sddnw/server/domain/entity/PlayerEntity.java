package com.sddnw.server.domain.entity;

import com.sddnw.server.domain.enums.AiObjective;
import com.sddnw.server.domain.enums.AiPersonality;
import com.sddnw.server.domain.enums.PlayerType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/*
 * Индексы и уникальности объявлены ЗДЕСЬ, а не только в миграции.
 *
 * Объявленные в changelog'е, они существуют лишь там, где changelog прошёл. На H2, где
 * схему строит Hibernate по сущностям (режим балансового прогона), их не было вовсе — и
 * та же партия в пятьсот ходов шла 236 секунд вместо 159: каждая выборка внутри хода
 * перебирала таблицу целиком. Вторая причина проще: глядя на сущность, видно, по каким
 * полям её ищут, а лишний индекс заметен рядом с полем, а не в файле миграции
 * трёхмесячной давности.
 *
 * В Postgres они уже созданы, и Hibernate их не трогает: ddl-auto: validate сверяет
 * таблицы и колонки, но не индексы.
 */
@Entity
@Table(name = "player",
    indexes = {
        @Index(name = "ix_player_game", columnList = "game_id"),
        @Index(name = "ix_player_game_token", columnList = "game_id, access_token")
    },
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_player_game_slot", columnNames = {"game_id", "slot"})
    })
public class PlayerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "game_id", nullable = false)
    private GameEntity game;

    @Column(name = "slot", nullable = false)
    private Integer slot;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "player_type", nullable = false)
    private PlayerType playerType;

    /**
     * Характер правителя ИИ — п. 15; {@code null} у человека: за него решает человек.
     * В MOO II это первое из двух слов окна Report — «агрессивный промышленник».
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_personality")
    private AiPersonality aiPersonality;

    /** Устремление правителя ИИ — п. 15; второе слово того же окна. */
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_objective")
    private AiObjective aiObjective;

    /**
     * Уровень игры этой империи ИИ — пункт 9 ({@code AiSkill}): обычно уровень партии, а прогоны
     * сравнения уровней ставят его каждой империи свой. Пусто — обычный (и у опекуна человека).
     */
    @Column(name = "ai_skill", length = 16)
    private String aiSkill;

    /** Код расы из справочника race (заглушка, расширяется в п. 5 и п. 7). */
    @Column(name = "race_code", nullable = false)
    private String raceCode;

    /** Название расы, собранной игроком в конструкторе — п. 7; пусто — раса из справочника. */
    @Column(name = "race_name")
    private String raceName;

    /**
     * Особенности расы игрока — п. 7, кодами через запятую.
     * <p>
     * Набор выбирается один раз перед партией и дальше только читается вместе с игроком,
     * поэтому лежит колонкой, а не отдельной таблицей: искать по нему нечего. Сами
     * особенности с их ценой и действием живут в файле конструктора расы.
     */
    @Column(name = "race_traits", length = 512)
    private String raceTraits;

    @Column(name = "color", nullable = false)
    private String color;

    /** Секрет, по которому клиент подтверждает владение слотом. */
    @Column(name = "access_token", nullable = false)
    private String accessToken;

    /**
     * Чья это империя — учётная запись человека, занявшего место (п. 3.1, миграция 077).
     * <p>
     * Пропуск слота ({@link #accessToken}) отвечает на вопрос «кто прислал запрос», а эта
     * колонка — на вопрос «кто этим играет», и вопросы это разные: пропуск выдаётся заново
     * при каждой загрузке сохранения, теряется вместе с хранилищем браузера и личностью не
     * является. Отсюда живут две вещи: возврат в свою партию с другой машины
     * ({@code rejoin}) и правило автосохранения — поднять его могут только ТЕ ЖЕ люди.
     * <p>
     * Внешнего ключа нет: записи лежат в другом источнике данных
     * ({@code sddnw.history.datasource}), межбазовых ключей не бывает. Пусто — место без
     * хозяина: все империи ИИ, партии балансового прогона и всё, начатое до миграции.
     */
    @Column(name = "account_id")
    private UUID accountId;

    /**
     * Ход, на котором человек признал поражение — field-backlog, пункт 81; пусто — не
     * признавал. С этого хода его империю ведёт ИИ (род игрока становится AI), а вернуться за
     * неё нельзя: признание — исход партии для него, а не уход.
     */
    @Column(name = "conceded_turn")
    private Integer concededTurn;

    /**
     * Таймер жалости (backlog-promo, пункт 36): сколько разведанных подряд систем прошло без единой
     * находки. Дорос до порога — следующая система с годной планетой приносит находку наверняка.
     */
    @Column(name = "dry_explorations", nullable = false)
    private Integer dryExplorations = 0;

    /**
     * Глава партии этой империи — field-backlog, пункт 54 ({@code ChapterRules}): идёт только
     * вперёд, и смену главы не с чем было бы сравнить, не помни её строка игрока.
     */
    @Column(name = "chapter", nullable = false)
    private Integer chapter = 1;

    /**
     * Наставник — field-backlog, пункт 184: место в партии, которому УЧЕНИК показал свою империю.
     * Называет его сам ученик; пусто — никому.
     */
    @Column(name = "mentor_player_id")
    private UUID mentorPlayerId;

    /**
     * Чьи сообщения этот игрок не видит — field-backlog, пункт 16: идентификаторы мест партии через
     * запятую; пусто — видит всех. Выключение своё у каждого и сказано только ему.
     */
    @Column(name = "muted_players", length = 512)
    private String mutedPlayers;

    public java.util.Set<UUID> mutedPlayerIds() {
        java.util.Set<UUID> ids = new java.util.LinkedHashSet<>();
        if (mutedPlayers != null && !mutedPlayers.isBlank()) {
            for (String part : mutedPlayers.split(",")) {
                ids.add(UUID.fromString(part.trim()));
            }
        }
        return ids;
    }

    public void setMutedPlayerIds(java.util.Collection<UUID> ids) {
        this.mutedPlayers = ids.isEmpty() ? null
                : ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
    }

    public Integer getChapter() {
        return chapter;
    }

    public void setChapter(Integer chapter) {
        this.chapter = chapter;
    }

    public UUID getMentorPlayerId() {
        return mentorPlayerId;
    }

    public void setMentorPlayerId(UUID mentorPlayerId) {
        this.mentorPlayerId = mentorPlayerId;
    }

    public Integer getDryExplorations() {
        return dryExplorations;
    }

    public void setDryExplorations(Integer dryExplorations) {
        this.dryExplorations = dryExplorations;
    }

    /**
     * Отпуск — field-backlog, пункт 177: до этого мига империю ведёт ИИ, партия игрока не ждёт и
     * не зовёт. В базе, а не в памяти присутствия ({@code PresenceService}): отпуск длится дни, и
     * перезапуск сервера не должен его отменять. Пусто или в прошлом — отпуска нет.
     */
    @Column(name = "vacation_until")
    private OffsetDateTime vacationUntil;

    /** Пришёл по приглашению — field-backlog, пункт 15: сколько людей приводят ссылки. */
    @Column(name = "invited", nullable = false)
    private Boolean invited = Boolean.FALSE;

    public OffsetDateTime getVacationUntil() {
        return vacationUntil;
    }

    public void setVacationUntil(OffsetDateTime vacationUntil) {
        this.vacationUntil = vacationUntil;
    }

    public Boolean getInvited() {
        return invited;
    }

    public void setInvited(Boolean invited) {
        this.invited = invited;
    }

    /**
     * Когда человек последний раз действовал в партии — field-backlog, пункт 108: концом хода
     * или входом в неё. Не каждым запросом: строка игрока держит версию, и запись из каждого
     * действия роняла бы само действие на проверке версии (грабля PresenceService).
     */
    @Column(name = "last_action_at")
    private java.time.OffsetDateTime lastActionAt;

    /**
     * Записка к партии — field-backlog, пункт 110: одна строка, которую игрок пишет себе сам
     * («взять Сол к 80-му ходу»). Игра хранит состояние, но не намерение. Хранимый текст игрока:
     * языка у него нет, словарь его не трогает, и видит его только он сам.
     */
    @Column(name = "note", length = 602)
    private String note;

    @Column(name = "home_system_id")
    private UUID homeSystemId;

    /**
     * Название родной звезды, выбранное игроком при входе в игру.
     * Пусто — родная система получает имя из справочника звёзд наравне с остальными.
     */
    @Column(name = "home_star_name")
    private String homeStarName;

    @Column(name = "joined_at", nullable = false)
    private OffsetDateTime joinedAt;

    /**
     * Лобби: игрок закончил выбор — раса, знамя, имена — и готов к старту (20.12.2026, миграция 167).
     * Пусто у строк, заведённых до лобби: миграция отметила их готовыми, чтобы старт старых партий
     * не запирался. Создатель готов с создания, входивший полным выбором — со входа.
     */
    @Column(name = "lobby_ready")
    private Boolean lobbyReady;

    /**
     * Лобби: игрок не отвечает — сервер спросил, нужно ли ему ещё время, и не дождался ответа
     * (20.12.2026). Создатель вправе удалить такого из лобби. Любое действие игрока снимает
     * отметку: сам факт ответа и есть доказательство присутствия.
     */
    @Column(name = "lobby_afk")
    private Boolean lobbyAfk;

    /**
     * Лобби: в этот миг сервер спросил неготового игрока, нужно ли ему ещё время (20.12.2026).
     * Пусто — не спрашивал. Ответ должен прийти за {@code LobbyReadyRules.CONFIRM_SECONDS},
     * иначе игрок помечается {@link #lobbyAfk}.
     */
    @Column(name = "lobby_confirm_at")
    private OffsetDateTime lobbyConfirmAt;

    /**
     * Лобби: до этого мига игроку продлено время на выбор — ответ «нужно ещё две минуты»
     * (20.12.2026). Пусто — базовый срок от {@link #joinedAt}.
     */
    @Column(name = "lobby_grace_until")
    private OffsetDateTime lobbyGraceUntil;

    /**
     * До какого хода игрок дошёл — п. 11.1: номер хода, который он объявил законченным.
     * <p>
     * Игроки ходят одновременно, каждый в своём темпе, и галактика считается один раз,
     * когда закончили все. По этому полю и видно, кого ещё ждут. ИИ ждать не заставляет:
     * своих решений он пока не принимает.
     */
    @Column(name = "ended_turn", nullable = false)
    private Integer endedTurn = 0;

    /**
     * Версия строки для оптимистичной блокировки.
     * <p>
     * Игроки партии действуют одновременно, и без версии две правки одной строки просто
     * затирали друг друга: обе читали старое состояние и обе писали своё. Теперь второй
     * записи прилетает конфликт, и вызывающий её повторяет на свежих данных.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;


    /**
     * Текущее исследование — п. 9. Империя исследует одну технологию за раз, как в MOO II,
     * поэтому цель хранится тремя полями прямо на игроке, а не отдельной таблицей.
     * Все три пусты, пока игрок не выбрал, что исследовать.
     */
    @Column(name = "research_category_code")
    private String researchCategoryCode;

    @Column(name = "research_level_order")
    private Integer researchLevelOrder;

    @Column(name = "research_option_code")
    private String researchOptionCode;

    /**
     * Раздел последнего прорыва — п. 9, миграция 080. Цель после прорыва пуста (по этому
     * клиент открывает экран выбора), а раздел помнится здесь: не выбрав новую цель, империя
     * человека продолжает тот же раздел, и очки хода не пропадают.
     */
    @Column(name = "research_last_category_code")
    private String researchLastCategoryCode;

    /** Очки исследований, вложенные в текущую цель. Прорыв обнуляет их: остаток пропадает. */
    @Column(name = "research_points", nullable = false)
    private Integer researchPoints = 0;

    /** Казна игрока — п. 10: доход колоний за ход минус содержание зданий. */
    @Column(name = "credits", nullable = false)
    private Integer credits = 0;

    /**
     * Ставка налогов империи, процентов (20.12.2026, миграция 168, {@code TaxRules}): доля
     * производства всех колоний, уходящая в казну один к одному, — перенос MOO II, где она
     * открывается щелчком по окну казны. Ступени по десять, ноль…половина; пусто — не
     * облагается (у ИИ ставки нет, его экономика меряна без неё).
     */
    @Column(name = "tax_rate")
    private Integer taxRate;

    /**
     * Содержание флота за прошлый ход, кредиты (21.12.2026, п. 14, миграция 170): перебор
     * командных очков плюс содержание занятых грузовиков — те же деньги, что фаза
     * производства списала из казны. Хранится, чтобы Income/Treasury карты и бюджет «Инфо»
     * показывали честный доход, не завышенный на это содержание; перезаписывается концом
     * каждого хода (ProductionPhase). Пусто — ход ещё не считался.
     */
    @Column(name = "fleet_upkeep")
    private Integer fleetUpkeep;

    /** Накопленные очки шпионажа — п. 13. */
    @Column(name = "espionage_points", nullable = false)
    private Integer espionagePoints = 0;

    /** Шпионы империи — п. 13: их строят колонии, каждый работает на разведку. */
    @Column(name = "spies", nullable = false)
    private Integer spies = 0;

    /**
     * Грузовые корабли империи — п. 4.1.1: они возят еду голодающим колониям.
     * <p>
     * Держатся числом, а не строками: грузовик не воюет, по карте не летает и ничем не
     * отличается от соседнего — важно только, сколько их всего.
     */
    @Column(name = "freighters", nullable = false)
    private Integer freighters = 0;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public GameEntity getGame() {
        return game;
    }

    public void setGame(GameEntity game) {
        this.game = game;
    }

    public Integer getSlot() {
        return slot;
    }

    public void setSlot(Integer slot) {
        this.slot = slot;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /** Характер правителя ИИ — п. 15; {@code null} у человека. */
    public AiPersonality getAiPersonality() {
        return aiPersonality;
    }

    public void setAiPersonality(AiPersonality aiPersonality) {
        this.aiPersonality = aiPersonality;
    }

    /** Устремление правителя ИИ — п. 15; {@code null} у человека. */
    public AiObjective getAiObjective() {
        return aiObjective;
    }

    public void setAiObjective(AiObjective aiObjective) {
        this.aiObjective = aiObjective;
    }

    public PlayerType getPlayerType() {
        return playerType;
    }

    public void setPlayerType(PlayerType playerType) {
        this.playerType = playerType;
    }

    public String getRaceCode() {
        return raceCode;
    }

    public void setRaceCode(String raceCode) {
        this.raceCode = raceCode;
    }

    public Integer getSpies() {
        return spies;
    }

    public Integer getFreighters() {
        return freighters;
    }

    public void setFreighters(Integer freighters) {
        this.freighters = freighters;
    }

    public void setSpies(Integer spies) {
        this.spies = spies;
    }

    public Integer getEspionagePoints() {
        return espionagePoints;
    }

    public void setEspionagePoints(Integer espionagePoints) {
        this.espionagePoints = espionagePoints;
    }

    public String getRaceName() {
        return raceName;
    }

    public void setRaceName(String raceName) {
        this.raceName = raceName;
    }

    /**
     * Очки эволюционной мутации, которые игрок ещё не потратил — п. 7 (перенос MOO II): после
     * изучения технологии он выбирает новые стороны расы окном. Ноль — выбирать нечего.
     */
    @Column(name = "mutation_picks", nullable = false)
    private Integer mutationPicks = 0;

    public Integer getMutationPicks() {
        return mutationPicks == null ? 0 : mutationPicks;
    }

    public void setMutationPicks(Integer mutationPicks) {
        this.mutationPicks = mutationPicks == null ? 0 : mutationPicks;
    }

    /** Коды особенностей расы; пустой список — раса без особенностей. */
    public List<String> getRaceTraitCodes() {
        return raceTraits == null || raceTraits.isBlank()
                ? List.of()
                : List.of(raceTraits.split(","));
    }

    public void setRaceTraitCodes(List<String> codes) {
        this.raceTraits = codes == null || codes.isEmpty() ? null : String.join(",", codes);
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public String getAccessToken() {
        return accessToken;
    }

    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public java.time.OffsetDateTime getLastActionAt() {
        return lastActionAt;
    }

    public void setLastActionAt(java.time.OffsetDateTime lastActionAt) {
        this.lastActionAt = lastActionAt;
    }

    public Integer getConcededTurn() {
        return concededTurn;
    }

    public void setConcededTurn(Integer concededTurn) {
        this.concededTurn = concededTurn;
    }

    /** Ответ на итог по могуществу: AGREE, REFUSE или пусто (09.10.2026, {@code MightConsentService}). */
    @Column(name = "might_answer", length = 8)
    private String mightAnswer;

    public String getMightAnswer() {
        return mightAnswer;
    }

    public void setMightAnswer(String mightAnswer) {
        this.mightAnswer = mightAnswer;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
    }

    public UUID getHomeSystemId() {
        return homeSystemId;
    }

    public void setHomeSystemId(UUID homeSystemId) {
        this.homeSystemId = homeSystemId;
    }

    public String getHomeStarName() {
        return homeStarName;
    }

    public void setHomeStarName(String homeStarName) {
        this.homeStarName = homeStarName;
    }

    public String getResearchCategoryCode() {
        return researchCategoryCode;
    }

    public void setResearchCategoryCode(String researchCategoryCode) {
        this.researchCategoryCode = researchCategoryCode;
    }

    public String getResearchLastCategoryCode() {
        return researchLastCategoryCode;
    }

    public void setResearchLastCategoryCode(String researchLastCategoryCode) {
        this.researchLastCategoryCode = researchLastCategoryCode;
    }

    public Integer getResearchLevelOrder() {
        return researchLevelOrder;
    }

    public void setResearchLevelOrder(Integer researchLevelOrder) {
        this.researchLevelOrder = researchLevelOrder;
    }

    public String getResearchOptionCode() {
        return researchOptionCode;
    }

    public void setResearchOptionCode(String researchOptionCode) {
        this.researchOptionCode = researchOptionCode;
    }

    public Integer getResearchPoints() {
        return researchPoints;
    }

    public void setResearchPoints(Integer researchPoints) {
        this.researchPoints = researchPoints;
    }

    public Integer getCredits() {
        return credits;
    }

    public void setCredits(Integer credits) {
        this.credits = credits;
    }

    public Integer getTaxRate() {
        return taxRate;
    }

    public void setTaxRate(Integer taxRate) {
        this.taxRate = taxRate;
    }

    public Integer getFleetUpkeep() {
        return fleetUpkeep;
    }

    public void setFleetUpkeep(Integer fleetUpkeep) {
        this.fleetUpkeep = fleetUpkeep;
    }

    public OffsetDateTime getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(OffsetDateTime joinedAt) {
        this.joinedAt = joinedAt;
    }

    public Boolean getLobbyReady() {
        return lobbyReady;
    }

    public void setLobbyReady(Boolean lobbyReady) {
        this.lobbyReady = lobbyReady;
    }

    public Boolean getLobbyAfk() {
        return lobbyAfk;
    }

    public void setLobbyAfk(Boolean lobbyAfk) {
        this.lobbyAfk = lobbyAfk;
    }

    public OffsetDateTime getLobbyConfirmAt() {
        return lobbyConfirmAt;
    }

    public void setLobbyConfirmAt(OffsetDateTime lobbyConfirmAt) {
        this.lobbyConfirmAt = lobbyConfirmAt;
    }

    public OffsetDateTime getLobbyGraceUntil() {
        return lobbyGraceUntil;
    }

    public void setLobbyGraceUntil(OffsetDateTime lobbyGraceUntil) {
        this.lobbyGraceUntil = lobbyGraceUntil;
    }

    public Integer getEndedTurn() {
        return endedTurn;
    }

    public void setEndedTurn(Integer endedTurn) {
        this.endedTurn = endedTurn;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public String getAiSkill() {
        return aiSkill;
    }

    public void setAiSkill(String aiSkill) {
        this.aiSkill = aiSkill;
    }
}
