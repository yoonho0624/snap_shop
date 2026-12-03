package com.yunho.shop.entity.event;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * Consumer 멱등성.
 * Persistable로 항상 INSERT 되게 해서, 이미 처리한 이벤트면
 * 중복 키 예외(DataIntegrityViolationException)가 나도록 한다.
 * (Persistable이 없으면 save()가 merge로 동작해 중복을 조용히 덮어써 버림)
 */
@Entity
@Table(name = "processed_event")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProcessedEvent implements Persistable<ProcessedEventId> {

    @EmbeddedId
    private ProcessedEventId processedEventId;

    @CreatedDate
    @Column(name = "processed_at", updatable = false)
    private LocalDateTime processedAt;

    /**
     * new로 만든 객체만 true. DB에서 읽었거나 저장이 끝나면 false로 바꾼다.
     * 항상 true로 두면 조회한 엔티티를 다시 save() 할 때도 INSERT가 나가 버린다.
     */
    @Transient
    private boolean isNew = true;

    public ProcessedEvent(String eventId, String consumerGroup) {
        this.processedEventId = new ProcessedEventId(eventId, consumerGroup);
    }

    @Override
    public ProcessedEventId getId() {
        return processedEventId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }
}
