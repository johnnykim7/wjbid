package com.biddingagency.domain.document.service;

import com.biddingagency.domain.bid.entity.ClientDocument;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.compliance.entity.FulfillmentType;
import com.biddingagency.domain.compliance.entity.RequirementFulfillmentMap;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.document.render.DocumentRenderModel.Attachment;
import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 공고가 제출하라고 한 고객 서류 (CR-210 8차, BIZ-137, BIZ-148).
 * 입찰 건의 필수 서류 칸(충족 방식 CLIENT_DOCUMENT)에 매핑된 서류다. 고객이 같은 파일을 두 번 올리면
 * 칸마다 다른 서류로 매핑되므로 내용의 SHA-256 으로 하나로 본다. 내용 값이 없는 서류는 서류 id 로 가린다.
 */
@Component
@RequiredArgsConstructor
public class RequiredClientDocuments {

    private final RequirementFulfillmentMapRepository fulfillmentMapRepository;
    private final ClientDocumentRepository clientDocumentRepository;

    /** 내용 하나에 한 건. pageCount 는 PDF 가 아니거나 세지 못했으면 null */
    public record Required(String contentKey, UUID clientDocumentId, String fileName, Integer pageCount) {
    }

    /** 파일 이름 차례. 최종 파일 검사가 걸린 자리를 이 차례로 남긴다 */
    public List<Required> of(UUID bidRequestId) {
        Map<String, Required> byKey = new LinkedHashMap<>();
        for (RequirementFulfillmentMap map : fulfillmentMapRepository.findByBidRequestId(bidRequestId)) {
            ClientDocument doc = map.getClientDocument();
            if (map.getFulfillmentType() != FulfillmentType.CLIENT_DOCUMENT || doc == null) {
                continue;
            }
            Required found = new Required(contentKey(doc), doc.getId(), doc.getFileName(), doc.getPageCount());
            byKey.merge(found.contentKey(), found, (a, b) -> a.pageCount() == null ? b : a);
        }
        return byKey.values().stream()
                .sorted(Comparator.comparing(Required::fileName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** 붙임이 가리키는 서류마다 내용 키. 찾지 못한 서류는 id 키다 */
    public Map<UUID, String> contentKeys(Collection<UUID> clientDocumentIds) {
        Map<UUID, String> keys = new HashMap<>();
        List<UUID> ids = clientDocumentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return keys;
        }
        for (ClientDocument doc : clientDocumentRepository.findAllById(ids)) {
            keys.put(doc.getId(), contentKey(doc));
        }
        ids.forEach(id -> keys.putIfAbsent(id, idKey(id)));
        return keys;
    }

    /**
     * PDF 는 맨 위 붙임만 원본 쪽을 잇고 표나 목록 안의 붙임은 한 줄 글이라(BIZ-137),
     * 파일에 붙었다고 보는 것도 맨 위 붙임뿐이다
     */
    public static List<Attachment> placedAttachments(List<Block> blocks) {
        return blocks.stream()
                .filter(Attachment.class::isInstance)
                .map(Attachment.class::cast)
                .filter(a -> a.documentId() != null)
                .toList();
    }

    static String contentKey(ClientDocument doc) {
        String sha = doc.getContentSha256();
        return sha == null || sha.isBlank() ? idKey(doc.getId()) : "sha:" + sha;
    }

    private static String idKey(UUID id) {
        return "id:" + id;
    }
}
