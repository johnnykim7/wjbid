export type FormInputStatus = 'NOT_READY' | 'NOT_APPLICABLE' | 'INCOMPLETE' | 'COMPLETE'

export type FormInputType = 'SIGNATURE' | 'CHOICE' | 'BLANKS' | 'AFTER'

/** 양식 원문 구절 조각. slot 이 있으면 값이 들어갈 자리다 */
export interface FormInputExcerptPart {
  text: string
  slot: number | null
}

export interface FormInputAnswerView {
  leftBlank: boolean
  choice: number | null
  values: string[]
}

export interface FormInputField {
  key: string
  type: FormInputType
  label: string | null
  anchor: string
  excerpt: FormInputExcerptPart[]
  reason: string | null
  page: number
  options: string[]
  slots: string[]
  answer: FormInputAnswerView | null
}

export interface FormInputForm {
  sectionId: string
  title: string
  sourceFile: string | null
  pageFrom: number | null
  pageTo: number | null
  busy: boolean
  answeredCount: number
  totalCount: number
  fields: FormInputField[]
}

export interface FormInputs {
  status: FormInputStatus
  editable: boolean
  maxLength: number
  answeredCount: number
  totalCount: number
  forms: FormInputForm[]
}

/** 저장할 답. leftBlank 가 아니고 choice 와 values 가 모두 비면 그 항목의 답을 지운다 */
export interface FormInputAnswer {
  key: string
  leftBlank: boolean
  choice: number | null
  values: string[] | null
}
