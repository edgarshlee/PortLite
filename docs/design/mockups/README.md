# PortLite 디자인 시안 (A / B / C / D)

오너가 방향을 고르기 위한 정적 HTML 시안입니다. 구현 코드(`frontend/src`)와는 무관합니다.
네 시안 모두 같은 두 화면을 같은 더미 데이터로 그렸습니다.

- `orders.html` — 발주 목록 + 공통 레이아웃/내비 (현재 `/orders`, `OrderListPage`)
- `allocation.html` — 부킹 품목 배정 (현재 `/bookings/:id/allocations`, `BookingAllocationPage`)

더미 데이터는 `frontend/src/orderMock.ts` 시드(PO-2026-0012/0013/0014/0016, BK-000007, SH-000005)에 PO 3건과 항로를 더했습니다.
배정 화면에는 검증 오류 상태(DRV-01에 320 입력, 한도 300)를 일부러 넣어 오류 표현을 비교할 수 있게 했습니다.

각 시안 폴더의 `tokens.css`가 색·타이포·간격 토큰(CSS 변수)이고, `app.css`는 그 토큰만 쓰는 화면 스타일입니다. 라이트 모드 기준.
스크린샷은 `screenshots/`에 있고, `sh shoot.sh`로 다시 만들 수 있습니다(Chrome headless, 1440×960).

| | 발주 목록 | 품목 배정 |
|---|---|---|
| A | ![](screenshots/a-orders.png) | ![](screenshots/a-allocation.png) |
| B | ![](screenshots/b-orders.png) | ![](screenshots/b-allocation.png) |
| C | ![](screenshots/c-orders.png) | ![](screenshots/c-allocation.png) |
| D | ![](screenshots/d-orders.png) | ![](screenshots/d-allocation.png) · 마일스톤 탭 ![](screenshots/d-allocation-milestones.png) |
| **D v2** (최종 방향) | ![](screenshots/d2-orders.png) | ![](screenshots/d2-allocation.png) · 1280px ![](screenshots/d2-allocation-1280.png) · 상태 모음 ![](screenshots/d2-states.png) |

---

## 시안 D v2 · 최종 방향

오너가 D를 골라 고도화한 버전입니다(`d2/`, D는 비교용으로 그대로 둠). 비평과 우선순위는 [`d2/CRITIQUE.md`](d2/CRITIQUE.md), 실제 코드로 옮길 기준(토큰·상태·반응형 규칙)은 [`d2/DESIGN.md`](d2/DESIGN.md)에 있습니다. 주요 변경: 1280px 이하에서 운송 열이 접히는 반응형 규칙, 배정 입력과 운송 마일스톤을 한 화면에(Codex 1의 장점), 지도 열을 항로 요약·마감·마일스톤이 있는 운송 맥락 열로, 상태 모음 페이지(`d2/states.html`), 디자인 시스템 수준 토큰.

---

## 시안 D · Cargo Desk — 차콜 사이드바, 흰 캔버스, 노랑 강조 하나, 목록 | 상세 | 지도 3단 분할

**콘셉트**: 오너가 고른 레퍼런스([Logistics SaaS Platform – Ruslan Kosinov, Behance](https://www.behance.net/gallery/211703305/Logistics-SaaS-Platform-Transportation-Shipping-Load-UX))의 패턴을 해상 포워딩에 맞게 옮긴 시안. 레퍼런스의 로고·이름·화면은 쓰지 않고 패턴만 가져왔습니다.

가져온 패턴과 PortLite에 맞춘 방식:
- 짙은 차콜 사이드바(접기 버튼, 알림 개수 배지) + 둥근 흰 캔버스. 강조색은 노랑 하나(선택된 탭·토글·개수 배지)이고 기본 버튼은 검정.
- 필터 탭에 개수 배지, 넉넉한 라운드(8/12/18px)와 여백.
- 테두리형 알약 상태 배지: 운송 중 파랑, 출고 확정·도착 초록, 선적 예약·승인 대기 황토.
- 발주 목록은 정보 밀도 때문에 카드 대신 **표 유지**. 행을 고르면 오른쪽 상세 패널(탭: 품목 / 배정 부킹 / 서류)이 열리고, 표 안에 배정 진행 막대(시안 C 요소)를 넣었습니다.
- 품목 배정은 **부킹 카드 목록 | 상세 | 지도** 3단. 카드에는 항로 진행선 위 선박 아이콘과 상태 배지가 있습니다. 상세 탭은 배정 품목 / 마일스톤 / 서류이고, 마일스톤은 세로 타임라인(공급사 출고 → 선적항 반입 → 출항 → 도착 → 인도)입니다. 파란 점과 실선은 완료 구간, 점선은 남은 구간입니다. `allocation.html#milestones`로 열면 마일스톤 탭이 보입니다.
- 지도는 정적 SVG 자리표시(지도 라이브러리 없음)입니다.

- 장점: 네 시안 중 가장 "요즘 물류 SaaS"답고 오너 취향과 맞음. 한 화면에서 부킹 선택 → 품목 배정 → 진행 상황 확인까지 이동 없이 끝남. 강조색이 노랑 하나뿐이라 시선이 선택 상태에만 모임. 마일스톤 타임라인은 현재 `Milestones` 컴포넌트(예약·출항·도착)를 자연스럽게 확장한 모양.
- 단점: 3단 분할은 1280px 이하에서 지도 열을 접거나 숨겨야 함(반응형 설계 필요). 넉넉한 여백 때문에 A보다 한 화면에 보이는 행이 적음. 카드 목록은 부킹이 수십 건이 되면 표보다 훑기 어려움. 지도는 실제 위치 데이터가 없어 당분간 장식에 가까움.
- 접근성: 노랑은 배경으로만 쓰고 그 위 글자는 검정(12.7:1). 노랑 계열 상태 배지 글자는 노랑 대신 짙은 황토 `#7a5600`(흰 바탕 6.6:1). 보조 글자 `#6f6f69`도 흰 바탕 5.0:1, 옅은 회색 바탕 4.7:1로 AA를 맞췄습니다.
- 토큰 요약: 바깥 틀·사이드바 `#1b1b1b` / 캔버스 `#fff` / 강조 `#ffd233`(위 글자 `#141414`) / 기본 버튼 `#141414` / 마일스톤·항로 `#2f7cf6` · 글꼴 Pretendard, 본문 14px, 제목 24px · 간격 4·8·12·16·20·28 · 모서리 8/12/18px · 행 높이 52px · 상태 배지: 흰 바탕 + 색 테두리 알약.

---

## 시안 A · Harbor — 남색 사이드바, 흰 캔버스, 코발트 강조의 정석 B2B 콘솔

**콘셉트**: 신뢰감 있는 엔터프라이즈 물류 콘솔. 남색 사이드바 + 상단 바(경로·검색) + KPI 4칸 + 탭 필터가 붙은 단일 표.

- 장점: 가장 익숙하고 안정적이라 바로 "제대로 된 SaaS"로 읽힘. 현재 구조(사이드바 + 패널 + 표)와 가장 가까워 Codex 이식 비용이 제일 낮음. 표 한 장에 PO 전체를 펼치고 다품목 PO는 하위 행으로 보여 밀도가 높음. 배정 화면의 오른쪽 요약 카드가 저장 가능 여부를 분명히 보여줌.
- 단점: 개성이 약함(어디서 본 대시보드). KPI 카드는 데이터가 적을 때 공간만 차지할 수 있음.
- 토큰 요약: 배경 `#f5f7fa` / 표면 `#fff` / 내비 `#0b1f3a` / 강조 `#2357e6` · 글꼴 Pretendard, 본문 14px, 제목 22px · 간격 4·8·12·16·24·32 · 모서리 4/8px · 행 높이 44px · 상태 배지: 점 + 옅은 배경 알약.

## 시안 B · Manifest — 상단 내비, 종이색 캔버스, 먹색 + 신호 주황의 선적 서류 톤

**콘셉트**: 선하증권·적하목록 같은 "서류" 미감. 굵은 먹선과 헤어라인 표, PO·SKU·항구·날짜는 모노 글꼴. 목록과 선택한 발주 상세를 좌우로 나란히(split view).

- 장점: 세 시안 중 가장 개성 있고 물류 도메인다움. 모노 숫자 정렬로 수량 비교가 쉬움. 목록 화면에서 상세로 이동하지 않고 PO 품목·배정 내역을 바로 확인. 현재 앱의 "신호 주황" 정체성을 이어감. 배정 화면은 하단 고정 저장 바로 변경 전후(560 → 880)를 한 줄에 요약.
- 단점: 상단 내비는 메뉴가 늘면 확장성이 떨어짐. 종이색·각진 스타일은 호불호가 갈리고 "Flexport처럼 매끈한" 느낌과는 거리가 있음. 모노 글꼴 남용 시 한글과 섞여 거칠어 보일 수 있음.
- 토큰 요약: 배경 `#f6f4ef` / 표면 `#fffdf9` / 먹 `#1c1b19` / 강조 `#e8590c` · 글꼴 IBM Plex Sans KR + IBM Plex Mono, 본문 14px, 제목 26px · 간격 4·8·12·16·24·40 · 모서리 2/3px · 행 높이 40px · 상태 배지: 테두리 있는 각진 라벨.

## 시안 C · Control Tower — 아이콘 레일 + 보조 내비, 청록 강조, 진행 막대로 상태를 시각화

**콘셉트**: 관제탑처럼 "진행률"을 먼저 보여주는 운영 화면. 아이콘 레일 + 화면별 보조 내비(상태별 개수·저장한 보기), 행마다 상태 색 막대·항로 점선·배정 진행 막대.

- 장점: 배정률·잔량이 막대로 바로 보여 운영자가 "어디가 비었나"를 가장 빨리 찾음. 보조 내비의 개수·저장한 보기가 필터 역할을 겸함. 배정 화면의 스테퍼·행 단위 오류 강조·품목 비중 시각화가 입력 작업에 가장 친절함. 레퍼런스들의 최신 경향(진행률·용량 시각화)과 가장 가까움.
- 단점: 구현 요소가 가장 많음(레일+보조 내비, 진행 막대, 스테퍼, 비중 도식). 카드형 행은 정렬 가능한 표보다 열 비교가 약하고, 데이터가 많아지면 세로로 길어짐. 글자 크기(본문 13px, 보조 11–12px)가 작아 가독성 검증이 필요.
- 토큰 요약: 배경 `#eef1f4` / 표면 `#fff` / 레일 `#0f1720` / 강조 `#0b7a75` + 보조 `#7fc8c2` · 글꼴 Inter + Noto Sans KR + JetBrains Mono, 본문 13px, 제목 20px · 간격 2·6·10·14·20·28 · 모서리 6/10px · 행 높이 36px · 상태 배지: 알약 + 행 왼쪽 색 막대.

---

## 레퍼런스 조사 (Behance / Dribbble)

검색어: logistics dashboard, freight forwarding SaaS, supply chain platform, shipment tracking UI, TMS dashboard.
아래 8개를 실제 화면으로 확인했습니다. 레이아웃·색·배지 같은 패턴만 참고했고 화면을 옮겨 그리지 않았습니다.

| # | 레퍼런스 | 본 것 |
|---|---|---|
| R1 | [Logistics Management SaaS Dashboard – Shasanko Creations (Dribbble)](https://dribbble.com/shots/25964875-Logistics-Management-SaaS-Dashboard-UI-UX-Design) | 다크 + 보라 강조, 왼쪽 사이드바, 역할(Carrier/Driver) 태그 |
| R2 | [Logistics SaaS Dashboard – Shasanko Das (Dribbble)](https://dribbble.com/shots/25425165-Logistics-Saas-Dashboard-Transportation-Shipment-Tracking) | 같은 계열 다크, KPI 카드 4칸 + 차트 |
| R3 | [GPS Tracking & Shipment Dashboard – ElifTech (Dribbble)](https://dribbble.com/shots/25182202-GPS-Tracking-Shipment-Dashboard-for-Logistics-SaaS) | 라이트, 아이콘 레일 + 목록 패널, 지도, 가로 구간 진행선, 적재율 % |
| R4 | [Shipping & Logistic Web App Dashboard UI Kit – Brain Studio (Behance)](https://www.behance.net/gallery/235393059/Shipping-Logistic-Web-App-Dashboard-UI-Kit) | 흰 캔버스, KPI 카드 + 증감 배지, 단일 강조색 |
| R5 | [Construction CRM UX (Slabstack) – UITOP (Behance)](https://www.behance.net/gallery/189379787/SaaS-UIUX-Design-Construction-Supply-Chain-Platform) | 남색 사이드바 + 흰 본문, 절제된 B2B 표 |
| R6 | [Logistics SaaS Platform TMS Dashboard – Ruslan Kosinov (Behance)](https://www.behance.net/gallery/230307873/Logistics-SaaS-Platform-TMS-Transportation-Dashboard-UI) | 라이트 + 초록, 세로 타임라인, 적재율 막대, 지도 위 번호 정류장 |
| R7 | [Freight Management Dashboard Redesign – Ngozi Azubuike (Behance)](https://www.behance.net/gallery/232909843/Freight-Management-Dashboard-Redesign) | 카드 목록 + 지도 split, 대문자 상태 태그, "2줄 카드(핵심 / 보조)", 고정 필터 바 |
| R8 | [Dribbble 태그: Shipment Management](https://dribbble.com/tags/shipment-management) | 경향 확인용: 다크 모드·컨테이너 사진·지도 히어로가 다수 |

### 공통 패턴

- **레이아웃**: 거의 전부 왼쪽 사이드바. 상세 작업은 "목록 + 상세(또는 지도)" 좌우 분할(R3, R7). 상단에 KPI 카드 3–4칸(R2, R4).
- **색**: 업무용은 흰/옅은 회색 캔버스 + 강조색 하나(파랑 R3·R7, 초록 R6, 빨강 R4). 다크 모드는 포트폴리오 연출용이 많음(R1, R2, R8) — 하루 종일 쓰는 운영 화면엔 라이트를 택함.
- **상태 배지**: 옅은 배경의 알약 + 짧은 라벨(R6), 또는 대문자 각진 태그(R7). 색만으로 구분하지 않고 글자를 함께 둠.
- **테이블 밀도**: 포트폴리오 샷은 대체로 밀도가 낮고 카드·차트 위주. 실무형(R5, R7)은 "핵심 정보 1줄 + 보조 정보 1줄"로 정리하고 세부는 펼침(progressive disclosure).
- **타임라인/지도**: 출발→도착을 점선과 양 끝 점으로 표시(R6, R7), 구간 진행선(R3), 세로 이벤트 타임라인(R6), 적재율을 % 막대/트럭 채움으로 표현(R3, R6).
- **타이포**: 기하학적 산세리프, KPI 숫자를 크게, 라벨은 작고 회색. 코드·ID는 굵게 또는 모노.

### 시안별 반영

- **A ← R4, R5**: 남색 사이드바 + 흰 본문 + 단일 강조색, KPI 카드 4칸, 옅은 알약 배지. 표 밀도는 R5처럼 실무형으로 높게.
- **B ← R7 (+ 도메인 서류)**: 목록 + 선택 항목 상세의 좌우 분할, 출발→도착 표기, 각진 상태 태그. 포트폴리오의 장식(사진·지도 히어로)은 빼고 선적 서류의 헤어라인 표로 대체.
- **C ← R3, R6**: 아이콘 레일 + 목록 패널의 2단 내비, 점선과 양 끝 점의 항로, 적재율/진행률 막대(배정 진행·컨테이너 비중 도식으로 응용).

---

## 추천

**(D 추가 후 갱신) D를 추천합니다.** 오너가 고른 레퍼런스 톤이면서도 발주 목록은 표로 남겨 밀도를 지켰고, 배정과 마일스톤을 한 화면에 모아 작업 흐름이 가장 짧습니다.
단, 1280px 이하에서는 지도 열을 접는 반응형 규칙을 먼저 정해야 합니다. 이 비용이 부담되면 A가 차선입니다.

(이전 추천, A~C 기준) **A를 기본으로, C의 진행 막대·항로 점선·행 단위 오류 강조를 가져오는 조합**을 추천합니다.
오너가 말한 "Flexport처럼 세련된 물류 회사" 느낌(흰 캔버스, 남색, 파란 강조, 밀도 높은 표)에 A가 가장 가깝고, 현재 앱 구조와 같아 Codex가 `tokens.css`를 그대로 옮기기 쉽습니다.
C의 시각화 요소는 배정 화면처럼 "얼마나 채웠나"가 핵심인 곳에서만 쓰면 A의 단정함을 해치지 않습니다.
B는 개성은 가장 강하지만 상단 내비 확장성과 호불호 때문에 우선순위를 낮게 봅니다.
