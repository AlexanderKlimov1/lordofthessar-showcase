package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.IssueAttachmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Файлы задач трекера (миграция 165). */
public interface IssueAttachmentRepository extends JpaRepository<IssueAttachmentEntity, UUID> {

    /** Вложения задачи без байтов — для карточки задачи. */
    @Query("select new com.sddnw.server.dto.IssueFileDto(a.id, a.fileName, a.contentType, a.size)"
            + " from IssueAttachmentEntity a where a.issueId = ?1 order by a.createdAt")
    List<com.sddnw.server.dto.IssueFileDto> describe(Long issueId);

    long countByIssueId(Long issueId);

    /** Сколько файлов у каждой задачи — для списка. */
    @Query("select a.issueId, count(a) from IssueAttachmentEntity a where a.issueId in ?1 group by a.issueId")
    List<Object[]> countByIssues(Collection<Long> issueIds);

    void deleteByIssueIdIn(Collection<Long> issueIds);
}
