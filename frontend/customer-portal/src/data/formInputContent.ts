/** 고객 입찰 상세 정부 양식 탭 문구 (CR-229, T3-4 「CR-229: 정부 양식 입력」) */
export const FORM_INPUT_TEXT = {
  tab: '정부 양식',
  guide:
    '정부 양식에서 고객이 정할 항목입니다. 영문과 숫자로 입력하고 저장하면 제출 문서의 같은 자리에 들어갑니다. 적을 내용이 없는 항목은 비워 둠을 선택하세요.',
  complete: '모든 항목을 입력했습니다',
  progress: (total: number, answered: number) => `전체 ${total}개 중 ${answered}개를 입력했습니다`,
  notReady: '문서 작성이 끝나면 양식이 나옵니다',
  notApplicable: '입력할 정부 양식이 없습니다',
  loadError: '정부 양식을 불러오지 못했습니다',
  retry: '다시 시도',
  source: (file: string, from: number | null, to: number | null) =>
    from == null ? file : `${file} ${to == null || to === from ? from : `${from}~${to}`}쪽`,
  page: (page: number) => `${page}쪽`,
  busy: '지금 다시 작성하고 있습니다',
  leftBlank: '비워 둠',
  signature: '출력한 뒤 적는 항목입니다',
  hangul: '영문과 숫자로 입력하세요',
  tooLong: (max: number) => `${max}자까지 입력할 수 있습니다`,
  changed: (count: number) => `바꾼 항목 ${count}개`,
  noChange: '바꾼 항목이 없습니다',
  save: '저장',
  saving: '저장 중',
  saved: '저장했습니다',
  saveError: '저장하지 못했습니다. 잠시 뒤 다시 저장하세요',
  locked: '확정된 건의 양식은 바꿀 수 없습니다',
  sectionBusy: '지금 다시 작성하고 있는 양식입니다. 작성이 끝난 뒤 저장하세요',
  invalid: '양식이 바뀌었습니다. 화면을 다시 불러온 뒤 입력하세요',
} as const
