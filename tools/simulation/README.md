# 가상 고객 매일 작성 시뮬레이션

새로 들어온 SAM 공고마다 업종이 맞는 가상 고객사로 공고 분석부터 최종 파일 검사까지 한 건씩 돌리고, 회차마다 풀셋트 지표를 남깁니다. 공고는 상용 수집분만 쓰고 테스트 공고로 복제해 돌리므로 고객 화면과 알림에 나오지 않습니다.

## 가상 고객사

| 순번 | 파일 | 회사 | 돌리는 공고 |
|---|---|---|---|
| 1 | companies/facility.yaml | (주)시뮬시설관리 | 청소, 정비, 점검 용역, 폐기물 수집, 토양 정화 |
| 2 | companies/construction.yaml | (주)시뮬건설 | 활주로, 전기, 통신 같은 공사 |
| 3 | companies/supply.yaml | (주)시뮬상사 | 차량, 보호구, 목재, 가스 같은 물품 납품 |

- 회사 사실은 회사 파일 한 벌에만 적고 서류는 전부 거기서 만듭니다. 서류끼리 인력, 실적, 금액이 어긋나지 않게 하기 위해서입니다
- 실제 회사와 섞이지 않도록 사업자등록번호는 000 으로 시작하고, UEI 와 CAGE 에는 SAM 이 쓰지 않는 글자 O 를 넣고, 전화는 000 번호, 메일은 .example 도메인을 씁니다. 면허, 인증, 보험을 내준 곳은 지어낸 기관입니다
- 모든 쪽 아래에 시험용 가상 문서라는 표기가 들어갑니다
- 틀과 규칙은 companies/_schema.yaml 에 있습니다

## 서류 만들기

```
python3 tools/simulation/render_docs.py            # 세 회사 모두
python3 tools/simulation/render_docs.py facility   # 한 회사만
```

결과는 tools/simulation/out/<회사>/ 에 PDF 10개와 manifest.json 으로 나옵니다(커밋하지 않음). manifest.json 의 category 는 회사 공통 서류함 분류 이름과 같습니다.

| 순번 | 서류 | 서류함 분류 |
|---|---|---|
| 1 | 사업자등록증 | BUSINESS_REGISTRATION |
| 2 | 사업자등록증명(국문, 영문) | BUSINESS_REGISTRATION_CERTIFICATE |
| 3 | Capability Statement | COMPANY_PROFILE |
| 4 | 재무제표 요약 3개 연도 | FINANCIAL_STATEMENT |
| 5 | 인허가증과 인증서 | LICENSE |
| 6 | 핵심 인력 이력서 | OTHER |
| 7 | 과거 실적 | OTHER |
| 8 | 실적 추천인 | OTHER |
| 9 | 장비, 시설, 공급 계약 | OTHER |
| 10 | 보험 증명 | OTHER |

맥의 Google Chrome 과 Pretendard 글꼴, python3 의 jinja2, PyYAML 이 필요합니다.

상용 계정과 서류함은 `python3 tools/simulation/setup_customers.py [회사키]` 로 맞춥니다. 서류함에 없는 서류는 올리고, 회사 파일을 고쳐 다시 작성한 서류는 서류함의 같은 서류를 교체합니다.

## 매일 돌리기

```
python3 tools/simulation/run_daily.py --list                   # 돌릴 공고만 보기
python3 tools/simulation/run_daily.py                          # 새 공고 모두
python3 tools/simulation/run_daily.py --sol W90VN727RA003      # 한 공고만(멈춘 건 다시 이어 하기)
```

- 상용에 수집된 공고 가운데 마감이 3일 넘게 남고 첨부가 있는 것을 고르고, 장부(state/ledger.json)에 없는 것만 돌립니다
- 진행 기록은 state/ledger.json, 로그는 state/logs/<날짜>.log 에 남습니다(커밋하지 않음)
- 가상 고객의 확인 메모는 맥의 claude -p 로 씁니다. 상용 DB 는 tools/testbook/prod_db_cmd.sh 로 읽기만 합니다
- 공고가 요구하는 필수 서류 가운데 서류함에 맞는 것이 없으면, 가상 고객이 그 칸에 낼 가상 문서를 만들어 올립니다(templates/90_slot_document.html.j2, 파일은 state/files/<공고 번호>/). 실제 기관 이름은 쓰지 않고 발급 기관은 SIMUL 로 시작하는 지어낸 이름입니다
- 가상 고객이 결정 조건을 충족하지 못한다고 확인한 건은 실제 고객이라도 입찰할 수 없으므로, 입찰 건을 종료하고 장부에 NO_BID(입찰 불가)로 남깁니다
- 오류로 멈춘 건(장부의 STOPPED)은 다음 날 다시 돌지 않습니다. 원인을 고친 뒤 --sol 로 이어 합니다

맥에서는 launchd 가 매일 01:00 에 돌립니다.

| 순번 | 파일 | 내용 |
|---|---|---|
| 1 | ~/Library/LaunchAgents/com.wjbid.sim-daily.plist | 매일 01:00 실행 |
| 2 | ~/Server/wjbid-sim-daily/run.sh | 답이 되는 Claude 계정을 고른 뒤 run_daily.py 실행 |
| 3 | ~/Library/Logs/wjbid-sim-daily.log | 실행 로그 |

- 앞 회차가 끝나지 않았으면 launchd 는 다음 회차를 띄우지 않습니다
- 멈추려면 `launchctl bootout gui/$(id -u)/com.wjbid.sim-daily`, 다시 걸려면 `launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/com.wjbid.sim-daily.plist`
