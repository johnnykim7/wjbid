{/* ⚠️ 법무 검토 필요 — 플레이스홀더 문구 */}
import { Link } from 'react-router-dom'

const SECTIONS = [
  {
    no: '1',
    title: '수집하는 개인정보 항목',
    body: '회사는 서비스 제공을 위해 다음의 항목을 수집합니다: 이메일 주소, 회사명, 사업자등록번호, 사업자등록증 사본, 대표자 성명, 개업일자, 담당자 성명, 연락처(전화·이메일), UEI(Unique Entity Identifier), CAGE Code. 서비스 이용 과정에서 입찰 관련 첨부 서류가 추가로 수집될 수 있습니다.',
  },
  {
    no: '2',
    title: '개인정보의 이용 목적',
    body: '수집된 개인정보는 회원 식별 및 본인 확인, 가입 시 사업자 등록 정보의 진위 확인, 입찰 대행 서비스 제공, 공고 분석·제안서 작성 지원, 요금 청구 및 결제, 서비스 관련 안내·알림 발송, 고객 문의 응대 목적으로만 이용됩니다.',
  },
  {
    no: '3',
    title: '개인정보의 보유 및 이용 기간',
    body: '회사는 이용자의 개인정보를 서비스 이용계약 존속 기간 동안 보유하며, 계약 종료 또는 회원 탈퇴 시 지체 없이 파기합니다. 다만 관계 법령에 따라 보존이 필요한 경우 해당 법령이 정한 기간 동안 보관합니다.',
  },
  {
    no: '4',
    title: '개인정보의 제3자 제공',
    body: '회사는 이용자의 개인정보를 본 방침에 명시한 범위를 초과하여 제3자에게 제공하지 않습니다. 다만 이용자가 사전 동의한 경우, 또는 법령에 의거하거나 수사기관의 적법한 요청이 있는 경우에 한하여 제공할 수 있습니다. 회사는 가입 시 사업자 등록 정보의 진위를 확인하기 위해 국세청 사업자등록정보 진위확인 서비스(공공데이터포털)에 사업자등록번호, 대표자 성명, 개업일자를 조회합니다.',
  },
  {
    no: '5',
    title: '개인정보 처리 위탁',
    body: '회사는 원활한 서비스 제공을 위해 결제 처리, 클라우드 인프라 운영, 알림 발송, 외부 AI 서비스를 이용한 사업자등록증 내용 판독 등 일부 업무를 외부에 위탁할 수 있으며, 위탁 시 수탁자와 위탁 업무 내용을 본 방침을 통해 고지합니다.',
  },
  {
    no: '6',
    title: '이용자의 권리',
    body: '이용자는 언제든지 자신의 개인정보를 조회·수정할 수 있으며, 개인정보의 처리 정지 및 삭제(회원 탈퇴)를 요청할 수 있습니다. 권리 행사는 고객센터를 통해 요청할 수 있으며, 회사는 지체 없이 조치합니다.',
  },
  {
    no: '7',
    title: '개인정보 자동 수집 장치의 설치·운영 및 거부',
    body: '회사는 광고 효과를 측정하기 위해 이용자가 사이트를 방문할 때 쿠키를 이용하여 방문 기록과 광고 유입 정보를 자동으로 수집합니다. 이용자는 웹 브라우저 설정에서 쿠키 저장을 거부하거나 저장된 쿠키를 삭제할 수 있으며, 쿠키 저장을 거부하여도 서비스 이용에는 제한이 없습니다.',
  },
  {
    no: '8',
    title: '행태정보의 수집·이용 및 거부',
    body: '회사는 광고 성과를 분석하기 위해 네이버(주)와 Google LLC가 이용자의 방문 화면, 광고 클릭 기록, 회원가입 및 1:1 문의 완료 여부를 쿠키를 통해 수집하도록 허용합니다. 수집한 정보는 광고 성과 분석에만 이용하며, 이름, 이메일 등 이용자를 알아볼 수 있는 정보는 제공하지 않습니다. 보유 및 이용 기간은 각 사업자의 정책에 따릅니다. 이용자는 웹 브라우저 설정에서 쿠키 저장을 거부하거나, 네이버와 Google의 광고 설정에서 맞춤형 광고를 거부할 수 있습니다.',
  },
]

export default function PrivacyPage() {
  return (
    <div className="flex-1 overflow-y-auto">
      {/* 페이지 헤더 (제목 + 부제 — 전 페이지 통일) */}
      <div className="text-center mb-10 pt-2">
        <h1 className="text-2xl font-bold text-ink">개인정보처리방침</h1>
        <p className="mt-2 text-ink-mute">
          WJbid는 이용자의 개인정보를 소중히 다루며 관계 법령을 준수합니다.
        </p>
      </div>

      <div className="max-w-3xl mx-auto px-6 py-16 max-md:px-0 max-md:pt-2 max-md:pb-4">
        <div className="space-y-6">
          {SECTIONS.map((s) => (
            <div key={s.no} className="bg-white rounded-xl border border-line p-6 max-md:px-4 max-md:py-[18px]">
              <h2 className="text-base font-bold text-ink mb-2">
                {s.no}. {s.title}
              </h2>
              <p className="text-sm text-ink-sub leading-relaxed">{s.body}</p>
            </div>
          ))}
        </div>

        <div className="text-center mt-12">
          <Link to="/" className="text-sm font-semibold text-brand hover:underline">
            ← 홈으로 돌아가기
          </Link>
        </div>
      </div>
    </div>
  )
}
