package com.biddingagency.domain.review.service;

import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewerSide;

import java.util.*;

/**
 * 두 검토관의 리뷰 지적을 판정할 지적으로 묶는다 (CR-212, BIZ-165).
 *
 * Claude 지적과 GPT 지적 사이에서 자리(절과 블록)가 하나라도 겹치면 잇고, 이어진 묶음 하나가 판정할 지적 하나다.
 * 같은 검토관의 지적끼리는 잇지 않는다. 한 검토관이 같은 곳을 두 번 짚은 것은 서로 다른 지적이기 때문이다.
 */
public final class ReviewMatcher {

    private ReviewMatcher() {
    }

    /** findings 는 order_no 가 가장 작은 지적이 앞이다 */
    public record Group(ReviewIssueKind kind, List<ProposalReviewFinding> findings) {

        public ProposalReviewFinding first() {
            return findings.get(0);
        }
    }

    /** 묶음은 들어 있는 가장 작은 order_no 순이다 */
    public static List<Group> match(List<ProposalReviewFinding> findings) {
        List<ProposalReviewFinding> sorted = new ArrayList<>(findings);
        sorted.sort(Comparator.comparingInt(ProposalReviewFinding::getOrderNo));
        int[] parent = new int[sorted.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        Map<String, List<Integer>> claudeAt = new HashMap<>();
        Map<String, List<Integer>> gptAt = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            ProposalReviewFinding f = sorted.get(i);
            Map<String, List<Integer>> side = f.getReviewer() == ReviewerSide.GPT ? gptAt : claudeAt;
            for (String place : places(f)) {
                side.computeIfAbsent(place, k -> new ArrayList<>()).add(i);
            }
        }
        claudeAt.forEach((place, claude) -> {
            for (int g : gptAt.getOrDefault(place, List.of())) {
                for (int c : claude) {
                    union(parent, c, g);
                }
            }
        });

        Map<Integer, List<ProposalReviewFinding>> byRoot = new LinkedHashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            byRoot.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(sorted.get(i));
        }
        List<Group> groups = new ArrayList<>();
        for (List<ProposalReviewFinding> members : byRoot.values()) {
            groups.add(new Group(kind(members), List.copyOf(members)));
        }
        return groups;
    }

    static ReviewIssueKind kind(List<ProposalReviewFinding> members) {
        if (members.size() == 1) {
            return ReviewIssueKind.ONE_SIDE;
        }
        long claude = members.stream().filter(f -> f.getReviewer() != ReviewerSide.GPT).count();
        long gpt = members.size() - claude;
        if (claude != 1 || gpt != 1) {
            return ReviewIssueKind.DIFFERENT;
        }
        ProposalReviewFinding a = members.get(0);
        ProposalReviewFinding b = members.get(1);
        if (a.getFindingType() != b.getFindingType()) {
            return ReviewIssueKind.DIFFERENT;
        }
        return a.isCritical() || b.isCritical() ? ReviewIssueKind.AGREED_CRITICAL : ReviewIssueKind.AGREED;
    }

    private static Set<String> places(ProposalReviewFinding f) {
        Set<String> places = new LinkedHashSet<>();
        for (Map<String, Object> loc : f.getLocationsJson()) {
            places.add(loc.get("sectionId") + "/" + loc.get("blockId"));
        }
        return places;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }
}
