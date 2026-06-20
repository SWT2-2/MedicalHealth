package com.neusoft.cloudclinic.ai.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "ai_stream_fragment",
        uniqueConstraints = @UniqueConstraint(name = "uk_ai_stream_fragment_seq",
                columnNames = {"stream_session_id", "sequence_no"}),
        indexes = @Index(name = "idx_ai_stream_fragment_session", columnList = "stream_session_id"))
public class AiStreamFragment extends BaseEntity {

    @Column(name = "stream_session_id", nullable = false)
    private Long streamSessionId;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "final_chunk", nullable = false)
    private boolean finalChunk;

    @Column(name = "event_type", nullable = false, length = 32)
    private String eventType = "chunk";

    @Column(name = "checksum", length = 64)
    private String checksum;

    public Long getStreamSessionId() {
        return streamSessionId;
    }

    public void setStreamSessionId(Long streamSessionId) {
        this.streamSessionId = streamSessionId;
    }

    public Integer getSequenceNo() {
        return sequenceNo;
    }

    public void setSequenceNo(Integer sequenceNo) {
        this.sequenceNo = sequenceNo;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public boolean isFinalChunk() {
        return finalChunk;
    }

    public void setFinalChunk(boolean finalChunk) {
        this.finalChunk = finalChunk;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getChecksum() {
        return checksum;
    }

    public void setChecksum(String checksum) {
        this.checksum = checksum;
    }
}
