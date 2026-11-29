package com.biddingagency.domain.review.service;

import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.review.entity.ArbiterCriterion;
import com.biddingagency.domain.review.entity.JudgeVerdict;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewJudgment;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewJudge;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewIssueRepository;
import com.biddingagency.domain.review.repository.ProposalReviewJudgmentRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRunRepository;
import com.biddingagency.domain.review.service.ProposalReviewService.DocumentSections;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 심사위원과 판정관의 입력과 저장 (CR-212, BIZ-165).
 * 차수마다 맡을 판정할 지적은 저장하지 않고 앞 차수의 판정 줄에서 매번 다시 센다. 그래서 입력, 저장, 실행 순서가 같은 집합을 본다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProposalReviewJudgeService {

    static final int REASON_MAX = 4000;
    static final int ARBITER_REASON_MAX = 2000;
    static final int LAST_ROUND = 3;
    static final String NOT_RUNNING = "실행 중인 심사가 아닙니다. 저장하지 않았습니다";

    private final ProposalReviewRepository reviewRepository;
    private final ProposalReviewRunRepository runRepository;
    private final ProposalReviewIssueRepository issueRepository;
    private final ProposalReviewFindingRepository findingRepository;
    private final ProposalReviewJudgmentRepository judgmentRepository;
    private final ProposalReviewService reviewService;
    private final ProposalService proposalService;
    private final ComplianceService complianceService;
    private final Clock clock;

    /** 차수마다 맡는 판정할 지적. 차수 안의 순서는 판정할 지적 order_no 순이다 */
    record Rounds(List<ProposalReviewIssue> first, List<ProposalReviewIssue> debate,
                  List<ProposalReviewIssue> rejudge, List<ProposalReviewIssue> arbiter) {

        List<ProposalReviewIssue> of(ReviewRunRole role, int roundNo) {
            if (role == ReviewRunRole.ARBITER) {
                return arbiter;
            }
            if (!role.isJudge()) {
                return List.of();
            }
            return switch (roundNo) {
                case 1 -> first;
                case 2 -> debate;
                case 3 -> rejudge;
                default -> List.of();
            };
        }

        /** 토론에서 아무도 바꾸겠다고 하지 않은 지적. 다시 판정과 판정관 없이 판단 필요다 */
        List<ProposalReviewIssue> unchanged() {
            Set<UUID> again = ids(rejudge);
            return debate.stream().filter(i -> !again.contains(i.getId())).toList();
        }
    }

    /**
     * 1차는 두 검토관 일치 밖 전부, 토론은 1차 넷이 같지 않은 것, 다시 판정은 토론에서 누구라도 바꾸겠다고 한 것,
     * 판정관은 1차 가운데 토론에서 아무도 바꾸지 않은 것을 뺀 것이다. 넷 가운데 판정 없음이 하나라도 있으면 같지 않다.
     */
    static Rounds rounds(List<ProposalReviewIssue> issues, List<ProposalReviewJudgment> judgments) {
        Map<UUID, List<ProposalReviewJudgment>> byIssue = judgments.stream()
                .collect(Collectors.groupingBy(ProposalReviewJudgment::getIssueId));
        List<ProposalReviewIssue> first = issues.stream()
                .filter(ProposalReviewIssue::isJudged)
                .sorted(Comparator.comparingInt(ProposalReviewIssue::getOrderNo))
                .toList();
        List<ProposalReviewIssue> debate = first.stream()
                .filter(i -> !unanimous(round(byIssue.get(i.getId()), 1)))
                .toList();
        List<ProposalReviewIssue> rejudge = debate.stream()
                .filter(i -> round(byIssue.get(i.getId()), 2).stream().anyMatch(j -> Boolean.TRUE.equals(j.getWillChange())))
                .toList();
        Set<UUID> again = ids(rejudge);
        Set<UUID> debated = ids(debate);
        List<ProposalReviewIssue> arbiter = first.stream()
                .filter(i -> !debated.contains(i.getId()) || again.contains(i.getId()))
                .toList();
        return new Rounds(first, debate, rejudge, arbiter);
    }

    static boolean unanimous(List<ProposalReviewJudgment> firstRound) {
        if (firstRound.size() != ReviewJudge.values().length) {
            return false;
        }
        JudgeVerdict verdict = firstRound.get(0).getVerdict();
        return verdict != null && firstRound.stream().allMatch(j -> j.getVerdict() == verdict);
    }

    @Transactional(readOnly = true)
    public int assignedCount(UUID reviewId, ReviewRunRole role, int roundNo) {
        return rounds(reviewId).of(role, roundNo).size();
    }

    /** BIZ-165: 토론 뒤 아무도 바꾸겠다고 하지 않은 지적을 판단 필요로 닫는다 */
    @Transactional
    public int closeUnchanged(UUID reviewId) {
        List<ProposalReviewIssue> unchanged = rounds(reviewId).unchanged();
        closeAsNeedsDecision(reviewId, unchanged, ReviewVerdictSource.NO_CHANGE);
        return unchanged.size();
    }

    /** BIZ-165: 판정관이 맡았는데 판정하지 않은 지적은 판단 필요다 */
    @Transactional
    public int closeNotJudged(UUID reviewId) {
        List<ProposalReviewIssue> open = rounds(reviewId).arbiter().stream().filter(i -> i.getVerdict() == null).toList();
        closeAsNeedsDecision(reviewId, open, ReviewVerdictSource.NOT_JUDGED);
        return open.size();
    }

    /** get_judge_issues: 그 실행이 실행 중일 때만 준다. 읽기만 한다 */
    @Transactional(readOnly = true)
    public Map<String, Object> judgeIssues(UUID reviewId, ReviewRunRole role, int roundNo) {
        ProposalReviewRun run = runningRun(reviewId, role, roundNo)
                .orElseThrow(() -> new IllegalArgumentException("실행 중이 아닙니다: " + role.label(roundNo)));
        ProposalReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("리뷰 회차가 없습니다: " + reviewId));
        List<ProposalReviewIssue> all = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        List<ProposalReviewJudgment> judgments = judgments(all);
        List<ProposalReviewIssue> assigned = rounds(all, judgments).of(role, roundNo);
        int shownUpTo = role == ReviewRunRole.ARBITER ? LAST_ROUND : roundNo - 1;
        Map<UUID, List<ProposalReviewFinding>> findings = findingsByIssue(reviewId);
        Map<UUID, List<ProposalReviewJudgment>> judgmentsByIssue = judgments.stream()
                .filter(j -> j.getRoundNo() <= shownUpTo)
                .collect(Collectors.groupingBy(ProposalReviewJudgment::getIssueId));

        IssueReader reader = new IssueReader(reviewService.documents(review.getBidRequestId()));
        List<Map<String, Object>> issues = new ArrayList<>();
        for (ProposalReviewIssue issue : assigned) {
            List<ProposalReviewFinding> members = findings.getOrDefault(issue.getId(), List.of());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("issueId", issue.getId().toString());
            row.put("orderNo", issue.getOrderNo());
            row.put("kind", issue.getKind().name());
            row.put("findings", members.stream().map(ProposalReviewJudgeService::findingView).toList());
            row.put("blocks", reader.blocks(members));
            row.put("lines", reader.lines(members));
            if (shownUpTo > 0) {
                row.put("judgments", judgmentsByIssue.getOrDefault(issue.getId(), List.of()).stream()
                        .sorted(JUDGMENT_ORDER)
                        .map(ProposalReviewJudgeService::judgmentView)
                        .toList());
            }
            issues.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", reviewId.toString());
        result.put("judge", role == ReviewRunRole.ARBITER ? role.name() : role.judge().name());
        if (role.isJudge()) {
            result.put("roundNo", roundNo);
        }
        result.put("issues", issues);
        if (role == ReviewRunRole.ARBITER) {
            result.put("criteria", Arrays.stream(ArbiterCriterion.values())
                    .map(c -> Map.<String, Object>of("no", c.no(), "text", c.text()))
                    .toList());
        }
        log.info("[CR-212] 심사 입력: review={}, run={}, {}, issues={}", reviewId, run.getId(), run.label(), issues.size());
        return result;
    }

    /**
     * save_judgments: 그 심사위원 차수가 실행 중이 아니면 전부 거부한다. 같은 지적은 마지막 저장이 남는다.
     * 빈 목록이거나 하나라도 저장하면 그 실행이 저장한 것으로 남긴다.
     */
    @Transactional
    public Map<String, Object> saveJudgments(UUID reviewId, ReviewJudge judge, int roundNo, List<Map<String, Object>> list) {
        ReviewRunRole role = ReviewRunRole.of(judge);
        ProposalReviewRun run = runningRun(reviewId, role, roundNo).orElse(null);
        if (run == null) {
            return ReviewArgs.rejectAll(list.size(), NOT_RUNNING);
        }
        ProposalReview review = reviewRepository.findById(reviewId).orElseThrow();
        List<ProposalReviewIssue> all = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        List<ProposalReviewJudgment> judgments = judgments(all);
        Set<UUID> assigned = ids(rounds(all, judgments).of(role, roundNo));
        Map<UUID, ProposalReviewJudgment> mine = judgments.stream()
                .filter(j -> j.getJudge() == judge && j.getRoundNo() == roundNo)
                .collect(Collectors.toMap(ProposalReviewJudgment::getIssueId, Function.identity()));
        Map<UUID, JudgeVerdict> firstVerdicts = new HashMap<>();
        judgments.stream().filter(j -> j.getJudge() == judge && j.getRoundNo() == 1)
                .forEach(j -> firstVerdicts.put(j.getIssueId(), j.getVerdict()));
        ReviewPlaces places = places(review);

        List<Map<String, Object>> rejected = new ArrayList<>();
        int saved = 0;
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> raw = list.get(i);
            List<String> reasons = new ArrayList<>();
            UUID issueId = ReviewArgs.parseUuid(raw.get("issueId"));
            if (issueId == null || !assigned.contains(issueId)) {
                reasons.add("issueId 가 이 심사위원 차수가 맡은 판정할 지적이 아닙니다");
            }
            JudgeVerdict verdict = ReviewArgs.enumOf(JudgeVerdict.class, raw.get("verdict"));
            Boolean willChange = null;
            if (roundNo == 2) {
                if (ReviewArgs.text(raw.get("verdict")) != null) {
                    reasons.add("토론에는 verdict 를 쓰지 않습니다");
                }
                willChange = ReviewArgs.bool(raw.get("willChange"));
                if (willChange == null) {
                    reasons.add("willChange 가 true 나 false 가 아닙니다");
                }
            } else if (verdict == null) {
                reasons.add("verdict 가 VALID, NOT_VALID, UNSURE 가운데 하나가 아닙니다");
            }
            String reason = ReviewArgs.text(raw.get("reason"));
            ReviewArgs.checkText("reason", reason, REASON_MAX, true, reasons);
            List<Map<String, Object>> quotes = quotes(raw.get("quotes"), verdict, places, reasons);
            if (!reasons.isEmpty()) {
                rejected.add(ReviewArgs.rejection(i, reasons));
                continue;
            }
            JudgeVerdict stored = roundNo == 2 ? null : verdict;
            Boolean changed = roundNo == LAST_ROUND ? firstVerdicts.get(issueId) != stored : null;
            ProposalReviewJudgment judgment = mine.get(issueId);
            if (judgment == null) {
                judgment = judgmentRepository.save(ProposalReviewJudgment.builder()
                        .issueId(issueId)
                        .runId(run.getId())
                        .judge(judge)
                        .roundNo(roundNo)
                        .verdict(stored)
                        .reason(reason)
                        .quotesJson(quotes)
                        .willChange(willChange)
                        .changed(changed)
                        .build());
                mine.put(issueId, judgment);
            } else {
                judgment.rewrite(run.getId(), stored, reason, quotes, willChange, changed);
            }
            saved++;
        }
        if (list.isEmpty() || saved > 0) {
            run.recordSaved(now());
        }
        log.info("[CR-212] 심사 판정 저장: review={}, {}, saved={}, rejected={}", reviewId, run.label(), saved, rejected.size());
        return ReviewArgs.result(saved, rejected);
    }

    /** save_arbitration: 판정관이 실행 중이 아니면 전부 거부한다. 같은 지적은 마지막 저장이 남는다 */
    @Transactional
    public Map<String, Object> saveArbitration(UUID reviewId, List<Map<String, Object>> list) {
        ProposalReviewRun run = runningRun(reviewId, ReviewRunRole.ARBITER, 1).orElse(null);
        if (run == null) {
            return ReviewArgs.rejectAll(list.size(), NOT_RUNNING);
        }
        List<ProposalReviewIssue> all = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        Map<UUID, ProposalReviewIssue> assigned = rounds(all, judgments(all)).arbiter().stream()
                .collect(Collectors.toMap(ProposalReviewIssue::getId, Function.identity()));
        Map<UUID, List<ProposalReviewFinding>> findings = findingsByIssue(reviewId);

        List<Map<String, Object>> rejected = new ArrayList<>();
        int saved = 0;
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> raw = list.get(i);
            List<String> reasons = new ArrayList<>();
            UUID issueId = ReviewArgs.parseUuid(raw.get("issueId"));
            ProposalReviewIssue issue = issueId == null ? null : assigned.get(issueId);
            if (issue == null) {
                reasons.add("issueId 가 판정관이 맡은 판정할 지적이 아닙니다");
            }
            ReviewVerdict verdict = ReviewArgs.enumOf(ReviewVerdict.class, raw.get("verdict"));
            if (verdict == null) {
                reasons.add("verdict 가 VALID, NOT_VALID, NEEDS_DECISION 가운데 하나가 아닙니다");
            }
            List<Map<String, Object>> criteria = criteria(raw.get("criteria"), reasons);
            String reason = ReviewArgs.text(raw.get("reason"));
            ReviewArgs.checkText("reason", reason, ARBITER_REASON_MAX, true, reasons);
            ReviewFindingType type = null;
            Boolean critical = null;
            Set<UUID> selected = new LinkedHashSet<>();
            List<?> selectedRaw = raw.get("selectedFindingIds") instanceof List<?> l ? l : List.of();
            if (verdict == ReviewVerdict.NOT_VALID) {
                if (raw.get("type") != null) {
                    reasons.add("문제 아님에는 type 을 쓰지 않습니다");
                }
                if (raw.get("critical") != null) {
                    reasons.add("문제 아님에는 critical 을 쓰지 않습니다");
                }
                if (!selectedRaw.isEmpty()) {
                    reasons.add("문제 아님에는 selectedFindingIds 를 쓰지 않습니다");
                }
            } else if (verdict != null) {
                type = ReviewArgs.findingType(raw.get("type"));
                if (type == null) {
                    reasons.add(ReviewArgs.TYPE_REASON);
                }
                critical = ReviewArgs.bool(raw.get("critical"));
                if (critical == null) {
                    reasons.add(ReviewArgs.CRITICAL_REASON);
                }
                if (selectedRaw.isEmpty()) {
                    reasons.add("selectedFindingIds 가 없습니다");
                }
                Set<UUID> members = issue == null ? Set.of() : findings.getOrDefault(issue.getId(), List.of()).stream()
                        .map(ProposalReviewFinding::getId).collect(Collectors.toSet());
                for (int k = 0; k < selectedRaw.size(); k++) {
                    UUID findingId = ReviewArgs.parseUuid(selectedRaw.get(k));
                    if (findingId == null || !members.contains(findingId)) {
                        reasons.add("selectedFindingIds[" + k + "] 가 이 판정할 지적에 들어 있는 리뷰 지적이 아닙니다");
                    } else {
                        selected.add(findingId);
                    }
                }
            }
            if (!reasons.isEmpty()) {
                rejected.add(ReviewArgs.rejection(i, reasons));
                continue;
            }
            issue.arbitrate(verdict, type, critical, reason, criteria);
            findings.getOrDefault(issue.getId(), List.of()).forEach(f -> f.select(selected.contains(f.getId())));
            saved++;
        }
        if (list.isEmpty() || saved > 0) {
            run.recordSaved(now());
        }
        log.info("[CR-212] 판정 저장: review={}, saved={}, rejected={}", reviewId, saved, rejected.size());
        return ReviewArgs.result(saved, rejected);
    }

    private static final Comparator<ProposalReviewJudgment> JUDGMENT_ORDER = Comparator
            .comparingInt(ProposalReviewJudgment::getRoundNo)
            .thenComparingInt(j -> ReviewRunRole.JUDGES.indexOf(ReviewRunRole.of(j.getJudge())));

    /** 대표 유형은 가장 먼저 저장된 지적의 것이고 치명은 하나라도 치명이면 참이다(BIZ-165) */
    private void closeAsNeedsDecision(UUID reviewId, List<ProposalReviewIssue> issues, ReviewVerdictSource source) {
        if (issues.isEmpty()) {
            return;
        }
        Map<UUID, List<ProposalReviewFinding>> findings = findingsByIssue(reviewId);
        for (ProposalReviewIssue issue : issues) {
            List<ProposalReviewFinding> members = findings.getOrDefault(issue.getId(), List.of());
            ReviewFindingType type = members.isEmpty() ? null : members.get(0).getFindingType();
            boolean critical = members.stream().anyMatch(ProposalReviewFinding::isCritical);
            issue.needsDecision(source, type, critical);
        }
        log.info("[CR-212] 판단 필요로 닫음: review={}, source={}, issues={}", reviewId, source, issues.size());
    }

    private Rounds rounds(UUID reviewId) {
        List<ProposalReviewIssue> issues = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        return rounds(issues, judgments(issues));
    }

    private List<ProposalReviewJudgment> judgments(List<ProposalReviewIssue> issues) {
        return issues.isEmpty() ? List.of() : judgmentRepository.findByIssueIdIn(ids(issues));
    }

    /** 판정할 지적마다 들어 있는 리뷰 지적. order_no 순이다 */
    private Map<UUID, List<ProposalReviewFinding>> findingsByIssue(UUID reviewId) {
        Map<UUID, List<ProposalReviewFinding>> byIssue = new LinkedHashMap<>();
        for (ProposalReviewFinding f : findingRepository.findByReviewIdOrderByOrderNoAsc(reviewId)) {
            if (f.getIssueId() != null) {
                byIssue.computeIfAbsent(f.getIssueId(), k -> new ArrayList<>()).add(f);
            }
        }
        return byIssue;
    }

    private Optional<ProposalReviewRun> runningRun(UUID reviewId, ReviewRunRole role, int roundNo) {
        return runRepository.findByReviewIdAndRoleAndRoundNo(reviewId, role, roundNo).filter(ProposalReviewRun::isRunning);
    }

    private ReviewPlaces places(ProposalReview review) {
        Set<UUID> sectionIds = new HashSet<>();
        reviewService.documents(review.getBidRequestId()).forEach(d -> d.sections().forEach(s -> sectionIds.add(s.getId())));
        return new ReviewPlaces(proposalService, sectionIds);
    }

    /** 문제 맞음과 문제 아님은 근거 인용이 하나 이상이어야 한다. 모름과 토론은 없어도 되지만 쓴 인용은 같은 대조를 거친다 */
    private static List<Map<String, Object>> quotes(Object raw, JudgeVerdict verdict, ReviewPlaces places, List<String> reasons) {
        List<?> list = raw instanceof List<?> l ? l : List.of();
        if (list.isEmpty()) {
            if (verdict == JudgeVerdict.VALID || verdict == JudgeVerdict.NOT_VALID) {
                reasons.add("quotes 가 없습니다. 문제 맞음과 문제 아님은 근거 인용이 하나 이상이어야 합니다");
            }
            return List.of();
        }
        return places.check("quotes", list, reasons);
    }

    /** 기준 1 ~ 6 을 하나씩. 번호 순으로 저장한다 */
    private static List<Map<String, Object>> criteria(Object raw, List<String> reasons) {
        List<?> list = raw instanceof List<?> l ? l : List.of();
        Map<Integer, Map<String, Object>> byNo = new TreeMap<>();
        boolean duplicated = false;
        for (int k = 0; k < list.size(); k++) {
            Map<?, ?> c = list.get(k) instanceof Map<?, ?> m ? m : Map.of();
            Integer no = ReviewArgs.integer(c.get("no"));
            Boolean passed = ReviewArgs.bool(c.get("passed"));
            if (passed == null) {
                reasons.add("criteria[" + k + "] passed 가 true 나 false 가 아닙니다");
            }
            if (no == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("no", no);
            row.put("passed", passed);
            row.put("note", ReviewArgs.text(c.get("note")));
            duplicated |= byNo.put(no, row) != null;
        }
        Set<Integer> expected = Arrays.stream(ArbiterCriterion.values()).map(ArbiterCriterion::no)
                .collect(Collectors.toCollection(TreeSet::new));
        if (duplicated || list.size() != expected.size() || !byNo.keySet().equals(expected)) {
            reasons.add("criteria 가 기준 1 ~ 6 을 하나씩 갖지 않습니다");
        }
        return new ArrayList<>(byNo.values());
    }

    private static Map<String, Object> findingView(ProposalReviewFinding f) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("findingId", f.getId().toString());
        row.put("reviewer", f.getReviewer().name());
        row.put("type", f.getFindingType().name());
        row.put("critical", f.isCritical());
        row.put("locations", f.getLocationsJson());
        row.put("problem", f.getProblem());
        row.put("fixDirection", f.getFixDirection());
        row.put("basis", f.getBasis());
        return row;
    }

    private static Map<String, Object> judgmentView(ProposalReviewJudgment j) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("judge", j.getJudge().name());
        row.put("roundNo", j.getRoundNo());
        row.put("verdict", j.getVerdict() == null ? null : j.getVerdict().name());
        row.put("reason", j.getReason());
        row.put("quotes", j.getQuotesJson() == null ? List.of() : j.getQuotesJson());
        row.put("willChange", j.getWillChange());
        return row;
    }

    private static List<ProposalReviewJudgment> round(List<ProposalReviewJudgment> judgments, int roundNo) {
        return judgments == null ? List.of() : judgments.stream().filter(j -> j.getRoundNo() == roundNo).toList();
    }

    private static Set<UUID> ids(List<ProposalReviewIssue> issues) {
        return issues.stream().map(ProposalReviewIssue::getId).collect(Collectors.toSet());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 자리 블록 글과 자리 절이 맡은 요구 줄. 한 번의 입력 안에서 절마다 한 번만 읽는다 */
    private final class IssueReader {

        private final Map<UUID, DocumentSections> owners = new HashMap<>();
        private final Map<UUID, ProposalSection> sections = new HashMap<>();
        private final Map<UUID, List<Map<String, Object>>> requirements = new HashMap<>();
        private final ReviewPlaces places;

        IssueReader(List<DocumentSections> tree) {
            tree.forEach(d -> d.sections().forEach(s -> {
                owners.put(s.getId(), d);
                sections.put(s.getId(), s);
            }));
            places = new ReviewPlaces(proposalService, sections.keySet());
        }

        List<Map<String, Object>> blocks(List<ProposalReviewFinding> members) {
            Map<String, Map<String, Object>> out = new LinkedHashMap<>();
            for (ProposalReviewFinding f : members) {
                for (Map<String, Object> loc : f.getLocationsJson()) {
                    UUID sectionId = ReviewArgs.parseUuid(loc.get("sectionId"));
                    UUID blockId = ReviewArgs.parseUuid(loc.get("blockId"));
                    String key = sectionId + "/" + blockId;
                    if (sectionId == null || blockId == null || out.containsKey(key)) {
                        continue;
                    }
                    String text = places.text(sectionId, blockId);
                    if (text == null) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("sectionId", sectionId.toString());
                    row.put("blockId", blockId.toString());
                    row.put("text", text);
                    out.put(key, row);
                }
            }
            return new ArrayList<>(out.values());
        }

        List<Map<String, Object>> lines(List<ProposalReviewFinding> members) {
            Map<Object, Map<String, Object>> out = new LinkedHashMap<>();
            for (ProposalReviewFinding f : members) {
                for (UUID sectionId : f.sectionIds()) {
                    for (Map<String, Object> req : requirements(sectionId)) {
                        out.putIfAbsent(req.get("reqId"), req);
                    }
                }
            }
            return new ArrayList<>(out.values());
        }

        private List<Map<String, Object>> requirements(UUID sectionId) {
            ProposalSection section = sections.get(sectionId);
            if (section == null) {
                return List.of();
            }
            return requirements.computeIfAbsent(sectionId, id -> {
                List<Map<String, Object>> rows = new ArrayList<>();
                for (Map<String, Object> req : complianceService.sectionRequirements(owners.get(id).document().getId(), section)) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("reqId", req.get("reqId"));
                    row.put("text", req.get("text"));
                    rows.add(row);
                }
                return rows;
            });
        }
    }
}
