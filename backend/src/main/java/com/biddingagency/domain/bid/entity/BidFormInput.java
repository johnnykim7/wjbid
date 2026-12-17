package com.biddingagency.domain.bid.entity;

import com.biddingagency.domain.proposal.entity.FormInputType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 정부 양식 칸 하나에 고객이 넣은 답 (CR-229, BIZ-177).
 * 양식 채움(form_fills_json)은 AI 가 절을 다시 쓰면 통째로 바뀌므로 따로 둔다.
 */
@Entity
@Table(name = "bid_form_inputs",
        uniqueConstraints = @UniqueConstraint(name = "uk_bid_form_inputs_field",
                columnNames = {"bid_request_id", "field_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class BidFormInput {

    @Id
    @UuidGenerator
    @Column(name = "id", columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    /** 공고 파일, 원문 쪽, 그 쪽에서 값이 들어갈 자리의 지문 */
    @Column(name = "field_key", nullable = false, columnDefinition = "CHAR(64)")
    private String fieldKey;

    @Column(name = "source_file", nullable = false, length = 500)
    private String sourceFile;

    @Column(name = "page_no", nullable = false)
    private int pageNo;

    @Column(name = "anchor", nullable = false, columnDefinition = "TEXT")
    private String anchor;

    @Enumerated(EnumType.STRING)
    @Column(name = "input_type", nullable = false, length = 20)
    private FormInputType inputType;

    @Column(name = "slot_count", nullable = false)
    private int slotCount;

    @Column(name = "left_blank", nullable = false)
    private boolean leftBlank;

    @Column(name = "choice_index")
    private Integer choiceIndex;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "values_json", columnDefinition = "JSON")
    private List<String> valuesJson;

    @Column(name = "updated_by", nullable = false)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** 같은 칸에 새 답을 넣는다. 칸의 종류나 수가 답한 뒤에 달라졌을 수 있어 함께 바꾼다 */
    public void change(BidFormInput next) {
        this.anchor = next.anchor;
        this.inputType = next.inputType;
        this.slotCount = next.slotCount;
        this.leftBlank = next.leftBlank;
        this.choiceIndex = next.choiceIndex;
        this.valuesJson = next.valuesJson;
        this.updatedBy = next.updatedBy;
        this.updatedAt = next.updatedAt;
    }
}
