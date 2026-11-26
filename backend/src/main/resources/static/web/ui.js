const shapes = {
  layout:'<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18m-12 0v12"/>', home:'<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>', calendar:'<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M16 3v4M8 3v4M3 10h18m-13 5h3"/>', users:'<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2m20 0v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8"/><circle cx="9" cy="7" r="4"/>', user:'<circle cx="12" cy="7" r="4"/><path d="M5 21v-2a4 4 0 0 1 4-4h6a4 4 0 0 1 4 4v2"/>', userPlus:'<circle cx="9" cy="7" r="4"/><path d="M2 21v-2a4 4 0 0 1 4-4h6a4 4 0 0 1 4 4v2m3-13v6m-3-3h6"/>', clinical:'<rect x="4" y="5" width="16" height="16" rx="2"/><rect x="8" y="3" width="8" height="4" rx="1"/><path d="m7 14 3-3 3 5 2-3h2"/>', wallet:'<path d="M20 8V6a2 2 0 0 0-2-2H5a2 2 0 0 0 0 4h15a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6m19 5h-5a2 2 0 1 0 0 4h5"/>', store:'<path d="M3 10l2-6h14l2 6M3 10v1a3 3 0 0 0 6 0 3 3 0 0 0 6 0 3 3 0 0 0 6 0v-1m-18 0h18M5 14v6h14v-6m-9 6v-5h4v5"/>', bars:'<path d="M3 3v18h18M7 16v-3m5 3V7m5 9v-6"/>', settings:'<circle cx="12" cy="12" r="3"/><path d="m9 3-1 3-3 1-2 4 2 2v4l4 2 3-1 3 1 4-2v-4l2-2-2-4-3-1-1-3z"/>', chevron:'<path d="m9 18 6-6-6-6"/>', left:'<path d="m15 18-6-6 6-6"/>', search:'<circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 4 4"/>', bell:'<path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9m-8 12a2 2 0 0 0 4 0"/>', help:'<circle cx="12" cy="12" r="9"/><path d="M9 9a3 3 0 0 1 6 0c0 2-3 2-3 4m0 3h.01"/>', refresh:'<path d="M20 7v5h-5M4 17v-5h5m-4 .5a7.5 7.5 0 0 1 13-5l2 4m-16 1 2 4a7.5 7.5 0 0 0 13-5"/>', download:'<path d="M12 3v12m-4-4 4 4 4-4M4 16v4h16v-4"/>', up:'<path d="m3 16 6-6 4 4 7-8m-5 0h5v5"/>', down:'<path d="m3 8 6 6 4-4 7 8m-5 0h5v-5"/>', award:'<circle cx="12" cy="8" r="5"/><path d="m8.5 12-2 8 5.5-2 5.5 2-2-8"/>', clock:'<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>', check:'<path d="m5 12 4 4L19 6"/>', list:'<path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01"/>', activity:'<path d="M3 12h4l3-7 4 14 3-7h4"/>', x:'<path d="m6 6 12 12M18 6 6 18"/>', info:'<circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-8h.01"/>', layers:'<path d="m3 8 9-5 9 5-9 5-9-5m0 5 9 5 9-5m-18 5 9 5 9-5"/>'
};

export const icon = (name, klass = '') => `<svg class="icon ${klass}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${shapes[name] || shapes.info}</svg>`;
export const esc = value => String(value ?? '').replace(/[&<>"']/g, char => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
export const numeral = new Intl.NumberFormat('zh-CN');
const currency = new Intl.NumberFormat('zh-CN', {minimumFractionDigits:2,maximumFractionDigits:2});
export const money = value => `¥${currency.format(value || 0)}`;
export const count = value => numeral.format(value || 0);
export const today = () => new Intl.DateTimeFormat('sv-SE', {timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
export function shift(date, delta) { const at = new Date(`${date}T12:00:00Z`); at.setUTCDate(at.getUTCDate() + delta); return at.toISOString().slice(0,10); }
const makeTime = options => new Intl.DateTimeFormat('zh-CN', {timeZone:'Asia/Shanghai', hourCycle:'h23', ...options});
export const time = value => value ? makeTime({hour:'2-digit',minute:'2-digit'}).format(new Date(value)) : '—';
export const dateTime = value => value ? makeTime({month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'}).format(new Date(value)) : '—';
export const selectOptions = (values, selected) => values.map(([value, label]) => `<option value="${esc(value)}"${String(value) === String(selected) ? ' selected' : ''}>${esc(label)}</option>`).join('');
export const tile = (name, tone = '') => `<span class="tile-icon ${tone}">${icon(name)}</span>`;
export const tag = (label, tone = '') => `<span class="tag ${tone}"><i class="dot"></i>${esc(label)}</span>`;
export const avatar = (name, tone = '') => `<span class="avatar ${tone}" aria-hidden="true">${esc(name)}</span>`;
export const action = (name, text, glyph, options = '') => `<button type="button" class="btn ${options}" data-action="${name}">${glyph ? icon(glyph) : ''}${text}</button>`;
export const jump = (page, label = '查看全部') => `<a class="text-btn" href="#${page}">${label} ${icon('chevron')}</a>`;
export const heading = (title, sub, graphic, trailing = '') => `<header class="card-head"><div><h2>${graphic ? icon(graphic) : ''}${title}</h2>${sub ? `<p>${sub}</p>` : ''}</div>${trailing}</header>`;
export const empty = text => `<p class="empty">${esc(text)}</p>`;
export const table = (headers, rows, noRows) => rows.length ? `<div class="table-wrap" tabindex="0" aria-label="数据表格，可横向滚动"><table class="data"><thead><tr>${headers.map(label => `<th scope="col">${label}</th>`).join('')}</tr></thead><tbody>${rows.map(row => `<tr>${row.map(item => `<td>${item}</td>`).join('')}</tr>`).join('')}</tbody></table></div>` : empty(noRows);
export const details = entries => `<dl class="detail-list">${entries.map(([label,value]) => `<dt>${esc(label)}</dt><dd>${esc(value ?? '—')}</dd>`).join('')}</dl>`;
export const growth = (current, previous) => previous > 0 ? (current / previous - 1) * 100 : null;
export function trend(value) {
  if (value == null) return '<span class="trend flat">—</span>';
  if (Math.abs(value) < .05) return '<span class="trend flat">0.0%</span>';
  return `<span class="trend ${value < 0 ? 'down' : ''}">${icon(value < 0 ? 'down' : 'up')}${value > 0 ? '+' : '−'}${Math.abs(value).toFixed(1)}%</span>`;
}
export function progress(value, description) {
  return `<div class="progress" role="progressbar" aria-label="${esc(description)}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${Math.max(0,Math.min(100,Math.round(value)))}"><i style="width:${Math.max(0,Math.min(100,value))}%"></i></div>`;
}
const statuses = {
  UNCONFIRMED:['待确认','orange'], CONFIRMED:['已确认','blue'], CHECKED_IN:['已到诊','green'], COMPLETED:['已完成','teal'], IN_TREATMENT:['就诊中','green'], IN_PROGRESS:['进行中','blue'], PATIENT_CANCELLED:['已取消',''], CLINIC_CANCELLED:['已取消',''], RESCHEDULED:['已改约',''], NO_SHOW:['未到诊','orange'], VOIDED:['已作废',''], PAID:['已结清','green'], UNPAID:['未付款','orange'], PARTIALLY_PAID:['部分付款','blue'], REFUNDED:['已退款','teal']
};
Object.assign(statuses,{PENDING:['待支付','orange'],NO_PAYMENT_DUE:['无需付款','teal'],PARTIALLY_REFUNDED:['部分退款','blue']});
export const status = (value, confirmation) => { const [label,tone] = statuses[value === 'BOOKED' ? confirmation || 'UNCONFIRMED' : value] || [value || '未知','']; return tag(label,tone); };
export function saveFile(filename, content, type) {
  const url = URL.createObjectURL(new Blob([content],{type})); const link = document.createElement('a');
  link.href = url; link.download = filename; link.click(); setTimeout(() => URL.revokeObjectURL(url),1000);
}
export function csv(rows) {
  return '\ufeff' + rows.map(row => row.map(value => {
    const cleaned = typeof value === 'string' && /^\s*[=+\-@]/.test(value) ? "'" + value : String(value ?? '');
    return `"${cleaned.replaceAll('"','""')}"`;
  }).join(',')).join('\r\n');
}
