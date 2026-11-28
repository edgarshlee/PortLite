const params = new URLSearchParams(location.search)
const concept = params.get('concept') === 'codex-2' ? 'codex-2' : 'codex-1'
const isDesk = concept === 'codex-2'
const isAllocation = params.get('screen') === 'allocation'
const app = document.querySelector('#app')
document.documentElement.dataset.concept = concept
document.title = (isAllocation ? '품목 배정' : '발주 목록') + ' | PortLite'

const paths = {
  brand: '<path d="M3 14h18l-3 5H6l-3-5Zm4 0V8h10v6M10 8V4h4v4M2 22h20"/>',
  grid: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>',
  order: '<rect x="5" y="5" width="14" height="16" rx="2"/><rect x="9" y="3" width="6" height="4" rx="1"/><path d="M9 12h6m-6 4h6"/>',
  box: '<path d="m12 3 9 5v8l-9 5-9-5V8l9-5Zm0 9v9m-9-13 9 4 9-4M7.5 5.5l9 4.5"/>',
  ship: '<path d="M5 12V7h14v5m-7-8v3m-9 7 9-4 9 4-3 5H6l-3-5Zm0 8h18"/>',
  quote: '<path d="M6 3h8l4 4v14H6V3Zm8 0v5h4m-9 5h6m-6 4h6"/>',
  search: '<circle cx="10.5" cy="10.5" r="5.5"/><path d="m15 15 4 4"/>',
  chevron: '<path d="m9 6 6 6-6 6"/>',
  arrow: '<path d="M4 12h15m-6-6 6 6-6 6"/>',
  check: '<path d="m5 12 4 4 10-10"/>',
}

function icon(name) {
  return '<svg aria-hidden="true" class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round">' + paths[name] + '</svg>'
}

const orders = [
  { id: '0048', supplier: 'Shanghai Apex Components', route: 'CNSHA', dest: 'USLAX', due: '11.24', assigned: 840, total: 1200, status: '출고 확정', lines: 4 },
  { id: '0047', supplier: 'Suzhou Meridian Tools', route: 'CNSHA', dest: 'USLAX', due: '11.25', assigned: 480, total: 480, status: '출고 확정', lines: 2 },
  { id: '0046', supplier: 'Busan Hanseong Parts', route: 'KRPUS', dest: 'USLAX', due: '11.26', assigned: 0, total: 320, status: '등록', lines: 3 },
  { id: '0045', supplier: 'Ningbo Harbor Works', route: 'CNNGB', dest: 'USLGB', due: '11.26', assigned: 240, total: 600, status: '출고 확정', lines: 5 },
  { id: '0044', supplier: 'Shanghai Lumen Electric', route: 'CNSHA', dest: 'USLAX', due: '11.27', assigned: 300, total: 300, status: '출고 확정', lines: 2 },
  { id: '0043', supplier: 'Incheon Daehan Systems', route: 'KRINC', dest: 'USLGB', due: '11.28', assigned: 0, total: 280, status: '등록', lines: 2 },
  { id: '0042', supplier: 'Yantian Nova Materials', route: 'CNYTN', dest: 'USLAX', due: '11.28', assigned: 560, total: 800, status: '출고 확정', lines: 4 },
  { id: '0041', supplier: 'Busan Seojin Industries', route: 'KRPUS', dest: 'USSAV', due: '—', assigned: 0, total: 240, status: '취소', lines: 3 },
]
const cargo = [
  { sku: 'APX-420', name: '알루미늄 하우징', ordered: 500, assigned: 360 },
  { sku: 'APX-108', name: '스테인리스 브래킷', ordered: 300, assigned: 180 },
  { sku: 'APX-240', name: '전원 모듈', ordered: 240, assigned: 180 },
  { sku: 'APX-016', name: '케이블 어셈블리', ordered: 160, assigned: 120 },
]
const timeline = [
  ['공급사 출고', '11.24 · Shanghai Apex Components', '완료'],
  ['선적항 반입', '11.26 · 상하이 양산 터미널', '완료'],
  ['출항', '11.28 예정 · 상하이', '다음 단계'],
  ['도착', '12.12 예정 · 로스앤젤레스', '예정'],
  ['인도', '12.14 예정 · 수하인 창고', '예정'],
]
const ports = { CNSHA: '상하이', USLAX: '로스앤젤레스', KRPUS: '부산', CNNGB: '닝보', USLGB: '롱비치', KRINC: '인천', CNYTN: '옌톈', USSAV: '서배너' }
const allStatuses = ['전체', '출고 확정', '등록', '취소']
const number = value => value.toLocaleString('ko-KR')
const po = order => 'PO-2026-' + order.id
const url = (screen, order) => '?concept=' + concept + '&screen=' + screen + (order ? '&po=' + order.id : '')
let selected = isAllocation ? orders[0] : (orders.find(order => order.id === params.get('po')) ?? orders[0])
let filter = '전체'
let query = ''
let detailTab = '품목'
let draft = cargo.map(line => line.assigned)
let saved = [...draft]

function badge(status) {
  const tone = ['출고 확정', '승인됨', '완료'].includes(status) ? 'good' : status === '다음 단계' ? 'next' : ''
  return '<span class="badge ' + tone + '">' + status + '</span>'
}

function progress(order) {
  const percent = Math.round(order.assigned / order.total * 100)
  return '<span class="progress"><progress max="100" value="' + percent + '" aria-label="배정률 ' + percent + '%"></progress><span>' + percent + '%</span></span>'
}

function route(origin, dest, extended = false) {
  return `<div class="route ${extended ? 'route-extended' : ''}">
    <span><b>${origin}</b>${extended ? '<small>' + ports[origin] + '</small>' : ''}</span>
    <span class="route-track" aria-hidden="true"></span>
    <span><b>${dest}</b>${extended ? '<small>' + ports[dest] + '</small>' : ''}</span>
  </div>`
}

function navigation() {
  return `<header class="shell-nav">
    <a class="brand" aria-label="PortLite 발주 목록" href="${url('orders')}"><span class="brand-mark">${icon('brand')}</span>PortLite</a>
    <nav aria-label="업무 메뉴">
      <span class="nav-item unavailable">${icon('grid')}개요</span>
      <a class="nav-item" href="${url('orders')}" ${!isAllocation ? 'aria-current="page"' : ''}>${icon('order')}발주</a>
      <a class="nav-item" href="${url('allocation')}" ${isAllocation ? 'aria-current="page"' : ''}>${icon('box')}부킹</a>
      <span class="nav-item unavailable">${icon('ship')}선적</span>
      <span class="nav-item unavailable">${icon('quote')}견적</span>
    </nav>
    <div class="account"><span class="avatar" aria-hidden="true">PL</span><div><b>PortLite 포워딩</b><small>운영자</small></div></div>
  </header>`
}

function heading() {
  return `<header class="page-head">
    ${isAllocation ? `<div class="breadcrumb"><a href="${url('orders')}">발주 목록</a>${icon('chevron')}<span>부킹 BK-2026-0063</span></div>` : ''}
    <div class="title-line"><div>
      <h1>${isAllocation ? '품목 배정' : '발주 목록'}</h1>
      <p>${isAllocation ? 'BK-2026-0063 · SH-2026-0039' : '발주별 출고 상태와 부킹 배정 수량을 확인합니다.'}</p>
    </div>${isAllocation ? badge('승인됨') : `<a class="button primary" href="${url('allocation')}">${icon('box')}부킹 품목 배정</a>`}</div>
  </header>`
}

function searchControls() {
  return `<section class="search-controls" aria-label="발주 검색과 필터">
    <div class="filters" aria-label="발주 상태">
      ${allStatuses.map(status => `<button type="button" data-filter="${status}" aria-pressed="${status === filter}">${status} <span>${status === '전체' ? orders.length : orders.filter(order => order.status === status).length}</span></button>`).join('')}
    </div>
    <label class="search">${icon('search')}<input type="search" id="search" aria-label="발주번호 또는 공급사 검색" placeholder="발주번호 또는 공급사 검색"></label>
  </section>`
}

function orderList(list) {
  if (!list.length) return '<p class="empty">검색 조건에 맞는 발주가 없습니다.</p>'
  if (isDesk) {
    return `<div class="table-scroll" tabindex="0" role="region" aria-label="발주 표">
      <table class="orders-table"><thead><tr>
        <th scope="col">발주번호 / 공급사</th><th scope="col" class="route-col">항로</th><th scope="col" class="due-col">출고일</th><th scope="col">상태</th><th scope="col">배정 진행</th>
      </tr></thead><tbody>
      ${list.map(order => `<tr class="${order === selected ? 'selected' : ''}">
        <td><button class="order-select" data-order="${order.id}" aria-pressed="${order === selected}">${po(order)}</button><small>${order.supplier}</small>
          <small class="row-meta-mobile">${order.route} · ${order.dest} / ${order.due}</small></td>
        <td class="route-col">${route(order.route, order.dest)}</td><td class="due-col nowrap">${order.due}</td><td>${badge(order.status)}</td>
        <td>${progress(order)}<small>${number(order.assigned)} / ${number(order.total)}개</small></td>
      </tr>`).join('')}
      </tbody></table>
    </div>`
  }
  return `<ul class="queue-list">${list.map(order => `<li><button type="button" data-order="${order.id}" aria-pressed="${order === selected}">
    <span class="queue-line"><b>${po(order)}</b>${badge(order.status)}</span>
    <small>${order.supplier}</small>
    <span class="queue-line queue-sub"><span>${order.route} · ${order.dest}</span>${progress(order)}</span>
  </button></li>`).join('')}</ul>`
}

function detail(order) {
  const first = order === orders[0]
  const tabs = ['품목', '부킹']
  return `<header class="panel-head">
    <div class="split"><h2>${po(order)}</h2>${badge(order.status)}</div>
    <p>${order.supplier}</p>
  </header>
  <dl class="facts detail-facts">
    <div><dt>출고일</dt><dd>${order.due === '—' ? order.due : '2026.' + order.due}</dd></div>
    <div><dt>품목</dt><dd>${order.lines}종</dd></div>
    <div><dt>미배정 수량</dt><dd>${number(order.total - order.assigned)}개</dd></div>
  </dl>
  <div class="assignment">
    <div class="split"><b>배정 수량</b><span>${number(order.assigned)} / ${number(order.total)}개</span></div>${progress(order)}
  </div>
  <div class="detail-tabs" aria-label="발주 상세 보기">${tabs.map(tab => `<button type="button" data-tab="${tab}" aria-pressed="${detailTab === tab}">${tab}</button>`).join('')}</div>
  ${detailTab === '부킹'
    ? `<div class="tab-body">${first ? '<p><b>BK-2026-0063</b><br><small>SH-2026-0039 · FCL 40HC</small></p><a class="button primary" href="' + url('allocation') + '">품목 배정 보기 ' + icon('arrow') + '</a>' : '<p>이 발주의 부킹 상세는 시안에 포함되지 않았습니다.</p>'}</div>`
    : first ? (isDesk ? detailCompact() : detailTable()) : '<p class="empty">이 발주의 품목 상세는 시안에 포함되지 않았습니다.</p>'}
  ${first && detailTab === '품목' ? `<footer class="panel-foot"><span>연결 부킹 <b>BK-2026-0063</b></span><a class="text-link" href="${url('allocation')}">품목 배정 보기 ${icon('arrow')}</a></footer>` : ''}`
}

function detailTable() {
  return `<div class="table-scroll" tabindex="0" role="region" aria-label="발주 품목 표">
    <table><thead><tr><th scope="col">품목 / SKU</th><th scope="col" class="num">발주</th><th scope="col" class="num">배정</th><th scope="col" class="num">잔량</th></tr></thead>
    <tbody>${cargo.map(line => `<tr><td><b>${line.name}</b><small>${line.sku}</small></td><td class="num">${number(line.ordered)}</td><td class="num">${number(line.assigned)}</td><td class="num"><b>${number(line.ordered - line.assigned)}</b></td></tr>`).join('')}</tbody></table>
  </div>`
}

function detailCompact() {
  return `<ul class="compact-items">${cargo.map(line => `<li class="split"><span><b>${line.name}</b><small>${line.sku}</small></span><span class="compact-value"><b>${number(line.assigned)}</b> / ${number(line.ordered)}개</span></li>`).join('')}</ul>`
}

function mapPanel() {
  if (selected !== orders[0] && !isAllocation) {
    return '<section class="map-panel panel"><header class="panel-head"><h2>항로</h2></header><div class="map-route">' + route(selected.route, selected.dest, true) + '</div></section>'
  }
  const showDetails = !isDesk || !isAllocation
  return `<section class="map-panel panel" aria-label="항로 개요">
    ${showDetails ? '<header class="panel-head"><h2>항로 개요</h2><p>FCL · 40HC × 1</p></header>' : ''}
    <div class="map"><img src="route-map.svg" alt="상하이에서 북태평양을 건너 로스앤젤레스로 이어지는 개략 항로">
      <span class="map-label origin">CNSHA</span><span class="map-label dest">USLAX</span><span class="map-ocean">북태평양</span>
    </div>
    ${showDetails ? `<div class="map-route">${route('CNSHA', 'USLAX', true)}
      <div class="split map-dates"><span>11.28 출항 예정</span><span>12.12 도착 예정</span></div>
    </div>` : ''}
  </section>`
}

function milestones() {
  return `<section class="panel milestones-panel" aria-labelledby="milestones-label">
    <header class="panel-head split"><h2 id="milestones-label">운송 마일스톤</h2><span class="subtext">2 / 5 완료</span></header>
    <ol class="timeline">${timeline.map(([label, date, state]) => `<li class="${state === '완료' ? 'complete' : state === '다음 단계' ? 'next-step' : ''}">
      <span class="milestone-dot" aria-hidden="true">${state === '완료' ? icon('check') : ''}</span>
      <div class="milestone-content"><div class="split"><b>${label}</b><span class="stage-state">${state}</span></div><small>${date}</small></div>
    </li>`).join('')}</ol>
  </section>`
}

function allocationForm() {
  return `<form class="panel allocation-panel" id="allocation" novalidate>
    <header class="panel-head"><h2>배정 수량</h2><p>${po(orders[0])} · Shanghai Apex Components</p></header>
    <div class="allocation-help">${icon('box')}<span>이 부킹에 실을 수량을 입력하세요. 0을 입력하면 해당 품목의 배정을 해제합니다.</span></div>
    <div class="table-scroll" tabindex="0" role="region" aria-label="배정 수량 표">
      <table><thead><tr><th scope="col">품목 / SKU</th><th scope="col" class="num">배정 가능</th><th scope="col" class="num">이 부킹 수량</th></tr></thead>
      <tbody>${cargo.map((line, i) => `<tr><td><b>${line.name}</b><small>${line.sku}</small></td><td class="num">${number(line.ordered)}개</td>
        <td class="num"><input class="quantity" inputmode="numeric" name="quantity" aria-label="${line.name} 배정 수량" value="${draft[i]}"></td></tr>`).join('')}</tbody></table>
    </div>
    <dl class="summary-strip"><div><dt>전체 수량</dt><dd>1,200개</dd></div><div><dt>이 부킹 배정</dt><dd id="total">840개</dd></div><div><dt>미배정 수량</dt><dd id="remaining">360개</dd></div></dl>
    <footer class="panel-foot allocation-foot"><span role="status" id="feedback">저장된 배정 840개</span><div><button class="button" type="reset">되돌리기</button><button class="button primary" type="submit">${icon('check')}배정 저장</button></div></footer>
  </form>`
}

function allocationQueue() {
  return `<section class="panel queue"><header class="panel-head"><h2>출고 확정 발주</h2><p>CNSHA · USLAX</p></header>
    <ul class="queue-list allocation-queue">${[orders[0], orders[1], orders[4]].map((order, i) => `<li><div class="${i === 0 ? 'queue-current' : ''}">
      <div class="queue-line"><b>${po(order)}</b>${i === 0 ? badge('편집 중') : ''}</div><small>${order.supplier}</small>
      <span class="queue-line queue-sub"><span>${order.lines}종 · ${number(order.total)}개</span></span>
    </div></li>`).join('')}</ul></section>`
}

function bookingStrip() {
  return `<section class="booking-strip panel" aria-label="부킹 요약">
    ${route('CNSHA', 'USLAX', true)}
    <dl class="facts"><div><dt>출항 예정</dt><dd>11.28</dd></div><div><dt>도착 예정</dt><dd>12.12</dd></div><div><dt>컨테이너</dt><dd>40HC × 1</dd></div></dl>
  </section>`
}

function orderScreen() {
  return `${isDesk ? searchControls() : ''}<div class="workspace orders-workspace">
    <section class="panel queue" aria-label="발주 목록">
      ${isDesk ? '<header class="panel-head split"><h2>전체 발주</h2><span class="subtext" id="count">8건</span></header>' : '<header class="panel-head split"><h2>전체 발주</h2><span class="subtext" id="count">8건</span></header>' + searchControls()}
      <div id="results">${orderList(orders)}</div>
    </section>
    <section class="panel order-detail" id="detail" aria-label="선택한 발주 상세">${detail(selected)}</section>
    ${isDesk ? '' : '<aside id="context">' + mapPanel() + '</aside>'}
  </div>`
}

function allocationScreen() {
  return `${isDesk ? bookingStrip() : ''}<div class="workspace allocation-workspace">${isDesk ? '' : allocationQueue()}
    ${allocationForm()}
    <aside class="context-stack">${isDesk ? milestones() + mapPanel() : mapPanel() + milestones()}</aside>
  </div>`
}

app.innerHTML = `${navigation()}<main id="main" tabindex="-1">${heading()}${isAllocation ? allocationScreen() : orderScreen()}</main>`

function refreshOrders() {
  const visible = orders.filter(order => (filter === '전체' || order.status === filter)
    && [po(order), order.supplier].some(value => value.toLowerCase().includes(query)))
  document.querySelector('#results').innerHTML = orderList(visible)
  document.querySelector('#count').textContent = visible.length + '건'
}

if (isAllocation) {
  const form = document.querySelector('#allocation')
  const feedback = document.querySelector('#feedback')
  const quantities = [...form.elements.namedItem('quantity')]
  function updateDraft() {
    let invalid = false
    draft = quantities.map((input, i) => {
      const value = Number(input.value)
      const valid = /^\d+$/.test(input.value) && value <= cargo[i].ordered
      input.setAttribute('aria-invalid', String(!valid))
      invalid ||= !valid
      return value
    })
    const total = draft.reduce((sum, amount) => sum + amount, 0)
    document.querySelector('#total').textContent = invalid ? '—' : number(total) + '개'
    document.querySelector('#remaining').textContent = invalid ? '—' : number(1200 - total) + '개'
    feedback.textContent = invalid ? '배정 가능 범위의 정수를 입력하세요.' : '저장된 배정 ' + number(saved.reduce((a, b) => a + b, 0)) + '개'
    form.querySelector('[type="submit"]').disabled = invalid
  }
  form.addEventListener('input', updateDraft)
  form.addEventListener('reset', event => {
    event.preventDefault()
    quantities.forEach((input, i) => { input.value = saved[i] })
    updateDraft()
  })
  form.addEventListener('submit', event => {
    event.preventDefault()
    saved = [...draft]
    feedback.textContent = '시안에서 배정 수량을 저장했습니다.'
  })
} else {
  document.querySelector('#search').addEventListener('input', event => {
    query = event.currentTarget.value.trim().toLowerCase()
    refreshOrders()
  })
  app.addEventListener('click', event => {
    const button = event.target.closest('button')
    if (!button) return
    if (button.dataset.filter) {
      filter = button.dataset.filter
      document.querySelectorAll('[data-filter]').forEach(item => item.setAttribute('aria-pressed', String(item === button)))
      refreshOrders()
    }
    if (button.dataset.order) {
      selected = orders.find(order => order.id === button.dataset.order)
      detailTab = '품목'
      refreshOrders()
      document.querySelector('[data-order="' + selected.id + '"]').focus({ preventScroll: true })
      document.querySelector('#detail').innerHTML = detail(selected)
      if (!isDesk) document.querySelector('#context').innerHTML = mapPanel()
    }
    if (button.dataset.tab) {
      detailTab = button.dataset.tab
      document.querySelector('#detail').innerHTML = detail(selected)
      document.querySelector('[data-tab="' + detailTab + '"]').focus({ preventScroll: true })
    }
  })
}
