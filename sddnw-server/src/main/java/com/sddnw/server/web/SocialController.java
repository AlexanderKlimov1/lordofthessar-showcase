package com.sddnw.server.web;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.dto.SocialStateDto;
import com.sddnw.server.service.AccountService;
import com.sddnw.server.service.SocialRules;
import com.sddnw.server.service.SocialService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Соцблок входной сцены (22.12.2026): список игроков, друзья, мьют и чат — до партии.
 * <p>
 * {@code GET /state} — единственный пульс: одним ответом список выбранной вкладки и
 * новые сообщения, чтобы меню не спрашивало два конца два раза в интервал. Сам запрос
 * и есть «действие» онлайн-окна (см. {@link SocialRules#ONLINE_MINUTES}).
 */
@RestController
@RequestMapping("/api/social")
public class SocialController {

    private final AccountService accounts;
    private final SocialService social;

    public SocialController(AccountService accounts, SocialService social) {
        this.accounts = accounts;
        this.social = social;
    }

    /** Состояние соцблока: список вкладки и новые сообщения чата — один пульс. */
    @GetMapping("/state")
    public SocialStateDto state(@com.sddnw.server.web.AccountToken String accountToken,
                                @RequestParam(defaultValue = "FRIENDS") String tab,
                                @RequestParam(required = false) Long after) {
        AccountEntity account = accounts.require(accountToken);
        social.act(account.getId());
        return social.state(account.getId(), tab, after);
    }

    /** Реплика в чат: имя автора — снапшотом (запись может быть удалена). */
    @PostMapping("/chat")
    public SocialStateDto.SocialMessageDto chat(@com.sddnw.server.web.AccountToken String accountToken,
                                                @RequestBody Map<String, String> body) {
        AccountEntity account = accounts.require(accountToken);
        return social.send(account, body.get("text"));
    }

    /** Добавить в друзья — односторонняя подписка, без подтверждения (см. сущность). */
    @PostMapping("/friends/{targetId}")
    public void befriend(@com.sddnw.server.web.AccountToken String accountToken,
                         @PathVariable UUID targetId) {
        AccountEntity account = accounts.require(accountToken);
        social.befriend(account, targetId);
    }

    /** Убрать из друзей. */
    @DeleteMapping("/friends/{targetId}")
    public void unfriend(@com.sddnw.server.web.AccountToken String accountToken,
                         @PathVariable UUID targetId) {
        AccountEntity account = accounts.require(accountToken);
        social.unfriend(account, targetId);
    }

    /** Замьютить: сообщения игрока перестают приходить. */
    @PostMapping("/mute/{targetId}")
    public void mute(@com.sddnw.server.web.AccountToken String accountToken,
                     @PathVariable UUID targetId) {
        AccountEntity account = accounts.require(accountToken);
        social.mute(account, targetId);
    }

    /** Размьютить. */
    @DeleteMapping("/mute/{targetId}")
    public void unmute(@com.sddnw.server.web.AccountToken String accountToken,
                       @PathVariable UUID targetId) {
        AccountEntity account = accounts.require(accountToken);
        social.unmute(account, targetId);
    }

    /**
     * Личная переписка двоих (22.12.2026): новоприбывшему — хвост истории, дальше —
     * новые после идентификатора. Мьют действует и здесь: реплики замьюченного
     * не приходят (см. {@code SocialService.directHistory}).
     */
    @GetMapping("/direct/{peerId}")
    public java.util.List<com.sddnw.server.dto.DirectMessageDto> directHistory(
            @com.sddnw.server.web.AccountToken String accountToken,
            @PathVariable UUID peerId,
            @RequestParam(required = false) Long after) {
        AccountEntity account = accounts.require(accountToken);
        social.act(account.getId());
        return social.directHistory(account.getId(), peerId, after);
    }

    /** Личная реплика игроку: правый щелчок по строке списка открывает переписку. */
    @PostMapping("/direct/{peerId}")
    public com.sddnw.server.dto.DirectMessageDto direct(
            @com.sddnw.server.web.AccountToken String accountToken,
            @PathVariable UUID peerId,
            @RequestBody java.util.Map<String, String> body) {
        AccountEntity account = accounts.require(accountToken);
        return social.direct(account, peerId, body.get("text"));
    }
}
