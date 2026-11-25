package com.biddingagency.domain.notice.repository;

import com.biddingagency.config.JpaConfig;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.entity.NoticeGenerationStatus;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.biddingagency.domain.opportunity.repository.OpportunityRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-DOC-601: 입찰 건이 쓰는 공고문은 분석이 끝난 공고문이고 공개 여부를 보지 않는다 (CR-210, BIZ-162) */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class NoticeBidNoticeRepositoryTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 25, 9, 0);

    @Autowired private OpportunityRepository opportunityRepository;
    @Autowired private NoticeRepository noticeRepository;

    private Opportunity opportunity(String noticeId) {
        return opportunityRepository.save(Opportunity.builder()
                .noticeId(noticeId).solicitationNumber("W1").title("title " + noticeId).type("Solicitation")
                .postedDate(AT).active(true).firstSeenAt(AT).lastModifiedAt(AT).build());
    }

    private Notice notice(Opportunity opp, NoticeGenerationStatus status, OpportunityVisibility visibility, LocalDateTime analyzedAt) {
        return noticeRepository.saveAndFlush(Notice.builder().opportunity(opp)
                .generationStatus(status).visibility(visibility).analyzedAt(analyzedAt).build());
    }

    @Test
    @DisplayName("IT-10-152 2,3 TC-DOC-601 입찰건공고문_숨겨도분석끝난것_찾고분석중은못찾음")
    void 숨겨도분석끝난것_찾고분석중은못찾음() {
        Opportunity hiddenOpp = opportunity("N-HIDDEN");
        Opportunity analyzingOpp = opportunity("N-ANALYZING");
        Notice hidden = notice(hiddenOpp, NoticeGenerationStatus.COMPLETED, OpportunityVisibility.HIDDEN, AT);
        notice(analyzingOpp, NoticeGenerationStatus.ANALYZING, OpportunityVisibility.VISIBLE, AT);

        assertThat(noticeRepository.findBidNotice(hiddenOpp.getId())).map(Notice::getId).contains(hidden.getId());
        assertThat(noticeRepository.findBidNotice(analyzingOpp.getId())).isEmpty();
        assertThat(noticeRepository.findFirstByOpportunityIdAndVisibilityOrderByAnalyzedAtDesc(
                hiddenOpp.getId(), OpportunityVisibility.VISIBLE)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-601 입찰건공고문_옛자료여럿_분석시각가장늦은것")
    void 옛자료여럿_분석시각가장늦은것() {
        Opportunity opp = opportunity("N-MANY");
        notice(opp, NoticeGenerationStatus.COMPLETED, OpportunityVisibility.VISIBLE, AT.minusDays(2));
        Notice latest = notice(opp, NoticeGenerationStatus.COMPLETED, OpportunityVisibility.HIDDEN, AT);
        notice(opp, NoticeGenerationStatus.FAILED, OpportunityVisibility.VISIBLE, AT.plusDays(1));

        assertThat(noticeRepository.findBidNotice(opp.getId())).map(Notice::getId).contains(latest.getId());
    }
}
