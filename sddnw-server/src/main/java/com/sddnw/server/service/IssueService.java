package com.sddnw.server.service;

import com.sddnw.server.domain.entity.history.AccountEntity;
import com.sddnw.server.domain.entity.history.IssueAttachmentEntity;
import com.sddnw.server.domain.entity.history.IssueEntity;
import com.sddnw.server.domain.enums.AccessTier;
import com.sddnw.server.domain.enums.AccountRole;
import com.sddnw.server.dto.CreateIssueRequest;
import com.sddnw.server.dto.IssueDto;
import com.sddnw.server.dto.IssueFileDto;
import com.sddnw.server.dto.IssueFileRequest;
import com.sddnw.server.dto.UpdateIssueRequest;
import com.sddnw.server.repository.history.AccountRepository;
import com.sddnw.server.repository.history.IssueAttachmentRepository;
import com.sddnw.server.repository.history.IssueRepository;
import com.sddnw.server.web.error.BadRequestException;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.ForbiddenException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Трекер задач и ошибок {@code /issues} — упрощённая Jira (25.10.2026, решение хозяина проекта).
 * <p>
 * <b>Кто что может.</b> Смотреть и заводить задачи — любой зарегистрированный (гость — нет: у задачи есть автор, и
 * отвечать ему некуда). Приоритет и статус выставляют те, кто разбирает задачи: отец-основатель, сооснователь,
 * альфа-тестер и администратор ({@link #triages}). Файлы прикладывает автор задачи и разбирающие. Удаляет задачу
 * только роль администратора — как и всё удаление (решение 25.10.2026, {@code AccountService.requireOwner}).
 * <p>
 * <b>Файлы</b> (ограничения — решение хозяина проекта 25.10.2026: «чтобы не прикладывали запускаемый вредоносный
 * код, большие файлы больше 2 МБ и больше 5 файлов»). Вид файла определяется по его байтам, а не по имени и не по
 * слову клиента, и принимается только то, что само ничего не исполняет: картинки PNG, JPEG, GIF и WebP (PNG, JPEG и
 * GIF ещё и раскрываются как картинка — обрывок или подделка с подходящим заголовком не пройдёт) и простой текст
 * UTF-8 без нулевых байтов (журналы, JSON). PDF не принимается: в нём бывает скрипт. Расширение имени ставится по
 * настоящему виду ({@link #storedName}): «setup.exe», «run.bat» или «page.html» лягут как «.txt» или «.png», и
 * скачавший не запустит их двойным щелчком. Отдаются файлы с запретом угадывания вида и песочницей CSP.
 */
@Service
public class IssueService {

    private static final Logger log = LoggerFactory.getLogger(IssueService.class);

    public static final Set<String> KINDS = Set.of("BUG", "TASK");
    /** Приоритеты по убыванию важности. */
    public static final List<String> PRIORITIES = List.of("BLOCKER", "HIGH", "MEDIUM", "LOW");
    public static final List<String> STATUSES = List.of("OPEN", "IN_PROGRESS", "DONE", "REJECTED");

    /** Файл не больше 2 МБ и не больше пяти на задачу: снимок экрана с запасом, а база не распухает. */
    public static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    /** Расширение имени по виду файла; у текста допустимы три — прочие заменяются на «.txt». */
    private static final Map<String, List<String>> EXTENSIONS = Map.of(
            "image/png", List.of("png"),
            "image/jpeg", List.of("jpg", "jpeg"),
            "image/gif", List.of("gif"),
            "image/webp", List.of("webp"),
            "text/plain", List.of("txt", "log", "json"));
    public static final int MAX_FILES = 5;

    /** Задач с записи за час — предел против скрипта, заваливающего базу. Человеку столько не нужно. */
    public static final int MAX_PER_HOUR = 20;

    private final IssueRepository issues;
    private final IssueAttachmentRepository files;
    private final AccountRepository accounts;
    private final AccountService accountService;

    public IssueService(IssueRepository issues, IssueAttachmentRepository files, AccountRepository accounts,
                        AccountService accountService) {
        this.issues = issues;
        this.files = files;
        this.accounts = accounts;
        this.accountService = accountService;
    }

    /** Разбирает ли задачи запись: администратор и ступени «всё, кроме админки». */
    public Boolean triages(AccountEntity account) {
        return account.getRole() == AccountRole.ADMIN || Boolean.TRUE.equals(accountService.tier(account).everything());
    }

    @Transactional(value = "historyTransactionManager", readOnly = true)
    public List<IssueDto> list(String accountToken) {
        AccountEntity viewer = accountService.requireRegistered(accountToken);
        List<IssueEntity> all = issues.findAllByOrderByIdDesc();
        Map<Long, Integer> counts = new HashMap<>();
        if (!all.isEmpty()) {
            for (Object[] row : files.countByIssues(all.stream().map(IssueEntity::getId).toList())) {
                counts.put((Long) row[0], ((Long) row[1]).intValue());
            }
        }
        Authors authors = authors(all);
        Boolean triage = triages(viewer);
        return all.stream()
                .map(issue -> dto(issue, authors, counts.getOrDefault(issue.getId(), 0), List.of(), viewer, triage, false))
                .toList();
    }

    @Transactional(value = "historyTransactionManager", readOnly = true)
    public IssueDto get(String accountToken, Long issueId) {
        AccountEntity viewer = accountService.requireRegistered(accountToken);
        return full(require(issueId), viewer);
    }

    @Transactional("historyTransactionManager")
    public IssueDto create(String accountToken, CreateIssueRequest request) {
        AccountEntity author = accountService.requireRegistered(accountToken);
        OffsetDateTime now = OffsetDateTime.now();
        if (issues.countByAuthorIdAndCreatedAtAfter(author.getId(), now.minusHours(1)) >= MAX_PER_HOUR) {
            throw new ConflictException("issue.tooMany", MAX_PER_HOUR);
        }
        String kind = request.kind().strip().toUpperCase();
        if (!KINDS.contains(kind)) {
            throw new BadRequestException("issue.kind", request.kind());
        }
        IssueEntity issue = new IssueEntity();
        issue.setKind(kind);
        issue.setTitle(request.title().strip());
        issue.setDescription(request.description().strip());
        issue.setExpected(blankToNull(request.expected()));
        issue.setActual(blankToNull(request.actual()));
        if (request.priority() != null && !request.priority().isBlank()) {
            requireTriage(author);
            issue.setPriority(priority(request.priority()));
        }
        issue.setStatus("OPEN");
        issue.setAuthorId(author.getId());
        issue.setGameId(request.gameId());
        issue.setTurn(request.turn());
        issue.setClientVersion(blankToNull(request.clientVersion()));
        issue.setCreatedAt(now);
        issue.setUpdatedAt(now);
        issues.save(issue);
        log.info("Задача #{} от {}: {} «{}»", issue.getId(), author.getLogin(), kind, issue.getTitle());
        return full(issue, author);
    }

    @Transactional("historyTransactionManager")
    public IssueDto update(String accountToken, Long issueId, UpdateIssueRequest request) {
        AccountEntity viewer = accountService.requireRegistered(accountToken);
        requireTriage(viewer);
        IssueEntity issue = require(issueId);
        if (request.priority() != null) {
            issue.setPriority(request.priority().isBlank() ? null : priority(request.priority()));
        }
        if (request.status() != null) {
            String status = request.status().strip().toUpperCase();
            if (!STATUSES.contains(status)) {
                throw new BadRequestException("issue.status", request.status());
            }
            issue.setStatus(status);
        }
        issue.setUpdatedAt(OffsetDateTime.now());
        issues.save(issue);
        log.info("Задача #{}: приоритет {}, статус {} ({})", issueId, issue.getPriority(), issue.getStatus(),
                viewer.getLogin());
        return full(issue, viewer);
    }

    @Transactional("historyTransactionManager")
    public IssueDto attach(String accountToken, Long issueId, IssueFileRequest request) {
        AccountEntity viewer = accountService.requireRegistered(accountToken);
        IssueEntity issue = require(issueId);
        if (!issue.getAuthorId().equals(viewer.getId()) && !Boolean.TRUE.equals(triages(viewer))) {
            throw new ForbiddenException("issue.attachNotYours");
        }
        if (files.countByIssueId(issueId) >= MAX_FILES) {
            throw new ConflictException("issue.tooManyFiles", MAX_FILES);
        }
        byte[] data;
        try {
            String encoded = request.data();
            int comma = encoded.indexOf(',');
            // Принимается и «data:image/png;base64,…» — так картинку отдаёт браузер.
            data = Base64.getDecoder().decode(encoded.startsWith("data:") && comma > 0 ? encoded.substring(comma + 1) : encoded);
        } catch (IllegalArgumentException broken) {
            throw new BadRequestException("issue.fileBroken");
        }
        if (data.length == 0) {
            throw new BadRequestException("issue.fileBroken");
        }
        if (data.length > MAX_FILE_BYTES) {
            throw new BadRequestException("issue.fileTooLarge", MAX_FILE_BYTES / (1024 * 1024));
        }
        String type = contentTypeOf(data);
        if (type == null || !Boolean.TRUE.equals(readable(type, data))) {
            throw new BadRequestException("issue.fileType");
        }
        IssueAttachmentEntity file = new IssueAttachmentEntity();
        file.setIssueId(issueId);
        file.setFileName(storedName(cleanName(request.fileName()), type));
        file.setContentType(type);
        file.setSize(data.length);
        file.setData(data);
        file.setAuthorId(viewer.getId());
        file.setCreatedAt(OffsetDateTime.now());
        files.save(file);
        issue.setUpdatedAt(OffsetDateTime.now());
        issues.save(issue);
        return full(issue, viewer);
    }

    /** Файл задачи с байтами — смотреть его может любой зарегистрированный. */
    @Transactional(value = "historyTransactionManager", readOnly = true)
    public IssueAttachmentEntity file(String accountToken, Long issueId, UUID fileId) {
        accountService.requireRegistered(accountToken);
        IssueAttachmentEntity file = files.findById(fileId)
                .filter(found -> found.getIssueId().equals(issueId))
                .orElseThrow(() -> new NotFoundException("issue.fileNotFound", fileId));
        file.getData();
        return file;
    }

    /** Удалить задачу с файлами — только роли администратора. */
    @Transactional("historyTransactionManager")
    public void delete(String accountToken, Long issueId) {
        AccountEntity owner = accountService.requireOwner(accountToken);
        IssueEntity issue = require(issueId);
        files.deleteByIssueIdIn(List.of(issueId));
        issues.delete(issue);
        log.info("Задача #{} удалена ({})", issueId, owner.getLogin());
    }

    /**
     * Вид файла по первым байтам; {@code null} — такой файл не принимается. Текстом считается только то, что
     * читается как UTF-8 и не содержит нулевых байтов.
     */
    static String contentTypeOf(byte[] data) {
        if (starts(data, 0x89, 'P', 'N', 'G')) {
            return "image/png";
        }
        if (starts(data, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (starts(data, 'G', 'I', 'F', '8')) {
            return "image/gif";
        }
        if (data.length >= 12 && starts(data, 'R', 'I', 'F', 'F') && data[8] == 'W' && data[9] == 'E'
                && data[10] == 'B' && data[11] == 'P') {
            return "image/webp";
        }
        for (byte one : data) {
            if (one == 0) {
                return null;
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data));
            return "text/plain";
        } catch (CharacterCodingException notText) {
            return null;
        }
    }

    private static boolean starts(byte[] data, int... prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((data[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Картинка раскрывается как картинка: PNG, JPEG и GIF читаются целиком (ImageIO), и файл с подходящими первыми
     * байтами, за которыми не картинка, не принимается. WebP стандартная библиотека не читает — у него проверяется
     * заголовок и длина блока RIFF. Текст уже проверен в {@link #contentTypeOf}.
     */
    static Boolean readable(String type, byte[] data) {
        if (type.equals("text/plain")) {
            return Boolean.TRUE;
        }
        if (type.equals("image/webp")) {
            long riff = (data[4] & 0xFFL) | (data[5] & 0xFFL) << 8 | (data[6] & 0xFFL) << 16 | (data[7] & 0xFFL) << 24;
            return riff + 8 == data.length || riff + 9 == data.length;
        }
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(data));
            return image != null && image.getWidth() > 0 && image.getHeight() > 0;
        } catch (java.io.IOException | RuntimeException broken) {
            return Boolean.FALSE;
        }
    }

    /**
     * Имя, под которым файл ляжет и скачается: расширение — по настоящему виду. Своё расширение остаётся, только
     * если оно этому виду и принадлежит; иначе оно заменяется («run.bat» → «run.txt», «x.exe» → «x.png»).
     */
    static String storedName(String name, String type) {
        List<String> allowed = EXTENSIONS.get(type);
        int dot = name.lastIndexOf('.');
        String extension = dot > 0 ? name.substring(dot + 1).toLowerCase() : "";
        if (allowed.contains(extension)) {
            return name;
        }
        String base = dot > 0 ? name.substring(0, dot) : name;
        return (base.isBlank() ? "file" : base) + "." + allowed.get(0);
    }

    /** Имя файла без пути и служебных знаков — оно уходит в заголовок ответа. */
    static String cleanName(String name) {
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>]", "").strip();
        return base.isEmpty() ? "file" : base.length() > 200 ? base.substring(base.length() - 200) : base;
    }

    private String priority(String raw) {
        String priority = raw.strip().toUpperCase();
        if (!PRIORITIES.contains(priority)) {
            throw new BadRequestException("issue.priority", raw);
        }
        return priority;
    }

    private void requireTriage(AccountEntity account) {
        if (!Boolean.TRUE.equals(triages(account))) {
            throw new ForbiddenException("issue.triageOnly");
        }
    }

    private IssueEntity require(Long issueId) {
        return issues.findById(issueId).orElseThrow(() -> new NotFoundException("issue.notFound", issueId));
    }

    private IssueDto full(IssueEntity issue, AccountEntity viewer) {
        List<IssueFileDto> attached = issue.getId() == null ? List.of() : files.describe(issue.getId());
        Boolean triage = triages(viewer);
        return dto(issue, authors(List.of(issue)), attached.size(), attached, viewer, triage, true);
    }

    private IssueDto dto(IssueEntity issue, Authors authors, Integer fileCount, List<IssueFileDto> attached,
                         AccountEntity viewer, Boolean triage, boolean withText) {
        AccountEntity author = authors.accounts().get(issue.getAuthorId());
        AccessTier tier = authors.tiers().get(issue.getAuthorId());
        return new IssueDto(issue.getId(), issue.getKind(), issue.getTitle(),
                withText ? issue.getDescription() : null,
                withText ? issue.getExpected() : null,
                withText ? issue.getActual() : null,
                issue.getPriority(), issue.getStatus(), issue.getAuthorId(),
                author == null ? null : author.getName(), tier == null ? null : tier.name(),
                issue.getGameId(), issue.getTurn(), issue.getClientVersion(), issue.getCreatedAt(),
                issue.getUpdatedAt(), fileCount, attached, triage,
                triage || issue.getAuthorId().equals(viewer.getId()));
    }

    /** Авторы и их ступени — одной выборкой на список. */
    private Authors authors(List<IssueEntity> list) {
        List<UUID> ids = list.stream().map(IssueEntity::getAuthorId).distinct().toList();
        Map<UUID, AccountEntity> byId = new HashMap<>();
        accounts.findAllById(ids).forEach(account -> byId.put(account.getId(), account));
        return new Authors(byId, accountService.tiersOf(ids));
    }

    private record Authors(Map<UUID, AccountEntity> accounts, Map<UUID, AccessTier> tiers) {
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
