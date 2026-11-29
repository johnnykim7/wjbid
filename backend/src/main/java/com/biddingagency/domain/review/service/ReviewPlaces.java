package com.biddingagency.domain.review.service;

import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.SectionBodyCheck;

import java.util.*;

/**
 * 자리(절, 블록, 인용) 대조 (BIZ-145). 리뷰 지적의 자리와 심사 판정의 근거 인용(CR-212)이 같은 대조를 거친다.
 * 절은 그 회차 입찰 건의 것만 받고, 인용은 그 블록 글에 공백 차이만 빼고 그대로 있어야 한다.
 * 한 번의 저장 안에서 절마다 블록 글을 한 번만 읽는다.
 */
final class ReviewPlaces {

    private final ProposalService proposalService;
    private final Set<UUID> sectionIds;
    private final Map<UUID, Map<UUID, String>> texts = new HashMap<>();

    ReviewPlaces(ProposalService proposalService, Collection<UUID> sectionIds) {
        this.proposalService = proposalService;
        this.sectionIds = new HashSet<>(sectionIds);
    }

    /** 통과한 자리만 [{sectionId, blockId, quote}] 로 돌려주고 걸린 자리의 사유는 reasons 에 더한다 */
    List<Map<String, Object>> check(String field, List<?> list, List<String> reasons) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Map<?, ?> loc = list.get(i) instanceof Map<?, ?> m ? m : Map.of();
            String at = field + "[" + i + "] ";
            UUID sectionId = ReviewArgs.parseUuid(loc.get("sectionId"));
            UUID blockId = ReviewArgs.parseUuid(loc.get("blockId"));
            String quote = ReviewArgs.text(loc.get("quote"));
            if (sectionId == null || !sectionIds.contains(sectionId)) {
                reasons.add(at + "sectionId 가 이 입찰 건의 절이 아닙니다");
                continue;
            }
            Map<UUID, String> blocks = blocks(sectionId);
            if (blockId == null || !blocks.containsKey(blockId)) {
                reasons.add(at + "blockId 가 그 절의 블록이 아닙니다");
                continue;
            }
            if (quote == null) {
                reasons.add(at + "quote 가 비었습니다");
                continue;
            }
            if (!normalize(blocks.get(blockId)).contains(normalize(quote))) {
                reasons.add(at + "quote 가 그 블록 글에 그대로 없습니다");
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sectionId", sectionId.toString());
            row.put("blockId", blockId.toString());
            row.put("quote", quote);
            out.add(row);
        }
        return out;
    }

    /** 그 블록의 글. 이 입찰 건의 절이 아니거나 블록이 없으면 null */
    String text(UUID sectionId, UUID blockId) {
        return sectionIds.contains(sectionId) ? blocks(sectionId).get(blockId) : null;
    }

    private Map<UUID, String> blocks(UUID sectionId) {
        return texts.computeIfAbsent(sectionId, id -> {
            Map<UUID, String> byBlock = new LinkedHashMap<>();
            proposalService.getBlocks(id).forEach(b -> byBlock.put(b.getId(), blockText(b)));
            return byBlock;
        });
    }

    static String blockText(ProposalBlock block) {
        return String.join("\n", SectionBodyCheck.lines(block.getContentJson()));
    }

    static String normalize(String s) {
        return s.replaceAll("[\\s\\u00A0]+", " ").trim();
    }
}
