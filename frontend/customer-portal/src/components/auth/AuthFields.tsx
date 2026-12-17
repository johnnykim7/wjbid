import type { ComponentProps, ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { Button, Input, Label, Checkbox } from '@therecommerce-develop/ds-ui'
import { Icon } from '../layout/Icon'
import { BUSINESS_REASON, openedOnText, type Agree, type CompanyFieldKey, type CompanyKey } from './authRules'

/** 이메일 가입과 SNS 가입이 같이 쓰는 칸들 (CR-131, CR-146) */

export function EmailTaken() {
  return <>이미 가입된 이메일입니다.<Link to="/login">로그인하기</Link></>
}

export function EmailNotRegistered() {
  return <>가입되지 않은 이메일입니다.<Link to="/register">회원가입</Link></>
}

export function Fld({ id, label, optional, error, hint, ...input }: ComponentProps<typeof Input> & { id: string; label: string; optional?: boolean; error?: ReactNode; hint?: string }) {
  const hintId = `${id}-hint`
  return (
    <div className="fld">
      <Label htmlFor={id} className="wj-reset fl">{label} {optional ? <span className="op">선택</span> : <span className="rq">*</span>}</Label>
      <Input
        id={id}
        className="wj-reset in"
        aria-invalid={error ? true : undefined}
        aria-describedby={error || hint ? hintId : undefined}
        {...input}
      />
      {error ? (
        <div id={hintId} className="hint bad"><Icon name="alert" />{error}</div>
      ) : hint ? (
        <div id={hintId} className="hint">{hint}</div>
      ) : null}
    </div>
  )
}

export function CompanyPart({ no, idPrefix, values, errors, onChange, setRef, children }: {
  /** 사업자등록증 칸 (CR-228) */
  children?: ReactNode
  no: number
  idPrefix: string
  values: Record<CompanyFieldKey, string>
  errors: Partial<Record<CompanyKey, string>>
  onChange: (key: CompanyFieldKey, value: string) => void
  setRef: (key: CompanyKey, el: HTMLElement | null) => void
}) {
  return (
    <div className="part">
      <h2><span className="no">{no}</span>회사 정보</h2>
      {children}
      <div className="cols2">
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('companyName', el)}
          id={`${idPrefix}-company`} label="회사명" autoComplete="organization" placeholder="예: 한빛환경"
          value={values.companyName} onChange={(e) => onChange('companyName', e.target.value)} error={errors.companyName}
        />
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('businessRegistrationNumber', el)}
          id={`${idPrefix}-brn`} label="사업자등록번호" inputMode="numeric" placeholder="123-45-67890"
          value={values.businessRegistrationNumber} onChange={(e) => onChange('businessRegistrationNumber', e.target.value)}
          error={errors.businessRegistrationNumber}
        />
      </div>
      <div className="cols2">
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('representativeName', el)}
          id={`${idPrefix}-ceo`} label="대표자 성명" autoComplete="off" placeholder="예: 김민수" maxLength={100}
          value={values.representativeName} onChange={(e) => onChange('representativeName', e.target.value)} error={errors.representativeName}
        />
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('openedOn', el)}
          id={`${idPrefix}-opened`} label="개업일자" inputMode="numeric" autoComplete="off" placeholder="2019-03-04"
          value={values.openedOn} onChange={(e) => onChange('openedOn', openedOnText(e.target.value))} error={errors.openedOn}
        />
      </div>
      <Fld
        id={`${idPrefix}-address`} label="주소" optional autoComplete="street-address" placeholder="예: 서울특별시 강남구 테헤란로 1, 2층" maxLength={500}
        value={values.address} onChange={(e) => onChange('address', e.target.value)}
      />
      <div className="cols2">
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('contactPerson', el)}
          id={`${idPrefix}-contact`} label="담당자명" autoComplete="name" placeholder="예: 김민수"
          value={values.contactPerson} onChange={(e) => onChange('contactPerson', e.target.value)} error={errors.contactPerson}
        />
        <Fld
          ref={(el: HTMLInputElement | null) => setRef('phone', el)}
          id={`${idPrefix}-phone`} label="전화번호" type="tel" autoComplete="tel" placeholder="010-1234-5678"
          value={values.phone} onChange={(e) => onChange('phone', e.target.value)} error={errors.phone}
        />
      </div>
    </div>
  )
}

/** 바로 가입되지 않은 이유와 관리자 확인 신청 (CR-228). 서버가 준 이유의 첫 번째만 보인다 */
export function NotVerified({ reason, disabled, onRequest }: { reason: string; disabled: boolean; onRequest: () => void }) {
  return (
    <div className="notok" role="alert">
      <div className="why"><Icon name="alert" /><span>{BUSINESS_REASON[reason] ?? BUSINESS_REASON.NTS_UNAVAILABLE}</span></div>
      <p>관리자 확인으로 신청하면 사업자등록증을 확인한 뒤 이메일로 결과를 알려 드립니다.</p>
      <Button type="button" variant="outline" className="wj-reset subb" disabled={disabled} onClick={onRequest}>관리자 확인으로 신청</Button>
    </div>
  )
}

/** 승인 대기로 신청한 뒤 가입 상자 자리에 보이는 안내 (CR-228) */
export function SignupReceived({ email }: { email: string }) {
  return (
    <div className="wj au-pg">
      <div className="au one">
        <div className="card lgn rcv" role="status">
          <span className="rcvi"><Icon name="okc" /></span>
          <h1>가입 신청을 접수했습니다</h1>
          <p className="lead">관리자가 사업자등록증을 확인한 뒤 <b>{email}</b> 로 결과를 알려 드립니다.</p>
          <Link className="bigb o w" to="/">홈으로</Link>
        </div>
      </div>
    </div>
  )
}

/** 가입 동의 (CR-124). 약관·개인정보 필수, 소식 받기 선택 */
export function AgreePart({ no, agree, onChange, error, setRef }: {
  no: number
  agree: Agree
  onChange: (next: Agree) => void
  error?: string
  setRef: (el: HTMLElement | null) => void
}) {
  const allAgreed = agree.terms && agree.privacy && agree.marketing
  const toggleAll = () => onChange({ terms: !allAgreed, privacy: !allAgreed, marketing: !allAgreed })
  return (
    <div className="part">
      <h2><span className="no">{no}</span>약관 동의</h2>
      <div className={`agr${error ? ' bad' : ''}`}>
        <div className="arow aall">
          <Checkbox id="agree-all" className="wj-reset ck" checked={allAgreed} onCheckedChange={toggleAll} />
          <Label htmlFor="agree-all" className="wj-reset atx">전체 동의</Label>
        </div>
        <div className="arow">
          <Checkbox
            ref={(el: HTMLButtonElement | null) => setRef(el)}
            id="agree-terms" className="wj-reset ck" checked={agree.terms}
            onCheckedChange={(c) => onChange({ ...agree, terms: c === true })}
          />
          <Label htmlFor="agree-terms" className="wj-reset atx"><em className="req">[필수]</em>이용약관에 동의합니다</Label>
          <Link to="/terms" target="_blank" rel="noopener">보기<Icon name="cr" /></Link>
        </div>
        <div className="arow">
          <Checkbox
            id="agree-privacy" className="wj-reset ck" checked={agree.privacy}
            onCheckedChange={(c) => onChange({ ...agree, privacy: c === true })}
          />
          <Label htmlFor="agree-privacy" className="wj-reset atx"><em className="req">[필수]</em>개인정보처리방침에 동의합니다</Label>
          <Link to="/privacy" target="_blank" rel="noopener">보기<Icon name="cr" /></Link>
        </div>
        <div className="arow">
          <Checkbox
            id="agree-marketing" className="wj-reset ck" checked={agree.marketing}
            onCheckedChange={(c) => onChange({ ...agree, marketing: c === true })}
          />
          <Label htmlFor="agree-marketing" className="wj-reset atx"><em className="opt">[선택]</em>새 공고·서비스 소식 받기</Label>
        </div>
      </div>
      {error && <div className="hint bad"><Icon name="alert" />{error}</div>}
    </div>
  )
}
