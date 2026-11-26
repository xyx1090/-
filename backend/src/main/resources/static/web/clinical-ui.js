import {details,empty,esc,icon,selectOptions,shift,tag,tile,today} from './ui.js';
import {badge,btn,card,cash,go,title} from './portal-ui.js';
import {appointmentOrder,clinics,services,states,times} from './portal-model.js';
import {chartSummary} from './clinical-chart.js';

export const clinicalRoutes = new Set(['agenda','patient-chart','history','followups']);
const weekdays = ['周日','周一','周二','周三','周四','周五','周六'];
const weekday = date => new Date(date+'T12:00:00Z').getUTCDay();
const itemHTML=(row)=>`<button type="button" class="agenda-event state-${row.state}" data-action="visit" data-id="${esc(row.id)}"><strong>${esc(row.patientName)}</strong><span>${esc(services[row.service])} · ${esc(clinics[row.clinic])}</span><small>${states[row.state][0]}</small></button>`;
const dateLabel=date=>date.slice(5).replace('-','/');
export function agenda(data,account,options){
  const date=options.agendaDate||today(), week=options.agendaView!=='day';
  const start=week?shift(date,-((weekday(date)+6)%7)):date;
  const days=Array.from({length:week?7:1},(_,index)=>shift(start,index));
  const items=data.appointments.filter(row=>(account.role==='admin'||row.doctor===account.id)&&days.includes(row.date)&&
    (!options.agendaClinic||row.clinic===options.agendaClinic)&&(!options.agendaStatus||row.state===options.agendaStatus));
  const hours=[...new Set([...times,...items.map(row=>row.time)])].sort();
  const range=week?dateLabel(days[0])+' — '+dateLabel(days.at(-1)):date+' '+weekdays[weekday(date)];
  const toolbar=`<div class="agenda-tools"><div class="agenda-controls">${btn('上一'+(week?'周':'天'),'agenda-nav','previous','','left')}${btn('今天','agenda-nav','today')}${btn('下一'+(week?'周':'天'),'agenda-nav','next','','chevron')}
    <label class="agenda-date">查看日期<input class="list-input" aria-label="查看日期" type="date" data-agenda="date" min="2000-01-01" max="2100-12-31" value="${esc(date)}"></label></div>
    <div class="agenda-controls"><label class="agenda-select">门店<select class="list-input" aria-label="门店" data-agenda="clinic">${selectOptions([['','全部门店'],...Object.entries(clinics)],options.agendaClinic)}</select></label>
    <label class="agenda-select">状态<select class="list-input" aria-label="预约状态" data-agenda="status">${selectOptions([['','全部状态'],...['booked','waiting','called','treating','done','cancelled'].map(key=>[key,states[key][0]])],options.agendaStatus)}</select></label>
    <div class="portal-segment">${btn('日视图','agenda-view','day',week?'':'selected')}${btn('周视图','agenda-view','week',week?'selected':'')}</div></div></div>`;
  const cells = `<div class="table-wrap" tabindex="0" aria-label="诊疗时间表"><table class="agenda-grid ${week?'week':'day'}"><thead><tr><th scope="col">时间</th>${days.map(day=>`<th scope="col" ${day===today()?'class="agenda-today"':''}><span>${weekdays[weekday(day)]}</span><strong>${dateLabel(day)}</strong></th>`).join('')}</tr></thead><tbody>
    ${hours.map(hour=>`<tr><th scope="row">${hour}</th>${days.map(day=>`<td>${items.filter(row=>row.date===day&&row.time===hour).sort(appointmentOrder).map(itemHTML).join('')}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`;
  return title('AGENDA / 诊疗排班','诊疗日历','按日期、门店和预约状态查看安排，点击预约直接打开详情。',go('appointments',account.role==='doctor'?'预约患者':'预约总览'))+
    card(range,'北京时间 · 显示 '+items.length+' 条预约',toolbar+cells);
}
const findPerson=(data,id)=>data.appointments.find(row=>row.patient===id)?.patientName;
function visitsFor(data,account,id) {
  return data.appointments.filter(row=>row.patient===id&&(account.role==='patient'?id===account.id:account.role==='doctor'&&row.doctor===account.id));
}
function timeline(data,account,id) {
  const visits=visitsFor(data,account,id);
  if (!visits.length) return empty('暂无就诊记录。');
  const events=visits.flatMap(row=>{
    const fields=[[row.date+' '+row.time,'预约 · '+services[row.service],clinics[row.clinic]+' · '+states[row.state][0],'calendar',row.id,'visit']];
    if (row.checkedInAt) fields.push([row.checkedInAt,'已签到',clinics[row.clinic],'check',row.id,'visit']);
    if (row.startedAt) fields.push([row.startedAt,'开始接诊','陈知行医生','clinical',row.id,'visit']);
    const record=data.records.find(item=>item.appointment===row.id&&item.published);
    if (record) fields.push([record.publishedAt||row.date+' '+row.time,'发布治疗方案',record.diagnosis,'clinical',row.id,'plan']);
    if (record?.items) for (const item of record.items) for (const part of item.sessions) {
      if (part.completedAt) fields.push([part.completedAt,'完成一次治疗',item.name+' · '+part.label,'check',row.id,'plan']);
    }
    if (record?.followUp) fields.push([record.followUp,'建议复诊','打开方案可查看复诊安排','calendar',row.id,'plan']);
    const bill=data.bills.find(item=>item.appointment===row.id);
    if (bill?.paidAt) fields.push([bill.paidAt,'模拟缴费完成',cash(bill.amount),'wallet',bill.id,'bill-detail']);
    if (bill?.invoice?.issuedAt) fields.push([bill.invoice.issuedAt,'演示发票已开具',bill.invoice.number,'list',bill.id,'bill-detail']);
    return fields;
  }).sort((a,b)=>b[0].localeCompare(a[0]));
  return `<ol class="clinical-timeline">${events.map(([when,label,body,glyph,key,action])=>`<li>${tile(glyph)}<div><strong>${esc(label)}</strong><small>${esc(when)}</small><p>${esc(body)}</p></div>${action==='bill-detail'&&account.role==='doctor'?'':btn('查看详情',action,key,'quiet')}</li>`).join('')}</ol>`;
}
function patients(data,account,search) {
  const people=new Map();
  data.appointments.filter(row=>row.doctor===account.id).forEach(row=>{
    if (!people.has(row.patient)) people.set(row.patient,[]);
    people.get(row.patient).push(row);
  });
  const matches=[...people].filter(([id,rows])=>(id+' '+rows[0].patientName).includes(search.trim())).sort((a,b)=>a[1][0].patientName.localeCompare(b[1][0].patientName,'zh-CN'));
  const searchForm=`<form id="chart-filter" class="visit-filters"><label>搜索患者<input class="list-input" name="patientQuery" value="${esc(search)}" placeholder="姓名或档案编号"></label><button type="submit" class="btn primary">查询</button></form>`;
  const rows=matches.map(([id,visits])=>{
    const latest=visits.slice().sort(appointmentOrder).at(-1);
    return `<article class="chart-person">${tile('user')}<div><h3>${esc(latest.patientName)}</h3><p>档案编号 ${esc(id)} · ${visits.length} 次预约</p><p>最近预约 ${esc(latest.date)} · ${esc(clinics[latest.clinic])}</p></div>${btn('打开档案','chart-person',id,'quiet','chevron')}</article>`;
  }).join('');
  return title('PATIENT RECORD / 患者资料','患者诊疗档案','按患者汇总你负责的预约、病历和治疗方案。')+
    card('患者列表','共 '+matches.length+' 位患者',searchForm+(rows?`<div class="chart-list">${rows}</div>`:empty('没有找到符合条件的患者。')));
}
export function clinicalPage(data,account,route,filters) {
  if (route==='agenda') return agenda(data,account,filters);
  if (route==='patient-chart') return patients(data,account,filters.patientQuery||'');
  if (route==='followups') {
    const recalls=data.records.filter(record=>record.published&&record.followUp).flatMap(record=>{
      const visit=data.appointments.find(row=>row.id===record.appointment&&row.doctor===account.id);
      return visit?[{record,visit}]:[];
    }).sort((a,b)=>a.record.followUp.localeCompare(b.record.followUp));
    const rows=recalls.map(({record,visit})=>{
      const since=record.contacts?.at(-1), due=record.followUp<today();
      const result=due?tag('已过建议日期','orange'):record.followUp===today()?tag('今日复诊','blue'):tag('待复诊');
      return `<article class="chart-person recall-item">${tile('bell')}<div><h3>${esc(visit.patientName)}　${result}</h3><p>建议日期 ${esc(record.followUp)} · ${esc(clinics[visit.clinic])}</p><p>${since?esc('最近联系：'+since.note+' · '+since.time):'尚未记录联系'}</p></div><div class="row-actions">${btn('查看方案','plan',visit.id,'quiet')}${btn('记录联系','follow-contact',visit.id)}</div></article>`;
    }).join('');
    return title('RECALLS / 复诊随访','复诊随访','跟踪医生在治疗方案中安排的复诊；联系患者后可以在这里记下结果。')+
      card('复诊清单','按建议复诊日期排序',rows?`<div class="chart-list">${rows}</div>`:empty('暂无复诊安排。在开具治疗方案时填写建议复诊日期。'));
  }
  return title('HISTORY / 我的诊疗记录','我的就诊记录','在一条时间线上查看本人预约、已发布的方案、缴费和开票进度。')+
    card('就诊时间线','最新记录在前',timeline(data,account,account.id));
}
export function chartPerson(data,account,id,show){
  const visits=visitsFor(data,account,id);
  if (account.role!=='doctor'||!visits.length) throw new Error('没有权限查看该患者档案。');
  const latest=visits.slice().sort(appointmentOrder).reverse().map(row=>data.records.find(record=>record.appointment===row.id&&record.published&&record.teeth?.length)).find(Boolean);
  const name=findPerson(data,id);
  show('患者诊疗档案',details([['患者',name],['档案编号',id],['关联预约',visits.length+' 次']])+tag('演示档案','blue')+
    `<section class="patient-chart-body"><h3>就诊时间线</h3>${timeline(data,account,id)}</section>`+(latest?chartSummary(latest.teeth):''));
}
