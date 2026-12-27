package com.sddnw.server.repository.history;

import com.sddnw.server.domain.entity.history.VisitorBrowserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/** Браузеры посетителей — backlog-promo, пункт 63. */
public interface VisitorBrowserRepository extends JpaRepository<VisitorBrowserEntity, String> {

    List<VisitorBrowserEntity> findAllByVisitorIn(Collection<String> visitors);

    void deleteByVisitorIn(Collection<String> visitors);

    /** Браузеры, не заходившие дольше срока (policy.html): 180 дней после последнего визита. */
    @Modifying
    @Query("DELETE FROM VisitorBrowserEntity b WHERE b.lastSeen < :before")
    int deleteSeenBefore(OffsetDateTime before);
}
