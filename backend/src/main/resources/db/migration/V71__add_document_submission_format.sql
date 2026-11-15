-- CR-173 4회차 문서 서식 (BIZ-152, POL-046). 문서마다 목차 설계가 정한 서식을 두고, 빈 값은 아래 기본값으로 그린다.
-- 기본값을 문서에 저장하지 않아 기본값을 바꾸면 다음 내보내기부터 바뀐다
ALTER TABLE bid_documents ADD COLUMN submission_format_json JSON NULL;

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('DOC_FORMAT_PAGE_SIZE', 'LETTER', '문서 서식 기본 용지(LETTER 나 A4)'),
('DOC_FORMAT_MARGIN_INCH', '1.0', '문서 서식 기본 여백(인치, 네 쪽)'),
('DOC_FORMAT_FONT', 'TIMES_NEW_ROMAN', '문서 서식 기본 본문 글꼴(TIMES_NEW_ROMAN, ARIAL, CALIBRI)'),
('DOC_FORMAT_FONT_PT', '12', '문서 서식 기본 본문 크기(pt)'),
('DOC_FORMAT_LINE_SPACING', '1.0', '문서 서식 기본 줄 간격'),
('DOC_FORMAT_FONT_PT_MIN', '8', '문서 서식이 받는 가장 작은 글자 크기(pt)'),
('DOC_FORMAT_FONT_PT_MAX', '14', '문서 서식이 받는 가장 큰 글자 크기(pt)'),
('DOC_FORMAT_MARGIN_INCH_MIN', '0.5', '문서 서식이 받는 가장 좁은 여백(인치)'),
('DOC_FORMAT_MARGIN_INCH_MAX', '1.5', '문서 서식이 받는 가장 넓은 여백(인치)');
