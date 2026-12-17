package com.biddingagency.mcp.tool;

import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.VerificationTargetType;
import com.biddingagency.domain.proposal.entity.Verdict;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.CompanyFields;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.EvidenceAttachService;
import com.biddingagency.domain.proposal.service.FormFillService;
import com.biddingagency.domain.proposal.service.FormSourceService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;
import com.biddingagency.domain.proposal.service.ProposalService.ChapterInput;
import com.biddingagency.domain.proposal.service.ProposalService.SectionInput;
import com.biddingagency.domain.proposal.service.ClinNumberCheck;
import com.biddingagency.domain.proposal.service.SectionBodyCheck;
import com.biddingagency.domain.proposal.service.VerificationLogService;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.rfp.entity.IndustryType;
import com.biddingagency.domain.rfp.service.ReferenceSampleService;
import com.biddingagency.mcp.ToolResultPager;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * MCP 도구: 제안서 파이프라인 3단계 (CR-028).
 *
 * design / write-section 워크플로우가 자율주행하며 호출하는 도구 모음.
 * assemble 은 서버가 한다 (CR-169, ProposalAssembleService).
 *
 * - get_proposal_design_input : design WF — documentId 로 공고/factorTree/공고텍스트 조회
 * - save_proposal_structure   : design WF 콜백 — chapter/section 트리 통째 저장
 * - get_section_context       : write-section WF — sectionId 로 scope/요구사항/참조샘플 조회
 * - save_section_blocks       : write-section WF 콜백 — 해당 section block 교체 저장
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProposalMcpTool {

    private final BidRequestService bidRequestService;
    private final BidDocumentService bidDocumentService;
    private final NoticeRepository noticeRepository;
    private final ProposalService proposalService;
    private final ReferenceSampleService referenceSampleService;
    private final VerificationLogService verificationLogService;
    private final ComplianceService complianceService;
    private final DocumentCompositionService documentCompositionService;
    private final DocumentReadingService documentReadingService;
    private final com.biddingagency.domain.analysis.service.BidAnalysisService bidAnalysisService;
    private final com.biddingagency.domain.compliance.service.SubmissionCheckService submissionCheckService;
    private final com.biddingagency.domain.strategy.service.WinStrategyService winStrategyService;
    private final com.biddingagency.domain.planning.service.ProposalPlanningService planningService;
    private final FormSourceService formSourceService;
    private final FormFillService formFillService;
    private final EvidenceAttachService evidenceAttachService;
    private final SubmissionFormatService submissionFormatService;
    private final ObjectMapper objectMapper;

    // ─── 도구 정의 ────────────────────────────────────────────────────────

    public static final List<Map<String, Object>> TOOL_DEFINITIONS = List.of(
        Map.of(
            "name", "get_proposal_design_input",
            "description", "제안서 구조 설계(design)에 필요한 입력을 조회합니다. " +
                    "documentId 로 연결된 공고의 한글화 요약·요구서류·공고 본문(content)과, 정제 시 도출된 FACTOR/Subfactor 트리(factorTree)를 반환합니다. " +
                    "factorTree 가 있으면 그대로 chapter/section 으로 복사·검증하고, 없으면(null) 공고 본문(noticeContent/opportunityText)의 Section L/M 에서 FACTOR/Subfactor 를 직접 발췌하세요. " +
                    "CR-159: complianceMatrix(컴플라이언스 매트릭스 줄 [{reqId, level, text, verb, fulfillmentParty, factorId, factorTitle}])가 있으면 " +
                    "section 마다 답할 reqId 를 requirementRefs 로 정하세요. level=SHALL 이면서 fulfillmentParty=PLATFORM_GENERATED 인 줄은 빠짐없이 어느 section 엔가 걸어야 합니다. " +
                    "CR-169: clientDocuments(고객 서류 [{readingId, fileName, origin, category, fulfills, status, factCount, facts[{category, key, value, holder}]}])를 보고 " +
                    "CR-219: facts 의 holder(사실 주인)는 그 사실이 다른 회사 것일 때 그 회사 이름이고, 다른 회사 사실은 그 회사 보유로만 씁니다(BIZ-170). " +
                    "section 마다 쓸 근거 서류의 readingId 를 sourceReadingIds 로 정하세요. status=DONE 인 서류만 쓸 수 있습니다. " +
                    "CR-180: factorTree, complianceMatrix, priceItems 는 이 문서가 담을 평가 항목의 것만 옵니다. " +
                    "CR-210: fulfillmentParty=SYSTEM_FORM 인 정부 양식 줄은 정부 양식 문서만 맡아 formRequirements 로 받고, 평가받는 문서의 complianceMatrix 에는 오지 않습니다. " +
                    "factorTree.factors 에 없는 평가 항목은 다른 문서가 담으므로 공고 본문에서 찾아 chapter 로 더하지 마세요. " +
                    "CR-189: company(회원 회사 칸 {companyName, businessRegistrationNumber, address, uei, cageCode, contactPerson, phone, email})를 줍니다. " +
                    "documentType=GOVERNMENT_FORMS 이면 formRequirements(정부 양식 요구 [{reqId, title, text, translation, clause, sourceRef, sourceFile, page}])마다 chapter 하나, section 하나로 짜세요. " +
                    "CR-173: 정부 양식 section 은 requirementRefs 에 그 양식 요구의 reqId 를 걸고(reqId 가 없는 요구는 비움), " +
                    "공고 첨부에 그 양식 전문이 있으면 formSource {sourceFile(첨부 파일 이름), pageFrom, pageTo(양식 전문이 있는 쪽 범위, get_form_pages 로 읽어 확인)}를 적으세요. " +
                    "한 양식이 두 파일에 걸치면 section 을 파일마다 나누세요. 전문이 없는 양식은 formSource 를 적지 마세요. " +
                    "CR-172: instruction(관리자의 다시 기획 지시, 없으면 null)이 있으면 그 지시를 따라 다시 짜세요. " +
                    "평가받는 문서는 section 마다 outline(목차 전략표 줄)을 채우세요. " +
                    "CR-173 4회차: noticeFacts(공고 분석 사실 [{key, value, sourceFile, sourceQuote, page, confidence}])에서 이 문서가 담는 볼륨의 " +
                    "용지, 여백, 글꼴, 글자 크기, 줄 간격, 쪽수 제한, 표지 지시를 찾아 save_proposal_structure 의 submissionFormat 에 값과 근거 사실 key 를 적으세요.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "documentId", Map.of("type", "string", "description", "BidDocument UUID")
                ),
                "required", List.of("documentId")
            )
        ),
        Map.of(
            "name", "save_proposal_structure",
            "description", "design 단계 결과인 chapter/section 트리를 저장합니다 (기존 트리를 비우고 통째 재생성). " +
                    "공고가 박은 라벨·순서를 그대로 보존하세요(창작 금지). LOCKED section 이 하나라도 있으면 거부됩니다. " +
                    "CR-159: 공고에 컴플라이언스 매트릭스가 있으면 requirementRefs 는 그 reqId 만 받고, 없는 ID 가 하나라도 있으면 전체를 거부하며 그 ID 를 알려 줍니다. " +
                    "저장되면 unassignedReqIds(어느 section 에도 걸리지 않은 SHALL 이면서 PLATFORM_GENERATED 인 reqId)를 돌려줍니다. " +
                    "CR-180: 매트릭스에 있어도 이 문서의 complianceMatrix 에 없는 reqId(다른 문서의 평가 항목 줄, 정부 양식 문서가 맡는 정부 양식 줄)가 있으면 전체를 거부합니다. " +
                    "CR-169: sourceReadingIds 는 get_proposal_design_input 의 clientDocuments 가운데 status=DONE 인 readingId 만 받고, 아닌 id 가 있으면 전체를 거부하며 unknownReadingIds 로 알려 줍니다. " +
                    "저장되면 unusedReadingIds(어느 section 에도 걸리지 않은 읽음 서류)를 돌려줍니다. " +
                    "CR-172: unassignedReqIds 는 이 문서가 담당하는 매트릭스 줄 전부(level, fulfillmentParty 무관) 가운데 어느 section 에도 걸리지 않은 reqId 입니다. 모두 걸어 다시 저장하세요. " +
                    "outline.hotButtonIds 가 승인된 수주 전략에 없거나 outline.pages 가 1 이상 정수가 아니면 전체를 거부합니다. " +
                    "저장되면 unassignedHotButtonIds(어느 section 의 outline 에도 배정되지 않은 Hot Button id)를 돌려줍니다. 모두 배정해 다시 저장하세요. " +
                    "입찰 건의 지금 기획 회차가 기획 중이 아니면 거부합니다. " +
                    "CR-173: 정부 양식 문서의 requirementRefs 는 맡는 쪽이 SYSTEM_FORM 인 매트릭스 줄의 reqId 만 받고, 아닌 id 가 있으면 전체를 거부합니다. " +
                    "unassignedReqIds 는 어느 section 에도 걸리지 않은 정부 양식 요구 줄입니다. 모두 걸릴 때까지 section 을 더해 다시 저장하세요. " +
                    "정부 양식 section 의 formSource 는 서버가 그 파일의 쪽 글을 뽑아 양식 원문으로 저장하고, 뽑지 못한 section 은 양식 원문 없이 저장하며 " +
                    "formSourceErrors [{title, reason}] 로 알려 줍니다. 사유를 고쳐 다시 저장하세요. 다른 문서의 formSource 는 버립니다. " +
                    "CR-173 4회차: submissionFormat 은 이 문서의 문서 서식입니다. 값마다 sources 에 근거 공고 사실 key(get_proposal_design_input 의 noticeFacts)를 적고, " +
                    "공고에 지시가 없는 값은 비워 두세요(서버가 기본값을 씁니다). 서버는 허용 범위 밖이거나 근거 사실이 없거나 그 사실 글에 값이 없는 값만 버리고 " +
                    "formatErrors [{field, value, reason}] 로 알려 줍니다(OUT_OF_RANGE, NOT_ALLOWED, NO_SOURCE, UNKNOWN_FACT, NOT_IN_FACT, NO_PAGE_LIMIT). " +
                    "목차 저장은 거부하지 않습니다. 버린 값의 근거를 고쳐 다시 저장할 수 있습니다. 응답 submissionFormat 은 저장된 값입니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "documentId", Map.of("type", "string", "description", "BidDocument UUID"),
                    "chapters", Map.ofEntries(
                        Map.entry("type", "array"),
                        Map.entry("description", "FACTOR 단위 chapter 배열 (공고 순서 그대로)"),
                        Map.entry("items", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                "factorLabel", Map.of("type", "string", "description", "공고가 박은 라벨 그대로 (예: 'I', 'A', 'Factor 1')"),
                                "factorTitle", Map.of("type", "string", "description", "FACTOR 제목"),
                                "sourceSection", Map.of("type", "string", "description", "NOTICE_L | NOTICE_M | SECTION_K (기본 NOTICE_M)"),
                                "sections", Map.of("type", "array", "description",
                                    "Subfactor 단위 section 배열. Subfactor 강제 안 한 FACTOR 는 section 1개(subfactorLabel=null)로 통합. " +
                                    "각 항목: {subfactorLabel, title, scope(작성 지침), requirementRefs(대응 REQ ID 배열, complianceMatrix 의 reqId), " +
                                    "sourceReadingIds(근거 고객 서류 readingId 배열, clientDocuments 의 status=DONE), minWords(최소 단어 수), " +
                                    "outline(CR-172 목차 전략표 줄, 평가받는 문서만 {evaluationItem(평가 항목과 배점, 배점이 없으면 상대 중요도 원문 표현), " +
                                    "hotButtonIds(winStrategy.hotButtons 의 id 배열), proposalStrategy(적용 제안전략), deliveryStrategy(적용 수행전략), " +
                                    "topicDraft(주제문 초안 한 문장), pages(배분 페이지, 1 이상 정수)}), " +
                                    "formSource(CR-173 정부 양식 문서만 {sourceFile(공고 첨부 파일 이름), pageFrom, pageTo(1 이상 정수, 20쪽 이내)})}")
                            )
                        ))
                    ),
                    "submissionFormat", Map.of("type", "object", "description",
                        "CR-173 4회차 문서 서식(선택). {pageSize(LETTER, A4), marginsInch{top, bottom, left, right}(인치), " +
                        "bodyFont(TIMES_NEW_ROMAN, ARIAL, CALIBRI), bodyFontPt, tableFontMinPt(표 글자 최소 크기 pt), " +
                        "lineSpacing(1.0, 1.15, 1.5, 2.0), pageLimit(이 문서가 담는 볼륨의 쪽수 제한), " +
                        "pageLimitExcludes(쪽수에서 빼는 것: TITLE_PAGE 표지, TABLE_OF_CONTENTS 목차 쪽, DIVIDERS 간지, " +
                        "CLIENT_ATTACHMENTS 고객 서류 붙임 쪽), " +
                        "titlePageRequired(표지 요구), sources{칸 이름: 근거 공고 사실 key}}. " +
                        "그 문서가 담는 볼륨의 지시만 쓰고 지시가 없는 값은 비워 둡니다")
                ),
                "required", List.of("documentId", "chapters")
            )
        ),
        Map.of(
            "name", "get_section_context",
            "description", "한 section 의 본문 작성에 필요한 컨텍스트를 조회합니다. " +
                    "section 의 scope(작성 지침)·title·minWords·requirementRefs 와, 소속 공고유형(industryType)에 매칭되는 참조 샘플 파일 목록(referenceSamples)을 반환합니다. " +
                    "CR-159: requirements 에 대응 REQ ID 마다 원문(text), 번역, 요구 동사(verb), 구분(level), 평가항목을 줍니다. 요구 동사가 정하는 형태로 답하세요. " +
                    "referenceSamples 의 downloadUrl 을 parse_document(url=...)로 읽어 few-shot 으로 참조하되, 사실(회사명·실적·수치)은 복붙하지 마세요. " +
                    "CR-169: sourceDocuments(이 section 의 근거 고객 서류 [{readingId, fileName, category, facts[{category, key, value, page, anchor, confidence, readMode, holder}]}])가 있으면 " +
                    "회사명·실적·인력·면허·수치는 이 facts 에서만 가져오고, 쓴 사실의 readingId 와 page 를 block 의 sourceEvidence 에 남기세요. " +
                    "CR-189: documentType, noticeFacts(공고 분석 사실 [{key, value, sourceFile, anchor, page, confidence}]), " +
                    "priceItems(이 문서가 가격 항목을 받는 문서일 때만, 아니면 null), company(회원 회사 칸)를 줍니다. " +
                    "공고에 관한 수치, 장소, 기간, 가격 줄은 noticeFacts 와 priceItems 에서만 쓰고, 회사 칸은 company 와 sourceDocuments 에서만 쓰세요. " +
                    "CR-213: CLIN 번호는 priceItems.items 의 clin 만 쓰고, requirements 에 다른 번호가 있어도 쓰지 마세요. priceItems 가 null 이면 CLIN 번호를 쓰지 않고 과업 이름으로 씁니다. " +
                    "CR-210 4차: clientDocuments(이 입찰의 다른 읽은 고객 서류 [{readingId, fileName, category, facts[{category, key, value, page, holder}]}], 근거 서류는 빠짐)를 줍니다. " +
                    "CR-219: holder(사실 주인)가 있는 사실과 값이나 같은 서류의 다른 사실이 다른 회사 것으로 적은 사실은 다른 회사 사실입니다. 그 회사 이름을 주어로 그 회사가 가진 것으로만 쓰고, " +
                    "이 계약에 제공, 투입한다거나 고객 회사 보유, 과업 장비 충족은 conditionConfirmations 에 그 회사의 제공 약정이 있을 때만 확인 내용대로 씁니다(BIZ-170). " +
                    "섹션 기획이나 수주 전략이 고객 회사의 자원, 수치, 인력을 재료로 들었는데 sourceDocuments 에 없으면 clientDocuments 의 facts 에서 그 값을 그대로 씁니다. " +
                    "어디에도 없는 회사 사실은 쓰지 마세요. 증빙으로 붙이는 서류는 그대로 sourceDocuments 입니다. " +
                    "CR-172: outline(목차 전략표 줄)과 plan(섹션 기획서, 없으면 null)을 줍니다. requirements 줄마다 answerForm(NARRATIVE, EVIDENCE, FORM, PRICE, NOT_ANSWERED)을 붙입니다. " +
                    "plan 이 있으면 topic.sentence 를 첫 문단에 두고 topic.subHeadings 와 mockup 순서대로 쓰세요. " +
                    "answerForm 이 NARRATIVE 인 줄은 본문으로 답하고, EVIDENCE, FORM, PRICE 인 줄은 첨부 서류, 양식, 가격 문서를 가리키는 짧은 문장을 쓰며(가격은 단가와 금액을 쓰지 않음), NOT_ANSWERED 인 줄은 쓰지 마세요. " +
                    "CR-173: formSource(양식 원문 {sourceFile, pageFrom, pageTo, text}, 쪽 사이는 \\f, 없으면 null)가 있는 section 은 본문을 쓰지 말고 save_form_fills 로 채움만 저장하세요. " +
                    "CR-174: fixNotes(고칠 것, 없으면 null)가 있으면 먼저 그것을 고치세요. source REVIEW 는 리뷰 지적(items 마다 type, quotes(이 절에서 짚은 글), problem, fixDirection, basis), " +
                    "source VERIFY 는 앞 검증이 근거 밖이라고 본 문장(items 마다 sentence, reason)이고 reviewItems 가 있으면 그 리뷰 지적도 지키세요. " +
                    "고칠 방향이 근거 자료에 없는 사실을 요구하면 그 사실을 지어 쓰지 말고 [Client data required: ...] 자리표시로 두세요." +
                    ToolResultPager.CHUNK_DESCRIPTION,
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "sectionId", Map.of("type", "string", "description", "ProposalSection UUID"),
                    ToolResultPager.CHUNK, ToolResultPager.CHUNK_PROPERTY
                ),
                "required", List.of("sectionId")
            )
        ),
        Map.of(
            "name", "save_section_blocks",
            "description", "write-section 단계 결과인 한 section 의 block 목록을 저장합니다 (해당 section 의 기존 block 을 전량 교체). " +
                    "section 이 LOCKED 이면 거부됩니다. 저장 후 section 상태는 DRAFTED 로 전이됩니다. " +
                    "CR-173 2회차: 섹션 기획서(plan)의 checklist 에서 answerForm 이 EVIDENCE 이고 evidence 가 비지 않은 줄마다 blockType EVIDENCE 블록을 하나 쓰고 " +
                    "그 블록의 sourceEvidence 에는 {reqId} 만 적습니다. 붙일 서류와 쪽은 서버가 기획에서 옮겨 싣습니다(sourceEvidence.attachments). " +
                    "CR-173 3회차: 본문은 영문입니다. 블록 글에 괄호 밖 한글(한글 사실의 원문은 영문 뒤 괄호 안에만), REQ ID(REQ- 뒤 숫자), " +
                    "파일 이름(.pdf, .docx, .xlsx, .hwp, .jpg, .png, .zip 같은 확장자로 끝나는 낱말)이 있으면 블록 순번과 걸린 글을 사유로 줍니다. 근거는 sourceEvidence 에만 적습니다. " +
                    "어긋나면 저장하지 않고 status REJECTED 와 reasons 를 줍니다. 사유대로 고쳐 다시 저장하세요.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "sectionId", Map.of("type", "string", "description", "ProposalSection UUID"),
                    "blocks", Map.ofEntries(
                        Map.entry("type", "array"),
                        Map.entry("description", "block 배열 (작성 순서대로)"),
                        Map.entry("items", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                "blockType", Map.of("type", "string", "description", "PARAGRAPH | BULLET_LIST | TABLE | IMAGE | EVIDENCE (기본 PARAGRAPH)"),
                                "contentJson", Map.of("type", "object", "description", "TipTap node JSON"),
                                "sourceEvidence", Map.of("type", "object", "description", "근거 출처 (어떤 client doc/sample 에서 가져왔는지, optional)")
                            )
                        ))
                    )
                ),
                "required", List.of("sectionId", "blocks")
            )
        ),
        // ── CR-173 정부 양식 채움 ──
        Map.of(
            "name", "save_form_fills",
            "description", "정부 양식 section 의 양식 채움을 저장합니다 (CR-173). get_section_context 의 formSource 가 있는 section 만 받습니다. " +
                    "양식 원문의 글은 옮겨 쓰지 말고 채울 자리마다 채움 줄 하나를 보내세요. 서버가 양식 원문에 채움을 넣어 본문을 만들고 section 을 DRAFTED 로 둡니다. " +
                    "anchor 는 채울 자리 바로 앞의 양식 원문 글이고 양식 원문에 한 번만 나와야 합니다. " +
                    "kind=TEXT 는 anchor 다음 밑줄 빈칸에 value 를 쓰고(빈칸이 없으면 anchor 바로 뒤), kind=CHECK 는 선택하는 항목 앞에 [X] 를 둡니다(value 는 비움). " +
                    "source 는 COMPANY(get_section_context 의 company, sourceKey 는 칸 이름), FACT(sourceDocuments 의 사실, readingId 와 sourceKey 는 사실 key), " +
                    "NOTICE(noticeFacts 의 사실, sourceKey 는 사실 key), CLIENT(고객이 정할 칸, reason 에 이유) 가운데 하나입니다. " +
                    "서명, 서명 날짜, 서명자 이름과 직위는 언제나 CLIENT 입니다. 해당 여부를 선택하는 표명은 고객 서류나 공고 사실에 그 답이 적혀 있을 때만 CHECK 하고 아니면 CLIENT 입니다. " +
                    "CLIENT 줄은 고객이 화면에서 답하므로 줄마다 labelKo 에 무엇을 적거나 선택하는 칸인지 한글로 짧게 적으세요. " +
                    "선택 상자가 있는 줄은 줄마다 채움을 따로 두고 anchor 를 첫 상자 바로 앞의 글로 하세요. " +
                    "공고가 일부 자리만 채우라고 하면 그 자리만 채우세요. 영문 양식이라 value 와 reason 은 영문입니다. " +
                    "법인명과 주소는 고객 서류의 SAM.gov 등록 사실을 먼저 쓰고, 회원 회사 칸 값이 한글이면 CLIENT 로 두세요. " +
                    "anchor 가 없거나 두 번 나옴, 두 채움의 자리가 겹침, COMPANY, FACT, NOTICE 의 value 가 그 출처 값에 글자 그대로 없음, 서명 자리에 CLIENT 가 아닌 채움, " +
                    "CLIENT 에 reason 없음, 빈 목록, value 나 reason 에 한글 가운데 하나라도 걸리면 저장하지 않고 status=REJECTED 와 reasons 를 돌려줍니다. 사유를 고쳐 다시 보내세요. " +
                    "통과하면 status=SAVED, filled(채운 자리 수), clientRequired(고객이 정할 칸 수)를 돌려줍니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "sectionId", Map.of("type", "string", "description", "ProposalSection UUID"),
                    "fills", Map.ofEntries(
                        Map.entry("type", "array"),
                        Map.entry("description", "채움 줄 배열"),
                        Map.entry("items", Map.of(
                            "type", "object",
                            "properties", Map.of(
                                "anchor", Map.of("type", "string", "description", "채울 자리 바로 앞의 양식 원문 글"),
                                "kind", Map.of("type", "string", "description", "TEXT | CHECK"),
                                "value", Map.of("type", "string", "description", "쓸 값(영문). CHECK 와 CLIENT 는 비움"),
                                "source", Map.of("type", "string", "description", "COMPANY | FACT | NOTICE | CLIENT"),
                                "sourceKey", Map.of("type", "string", "description", "COMPANY 면 company 칸 이름, FACT 와 NOTICE 면 사실 key"),
                                "readingId", Map.of("type", "string", "description", "FACT 면 sourceDocuments 의 readingId"),
                                "reason", Map.of("type", "string", "description", "CLIENT 면 고객이 정해야 하는 이유(영문)"),
                                "labelKo", Map.of("type", "string", "description", "CLIENT 면 고객 화면에 보일 그 칸의 한글 이름(100자 이하)")
                            )
                        ))
                    )
                ),
                "required", List.of("sectionId", "fills")
            )
        ),
        Map.of(
            "name", "get_form_pages",
            "description", "문서의 공고 첨부 하나에서 요청한 쪽 범위의 글을 쪽마다 뽑아 줍니다 (CR-173, 읽기 전용). " +
                    "정부 양식 section 의 formSource 쪽 범위를 정할 때 씁니다. formRequirements 의 page 는 요구 문장이 있는 쪽이라 " +
                    "양식 전문의 자리와 다를 수 있으니, 그 쪽과 조항 번호가 나오는 쪽 앞뒤를 읽어 양식 제목이 시작하는 쪽과 양식이 끝나는 쪽을 찾으세요. " +
                    "sourceFile 은 formRequirements 의 sourceFile 그대로, pageFrom 과 pageTo 는 1 이상 정수이고 한 번에 20쪽 이내입니다. " +
                    "응답은 sourceFile, totalPages(파일 쪽수), pages [{page, text}] 이고, 파일이 공고 첨부에 없거나 쪽 범위가 틀리면 error 에 사유를 줍니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "documentId", Map.of("type", "string", "description", "BidDocument UUID"),
                    "sourceFile", Map.of("type", "string", "description", "공고 첨부 파일 이름(formRequirements 의 sourceFile)"),
                    "pageFrom", Map.of("type", "integer", "description", "시작 쪽(1 이상)"),
                    "pageTo", Map.of("type", "integer", "description", "끝 쪽(pageFrom 이상, 한 번에 20쪽 이내)")
                ),
                "required", List.of("documentId", "sourceFile", "pageFrom", "pageTo")
            )
        ),
        // ── CR-031 충실성 검증 ──
        Map.of(
            "name", "get_section_verify_input",
            "description", "한 section 의 충실성 검증에 필요한 입력을 조회합니다 (CR-031). " +
                    "section 의 scope·요구사항(requirementRefs)·현재 작성된 본문(blocks 의 text 평탄화)·" +
                    "공고 본문 텍스트(opportunityText)·참조 샘플 목록을 반환합니다. " +
                    "생성된 본문의 각 문장이 공고 본문/첨부에 근거하는지 검증하세요 — 근거 없는 문장은 환각입니다. " +
                    "CR-159: requirements 의 reqId 마다 본문이 그 요구에 답했는지 보고 save_verification_result 의 requirementChecks 로 보내세요. " +
                    "CR-169: sourceDocuments(get_section_context 와 같은 꼴)도 근거입니다. 고객 회사에 관한 사실이 sourceDocuments 의 facts 에 없으면 환각입니다. " +
                    "CR-210 4차: clientDocuments(get_section_context 와 같은 꼴, 이 입찰의 다른 읽은 고객 서류)도 회사 사실의 근거입니다. " +
                    "고객 회사에 관한 사실은 company, sourceDocuments, clientDocuments 모두에 없을 때만 환각입니다. " +
                    "CR-189: noticeFacts, priceItems, company(get_section_context 와 같은 꼴)도 근거입니다. 공고에 관한 문장이 noticeFacts 나 priceItems 에 있으면 환각이 아닙니다. " +
                    "CR-213: CLIN 번호의 근거는 priceItems.items 의 clin 뿐입니다. 거기에 없는 번호는 requirements 에 있어도 환각입니다. " +
                    "CR-172: requirements 줄마다 answerForm 을 붙입니다. NOT_ANSWERED 인 줄은 판정하지 말고, EVIDENCE, FORM, PRICE 인 줄은 가리키는 문장이 있으면 답함으로 판정하세요. " +
                    "CR-173 2회차: attachments([{reqId, fileName, pageFrom, pageTo, equivalenceReason, facts}])는 증빙 블록 뒤에 원본 그대로 붙는 고객 서류의 쪽과 그 쪽의 사실입니다. " +
                    "증빙 블록 글이 그 사실과 맞는지 보세요. equivalenceReason 이 있는 줄에서 원문이 요구한 서류를 갖췄다고 쓰면 환각입니다." +
                    ToolResultPager.CHUNK_DESCRIPTION,
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "sectionId", Map.of("type", "string", "description", "ProposalSection UUID"),
                    ToolResultPager.CHUNK, ToolResultPager.CHUNK_PROPERTY
                ),
                "required", List.of("sectionId")
            )
        ),
        Map.of(
            "name", "get_notice_verify_input",
            "description", "공고문 정제 결과의 충실성 검증에 필요한 입력을 조회합니다 (CR-031). " +
                    "noticeId 로 한글 제목·요약(summary)·생성 본문(contentJson 평탄화)·요구서류와 " +
                    "원문 공고 텍스트(opportunityText)·첨부 파일 목록(attachmentFiles)을 반환합니다. " +
                    "생성된 본문/요약의 각 사실이 원문/첨부에 근거하는지 검증하세요 — 근거 없는 내용은 환각입니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "noticeId", Map.of("type", "string", "description", "Notice UUID")
                ),
                "required", List.of("noticeId")
            )
        ),
        Map.of(
            "name", "save_verification_result",
            "description", "충실성 검증 결과를 verification_log 에 저장합니다 (CR-031). " +
                    "환각(근거 없는 문장)이 1건 이상이면 verdict=FAIL, 없으면 PASS. " +
                    "targetType 은 NOTICE(공고문) 또는 PROPOSAL_SECTION(제안서 section). " +
                    "CR-213: PROPOSAL_SECTION 이면 서버가 본문의 CLIN 번호를 공고 가격 항목과 맞춰, 가격 표에 없는 번호를 환각으로 더하고 FAIL 로 저장합니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.ofEntries(
                    Map.entry("targetType", Map.of("type", "string", "description", "NOTICE | PROPOSAL_SECTION")),
                    Map.entry("targetId", Map.of("type", "string", "description", "noticeId 또는 sectionId UUID")),
                    Map.entry("verdict", Map.of("type", "string", "description", "PASS | FAIL")),
                    Map.entry("attempt", Map.of("type", "integer", "description", "자동 재시도 회차 (기본 1)")),
                    Map.entry("hallucinations", Map.of("type", "array", "description",
                            "근거 없는 문장 배열. 각 항목 {sentence, reason}")),
                    Map.entry("missingFromSource", Map.of("type", "array", "description",
                            "원문에 있는데 결과물에 누락된 항목 배열. 각 항목 {source_quote, reason}")),
                    Map.entry("wordCount", Map.of("type", "integer", "description", "결과물 단어 수 (optional)")),
                    Map.entry("requirementChecks", Map.of("type", "array", "description",
                            "CR-159 PROPOSAL_SECTION 만. 대응 REQ ID 마다 본문이 답했는지. 각 항목 {reqId, answered(boolean), evidenceQuote(답한 본문 인용), reason(답하지 않았으면 사유)}. " +
                            "CR-172: 답의 형태가 NOT_ANSWERED 인 줄은 보내지 않습니다. 보내도 기록하지 않습니다"))
                ),
                "required", List.of("targetType", "targetId", "verdict")
            )
        )
    );

    // ─── 도구 실행 ────────────────────────────────────────────────────────

    /** design WF — 공고 한글화 요약 + factorTree + 공고 본문 텍스트 반환. */
    @Transactional(readOnly = true)
    public String getProposalDesignInput(Map<String, Object> args) {
        UUID documentId = uuid(args.get("documentId"));
        BidDocument doc = bidDocumentService.findById(documentId);
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(doc.getBidRequest().getId());
        Opportunity opp = bidRequest.getOpportunity();
        // BIZ-095: 평가받지 않는 문서는 평가 항목과 매트릭스를 받지 않아 그 문서 종류의 꼴로 짠다
        boolean evaluated = doc.getDocumentType().isEvaluated();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId.toString());
        result.put("bidRequestId", bidRequest.getId().toString());
        result.put("documentType", doc.getDocumentType().name());
        result.put("evaluatedDocument", evaluated);
        result.put("opportunityId", opp.getId().toString());
        result.put("opportunityTitle", opp.getTitle());
        result.put("organizationName", opp.getOrganizationName());
        result.put("opportunityText", buildOpportunityText(opp));

        // 노출 중인 공고문(Notice) 최신 1건 — 한글화 요약·요구서류·본문·factorTree
        Notice notice = documentCompositionService.designNotice(opp.getId()).orElse(null);
        // BIZ-096: 문서마다 자기 평가 항목과 그 항목의 매트릭스 줄, 가격 항목만 받는다
        DocumentComposition composition = documentCompositionService.compose(notice);
        DocumentType documentType = doc.getDocumentType();
        if (notice != null) {
            result.put("noticeSummary", nullSafe(notice.getSummaryJson()));
            result.put("requiredDocuments", nullSafe(notice.getRequiredDocumentsJson()));
            result.put("documentFormats", nullSafe(notice.getDocumentFormatsJson()));
            result.put("noticeContent", nullSafe(notice.getContentJson()));
            result.put("factorTree", evaluated ? composition.factorTreeFor(documentType, notice.getFactorTreeJson()) : null);   // 평가받는 문서에서 null 이면 WF 가 본문 발췌
            result.put("priceItems", evaluated && composition.priceOwner() == documentType ? notice.getPriceItemsJson() : null);
        } else {
            result.put("factorTree", null);
            result.put("priceItems", null);
        }
        result.put("complianceMatrix", evaluated ? complianceService.designInputLines(opp.getId()).stream()
                .filter(line -> composition.ownsLine(documentType, (String) line.get("factorId"), (String) line.get("fulfillmentParty")))
                .toList() : List.of());
        result.put("clientDocuments", documentReadingService.designInputDocuments(bidRequest.getId()));
        result.put("company", company(bidRequest.getMember()));
        // BIZ-102: 정부 양식 문서는 양식 요구 항목마다 장을 짜고, 다른 문서는 양식을 담지 않는다
        result.put("formRequirements", documentType == DocumentType.GOVERNMENT_FORMS
                ? complianceService.formRequirements(opp.getId()) : List.of());
        // BIZ-121: 승인된 지금 수주 전략. 절마다 Hot Button 과 차별점, 적합 증빙을 배정하는 근거다
        result.put("winStrategy", winStrategyService.approvedForDesign(bidRequest.getId()));
        // BIZ-130: 지금 기획 회차의 다시 기획 지시
        result.put("instruction", planningService.currentInstruction(bidRequest.getId()));
        // BIZ-152: 문서 서식의 값과 근거 사실 이름은 공고 사실에서 찾는다(get_section_context 와 같은 꼴)
        result.put("noticeFacts", notice != null && notice.getExtractedFactsJson() != null
                ? notice.getExtractedFactsJson() : List.of());
        return toJson(result);
    }

    /** design WF 콜백 — chapter/section 트리 통째 저장. */
    public String saveProposalStructure(Map<String, Object> args) {
        UUID documentId = uuid(args.get("documentId"));
        List<Map<String, Object>> chaptersRaw = castList(args.get("chapters"));
        if (chaptersRaw.isEmpty()) {
            throw new IllegalArgumentException("chapters 가 비어있습니다");
        }

        BidDocument document = bidDocumentService.findById(documentId);
        UUID bidRequestId = document.getBidRequest().getId();
        // BIZ-125: 기획 중인 지금 회차의 문서에만 저장된다
        planningService.requireRunning(bidRequestId);
        boolean evaluated = document.getDocumentType().isEvaluated();
        // BIZ-133: 양식 원문은 정부 양식 문서의 절만 둔다
        boolean forms = document.getDocumentType() == DocumentType.GOVERNMENT_FORMS;
        Set<String> hotButtonIds = new HashSet<>(planningService.hotButtonIds(bidRequestId));

        List<ChapterInput> chapters = new ArrayList<>();
        List<String> outlineErrors = new ArrayList<>();
        List<Map<String, Object>> requestedFormSources = new ArrayList<>();
        for (Map<String, Object> c : chaptersRaw) {
            List<SectionInput> sections = new ArrayList<>();
            for (Map<String, Object> s : castList(c.get("sections"))) {
                // BIZ-126: 평가받지 않는 문서는 목차 전략표를 두지 않는다
                Map<String, Object> outline = evaluated && s.get("outline") instanceof Map ? castMap(s.get("outline")) : null;
                if (outline != null) {
                    checkOutline(outline, str(s.get("title")), hotButtonIds, outlineErrors);
                }
                requestedFormSources.add(forms && s.get("formSource") instanceof Map ? castMap(s.get("formSource")) : null);
                sections.add(new SectionInput(
                        str(s.get("subfactorLabel")),
                        str(s.get("title")),
                        str(s.get("scope")),
                        castStringList(s.get("requirementRefs")),
                        castStringList(s.get("sourceReadingIds")),
                        intOrNull(s.get("minWords")),
                        outline,
                        null
                ));
            }
            chapters.add(new ChapterInput(
                    str(c.get("factorLabel")),
                    str(c.get("factorTitle")),
                    str(c.get("sourceSection")),
                    sections
            ));
        }

        if (!outlineErrors.isEmpty()) {
            throw new IllegalArgumentException("목차 전략표가 맞지 않아 저장하지 않았습니다: " + String.join("; ", outlineErrors));
        }
        complianceService.requireKnownReqIds(documentId, chapters.stream()
                .flatMap(ch -> ch.sections().stream())
                .flatMap(sec -> sec.requirementRefs().stream())
                .toList());
        List<String> sourceReadingIds = chapters.stream()
                .flatMap(ch -> ch.sections().stream())
                .flatMap(sec -> sec.sourceReadingIds().stream())
                .toList();
        documentReadingService.requireReadableSources(bidRequestId, sourceReadingIds);
        List<Map<String, Object>> formSourceErrors = new ArrayList<>();
        if (requestedFormSources.stream().anyMatch(Objects::nonNull)) {
            UUID opportunityId = bidRequestService.findByIdWithDetails(bidRequestId).getOpportunity().getId();
            chapters = withFormSources(chapters, requestedFormSources, opportunityId, formSourceErrors);
        }
        List<ProposalChapter> saved = proposalService.saveStructure(documentId, chapters);
        int sectionCount = saved.stream()
                .mapToInt(ch -> proposalService.getSections(ch.getId()).size()).sum();

        log.info("MCP save_proposal_structure: documentId={}, chapters={}, sections={}",
                documentId, saved.size(), sectionCount);

        // BIZ-152: 문서 서식은 값마다 검사해 지난 값만 둔다. 어긋난 값이 있어도 목차 저장은 거부하지 않는다.
        // 보낸 서식이 없으면 빈 서식으로 덮어써 앞 기획의 서식이 남지 않는다
        Object rawFormat = jsonObject(args.get("submissionFormat"));
        SubmissionFormatService.Checked format = submissionFormatService.check(rawFormat,
                rawFormat == null ? List.of() : noticeFacts(bidRequestId));
        bidDocumentService.replaceSubmissionFormat(documentId, format.stored());
        if (!format.errors().isEmpty()) {
            log.info("[CR-173] 문서 서식 값 일부를 버림: documentId={}, errors={}", documentId, format.errors());
        }

        // write-section 단계가 순회할 section id 목록을 반환 (BE 파이프라인이 이를 보고 write 호출)
        List<Map<String, Object>> sectionList = new ArrayList<>();
        for (ProposalChapter ch : saved) {
            for (ProposalSection s : proposalService.getSections(ch.getId())) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("sectionId", s.getId().toString());
                e.put("chapterId", ch.getId().toString());
                e.put("title", s.getTitle());
                e.put("formSource", s.hasFormSource());
                sectionList.add(e);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId.toString());
        result.put("status", "SAVED");
        result.put("chapterCount", saved.size());
        result.put("sectionCount", sectionCount);
        result.put("sections", sectionList);
        result.put("unassignedReqIds", complianceService.unassignedReqIds(documentId));
        result.put("unassignedHotButtonIds", evaluated ? planningService.unassignedHotButtonIds(bidRequestId) : List.of());
        result.put("unusedReadingIds", documentReadingService.unusedReadingIds(bidRequestId, sourceReadingIds));
        result.put("formSourceErrors", formSourceErrors);
        result.put("submissionFormat", format.stored());
        result.put("formatErrors", format.errors());
        return toJson(result);
    }

    /** 입찰 건 공고의 분석 사실. 설계 입력과 같은 공고문에서 읽는다 */
    private List<Map<String, Object>> noticeFacts(UUID bidRequestId) {
        UUID opportunityId = bidRequestService.findByIdWithDetails(bidRequestId).getOpportunity().getId();
        List<Map<String, Object>> facts = documentCompositionService.designNotice(opportunityId)
                .map(Notice::getExtractedFactsJson)
                .orElse(null);
        return facts == null ? List.of() : facts;
    }

    /** BIZ-133: 절마다 적은 파일과 쪽에서 서버가 양식 원문을 뽑는다. 뽑지 못한 절은 양식 원문 없이 두고 사유를 모은다 */
    private List<ChapterInput> withFormSources(List<ChapterInput> chapters, List<Map<String, Object>> requested,
                                               UUID opportunityId, List<Map<String, Object>> errors) {
        List<ChapterInput> out = new ArrayList<>();
        int index = 0;
        for (ChapterInput ch : chapters) {
            List<SectionInput> sections = new ArrayList<>();
            for (SectionInput si : ch.sections()) {
                Map<String, Object> raw = requested.get(index++);
                Map<String, Object> formSource = null;
                if (raw != null) {
                    FormSourceService.Extracted extracted = formSourceService.extract(opportunityId, raw);
                    formSource = extracted.formSource();
                    if (extracted.error() != null) {
                        Map<String, Object> error = new LinkedHashMap<>();
                        error.put("title", si.title());
                        error.put("reason", extracted.error());
                        errors.add(error);
                    }
                }
                sections.add(new SectionInput(si.subfactorLabel(), si.title(), si.scope(), si.requirementRefs(),
                        si.sourceReadingIds(), si.minWords(), si.outline(), formSource));
            }
            out.add(new ChapterInput(ch.factorLabel(), ch.factorTitle(), ch.sourceSection(), sections));
        }
        return out;
    }

    /** BIZ-126: Hot Button id 는 승인된 지금 수주 전략에 있어야 하고 배분 페이지는 1 이상 정수다 */
    private static void checkOutline(Map<String, Object> outline, String title, Set<String> hotButtonIds, List<String> errors) {
        Object pages = outline.get("pages");
        if (!(pages instanceof Number n) || n.doubleValue() != Math.floor(n.doubleValue()) || n.intValue() < 1) {
            errors.add(title + " 의 outline.pages 는 1 이상 정수여야 합니다: " + pages);
        }
        if (outline.get("hotButtonIds") instanceof List<?> ids) {
            List<String> unknown = ids.stream().filter(Objects::nonNull).map(Object::toString)
                    .filter(id -> !hotButtonIds.contains(id)).distinct().toList();
            if (!unknown.isEmpty()) {
                errors.add(title + " 의 hotButtonIds 가운데 승인된 수주 전략에 없는 id: " + String.join(", ", unknown));
            }
        }
    }

    /** write-section WF — section scope + 참조 샘플 반환. */
    @Transactional(readOnly = true)
    public String getSectionContext(Map<String, Object> args) {
        UUID sectionId = uuid(args.get("sectionId"));
        ProposalSection section = proposalService.getSection(sectionId);

        // section → chapter → document → bidRequest → opportunity (industryType)
        ProposalChapter chapter = proposalService.getChapter(section.getChapterId());
        BidDocument doc = bidDocumentService.findById(chapter.getDocumentId());
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(doc.getBidRequest().getId());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sectionId", sectionId.toString());
        result.put("subfactorLabel", section.getSubfactorLabel());
        result.put("title", section.getTitle());
        result.put("scope", section.getScope());
        result.put("minWords", section.getMinWords());
        result.put("requirementRefs", section.getRequirementRefs());
        result.put("decisionConditions", bidAnalysisService.decisionConditions(bidRequest.getId()).texts());
        result.put("conditionConfirmations", conditionConfirmations(bidRequest.getId()));
        result.put("status", section.getStatus().name());
        result.put("factorLabel", chapter.getFactorLabel());
        result.put("factorTitle", chapter.getFactorTitle());
        result.put("requirements", complianceService.sectionRequirements(chapter.getDocumentId(), section));
        // BIZ-131: 섹션 기획서가 있으면 그것을 따라 쓴다. 없으면 작성 지침으로 쓴다
        result.put("outline", section.getOutlineJson());
        result.put("plan", section.getPlanJson());
        // BIZ-132: 양식 원문이 있는 절은 본문 대신 채움을 저장한다
        result.put("formSource", section.hasFormSource() ? section.getFormSourceJson() : null);
        // BIZ-146: 반영과 검증 뒤 자동 다시 쓰기가 고칠 것을 싣는다. 그 밖의 작성은 null 이다
        result.put("fixNotes", section.getFixNotesJson());

        // 참조 샘플 — section 이 속한 문서의 공고유형 매칭
        IndustryType industryType = bidRequest.getOpportunity().getIndustryType();
        List<Map<String, Object>> samples = industryType != null
                ? referenceSampleService.collect(industryType) : List.of();
        result.put("industryType", industryType != null ? industryType.name() : null);
        result.put("referenceSamples", samples);
        result.put("sourceDocuments", documentReadingService.sourceDocuments(bidRequest.getId(), section.getSourceReadingIds()));
        result.put("clientDocuments", documentReadingService.otherClientDocuments(bidRequest.getId(), section.getSourceReadingIds()));
        putSectionGrounds(result, doc.getDocumentType(), bidRequest);
        return toJson(result);
    }

    /** write-section WF 콜백 — section block 교체 저장. */
    public String saveSectionBlocks(Map<String, Object> args) {
        UUID sectionId = uuid(args.get("sectionId"));
        List<Map<String, Object>> blocksRaw = castList(args.get("blocks"));

        List<BlockInput> blocks = new ArrayList<>();
        for (Map<String, Object> b : blocksRaw) {
            blocks.add(new BlockInput(
                    parseBlockType(b.get("blockType")),
                    castMap(b.get("contentJson")),
                    castMap(b.get("sourceEvidence"))
            ));
        }

        ProposalSection section = proposalService.getSection(sectionId);
        UUID bidRequestId = bidDocumentService.findById(proposalService.getChapter(section.getChapterId()).getDocumentId())
                .getBidRequest().getId();
        EvidenceAttachService.Result attached = evidenceAttachService.attach(bidRequestId, section, blocks);
        // 양식 원문이 있는 절은 블록 저장 자체를 거부하므로(BIZ-132) 그 안내가 먼저 가게 본문 검사를 하지 않는다
        List<String> reasons = new ArrayList<>(section.hasFormSource() ? List.of() : SectionBodyCheck.reasons(blocks));
        reasons.addAll(attached.reasons());
        if (!reasons.isEmpty()) {
            log.info("MCP save_section_blocks 거부: sectionId={}, reasons={}", sectionId, reasons);
            Map<String, Object> rejected = new LinkedHashMap<>();
            rejected.put("sectionId", sectionId.toString());
            rejected.put("status", "REJECTED");
            rejected.put("reasons", reasons);
            return toJson(rejected);
        }
        proposalService.replaceBlocks(sectionId, attached.blocks());
        log.info("MCP save_section_blocks: sectionId={}, blocks={}", sectionId, blocks.size());
        return toJson(Map.of(
                "sectionId", sectionId.toString(),
                "status", "DRAFTED",
                "blockCount", blocks.size(),
                "message", "section block 저장 완료"
        ));
    }

    /** write-section WF 콜백 — 정부 양식 절의 양식 채움 저장 (CR-173, BIZ-134, BIZ-135) */
    /** CR-173: 목차 설계가 양식 전문의 쪽 범위를 정하려고 그 문서 공고의 첨부 쪽 글을 읽는다 */
    public String getFormPages(Map<String, Object> args) {
        UUID documentId = uuid(args.get("documentId"));
        BidDocument document = bidDocumentService.findById(documentId);
        UUID opportunityId = bidRequestService.findByIdWithDetails(document.getBidRequest().getId()).getOpportunity().getId();
        FormSourceService.Pages read = formSourceService.pages(opportunityId, args);
        log.info("MCP get_form_pages: documentId={}, file={}, pages={}~{}, error={}", documentId,
                args.get("sourceFile"), args.get("pageFrom"), args.get("pageTo"), read.error());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId.toString());
        if (read.error() != null) {
            result.put("error", read.error());
            return toJson(result);
        }
        result.put("sourceFile", read.sourceFile());
        result.put("totalPages", read.totalPages());
        result.put("pages", read.pages());
        return toJson(result);
    }

    public String saveFormFills(Map<String, Object> args) {
        UUID sectionId = uuid(args.get("sectionId"));
        FormFillService.Result saved = formFillService.save(sectionId, castList(args.get("fills")));
        log.info("MCP save_form_fills: sectionId={}, status={}, reasons={}", sectionId, saved.status(), saved.reasons().size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sectionId", sectionId.toString());
        result.put("status", saved.status());
        result.put("reasons", saved.reasons());
        result.put("filled", saved.filled());
        result.put("clientRequired", saved.clientRequired());
        return toJson(result);
    }

    // ─── CR-031 충실성 검증 도구 ──────────────────────────────────────────

    /** verify-fidelity WF — section 원문/scope/현재 본문/참조 샘플 반환. */
    @Transactional(readOnly = true)
    public String getSectionVerifyInput(Map<String, Object> args) {
        UUID sectionId = uuid(args.get("sectionId"));
        ProposalSection section = proposalService.getSection(sectionId);
        ProposalChapter chapter = proposalService.getChapter(section.getChapterId());

        // section → document → bidRequest → opportunity
        BidDocument doc = bidDocumentService.findById(chapter.getDocumentId());
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(doc.getBidRequest().getId());
        Opportunity opp = bidRequest.getOpportunity();

        // 현재 작성된 본문 (block text 평탄화)
        List<ProposalBlock> blocks = proposalService.getBlocks(sectionId);
        StringBuilder body = new StringBuilder();
        for (ProposalBlock b : blocks) {
            if (b.getContentJson() != null) collectText(b.getContentJson(), body);
        }

        IndustryType industryType = opp.getIndustryType();
        List<Map<String, Object>> samples = industryType != null
                ? referenceSampleService.collect(industryType) : List.of();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sectionId", sectionId.toString());
        result.put("title", section.getTitle());
        result.put("scope", section.getScope());
        result.put("minWords", section.getMinWords());
        result.put("requirementRefs", section.getRequirementRefs());
        result.put("decisionConditions", bidAnalysisService.decisionConditions(bidRequest.getId()).texts());
        result.put("conditionConfirmations", conditionConfirmations(bidRequest.getId()));
        result.put("requirements", complianceService.sectionRequirements(chapter.getDocumentId(), section));
        result.put("generatedBody", body.toString().trim());
        result.put("blockCount", blocks.size());
        result.put("attachments", attachmentsWithFacts(bidRequest.getId(), blocks));
        result.put("opportunityText", buildOpportunityText(opp));
        result.put("referenceSamples", samples);
        result.put("sourceDocuments", documentReadingService.sourceDocuments(bidRequest.getId(), section.getSourceReadingIds()));
        result.put("clientDocuments", documentReadingService.otherClientDocuments(bidRequest.getId(), section.getSourceReadingIds()));
        putSectionGrounds(result, doc.getDocumentType(), bidRequest);
        return toJson(result);
    }

    /** BIZ-109: 절 작성과 절 검증이 같은 고객 확인을 받는다. 미충족 확인은 근거가 아니라 충족 확인만 싣는다(CR-221) */
    private List<Map<String, Object>> conditionConfirmations(UUID bidRequestId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var c : winStrategyService.confirmedConditions(bidRequestId)) {
            if (!c.met()) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("condition", c.condition());
            m.put("note", c.note());
            m.put("confirmedAt", c.confirmedAt() != null ? c.confirmedAt().toString() : null);
            out.add(m);
        }
        return out;
    }

    /** 절의 붙임과 그 쪽의 서류 사실 (CR-173 2회차). 절 검증이 증빙 블록 글을 붙인 쪽과 대조한다 */
    private List<Map<String, Object>> attachmentsWithFacts(UUID bidRequestId, List<ProposalBlock> blocks) {
        List<EvidenceAttachService.Attachment> all = new ArrayList<>();
        Map<EvidenceAttachService.Attachment, String> equivalence = new HashMap<>();
        for (ProposalBlock b : blocks) {
            for (EvidenceAttachService.Attachment a : EvidenceAttachService.attachments(b)) {
                all.add(a);
                Object reason = b.getSourceEvidence().get(EvidenceAttachService.EQUIVALENCE_REASON);
                if (reason != null) equivalence.put(a, reason.toString());
            }
        }
        if (all.isEmpty()) {
            return List.of();
        }
        Map<String, DocumentReadingService.EvidenceFile> files = documentReadingService.evidenceFiles(bidRequestId,
                all.stream().map(EvidenceAttachService.Attachment::readingId).filter(java.util.Objects::nonNull).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (EvidenceAttachService.Attachment a : all) {
            DocumentReadingService.EvidenceFile file = a.readingId() == null ? null : files.get(a.readingId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reqId", a.reqId());
            m.put("fileName", a.fileName());
            m.put("pageFrom", a.pageFrom());
            m.put("pageTo", a.pageTo());
            m.put("equivalenceReason", equivalence.get(a));
            m.put("facts", file == null ? List.of()
                    : DocumentReadingService.factsOnPages(file.facts(), a.pageFrom(), a.pageTo()));
            out.add(m);
        }
        return out;
    }

    /** verify-fidelity WF — 공고문 정제 원문/생성 본문 반환 (NOTICE 분기). */
    @Transactional(readOnly = true)
    public String getNoticeVerifyInput(Map<String, Object> args) {
        UUID noticeId = uuid(args.get("noticeId"));
        Notice notice = noticeRepository.findById(noticeId)
                .orElseThrow(() -> new IllegalArgumentException("Notice not found: " + noticeId));
        Opportunity opp = notice.getOpportunity();

        // 생성 본문 (contentJson TipTap 평탄화) + 요약 overview 를 검증 대상 본문으로 결합
        StringBuilder body = new StringBuilder();
        if (notice.getContentJson() != null) collectText(notice.getContentJson(), body);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("noticeId", noticeId.toString());
        result.put("koreanTitle", notice.getKoreanTitle());
        result.put("summary", nullSafe(notice.getSummaryJson()));
        result.put("requiredDocuments", nullSafe(notice.getRequiredDocumentsJson()));
        result.put("generatedBody", body.toString().trim());
        result.put("opportunityText", buildOpportunityText(opp));
        return toJson(result);
    }

    /** verify-fidelity WF 콜백 — 충실성 검증 결과 저장 (NOTICE/PROPOSAL_SECTION 공통). */
    public String saveVerificationResult(Map<String, Object> args) {
        VerificationTargetType targetType = parseTargetType(args.get("targetType"));
        UUID targetId = uuid(args.get("targetId"));
        Verdict verdict = parseVerdict(args.get("verdict"));
        int attempt = args.get("attempt") instanceof Number n ? n.intValue()
                : verificationLogService.nextAttempt(targetType, targetId);
        List<Map<String, Object>> hallucinations = castList(args.get("hallucinations"));
        List<Map<String, Object>> missing = castList(args.get("missingFromSource"));
        Integer wordCount = intOrNull(args.get("wordCount"));

        // BIZ-167: 지시문만으로는 요구 문장의 CLIN 번호가 통과했다. 워크플로우가 PASS 를 보냈어도 서버가 맞춰 환각으로 더한다
        if (targetType == VerificationTargetType.PROPOSAL_SECTION) {
            List<ClinNumberCheck.Mismatch> clinMismatches = clinMismatches(targetId);
            if (!clinMismatches.isEmpty()) {
                hallucinations = new ArrayList<>(hallucinations);
                for (ClinNumberCheck.Mismatch mismatch : clinMismatches) {
                    hallucinations.add(ClinNumberCheck.hallucination(mismatch));
                }
                verdict = Verdict.FAIL;
            }
        }

        String inputBundle = targetType == VerificationTargetType.PROPOSAL_SECTION
                ? submissionCheckService.currentBundle(targetId) : null;
        verificationLogService.recordLlm(targetType, targetId, null, verdict,
                hallucinations, missing, wordCount, attempt, inputBundle);
        int requirementsRecorded = targetType == VerificationTargetType.PROPOSAL_SECTION
                ? complianceService.recordSectionChecks(targetId, castList(args.get("requirementChecks"))) : 0;

        log.info("MCP save_verification_result: target={}/{}, verdict={}, 환각={}, attempt={}",
                targetType, targetId, verdict, hallucinations.size(), attempt);
        return toJson(Map.of(
                "targetType", targetType.name(),
                "targetId", targetId.toString(),
                "verdict", verdict.name(),
                "hallucinationCount", hallucinations.size(),
                "requirementsRecorded", requirementsRecorded,
                "status", "SAVED"
        ));
    }

    /** 양식 원문이 있는 절은 채움 검사가 검증이라 보지 않는다(BIZ-132). 공고 가격 항목이 없으면 빈 목록 */
    private List<ClinNumberCheck.Mismatch> clinMismatches(UUID sectionId) {
        ProposalSection section = proposalService.getSection(sectionId);
        if (section.hasFormSource()) {
            return List.of();
        }
        ProposalChapter chapter = proposalService.getChapter(section.getChapterId());
        BidDocument doc = bidDocumentService.findById(chapter.getDocumentId());
        UUID opportunityId = bidRequestService.findByIdWithDetails(doc.getBidRequest().getId()).getOpportunity().getId();
        Notice notice = documentCompositionService.designNotice(opportunityId).orElse(null);
        if (notice == null) {
            return List.of();
        }
        List<String> texts = new ArrayList<>();
        for (ProposalBlock block : proposalService.getBlocks(sectionId)) {
            if (block.getContentJson() != null) {
                StringBuilder text = new StringBuilder();
                collectText(block.getContentJson(), text);
                texts.add(text.toString());
            }
        }
        return ClinNumberCheck.mismatches(texts, notice.getPriceItemsJson());
    }

    private VerificationTargetType parseTargetType(Object raw) {
        if (raw == null) throw new IllegalArgumentException("targetType 이 필요합니다 (NOTICE | PROPOSAL_SECTION)");
        try {
            return VerificationTargetType.valueOf(raw.toString().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("알 수 없는 targetType: " + raw);
        }
    }

    private Verdict parseVerdict(Object raw) {
        if (raw == null) throw new IllegalArgumentException("verdict 가 필요합니다 (PASS | FAIL)");
        Verdict verdict;
        try {
            verdict = Verdict.valueOf(raw.toString().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("알 수 없는 verdict: " + raw);
        }
        if (verdict == Verdict.UNVERIFIED) {
            throw new IllegalArgumentException("verdict 는 PASS 또는 FAIL 만 받습니다: " + raw);
        }
        return verdict;
    }

    /** TipTap node 의 text 평탄화 (공백 결합). */
    private void collectText(Object node, StringBuilder sb) {
        if (node instanceof Map<?, ?> map) {
            Object text = map.get("text");
            if (text instanceof String s) sb.append(s).append(' ');
            Object content = map.get("content");
            if (content instanceof List<?> list) {
                for (Object child : list) collectText(child, sb);
            }
        } else if (node instanceof List<?> list) {
            for (Object child : list) collectText(child, sb);
        }
    }

    // ─── 내부 조회 헬퍼 ────────────────────────────────────────────────────

    /**
     * BIZ-101: 절 작성과 검증이 같은 공고 사실, 가격 항목, 회사 칸을 근거로 본다.
     * 공고 본문 텍스트는 제목과 설명뿐인 공고가 있어 공고에 관한 수치와 장소는 공고 분석 사실에서 가져온다
     */
    private void putSectionGrounds(Map<String, Object> result, DocumentType documentType, BidRequest bidRequest) {
        Notice notice = documentCompositionService.designNotice(bidRequest.getOpportunity().getId()).orElse(null);
        DocumentComposition composition = documentCompositionService.compose(notice);
        result.put("documentType", documentType.name());
        result.put("noticeFacts", notice != null && notice.getExtractedFactsJson() != null
                ? notice.getExtractedFactsJson() : List.of());
        result.put("priceItems", notice != null && composition.priceOwner() == documentType
                ? notice.getPriceItemsJson() : null);
        result.put("company", company(bidRequest.getMember()));
    }

    static Map<String, Object> company(Member member) {
        return CompanyFields.of(member);
    }

    private String buildOpportunityText(Opportunity opp) {
        StringBuilder sb = new StringBuilder();
        sb.append("공고 제목: ").append(opp.getTitle()).append("\n");
        if (opp.getOrganizationName() != null) sb.append("기관: ").append(opp.getOrganizationName()).append("\n");
        if (opp.getSolicitationNumber() != null) sb.append("공고번호: ").append(opp.getSolicitationNumber()).append("\n");
        // CR-038: 실본문(descriptionBody) 우선, 없으면 rawJson.description 폴백.
        String body = opp.getDescriptionBody();
        if (body != null && !body.isBlank()) {
            sb.append("\n상세 설명(원문 본문):\n").append(body);
        } else if (opp.getRawJson() != null && opp.getRawJson().get("description") != null) {
            sb.append("\n상세 설명:\n").append(opp.getRawJson().get("description"));
        }
        return sb.toString();
    }

    // ─── 파싱/캐스팅 유틸 ──────────────────────────────────────────────────

    private UUID uuid(Object raw) {
        if (raw == null) throw new IllegalArgumentException("UUID 가 필요합니다");
        return UUID.fromString((String) raw);
    }

    private String str(Object raw) {
        return raw != null ? raw.toString() : null;
    }

    private Integer intOrNull(Object raw) {
        return raw instanceof Number n ? n.intValue() : null;
    }

    private BlockType parseBlockType(Object raw) {
        if (raw == null) return BlockType.PARAGRAPH;
        try {
            return BlockType.valueOf(raw.toString().toUpperCase());
        } catch (IllegalArgumentException e) {
            return BlockType.PARAGRAPH;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castList(Object obj) {
        return obj instanceof List ? (List<Map<String, Object>>) obj : List.of();
    }

    @SuppressWarnings("unchecked")
    private List<String> castStringList(Object obj) {
        if (!(obj instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object o : list) if (o != null) out.add(o.toString());
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object obj) {
        return obj instanceof Map ? (Map<String, Object>) obj : null;
    }

    /**
     * 속성을 정하지 않은 객체 인자는 CLI 실행기가 JSON 글로 넘긴다(11/16 상용 목차 설계에서 문서 서식이 글로 와 전부 버려졌다).
     * 글이면 객체로 읽고, 읽지 못하면 받은 그대로 둬 검사가 허용 값 아님으로 알린다
     */
    private Object jsonObject(Object value) {
        if (!(value instanceof String s)) return value;
        try {
            return objectMapper.readValue(s, Object.class);
        } catch (Exception e) {
            return value;
        }
    }

    private Map<String, Object> nullSafe(Map<String, Object> m) {
        return m != null ? m : Map.of();
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj);
        } catch (Exception e) {
            return obj.toString();
        }
    }
}
