import { action, avatar, count, empty, esc, growth, heading, icon, jump, money, progress, selectOptions, shift, status, table, tile, time, today, trend } from './ui.js';

export const metrics = [['revenue','营业额','wallet'],['visits','就诊人数','users'],['appointments','预约人数','calendar'],['new','新增患者','userPlus']];

const sum = (rows,key) => rows.reduce((total,row) => total + Number(row[key] || 0),0);
export function aggregate(report) {
  const {date,days,stores,schedule,arrivals,revenue,reviews,demoPayments = []} = report;
  const dates = Array.from({length:days}, (_,index) => shift(date,index+1-days));
  const start = dates[0];
  const net = day => sum(revenue.filter(row => row.day === day),'revenue');
  const actual = day => {
    const scheduled = schedule.filter(row => row.day === day), signed = arrivals.filter(row => row.day === day);
    const payments = demoPayments.filter(row => row.day === day);
    const netRevenue = net(day), demoPaymentAmount = sum(payments,'amount');
    return {day,revenue:netRevenue + demoPaymentAmount,netRevenue,visits:sum(signed,'visits'),appointments:sum(scheduled,'appointments'),new:sum(signed,'new'),pending:sum(scheduled,'pending'),
      demoPaymentAmount,demoPaymentCount:sum(payments,'count')};
  };
  const points = dates.map(actual);
  const ranking = stores.map(store => {
    const rows = revenue.filter(row => row.clinicId === store.id);
    const payments = demoPayments.filter(row => row.clinicId === store.id);
    const netRevenue = sum(rows.filter(row => row.day >= start),'revenue');
    const now = netRevenue + sum(payments.filter(row => row.day >= start),'amount');
    const prior = sum(rows.filter(row => row.day < start),'revenue') + sum(payments.filter(row => row.day < start),'amount');
    const target = store.target == null ? null : Number(store.target);
    return {...store, revenue:now,netRevenue,target, achieved:target ? now/target*100 : null, change:growth(now,prior)};
  }).sort((first,second) => second.revenue - first.revenue);
  const doctors = new Map();
  for (const row of revenue.filter(entry => entry.day >= start)) {
    const key = `${row.clinicId}/${row.doctorId}`;
    if (!doctors.has(key)) doctors.set(key,{name:row.doctorName,clinic:stores.find(store => store.id === row.clinicId)?.name,revenue:0});
    doctors.get(key).revenue += Number(row.revenue);
  }
  const tasks = [
    {name:'待确认预约',value:actual(date).pending,page:'appointments',glyph:'clock',tone:'orange',filter:'PENDING'},
    {name:'账单待复核',value:sum(reviews,'count'),page:'billing',glyph:'wallet',tone:'',filter:'REVIEW'},
    {name:'门店季度报表',value:stores.length,page:'reports',glyph:'list',tone:'mint'}
  ];
  return {date,days,start,points,day:points.at(-1),previous:actual(shift(date,-1)),ranking,doctors:[...doctors.values()].sort((first,second) => second.revenue - first.revenue),tasks,
    total:sum(points,'revenue'),netTotal:sum(points,'netRevenue'),totalVisits:sum(points,'visits'),totalAppointments:sum(points,'appointments'),target:sum(ranking,'target'),
    demoPaymentAmount:sum(points,'demoPaymentAmount'),demoPaymentCount:sum(points,'demoPaymentCount')};
}

function trace(values, width, height, min, max, x0=0, y0=0) {
  return values.map((value,index) => [x0 + width*index/Math.max(values.length-1,1), y0 + height*(max - value)/(max-min)]);
}
function smooth(points) {
  return points.reduce((path,point,index) => {
    if (!index) return `M${point[0]},${point[1]}`;
    const previous = points[index-1], mid = (point[0]+previous[0])/2;
    return `${path} C${mid},${previous[1]} ${mid},${point[1]} ${point[0]},${point[1]}`;
  },'');
}
function spark(values) {
  const min = Math.min(...values), max = Math.max(...values,min+1), points = trace(values,71,24,min,max,1,2);
  return `<svg class="spark" viewBox="0 0 74 30" aria-hidden="true"><path d="${smooth(points)} L72,29 H1 Z" fill="#e9f3ff"/><path d="${smooth(points)}" fill="none" stroke="#68aaff" stroke-width="1.45"/></svg>`;
}
function kpi(model) {
  const prefix = model.date === today() ? '今日' : '当日';
  return metrics.map(([key,label,glyph]) => {
    const values = model.points.slice(-7).map(row => row[key]);
    const value = key === 'revenue' ? `<small>¥</small>${money(model.day[key]).slice(1)}` : count(model.day[key]);
    const change = growth(model.day[key],model.previous[key]);
    return `<article class="card kpi"><header>${prefix}${label}${tile(glyph)}</header><div class="metric">${value}</div><div class="metric-foot">${trend(change)}<span>较前一日</span></div>${spark(values)}</article>`;
  }).join('');
}
function niceMax(value) { const n = 10 ** Math.floor(Math.log10(Math.max(value,1))); return Math.ceil(value / n) * n || n; }
function chart(points) {
  const wide = 760, tall = 216, left = 48, right = 40, top = 14, bottom = 37;
  const plotWidth = wide-left-right, plotHeight = tall-top-bottom, base = top+plotHeight;
  const gross = points.map(row => row.revenue), visits = points.map(row => row.visits);
  const cap = niceMax(Math.max(...gross,10)), min = -niceMax(Math.max(0,-Math.min(...gross))), low = Math.min(...gross) < 0 ? min : 0, visitCap = niceMax(Math.max(...visits,10));
  const main = trace(gross,plotWidth,plotHeight,low,cap,left,top), second = trace(visits,plotWidth,plotHeight,0,visitCap,left,top);
  const labels = [];
  const tick = (text,x,y,alignment) => `<span class="chart-tick ${alignment}" aria-hidden="true" style="left:${x/wide*100}%;top:${y/tall*100}%">${text}</span>`;
  const axes = Array.from({length:5},(_,index) => {
    const part = index/4, y = top + plotHeight*part, cash = cap-(cap-low)*part;
    const label = Math.abs(cash) >= 10000 ? `${+(cash/10000).toFixed(2)}万` : `${+cash.toFixed(2)}`;
    labels.push(tick(label,left-8,y,'tick-left'),tick(Math.round(visitCap*(1-part)),wide-right+8,y,'tick-right'));
    return `<line class="chart-grid" x1="${left}" y1="${y}" x2="${wide-right}" y2="${y}"/>`;
  }).join('');
  const path = smooth(main);
  const selected = new Set([0,Math.round((points.length-1)/6),Math.round((points.length-1)*2/6),Math.round((points.length-1)*3/6),Math.round((points.length-1)*4/6),Math.round((points.length-1)*5/6),points.length-1]);
  for (const index of selected) labels.push(tick(points[index].day.slice(5).replace('-','/'),main[index][0],base+19,'tick-date'));
  return `<div class="chart" aria-label="营业额和就诊人数趋势"><svg class="plot" viewBox="0 0 ${wide} ${tall}" preserveAspectRatio="none" aria-hidden="true"><defs><linearGradient id="area" x2="0%" y2="100%"><stop stop-color="#8cbcff" stop-opacity=".35"/><stop offset="100%" stop-color="#e6f2ff" stop-opacity=".27"/></linearGradient></defs>${axes}<path d="${path} L${wide-right},${base} H${left} Z" fill="url(#area)"/><path class="series" d="${path}" stroke="#1677ff"/><path class="series" d="${smooth(second)}" stroke="#26a99c"/></svg>${labels.join('')}${points.map((row,index) => {
    const stride = plotWidth / (points.length-1), pixel = main[index][0];
    return `<button class="chart-hit" type="button" style="left:${(pixel-stride/2)/wide*100}%;width:${stride/wide*100}%" data-point="${index}" aria-label="${row.day}，营业额${money(row.revenue)}，就诊人数${row.visits}"></button>`;
  }).join('')}<div class="chart-tooltip" hidden></div></div>`;
}
export function bindChart(element, model) {
  const plot = element.querySelector('.chart');
  if (!plot) return;
  const tip = plot.querySelector('.chart-tooltip');
  function show(target) {
    const row = model.points[Number(target.dataset.point)];
    tip.innerHTML = `<b>${row.day}</b><br>营业额　${money(row.revenue)}<br>就诊人数　${count(row.visits)}`;
    tip.hidden = false;
    tip.style.left = `${Math.min(plot.offsetWidth-tip.offsetWidth-2,Math.max(0,target.offsetLeft+13))}px`;
  }
  plot.querySelectorAll('.chart-hit').forEach(button => {
    button.addEventListener('pointerenter', () => show(button));
    button.addEventListener('focus', () => show(button));
    button.addEventListener('click', () => show(button));
    button.addEventListener('blur', () => {tip.hidden = true;});
  });
  plot.addEventListener('pointerleave', () => {tip.hidden = true;});
}
const rank = index => `<span class="rank r${index+1}">${index+1}</span>`;
export function appointmentTable(rows, none, showDate = false) {
  return table(['时间','患者','诊疗项目','状态','操作'],rows.map(row => [
    `<strong>${showDate ? esc(row.startAt?.slice(0,10))+' ' : ''}${time(row.startAt)}</strong>`,
    `<strong>${esc(row.patientName || '患者 · '+String(row.patientId || '').slice(-4))}</strong>`,esc(row.serviceNameSnapshot),status(row.status,row.confirmationStatus),
    `<button type="button" class="text-btn" data-action="appointment" data-id="${esc(row.id)}">详情</button>`
  ]),none);
}
const tasksHtml = tasks => tasks.map(task => `<button class="task" type="button" data-action="task" data-page="${task.page}" data-filter="${task.filter || ''}">${tile(task.glyph,task.tone)}<span>${task.name}</span><b>${count(task.value)}</b>${icon('chevron')}</button>`).join('');
export { tasksHtml };

export function dashboard(model, appointments, state, message = '') {
  const {date,days} = state;
  const controls = `<label class="field">${icon('calendar')}<input type="date" id="report-date" aria-label="经营日期" min="2000-01-01" max="2100-12-31" value="${date}"></label><label class="field"><select id="report-days" aria-label="时间范围">${selectOptions([[7,'近 7 天'],[14,'近 14 天'],[30,'近 30 天']],days)}</select></label>${action('refresh','刷新','refresh')}${action('export','导出报表','download','primary')}`;
  const top = `<div class="page-head"><div><div class="eyebrow">运营中心 / OVERVIEW</div><h1>经营工作台</h1><p>全面掌握连锁门店经营状况，让管理更简单。</p></div><div class="tools">${controls}</div></div>
  <div class="mode"><span class="tag blue">业务数据库</span><span>按当前账号授权汇总 · 北京时间</span></div>`;
  if (!model) return top+`<section class="card section-card">${empty(message || '正在读取经营数据…')}</section>`;
  const dayLabel = date === today() ? '今日' : '当日';
  const achieved = model.target ? Math.round(model.total/model.target*100) : null;
  const fill = achieved == null ? 0 : Math.max(0,Math.min(100,achieved));
  const storeTable = table(['排名','门店名称','营业额','目标完成率','环比'],model.ranking.map((row,index) => [rank(index),`<strong>${esc(row.name)}</strong>`,money(row.revenue),row.achieved == null ? '<span class="muted">未配置</span>' : `<span class="progress-group">${progress(row.achieved,'门店目标完成率')}${Math.round(row.achieved)}%</span>`,trend(row.change)]),'当前范围没有门店。');
  const doctorRows = model.doctors.slice(0,5).map((row,index) => `<div class="doctor-line">${rank(index)}${avatar(row.name?.slice(0,1) || '医',['','mint','lilac','sand'][index%4])}<div><b>${esc(row.name)}</b><small>${esc(row.clinic)}</small></div><div class="doctor-amount"><b>${money(row.revenue)}</b>${progress(model.doctors[0].revenue>0 ? row.revenue/model.doctors[0].revenue*100 : 0,'相对第一名的业绩')}</div></div>`).join('');
  return top+`<div class="grid kpis">${kpi(model)}</div>
    <div class="grid analysis-grid"><section class="card section-card chart-card">${heading('营业趋势','营业额和就诊人数 · '+model.start+' 至 '+model.date,'activity','<div class="chart-legend"><span><i class="swatch"></i>营业额（元）</span><span><i class="swatch mint"></i>就诊人数</span></div>')}${chart(model.points)}</section>
    <section class="card section-card">${heading('经营概览','当前门店与时间范围','bars')}
    <div class="overview-inner"><div class="ring"><svg viewBox="0 0 86 86" aria-hidden="true"><circle cx="43" cy="43" r="34" fill="none" stroke="#e1edfd" stroke-width="7"/><circle cx="43" cy="43" r="34" fill="none" stroke="#1677ff" stroke-width="7" stroke-linecap="round" pathLength="100" stroke-dasharray="${fill} 100"/></svg><strong>${achieved == null ? '—' : achieved+'%'}</strong></div><div><small>营收目标完成率</small><strong class="value">${money(model.total)}</strong><span class="muted">${model.target ? '累计营业额 · 目标 '+money(model.target) : '累计营业额 · 暂未配置目标'}</span></div></div>
    <div class="summary-line"><span>实际净实收</span><strong>${money(model.netTotal)}</strong></div>
    <div class="summary-line"><span>小程序演示缴费</span><strong>${money(model.demoPaymentAmount)} · ${count(model.demoPaymentCount)} 笔</strong></div>
    <div class="summary-line"><span>累计就诊</span><strong>${count(model.totalVisits)} 人次</strong></div><div class="summary-line"><span>累计预约</span><strong>${count(model.totalAppointments)} 笔</strong></div><div class="summary-line"><span>统计门店</span><strong>${model.ranking.length} 家</strong></div></section></div>
    <div class="grid table-grid"><section class="card section-card">${heading('门店经营排行榜','按区间营业额排名','award',jump('reports','查看报表'))}${storeTable}</section><section class="card section-card">${heading(dayLabel+'预约列表','按预约时间顺序展示','calendar',jump('appointments'))}${appointmentTable(appointments.slice(0,5),message || '该日期没有预约记录。')}</section></div>
    <div class="grid bottom-grid"><section class="card section-card">${heading('医生业绩排行榜','按关联账单净实收排名','award',jump('doctors','医生目录'))}${doctorRows || empty('当前时间范围暂无医生业绩。')}</section><section class="card section-card">${heading('运营待办','按门店和处理类型查看','list')}${tasksHtml(model.tasks)}</section></div>
    <footer class="footer"><span>Dental Cloud · 连锁牙科管理平台</span><span>营业额为实际净实收与小程序演示缴费之和，就诊按有效签到，新增按统计门店内首次到诊。</span></footer>`;
}
