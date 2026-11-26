import {action, dateTime, empty, esc, heading, icon, table, tag, tile, time} from './ui.js';

const number = row => row?.number == null ? '—' : String(row.number).padStart(3,'0');
const patientStatus = {
  BOOKED:['待到诊','gray'], CHECKED_IN:['候诊中','orange'], CALLED:['已叫号','blue'],
  IN_TREATMENT:['接诊中','green'], COMPLETED:['已完成','green'], NO_SHOW:['未到诊',''],
  PATIENT_CANCELLED:['患者取消',''], CLINIC_CANCELLED:['门店取消',''], RESCHEDULED:['已改约','']
};
const control = (actionName,label,id,style='',glyph='') =>
  `<button class="btn ${style}" type="button" data-action="${actionName}" data-id="${esc(id)}">${glyph?icon(glyph):''}${label}</button>`;
export const planButton = (id, label = '开具病历与方案', style = '') => control('clinical-plan',label,id,style,'clinical');

export function doctorWorkspace(state, entries, upcoming, encounters) {
  const rows = entries.filter(row => !state.store || row.clinicId === state.store);
  const waiting = rows.filter(row => row.status === 'CHECKED_IN');
  const active = entries.find(row => row.status === 'IN_TREATMENT' || row.status === 'CALLED');
  const next = waiting[0];
  const focus = active || next;
  const info = focus ? [focus.clinicName, time(focus.startAt), focus.serviceName].join(' · ') : '患者签到后会出现在候诊队列中。';
  const caption = active?.status === 'CALLED' ? '已呼叫，请患者进入诊室' : active ? '正在接诊' : '下一位候诊患者';
  const start = row => control('queue-start','开始接诊',row.id,'primary','check');
  const open = row => planButton(row.encounterId,'开具病历与方案','primary');
  const metrics = [['今日预约',rows.length,'calendar'],['候诊人数',waiting.length,'users'],
    ['正在接诊',rows.filter(row => row.status === 'IN_TREATMENT').length,'clinical'],
    ['今日完成',rows.filter(row => row.status === 'COMPLETED').length,'check']];
  return `<div class="page-head doctor-page-head"><div><h1>接诊工作台</h1><p>处理候诊叫号、接诊和治疗方案。</p></div><div class="tools">
    <label class="voice-switch"><input id="voice-call" type="checkbox" ${state.voiceCall?'checked':''}>${icon('bell')}语音播报</label>
    ${action('refresh','刷新预约','refresh')}</div></div>
    <div class="grid doctor-metrics">${metrics.map(([label,value,glyph])=>`<article class="card kpi"><header>${label}${tile(glyph)}</header><div class="metric">${value}</div></article>`).join('')}</div>
    <section class="call-panel"><div class="call-index">${number(focus)}</div><div>
      <small>${caption}</small><h2>${esc(focus?.patientName || '暂无候诊')}</h2><p>${esc(info)}</p></div>
      <div class="call-actions">${active?.status === 'CALLED' ? start(active) : active?.encounterId ? open(active) : ''}
      <button class="btn primary" type="button" data-action="queue-call" data-id="${esc(next?.id)}" ${active || !next ? 'disabled' : ''}>${icon('bell')}呼叫下一位</button></div>
    </section>
    <section class="card section-card">${heading('今日预约与候诊','按预约时间排序','calendar')}
      ${table(['叫号','预约时间','患者','门店','诊疗项目','状态','操作'],rows.map(row => [
        number(row),time(row.startAt),esc(row.patientName),esc(row.clinicName),esc(row.serviceName),
        tag(...(patientStatus[row.status] || [row.status,'' ])),
        `<div class="row-actions">${control('appointment','详情',row.id)}${row.status==='CALLED'?start(row):row.status==='IN_TREATMENT'&&row.encounterId?open(row):''}</div>`
      ]),'今日暂无预约。')}</section>
    <section class="card section-card doctor-secondary">${heading('待就诊预约','后续日期的未签到预约','calendar',
      '<a class="text-btn" href="#appointments">查看全部预约</a>')}${upcoming || empty('暂无后续日期的待就诊预约。')}</section>
    <section class="card section-card doctor-secondary">${heading('接诊记录','','clinical')}${encounters}</section>`;
}

export async function callNext({api,state,notify,rerender}, id) {
  const row = await api('/doctor-queue/call',{method:'POST',body:{appointmentId:id,clinicId:state.store || null}});
  const called = number(row);
  if (state.voiceCall && 'speechSynthesis' in window) {
    const message = new SpeechSynthesisUtterance('请' + called.split('').join(' ') + '号患者进入诊室');
    message.lang = 'zh-CN';
    window.speechSynthesis.speak(message);
  }
  notify(`已呼叫 ${called} 号`);
  await rerender();
}

export async function startQueuedEncounter({api,notify,rerender}, id) {
  const appointment = await api('/appointments/'+id);
  await api('/appointments/'+id+'/encounter',{method:'POST',body:{
    occurredAt:new Date().toISOString(),expectedVersion:appointment.version
  }});
  notify('已开始接诊，可开具病历与治疗方案。');
  await rerender();
}
