package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.entity.history.FunnelStepEntity;
import com.sddnw.server.domain.entity.history.VisitorBrowserEntity;
import com.sddnw.server.dto.BlogStatsDto;
import com.sddnw.server.dto.FunnelStepDto;
import com.sddnw.server.dto.FunnelStepRequest;
import com.sddnw.server.dto.VisitorDto;
import com.sddnw.server.repository.history.FunnelStepRepository;
import com.sddnw.server.repository.history.VisitorBrowserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Воронка новичка — field-backlog, пункт 2 (P0): где именно уходят пришедшие.
 * <p>
 * Шаги шлёт клиент — он один знает, какой экран открыт, какой шаг обучения на виду и что
 * было в итогах хода, — а сервер их только складывает. Разбирает журнал
 * {@code tools/guest_funnel.py}: последняя строка посетителя и есть место ухода.
 * <p>
 * <b>Журнал не должен мешать игре.</b> Отказ здесь не нужен никому: сбой записи
 * проглатывается, а клиент шлёт шаги, не дожидаясь ответа. Повтор того же шага подряд
 * (перерисовка, обновление страницы) не пишется, а у одного посетителя строк не больше
 * {@link #STEPS_PER_VISITOR}: иначе цикл в чужом скрипте заваливал бы базу.
 */
@Service
public class FunnelService {

    private static final Logger log = LoggerFactory.getLogger(FunnelService.class);

    /** Больше шагов у одного браузера не бывает и за десяток партий. */
    static final long STEPS_PER_VISITOR = 5000;

    private final FunnelStepRepository steps;
    private final AccountService accountService;

    private final VisitorBrowserRepository browsers;

    public FunnelService(FunnelStepRepository steps, AccountService accountService, VisitorBrowserRepository browsers) {
        this.steps = steps;
        this.accountService = accountService;
        this.browsers = browsers;
    }

    /**
     * Записывает шаг и строку браузера посетителя — строка нужна разделу «Visitors», чтобы отличать людей от ботов
     * (backlog-promo, пункт 63). Строка одна на посетителя: её обновляет каждый шаг, а срок хранения считается от
     * последнего.
     *
     * @param accountToken пропуск записи, если человек вошёл; чужой или протухший пропуск
     *                     шагу не мешает — он пишется без записи
     * @param userAgent заголовок {@code User-Agent} запроса; пусто — так ходят простые роботы, это тоже признак
     */
    @Transactional("historyTransactionManager")
    public void record(FunnelStepRequest request, String accountToken, String userAgent) {
        rememberBrowser(request.visitor(), userAgent);
        AccountEntity account = accountOf(accountToken);
        FunnelStepEntity last = steps.findFirstByVisitorOrderByCreatedAtDesc(request.visitor()).orElse(null);
        if (last != null && last.getStep().equals(request.step())
                && Objects.equals(last.getGameId(), request.gameId())
                && Objects.equals(last.getTurn(), request.turn())
                && Objects.equals(last.getDetail(), request.detail())) {
            return;
        }
        if (steps.countByVisitor(request.visitor()) >= STEPS_PER_VISITOR) {
            return;
        }
        FunnelStepEntity step = new FunnelStepEntity();
        step.setVisitor(request.visitor());
        step.setAccountId(account == null ? null : account.getId());
        step.setRole(account == null ? null : account.getRole().name());
        step.setStep(request.step());
        step.setGameId(request.gameId());
        step.setTurn(request.turn());
        step.setDetail(request.detail());
        step.setCreatedAt(OffsetDateTime.now());
        steps.save(step);
    }

    /** Шаги за последние дни — для разбора; только администратору. */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public List<FunnelStepDto> steps(String accountToken, Integer days) {
        accountService.requireAdmin(accountToken);
        int span = days == null ? 30 : Math.max(1, Math.min(days, 365));
        return steps.findAllByCreatedAtAfterOrderByCreatedAtAsc(OffsetDateTime.now().minusDays(span)).stream()
                .map(step -> new FunnelStepDto(step.getVisitor(), step.getAccountId(), step.getRole(),
                        step.getStep(), step.getGameId(), step.getTurn(), step.getDetail(), step.getCreatedAt()))
                .toList();
    }

    /**
     * Сводка посетителей блога за последние дни — раздел «Visitors»; только администратору.
     *
     * @param filter {@code all} — все; {@code nobots} — без ботов; {@code humans} — только люди (backlog-promo, пункт 63)
     */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public BlogStatsDto blogStats(String accountToken, Integer days, String filter) {
        accountService.requireAdmin(accountToken);
        int span = span(days);
        List<FunnelStepEntity> window = steps.findAllByCreatedAtAfterOrderByCreatedAtAsc(OffsetDateTime.now().minusDays(span));
        List<VisitorDto> visitors = visitors(window);
        Set<String> readers = new HashSet<>();
        window.stream().filter(step -> "blog.view".equals(step.getStep())).forEach(step -> readers.add(step.getVisitor()));
        Map<String, Integer> counts = new TreeMap<>();
        Set<String> drop = new HashSet<>();
        for (VisitorDto visitor : visitors) {
            if (readers.contains(visitor.visitor())) {
                counts.merge(visitor.verdict(), 1, Integer::sum);
            }
            if ("nobots".equals(filter) && VisitorRules.BOT.equals(visitor.verdict())
                    || "humans".equals(filter) && !VisitorRules.HUMAN.equals(visitor.verdict())) {
                drop.add(visitor.visitor());
            }
        }
        List<BlogStatsDto.Share> verdicts = counts.entrySet().stream()
                .map(entry -> new BlogStatsDto.Share(entry.getKey(), entry.getValue())).toList();
        List<BlogStats.Step> blogSteps = window.stream()
                .map(step -> new BlogStats.Step(step.getVisitor(), step.getRole(), step.getStep(), step.getDetail(),
                        step.getCreatedAt()))
                .toList();
        return BlogStats.summarize(blogSteps, span, drop, verdicts);
    }

    /**
     * Посетители за последние дни поимённо — путь каждого браузера, его строка и приговор «человек / бот / неясно»
     * (backlog-promo, пункт 63); только администратору.
     *
     * @param filter {@code all}, {@code nobots} или {@code humans} — как у сводки
     */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public List<VisitorDto> visitors(String accountToken, Integer days, String filter) {
        accountService.requireAdmin(accountToken);
        List<VisitorDto> all = visitors(steps.findAllByCreatedAtAfterOrderByCreatedAtAsc(OffsetDateTime.now().minusDays(span(days))));
        return all.stream()
                .filter(visitor -> !"nobots".equals(filter) || !VisitorRules.BOT.equals(visitor.verdict()))
                .filter(visitor -> !"humans".equals(filter) || VisitorRules.HUMAN.equals(visitor.verdict()))
                .toList();
    }

    private List<VisitorDto> visitors(List<FunnelStepEntity> window) {
        Set<String> ids = new HashSet<>();
        window.forEach(step -> ids.add(step.getVisitor()));
        Map<String, String> agents = new HashMap<>();
        if (!ids.isEmpty()) {
            // Пустая строка, а не пропуск: запрос без строки браузера — признак робота, а нет записи вовсе — посетитель
            // пришёл до миграции 163, и о его браузере ничего не известно (VisitorRules.judge).
            browsers.findAllByVisitorIn(ids).forEach(browser ->
                    agents.put(browser.getVisitor(), browser.getUserAgent() == null ? "" : browser.getUserAgent()));
        }
        return VisitorRules.visitors(window.stream()
                .map(step -> new VisitorRules.Step(step.getVisitor(), step.getRole(), step.getStep(), step.getDetail(),
                        step.getTurn(), step.getCreatedAt()))
                .toList(), agents);
    }

    private static int span(Integer days) {
        return days == null ? 30 : Math.max(1, Math.min(days, 180));
    }

    /** Строка браузера посетителя: заводится первым шагом, обновляется последующими. */
    private void rememberBrowser(String visitor, String userAgent) {
        OffsetDateTime now = OffsetDateTime.now();
        String agent = userAgent == null || userAgent.isBlank() ? null
                : userAgent.length() > VisitorBrowserEntity.USER_AGENT_LENGTH
                ? userAgent.substring(0, VisitorBrowserEntity.USER_AGENT_LENGTH) : userAgent;
        VisitorBrowserEntity browser = browsers.findById(visitor).orElse(null);
        if (browser == null) {
            browser = new VisitorBrowserEntity();
            browser.setVisitor(visitor);
            browser.setFirstSeen(now);
        }
        browser.setUserAgent(agent);
        browser.setLastSeen(now);
        browsers.save(browser);
    }

    /** Запись по пропуску, если он есть и жив; иначе шаг пишется без записи. */
    private AccountEntity accountOf(String accountToken) {
        if (accountToken == null || accountToken.isBlank()) {
            return null;
        }
        try {
            return accountService.require(accountToken);
        } catch (RuntimeException cause) {
            log.debug("Шаг воронки с негодным пропуском пишется без записи: {}", cause.getMessage());
            return null;
        }
    }
}
