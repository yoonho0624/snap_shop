package com.yunho.shop.entity.ai;

import com.yunho.shop.entity.common.BaseCreatedTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/**
 * 이미지 해시별 태깅 결과 캐시.
 * 키를 직접 지정하는 엔티티라 Persistable로 "새 엔티티"임을 알려
 * save() 때 SELECT 후 merge 하지 않고 바로 INSERT 하게 한다.
 */
@Entity
@Table(name = "llm_tag_cache")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LlmTagCache extends BaseCreatedTimeEntity implements Persistable<LlmTagCacheId> {

    @EmbeddedId
    private LlmTagCacheId llmTagCacheId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_json", nullable = false)
    private String resultJson;

    @Column(name = "model_name", nullable = false, length = 50)
    private String modelName;

    /**
     * new로 만든 객체만 true. DB에서 읽었거나 저장이 끝나면 false로 바꾼다.
     * 캐시는 나중에 같은 키로 값을 갱신할 수 있어서, 조회한 엔티티는 merge로 동작해야 한다.
     */
    @Transient
    private boolean isNew = true;

    public LlmTagCache(String imageHash, String promptVersion, String resultJson, String modelName) {
        this.llmTagCacheId = new LlmTagCacheId(imageHash, promptVersion);
        this.resultJson = resultJson;
        this.modelName = modelName;
    }

    @Override
    public LlmTagCacheId getId() {
        return llmTagCacheId;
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
