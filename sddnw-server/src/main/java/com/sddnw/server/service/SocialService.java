package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.entity.history.ChatMessageEntity;
import com.sddnw.server.dto.SocialStateDto;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.repository.history.ChatMessageRepository;
import com.sddnw.server.repository.history.ChatMuteRepository;
import com.sddnw.server.repository.history.FriendRepository;
import com.sddnw.server.domain.entity.history.ChatMuteEntity;
import com.sddnw.server.domain.entity.history.FriendEntity;
import com.sddnw.server.web.error.ConflictException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Соцблок входной сцены (22.12.2026, требование хозяина проекта): список игроков
 * с онлайн-статусами, друзья, мьют и чат — там, где «каждый онлайн видит каждого
 * онлайн».
 * <p>
 * <b>Пульс — в памяти, давность — в базе.</b> Каждый запрос соцблока продлевает
 * «последнее действие» записи (окно три минуты — {@link SocialRules#ONLINE_MINUTES});
 * писать его в базу с каждого пульса значило бы писать двадцать раз в минуту на игрока.
 * Фоновый тик раз в полминуты сбрасывает живые пульсы в {@code account.last_seen}
 * отдельным бином {@link SocialSeenStore}: {@code @Scheduled} и {@code @Transactional}
 * живут каждый за своим прокси Spring (грабли из правила проекта). Прочие записи ониксит по
 * базе — тем, кто был онлайн до рестарта сервера, когда памяти ещё не было.
 * <p>
 * <b>Вкладки списка.</b> «Все» — онлайн-народ плюс все друзья: друзья сверху
 * независимо от онлайна (онлайн-друзья раньше офлайн-друзьев), прочие офлайн сюда не
 * входят — иначе «все» значило бы всю базу записей. «Друзья» — только друзья.
 * «Игроки онлайн» — все онлайн, друзья — сверху, но только пока сами онлайн.
 */
@Service
public class SocialService {

    /** Живой пульс: accountId → последнее действие. Перезапуск сервера его теряет, и это
     * безвредно: у всех «был онлайн» остаётся от тика до рестарта, а первое действие возвращает онлайн. */
    private final Map<UUID, OffsetDateTime> pulse = new ConcurrentHashMap<>();

    private final AccountRepository accounts;
    private final FriendRepository friends;
    private final ChatMuteRepository mutes;
    private final ChatMessageRepository messages;
    private final com.sddnw.server.repository.history.DirectMessageRepository directs;
    private final SocialSeenStore seen;

    public SocialService(AccountRepository accounts, FriendRepository friends,
                         ChatMuteRepository mutes, ChatMessageRepository messages,
                         com.sddnw.server.repository.history.DirectMessageRepository directs,
                         SocialSeenStore seen) {
        this.accounts = accounts;
        this.friends = friends;
        this.mutes = mutes;
        this.messages = messages;
        this.directs = directs;
        this.seen = seen;
    }

    /** Действие записи в меню: сам запрос соцблока — «открывший страницу и совершающий
     *  действия» из слов хозяина проекта, и его достаточно, чтобы держаться в окне. */
    public void act(UUID accountId) {
        pulse.put(accountId, OffsetDateTime.now());
    }

    /**
     * Вкладка «FRIENDS» — только друзья; «ONLINE» — все онлайн; всякая иная — «ALL»,
     * все записи базы: заходил хоть раз — уже виден (24.12.2026, жалоба хозяина на
     * невидимого Волка: офлайн-не-друг прежде не попадал ни в одну вкладку).
     * Ошибочный код вкладки не роняет экран: клиент шлёт свои константы.
     */
    @org.springframework.transaction.annotation.Transactional(value = "historyTransactionManager", readOnly = true)
    public SocialStateDto state(UUID accountId, String tab, Long after) {
        OffsetDateTime now = OffsetDateTime.now();
        Set<UUID> friendIds = new HashSet<>(friends.findAllByOwnerId(accountId).stream()
                .map(FriendEntity::getFriendId).toList());
        Set<UUID> mutedIds = new HashSet<>(mutes.findAllByOwnerId(accountId).stream()
                .map(ChatMuteEntity::getMutedId).toList());

        // Онлайн — из памяти и из базы: память знает тех, кто за этим сервером; база —
        // тех, чей пульс был сброшен тиком (и тех, кто был до рестарта).
        Map<UUID, AccountEntity> byId = new HashMap<>();
        Set<UUID> onlineIds = new HashSet<>();
        pulse.forEach((id, last) -> {
            if (SocialRules.online(last, now)) {
                onlineIds.add(id);
            }
        });
        for (AccountEntity account : accounts.findAllByLastSeenAfter(now.minusMinutes(SocialRules.ONLINE_MINUTES))) {
            byId.put(account.getId(), account);
            onlineIds.add(account.getId());
        }

        // Кого показать: вкладкой. «ALL» — все записи: хозяин ждёт в списке и офлайн
        // (его слова: «друзья сверху независимо от статуса онлайн или офлайн»), у не
        // заходившего давность покажется «ещё не заходил(а)». «FRIENDS» — друзья;
        // «ONLINE» — только онлайн (друзья-онлайн подняты сортировкой ниже).
        Set<UUID> shown;
        if ("FRIENDS".equals(tab)) {
            shown = new HashSet<>(friendIds);
        } else if ("ONLINE".equals(tab)) {
            shown = new HashSet<>(onlineIds);
        } else {
            shown = accounts.findAll().stream().map(AccountEntity::getId)
                    .collect(java.util.stream.Collectors.toCollection(HashSet::new));
        }
        shown.remove(accountId);
        // Записи всех показанных — одной выборкой: онлайн из памяти мог ещё не попасть в
        // базовый запрос свежих (тик сбрасывает пульс раз в полминуты).
        byId.putAll(accounts.findAllById(shown).stream()
                .collect(java.util.stream.Collectors.toMap(AccountEntity::getId, one -> one)));

        List<SocialStateDto.SocialPlayerDto> players = new ArrayList<>();
        for (UUID id : shown) {
            AccountEntity account = byId.get(id);
            if (account == null) {
                continue; // запись удалили между выборками — строка исчезнет, экран не сломается
            }
            OffsetDateTime last = lastSeen(account, pulse.get(id));
            players.add(new SocialStateDto.SocialPlayerDto(id, account.getName(),
                    account.getRole().name(), SocialRules.online(last, now), last,
                    friendIds.contains(id), mutedIds.contains(id)));
        }
        // Друзья сверху; внутри — сперва онлайн, потом офлайн; и там и там — по свежести.
        players.sort(Comparator
                .comparing((SocialStateDto.SocialPlayerDto row) -> !Boolean.TRUE.equals(row.friend()))
                .thenComparing(row -> !Boolean.TRUE.equals(row.online()))
                .thenComparing(row -> row.lastSeen() == null ? OffsetDateTime.MIN : row.lastSeen(),
                        Comparator.reverseOrder()));
        if (players.size() > SocialRules.LIST_LIMIT) {
            players = new ArrayList<>(players.subList(0, SocialRules.LIST_LIMIT));
        }
        return new SocialStateDto(players, chatTail(accountId, after, friendIds, mutedIds));
    }

    /** Время последнего онлайна записи: живой пульс свеже того, что успел сбросить тик. */
    private OffsetDateTime lastSeen(AccountEntity account, OffsetDateTime live) {
        OffsetDateTime stored = account.getLastSeen();
        if (live != null && (stored == null || live.isAfter(stored))) {
            return live;
        }
        return stored;
    }

    /**
     * Лента чата: новые после {@code after}, новоприбывшему — хвост ленты. Реплики
     * замьюченных не отдаются вовсе — «не получать от него сообщений» из слов хозяина.
     */
    private List<SocialStateDto.SocialMessageDto> chatTail(UUID accountId, Long after,
                                                           Set<UUID> friendIds, Set<UUID> mutedIds) {
        List<ChatMessageEntity> rows = after == null || after <= 0
                ? new ArrayList<>(messages.findTop50ByOrderByIdDesc())
                : messages.findByIdGreaterThanOrderByIdAsc(after);
        if (after == null || after <= 0) {
            // Лента читается снизу вверх: хвост отдаётся по порядку, от старого к новому.
            java.util.Collections.reverse(rows);
        }
        List<SocialStateDto.SocialMessageDto> chat = new ArrayList<>();
        for (ChatMessageEntity row : rows) {
            if (mutedIds.contains(row.getAccountId())) {
                continue;
            }
            chat.add(new SocialStateDto.SocialMessageDto(row.getId(), row.getAccountId(),
                    row.getAuthorName(), row.getAuthorRole(), row.getText(), row.getCreatedAt(),
                    friendIds.contains(row.getAccountId())));
        }
        return chat;
    }

    /** Реплика в чат: длина и интервал — {@link SocialRules}; имя автора — снапшотом. */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public SocialStateDto.SocialMessageDto send(AccountEntity account, String text) {
        act(account.getId());
        String trimmed = checkedText(text);
        messages.findTop1ByAccountIdOrderByIdDesc(account.getId()).ifPresent(last -> {
            if (Duration.between(last.getCreatedAt(), OffsetDateTime.now())
                    .compareTo(Duration.ofSeconds(SocialRules.MESSAGE_INTERVAL_SECONDS)) < 0) {
                throw new ConflictException("chat.flood");
            }
        });
        ChatMessageEntity row = new ChatMessageEntity();
        row.setAccountId(account.getId());
        row.setAuthorName(account.getName());
        row.setAuthorRole(account.getRole().name());
        row.setText(trimmed);
        row.setCreatedAt(OffsetDateTime.now());
        messages.save(row);
        return new SocialStateDto.SocialMessageDto(row.getId(), row.getAccountId(),
                row.getAuthorName(), row.getAuthorRole(), row.getText(), row.getCreatedAt(), false);
    }

    /**
     * Личная реплика игроку (22.12.2026, требование хозяина): правый щелчок по строке
     * списка открывает переписку — реплика адресована одному. Правила текста — общие с
     * чатом: длина до {@link SocialRules#MESSAGE_MAX}, интервал против потока.
     */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public com.sddnw.server.dto.DirectMessageDto direct(AccountEntity account, UUID peerId, String text) {
        act(account.getId());
        if (account.getId().equals(peerId)) {
            throw new ConflictException("social.self");
        }
        accounts.findById(peerId)
                .orElseThrow(() -> new com.sddnw.server.web.error.NotFoundException("social.unknown"));
        String trimmed = checkedText(text);
        directs.findTop1ByFromIdOrderByIdDesc(account.getId()).ifPresent(last -> {
            if (Duration.between(last.getCreatedAt(), OffsetDateTime.now())
                    .compareTo(Duration.ofSeconds(SocialRules.MESSAGE_INTERVAL_SECONDS)) < 0) {
                throw new ConflictException("chat.flood");
            }
        });
        com.sddnw.server.domain.entity.history.DirectMessageEntity row =
                new com.sddnw.server.domain.entity.history.DirectMessageEntity();
        row.setFromId(account.getId());
        row.setToId(peerId);
        row.setAuthorName(account.getName());
        row.setAuthorRole(account.getRole().name());
        row.setText(trimmed);
        row.setCreatedAt(OffsetDateTime.now());
        directs.save(row);
        return new com.sddnw.server.dto.DirectMessageDto(row.getId(), row.getFromId(),
                row.getAuthorName(), row.getAuthorRole(), row.getText(), row.getCreatedAt());
    }

    /**
     * Переписка двоих (22.12.2026): новоприбывшему — хвост истории, дальше — новые после
     * названного идентификатора. Реплики замьюченного собеседника не приходят вовсе —
     * мьют из слов хозяина («не получать от него сообщений») охватывает и личку; свои
     * реплики видны по-прежнему: молчание не должно прятать от человека его же слова.
     */
    @org.springframework.transaction.annotation.Transactional(value = "historyTransactionManager", readOnly = true)
    public List<com.sddnw.server.dto.DirectMessageDto> directHistory(UUID accountId, UUID peerId, Long after) {
        boolean peerMuted = mutes.findByOwnerIdAndMutedId(accountId, peerId).isPresent();
        List<com.sddnw.server.domain.entity.history.DirectMessageEntity> rows;
        if (after == null || after <= 0) {
            rows = new ArrayList<>(directs.conversation(accountId, peerId,
                    org.springframework.data.domain.PageRequest.of(0, SocialRules.DM_HISTORY)));
            java.util.Collections.reverse(rows); // лента читается снизу вверх — история по порядку
        } else {
            rows = directs.conversationAfter(accountId, peerId, after);
        }
        List<com.sddnw.server.dto.DirectMessageDto> out = new ArrayList<>();
        for (com.sddnw.server.domain.entity.history.DirectMessageEntity row : rows) {
            if (peerMuted && row.getFromId().equals(peerId)) {
                continue;
            }
            out.add(new com.sddnw.server.dto.DirectMessageDto(row.getId(), row.getFromId(),
                    row.getAuthorName(), row.getAuthorRole(), row.getText(), row.getCreatedAt()));
        }
        return out;
    }

    /** Проверка реплики — одна на общий чат и личку: пустое и длинное не уходят. */
    private String checkedText(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty() || trimmed.length() > SocialRules.MESSAGE_MAX) {
            throw new ConflictException("chat.length", SocialRules.MESSAGE_MAX);
        }
        return trimmed;
    }

    /** Добавить в друзья: односторонняя подписка (см. сущность); себя в друзья не берут. */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public void befriend(AccountEntity account, UUID targetId) {
        act(account.getId());
        if (account.getId().equals(targetId)) {
            throw new ConflictException("social.self");
        }
        accounts.findById(targetId)
                .orElseThrow(() -> new com.sddnw.server.web.error.NotFoundException("social.unknown"));
        if (friends.findByOwnerIdAndFriendId(account.getId(), targetId).isEmpty()) {
            FriendEntity row = new FriendEntity();
            row.setOwnerId(account.getId());
            row.setFriendId(targetId);
            row.setCreatedAt(OffsetDateTime.now());
            friends.save(row);
        }
    }

    /** Убрать из друзей. */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public void unfriend(AccountEntity account, UUID targetId) {
        act(account.getId());
        friends.deleteByOwnerIdAndFriendId(account.getId(), targetId);
    }

    /** Замьютить: сообщения игрока перестают приходить; список он не покидает. */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public void mute(AccountEntity account, UUID targetId) {
        act(account.getId());
        if (account.getId().equals(targetId)) {
            throw new ConflictException("social.self");
        }
        accounts.findById(targetId)
                .orElseThrow(() -> new com.sddnw.server.web.error.NotFoundException("social.unknown"));
        if (mutes.findByOwnerIdAndMutedId(account.getId(), targetId).isEmpty()) {
            ChatMuteEntity row = new ChatMuteEntity();
            row.setOwnerId(account.getId());
            row.setMutedId(targetId);
            row.setCreatedAt(OffsetDateTime.now());
            mutes.save(row);
        }
    }

    /** Размьютить. */
    @org.springframework.transaction.annotation.Transactional("historyTransactionManager")
    public void unmute(AccountEntity account, UUID targetId) {
        act(account.getId());
        mutes.deleteByOwnerIdAndMutedId(account.getId(), targetId);
    }

    /**
     * Снимок живых пульсов — для тика: копия, чтобы запись в базу не мешала читателям,
     * обновляющим пульс.
     */
    Map<UUID, OffsetDateTime> pulseSnapshot() {
        return Map.copyOf(pulse);
    }

    /**
     * Сброс пульсов в базу раз в полминуты (22.12.2026): писать «последнее действие» с
     * каждого пульса значило бы писать двадцать раз в минуту на игрока. Тик без
     * транзакции зовёт транзакционный метод ЧУЖОГО бина — грабля {@code @Scheduled} +
     * {@code @Transactional} из правила проекта.
     */
    @org.springframework.scheduling.annotation.Scheduled(initialDelay = 30_000, fixedDelay = 30_000)
    public void persistPulse() {
        Map<UUID, OffsetDateTime> snapshot = pulseSnapshot();
        if (!snapshot.isEmpty()) {
            seen.writeSeen(snapshot);
        }
    }
}
