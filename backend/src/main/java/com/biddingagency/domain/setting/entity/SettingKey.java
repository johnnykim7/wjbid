package com.biddingagency.domain.setting.entity;

/**
 * system_settings 의 설정 키 (CR-129)
 */
public final class SettingKey {

    /** 회원 월 요금(원, 부가세 별도). 비어 있으면 미정 (POL-010) */
    public static final String PRICING_MEMBER_MONTHLY_KRW = "PRICING_MEMBER_MONTHLY_KRW";

    /** 1:1 문의 접수 알림 받는 주소(쉼표로 나눔). 비어 있으면 관리자 전원 (POL-013, CR-132) */
    public static final String INQUIRY_NOTIFY_EMAILS = "INQUIRY_NOTIFY_EMAILS";

    /** 공고문 예시 화면에 보일 공개 공고문 id(UUID). 비었거나 숨김이면 빈 안내 (POL-015, CR-135) */
    public static final String NOTICE_SAMPLE_ID = "NOTICE_SAMPLE_ID";
    /** 서류 만료 메일을 보내는 날(만료 며칠 전, 쉼표로 나눔). 비어 있거나 읽을 수 없으면 보내지 않음 (POL-016, CR-136) */
    public static final String DOC_EXPIRY_ALERT_DAYS = "DOC_EXPIRY_ALERT_DAYS";
    /** 입찰 요청 마감 알림을 보내는 날(마감 며칠 전, 쉼표로 나눔). 비어 있거나 읽을 수 없으면 보내지 않음 (POL-009, CR-156) */
    public static final String DEADLINE_ALERT_DAYS = "DEADLINE_ALERT_DAYS";

    /** 쪽수 조건을 숫자로 읽을 때 쓰는 쪽 단위 낱말(쉼표로 나눔, 대소문자 무시). 비어 있으면 쪽수 조건은 모두 사람 확인 (POL-028, CR-141) */
    public static final String PRE_CHECK_PAGE_UNITS = "PRE_CHECK_PAGE_UNITS";

    /** 낙찰가 범위를 보이는 최소 계약 수. 비었거나 1 보다 작으면 5 (POL-034, CR-142) */
    public static final String AWARD_RANGE_MIN_COUNT = "AWARD_RANGE_MIN_COUNT";
    /** 미 연방 계약 자료가 늦게 올라오는 날 수. 화면 안내에만 쓴다 (POL-036, CR-142) */
    public static final String FEDERAL_DATA_LAG_DAYS = "FEDERAL_DATA_LAG_DAYS";

    /** 자료실 한 파일 크기 상한(MB). 비었거나 1 보다 작으면 1024 (POL-042, CR-196, CR-206) */
    public static final String SHARED_FILE_MAX_UPLOAD_MB = "SHARED_FILE_MAX_UPLOAD_MB";
    /** 자료실에서 받지 않는 확장자(쉼표로 나눔) (POL-042, CR-196) */
    public static final String SHARED_FILE_BLOCKED_EXTENSIONS = "SHARED_FILE_BLOCKED_EXTENSIONS";
    /** 자료실 파일 비밀번호를 틀릴 수 있는 횟수. 비었거나 1 보다 작으면 5 (POL-042, CR-196) */
    public static final String SHARED_FILE_MAX_ATTEMPTS = "SHARED_FILE_MAX_ATTEMPTS";
    /** 자료실 파일 잠금 시간(분). 비었거나 1 보다 작으면 30 (POL-042, CR-196) */
    public static final String SHARED_FILE_LOCK_MINUTES = "SHARED_FILE_LOCK_MINUTES";
    /** 자료실 파일 비밀번호 글자 수. 비었거나 8 보다 작거나 32 보다 크면 8 (POL-042, CR-198) */
    public static final String SHARED_FILE_PASSWORD_LENGTH = "SHARED_FILE_PASSWORD_LENGTH";
    /** 자료실 끝내지 못한 올리기를 지우기까지의 시간. 비었거나 1 보다 작으면 24 (POL-042, CR-206) */
    public static final String SHARED_FILE_UPLOAD_EXPIRE_HOURS = "SHARED_FILE_UPLOAD_EXPIRE_HOURS";
    /** 로그인을 틀릴 수 있는 횟수. 비었거나 1 보다 작으면 5 (POL-042, CR-196) */
    public static final String LOGIN_MAX_ATTEMPTS = "LOGIN_MAX_ATTEMPTS";
    /** 로그인 잠금 시간(분). 비었거나 1 보다 작으면 15 (POL-042, CR-196) */
    public static final String LOGIN_LOCK_MINUTES = "LOGIN_LOCK_MINUTES";

    /** 1:1 문의 한 건에 붙일 수 있는 파일 수. 비었거나 1 보다 작으면 5 (POL-043, CR-202) */
    public static final String INQUIRY_ATTACHMENT_MAX_FILES = "INQUIRY_ATTACHMENT_MAX_FILES";
    /** 1:1 문의 파일당 크기 상한(MB). 비었거나 1 보다 작으면 10, 서버 한 파일 상한을 넘으면 그 상한 (POL-043, CR-202) */
    public static final String INQUIRY_ATTACHMENT_MAX_MB = "INQUIRY_ATTACHMENT_MAX_MB";
    /** 1:1 문의에서 받지 않는 확장자(쉼표로 나눔) (POL-043, CR-202) */
    public static final String INQUIRY_ATTACHMENT_BLOCKED_EXTENSIONS = "INQUIRY_ATTACHMENT_BLOCKED_EXTENSIONS";

    /** 이메일 인증번호 유효 시간(분). 비었거나 1 보다 작으면 10 (POL-037, CR-146) */
    public static final String EMAIL_CODE_TTL_MINUTES = "EMAIL_CODE_TTL_MINUTES";
    /** 인증번호 다시 받기 간격(초). 비었거나 0 보다 작으면 60 (POL-037, CR-146) */
    public static final String EMAIL_CODE_RESEND_SECONDS = "EMAIL_CODE_RESEND_SECONDS";
    /** 인증번호를 틀릴 수 있는 횟수. 비었거나 1 보다 작으면 5 (POL-037, CR-146) */
    public static final String EMAIL_CODE_MAX_ATTEMPTS = "EMAIL_CODE_MAX_ATTEMPTS";
    /** 이메일 하나에 하루(서울 날짜) 보낼 수 있는 인증번호 수. 비었거나 1 보다 작으면 10 (POL-037, CR-146) */
    public static final String EMAIL_CODE_DAILY_LIMIT = "EMAIL_CODE_DAILY_LIMIT";
    /** 인증번호 확인 뒤 가입을 마쳐야 하는 시간(분). 비었거나 1 보다 작으면 30 (POL-037, CR-146) */
    public static final String EMAIL_CODE_VERIFIED_MINUTES = "EMAIL_CODE_VERIFIED_MINUTES";
    /** SNS 에서 돌아와 가입 화면을 쓸 수 있는 시간(분). 비었거나 1 보다 작으면 30 (POL-038, CR-146) */
    public static final String SNS_SIGNUP_TICKET_MINUTES = "SNS_SIGNUP_TICKET_MINUTES";
    /** SNS 에서 돌아와 로그인을 마칠 시간(초). 비었거나 1 보다 작으면 60 (POL-038, CR-146) */
    public static final String SNS_LOGIN_TICKET_SECONDS = "SNS_LOGIN_TICKET_SECONDS";

    /** 이메일 하나에 하루(서울 날짜) 올릴 수 있는 사업자등록증 수. 비었거나 1 보다 작으면 5 (POL-049, CR-228) */
    public static final String SIGNUP_CHECK_DAILY_LIMIT = "SIGNUP_CHECK_DAILY_LIMIT";
    /** 확인 하나로 국세청을 조회할 수 있는 수. 비었거나 1 보다 작으면 10 (POL-049, CR-228) */
    public static final String SIGNUP_CHECK_NTS_ATTEMPTS = "SIGNUP_CHECK_NTS_ATTEMPTS";
    /** 가입 화면이 등록증 읽기를 기다리는 시간(초). 비었거나 1 보다 작으면 60 (POL-049, CR-228) */
    public static final String SIGNUP_CHECK_READ_WAIT_SECONDS = "SIGNUP_CHECK_READ_WAIT_SECONDS";
    /** 가입으로 이어지지 않은 확인을 보관하는 시간. 비었거나 1 보다 작으면 24 (POL-049, CR-228) */
    public static final String SIGNUP_CHECK_KEEP_HOURS = "SIGNUP_CHECK_KEEP_HOURS";
    /** 사업자등록증 파일 크기 상한(MB). 비었거나 1 보다 작으면 10 (POL-049, CR-228) */
    public static final String SIGNUP_CHECK_MAX_FILE_MB = "SIGNUP_CHECK_MAX_FILE_MB";

    /** 고객 화면 사진으로 받는 형식(쉼표로 나눔). 비어 있으면 image/jpeg,image/png (POL-039, CR-153) */
    public static final String SITE_PHOTO_ALLOWED_TYPES = "SITE_PHOTO_ALLOWED_TYPES";
    /** 고객 화면 사진 한 장 무게 상한(MB). 비었거나 1 보다 작으면 20 (POL-039, CR-153) */
    public static final String SITE_PHOTO_MAX_UPLOAD_MB = "SITE_PHOTO_MAX_UPLOAD_MB";
    /** 고객 화면 사진 원본 화소 수 상한(백만 화소). 비었거나 1 보다 작으면 50 (POL-039, CR-153) */
    public static final String SITE_PHOTO_MAX_MEGAPIXELS = "SITE_PHOTO_MAX_MEGAPIXELS";
    /** 고객 화면 사진 가로 최소. 비었거나 1 보다 작으면 1000 (POL-039, CR-153) */
    public static final String SITE_PHOTO_MIN_WIDTH = "SITE_PHOTO_MIN_WIDTH";
    /** 고객 화면 사진 저장 가로. 비었거나 1 보다 작으면 1600 (POL-039, CR-153) */
    public static final String SITE_PHOTO_SAVE_WIDTH = "SITE_PHOTO_SAVE_WIDTH";
    /** 고객 화면 사진 저장 무게 목표(KB). 비었거나 1 보다 작으면 400 (POL-039, CR-153) */
    public static final String SITE_PHOTO_SAVE_MAX_KB = "SITE_PHOTO_SAVE_MAX_KB";

    /** 수집 때 PIEE 입찰서류 받기를 건다. false 가 아니면 켠다 (POL-040, CR-160) */
    public static final String PIEE_FETCH_ENABLED = "PIEE_FETCH_ENABLED";
    /** PIEE 공개 공고 주소. {solNo} 자리에 공고번호. 비어 있으면 받지 않는다 (POL-040, CR-160) */
    public static final String PIEE_NOTICE_URL = "PIEE_NOTICE_URL";
    /** PIEE 입찰서류 압축 무게 상한(MB). 비었거나 1 보다 작으면 1024 (POL-040, CR-160) */
    public static final String PIEE_MAX_ZIP_MB = "PIEE_MAX_ZIP_MB";
    /** PIEE 입찰서류 한 번 받기 시간 상한(초). 비었거나 1 보다 작으면 900 (POL-040, CR-160) */
    public static final String PIEE_TIMEOUT_SECONDS = "PIEE_TIMEOUT_SECONDS";
    /** PIEE 받기 전에 그 공고의 SAM 첨부를 기다리는 상한(분). 비었거나 1 보다 작으면 10 (POL-040, CR-160) */
    public static final String PIEE_SAM_WAIT_MINUTES = "PIEE_SAM_WAIT_MINUTES";
    /** Pwin 팩터 가중치(팩터:가중치, 쉼표로 나눔). 일곱 팩터가 다 있지 않거나 합이 100 이 아니면 초기값 (POL-041, CR-170) */
    public static final String BID_PWIN_WEIGHTS = "BID_PWIN_WEIGHTS";
    /** Pwin 판정 문턱(Strong Go, 조건부 Go, Weak 순). 내림차순이 아니면 초기값 70,50,30 (POL-041, CR-170) */
    public static final String BID_PWIN_THRESHOLDS = "BID_PWIN_THRESHOLDS";

    /** SAM 키 유효 일수. 비었거나 1 보다 작으면 90 (POL-044, CR-203) */
    public static final String SAM_KEY_VALID_DAYS = "SAM_KEY_VALID_DAYS";
    /** SAM 키 교체 임박 알림을 보내는 날(만료 며칠 전, 쉼표로 나눔). 비어 있거나 읽을 수 없으면 보내지 않음 (POL-044, CR-203) */
    public static final String SAM_KEY_ALERT_DAYS = "SAM_KEY_ALERT_DAYS";
    /** 키 교체 창의 SAM.gov 키 발급 화면 주소. 비면 단추를 숨기고 안내 그림만 보인다 (POL-044, CR-203) */
    public static final String SAM_KEY_ISSUE_URL = "SAM_KEY_ISSUE_URL";

    /** 정부 양식 입력에서 값 하나의 글자 수 상한. 비었거나 1 보다 작으면 500 (POL-050, CR-229) */
    public static final String FORM_INPUT_MAX_LENGTH = "FORM_INPUT_MAX_LENGTH";

    private SettingKey() {
    }
}
