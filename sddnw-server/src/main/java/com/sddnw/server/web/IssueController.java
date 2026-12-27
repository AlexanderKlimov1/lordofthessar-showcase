package com.sddnw.server.web;

import com.sddnw.server.domain.entity.history.IssueAttachmentEntity;
import com.sddnw.server.dto.CreateIssueRequest;
import com.sddnw.server.dto.IssueDto;
import com.sddnw.server.dto.IssueFileRequest;
import com.sddnw.server.dto.UpdateIssueRequest;
import com.sddnw.server.service.IssueService;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Трекер задач и ошибок {@code /issues} — API страницы и окна «Задача» в игре (25.10.2026). */
@RestController
@RequestMapping("/api/issues")
public class IssueController {

    private final IssueService issues;

    public IssueController(IssueService issues) {
        this.issues = issues;
    }

    @GetMapping
    public List<IssueDto> list(@AccountToken String accountToken) {
        return issues.list(accountToken);
    }

    @GetMapping("/{issueId}")
    public IssueDto get(@PathVariable Long issueId, @AccountToken String accountToken) {
        return issues.get(accountToken, issueId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IssueDto create(@Valid @RequestBody CreateIssueRequest request, @AccountToken String accountToken) {
        return issues.create(accountToken, request);
    }

    /** Приоритет и статус — тем, кто разбирает задачи. */
    @PatchMapping("/{issueId}")
    public IssueDto update(@PathVariable Long issueId, @RequestBody UpdateIssueRequest request,
                           @AccountToken String accountToken) {
        return issues.update(accountToken, issueId, request);
    }

    @PostMapping("/{issueId}/files")
    public IssueDto attach(@PathVariable Long issueId, @Valid @RequestBody IssueFileRequest request,
                           @AccountToken String accountToken) {
        return issues.attach(accountToken, issueId, request);
    }

    /**
     * Байты файла. Вид — тот, что сервер узнал по байтам; угадывать его браузеру запрещено, и ответ в песочнице:
     * файл не исполнится как страница игры. Картинки и текст показываются на месте, прочее скачивается.
     */
    @GetMapping("/{issueId}/files/{fileId}")
    public ResponseEntity<byte[]> file(@PathVariable Long issueId, @PathVariable UUID fileId,
                                       @AccountToken String accountToken) {
        IssueAttachmentEntity file = issues.file(accountToken, issueId, fileId);
        boolean inline = file.getContentType().startsWith("image/") || file.getContentType().equals("text/plain");
        MediaType type = file.getContentType().equals("text/plain")
                ? new MediaType("text", "plain", StandardCharsets.UTF_8) : MediaType.parseMediaType(file.getContentType());
        return ResponseEntity.ok()
                .contentType(type)
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'; img-src 'self' data:")
                .header(HttpHeaders.CONTENT_DISPOSITION, (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(file.getFileName(), StandardCharsets.UTF_8).build().toString())
                .body(file.getData());
    }

    /** Удалить задачу — только роли администратора. */
    @DeleteMapping("/{issueId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long issueId, @AccountToken String accountToken) {
        issues.delete(accountToken, issueId);
    }
}
