package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.IssueEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Задачи трекера {@code /issues} — свежие сверху (миграция 165). */
public interface IssueRepository extends JpaRepository<IssueEntity, Long> {

    List<IssueEntity> findAllByOrderByIdDesc();

    /** Сколько задач запись завела с этого мига — предел частоты. */
    long countByAuthorIdAndCreatedAtAfter(UUID authorId, OffsetDateTime since);

    List<IssueEntity> findAllByAuthorId(UUID authorId);
}
