import {dateTime, details, empty, esc, icon, money, selectOptions, shift, status, time, today} from './ui.js';
import {managedClinics} from './schedule-management-ui.js';

const minutesPerDay = 24 * 60;
const pixelsPerHour = 88;
const weekdays = ['周日','周一','周二','周三','周四','周五','周六'];
const weekday = date => new Date(`${date}T12:00:00Z`).getUTCDay();
const midnight = date => `${date}T00:00:00+08:00`;
const dateLabel = (date, year = false) => {
  const [y,m,d] = date.split('-').map(Number);
  return `${year ? y+' 年 ' : ''}${m} 月 ${d} 日`;
};
const hourLabel = hour => `${String(hour).padStart(2,'0')}:00`;
const px = minutes => (minutes*pixelsPerHour/60).toFixed(2);
const retainedStatuses = new Set(['BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED','NO_SHOW']);

function calendarDates(date, week) {
  const monday = shift(date,-((weekday(date)+6)%7));
  return week ? Array.from({length:7},(_,day) => shift(monday,day)) : [date];
}

function dayEvents(rows, day) {
  const start = Date.parse(midnight(day));
  return rows.flatMap(row => {
    const from = Math.max(0,(Date.parse(row.startAt)-start)/60_000);
    const to = Math.min(minutesPerDay,(Date.parse(row.endAt)-start)/60_000);
    return from < to ? [{row,from,to}] : [];
  }).sort((a,b) => a.from-b.from || b.to-a.to);
}

function eventLanes(events) {
  let group = [], laneEnds = [];
  function finishGroup() {
    for (const event of group) event.lanes = laneEnds.length;
    group = [];
    laneEnds = [];
  }
  for (const event of events) {
    if (laneEnds.every(end => end <= event.from)) finishGroup();
    const free = laneEnds.findIndex(end => end <= event.from);
    event.lane = free === -1 ? laneEnds.length : free;
    laneEnds[event.lane] = event.to;
    group.push(event);
  }
  finishGroup();
  return events;
}

function calendarEvent(event, firstHour, showClinic) {
  const {row,from,to,lane,lanes} = event;
  const booked = Boolean(row.serviceNameSnapshot);
  const internal = Boolean(row.scheduleKind);
  const paused = row.manageable && row.status==='CLOSED' && !internal;
  const unavailable = row.manageable && !row.available && !internal;
  const title = row.appointmentKind==='SURGERY' ? '手术 · '+row.serviceNameSnapshot : row.serviceNameSnapshot || row.scheduleTitle || (paused?'已暂停':unavailable?'未开放':'可预约');
  const interval = `${time(row.startAt)}–${time(row.endAt)}`;
  const chair = row.chairCode && '牙椅 '+row.chairCode;
  const detail = [row.doctorName,chair,showClinic && row.clinicName].filter(Boolean).join(' · ');
  const tooltip = [interval,title,row.doctorName,chair,row.clinicName].filter(Boolean).join(' · ');
  const style = `--event-top:${px(from-firstHour*60)}px;--event-height:${px(to-from)}px;--event-left:${100*lane/lanes}%;--event-width:${100/lanes}%`;
  const body = `<strong>${esc(title)}</strong><small>${esc(interval)} · ${esc(detail)}</small>`;
  const attributes = `class="schedule-event ${booked?'scheduled-visit':internal?'internal-slot':unavailable?'closed-slot':'available-slot'}${to-from < 25?' compact':''}" style="${style}" title="${esc(tooltip)}"`;
  if (booked) {
    return `<button ${attributes} type="button" data-action="appointment" data-id="${esc(row.id)}" aria-label="${esc(tooltip)}">${body}${status(row.status,row.confirmationStatus)}</button>`;
  }
  if (row.canEdit) {
    const label = internal ? '查看或编辑排班' : paused ? '恢复放号' : unavailable ? '暂停放号' : '添加排班';
    return `<button ${attributes} type="button" data-action="${unavailable?'slot-availability':'slot-schedule'}" data-id="${esc(row.id)}" aria-label="${label} · ${esc(tooltip)}">${body}</button>`;
  }
  return `<div ${attributes}>${body}</div>`;
}

function calendarGrid(dates, eventsByDay, current, showClinic, closures) {
  let firstHour = 9, lastHour = 18;
  for (const events of eventsByDay) {
    for (const {from,to} of events) {
      firstHour = Math.min(firstHour,Math.floor(from/60));
      lastHour = Math.max(lastHour,Math.ceil(to/60));
    }
  }
  const header = dates.map(date => {
    const names = closures.filter(item => item.day===date).map(item => item.name);
    const notice = names.length ? `<small class="schedule-closure" title="${esc(names.join('、'))}">${names.length===1?esc(names[0])+'停诊':names.length+' 项停诊'}</small>` : '';
    return `<button type="button" class="schedule-column-head ${date===current?'is-today':''}" data-action="schedule-day" data-date="${date}"${date===current?' aria-current="date"':''}><span>${weekdays[weekday(date)]}</span><strong>${dateLabel(date)}</strong>${notice}</button>`;
  }).join('');
  const hours = Array.from({length:lastHour-firstHour},(_,offset) => `<span style="top:${offset*pixelsPerHour}px">${hourLabel(firstHour+offset)}</span>`).join('');
  const days = dates.map((date,index) => {
    const dayClass = date === current ? 'is-today' : [0,6].includes(weekday(date)) ? 'is-weekend' : '';
    return `<div class="schedule-column ${dayClass}" role="group" aria-label="${dateLabel(date)} ${weekdays[weekday(date)]}">${eventLanes(eventsByDay[index]).map(event => calendarEvent(event,firstHour,showClinic)).join('')}</div>`;
  }).join('');
  return `<div class="schedule-scroll" tabindex="0" role="region" aria-label="排班时间网格">
    <div class="schedule-grid${dates.length===1?' single-day':''}" style="--day-count:${dates.length};--hour-height:${pixelsPerHour}px;--grid-height:${(lastHour-firstHour)*pixelsPerHour}px">
      <div class="schedule-time-head">${icon('clock')}<span>时间</span></div>${header}
      <div class="schedule-hours">${hours}</div>${days}
    </div>
  </div>`;
}

export async function doctorSchedule(state, clinics, api, all, {ownDoctorId,canReadAppointments}) {
  const {date,view,doctor} = state.schedule;
  const managers = new Set(managedClinics(state,clinics).map(clinic => clinic.id));
  const week = view === 'week', current = today();
  const dates = calendarDates(date,week);
  const first = dates[0], last = dates.at(-1);
  const range = week ? `${dateLabel(first,true)} – ${dateLabel(last,first.slice(0,4)!==last.slice(0,4))}` : dateLabel(first,true);
  const heading = `<div class="page-head schedule-heading">
    <div><h1>医生与排班</h1><p>${ownDoctorId?'查看自己的诊疗预约与可约时间。':'查看门店医生的诊疗预约与可约时间。'}</p></div>
    <div class="schedule-views" role="group" aria-label="排班视图">
      <button type="button" data-action="schedule-view" data-view="week" aria-pressed="${week}">${icon('calendar')}周视图</button>
      <button type="button" data-action="schedule-view" data-view="day" aria-pressed="${!week}">${icon('clock')}日视图</button>
    </div>
  </div>`;
  if (clinics.length > 12) return heading+`<section class="card section-card">${empty('请先在顶部选择一个门店查看排班。')}</section>`;

  const bounds = {from:midnight(first),to:midnight(shift(last,1))};
  const self = ownDoctorId ? [{id:ownDoctorId,displayName:state.staffIdentity.name}] : null;
  const grants = state.me.grants.filter(grant => !grant.revokedAt);
  const [availability, appointments] = await Promise.all([
    Promise.all(clinics.filter(clinic => clinic.enabled !== false).map(async clinic => {
      const prefix = `/clinics/${clinic.id}`;
      const manager = managers.has(clinic.id);
      const assigned = grants.some(grant => grant.clinicId===clinic.id && grant.role==='DOCTOR');
      const doctorId = ownDoctorId || (!manager && assigned ? state.me.doctorId : undefined);
      const includeScheduleBlocks = Boolean(assigned && doctorId);
      const [doctors,slots,closures] = await Promise.all([
        self || api(prefix+'/doctors'),
        all(prefix+'/slots',{...bounds,doctorId,includeScheduleBlocks,includeClosed:manager}),
        manager ? api(prefix+'/booking-closures',{query:{from:first,to:last}}) : []
      ]);
      const names = new Map(doctors.map(item => [item.id,item.displayName]));
      return {doctors,closures:closures.map(row => ({...row,name:row.doctorId?names.get(row.doctorId) || '医生':clinic.name})),slots:slots.map(slot => ({
        ...slot,doctorName:names.get(slot.doctorId),clinicName:clinic.name,manageable:manager,
        duringHours:clinic.bookingOpen && time(slot.startAt)>=clinic.bookingOpen.slice(0,5) && time(slot.endAt)<=clinic.bookingClose.slice(0,5),
        canEdit:manager || (assigned && slot.doctorId===state.me.doctorId)
      }))};
    })),
    canReadAppointments ? all('/appointments',{scope:'STAFF',clinicId:state.store,...bounds}) : []
  ]);
  const visits = appointments.filter(item => retainedStatuses.has(item.status));
  const occupied = new Set(visits.map(item => item.slotId));
  const slots = availability.flatMap(item => item.slots).filter(slot =>
    (slot.available || slot.scheduleKind || (slot.manageable && slot.duringHours && slot.status!=='RETIRED' && Date.parse(slot.startAt)>Date.now())) && !occupied.has(slot.id));
  const roster = new Map(visits.map(item => [item.doctorId,item.doctorName]));
  for (const {doctors} of availability) for (const item of doctors) roster.set(item.id,item.displayName);
  const doctorOptions = [...roster].sort((a,b) => a[1].localeCompare(b[1],'zh-CN'));
  const selectedDoctor = ownDoctorId || (roster.has(doctor) ? doctor : '');
  const rows = [...visits,...slots].filter(row => !selectedDoctor || row.doctorId === selectedDoctor);
  const doctorFilter = ownDoctorId ? '' : `<label class="field">${icon('user')}<select id="schedule-doctor" aria-label="筛选医生">${selectOptions([['','全部医生'],...doctorOptions],selectedDoctor)}</select></label>`;
  const events = dates.map(day => dayEvents(rows,day));
  const closures = availability.flatMap(item => item.closures).filter(row => !selectedDoctor || !row.doctorId || row.doctorId===selectedDoctor);
  const controls = managers.size ? `<div class="schedule-management" aria-label="号源管理">
    <button class="btn primary" type="button" data-action="schedule-manage" data-operation="add">新增号源</button>
    <button class="btn" type="button" data-action="schedule-manage" data-operation="copy">复制上周排班</button>
    <button class="btn" type="button" data-action="schedule-manage" data-operation="closure">停诊设置</button>
    <button class="btn" type="button" data-action="schedule-manage" data-operation="rules">预约规则</button>
  </div>` : '';
  return heading+`<section class="card schedule-card" aria-label="医生排班">
    ${controls}
    <div class="schedule-toolbar">
      <div class="schedule-dates">
        <button type="button" class="schedule-control" data-action="schedule-nav" data-step="-1" aria-label="${week?'上一周':'前一天'}">${icon('left')}</button>
        <button type="button" class="schedule-control" data-action="schedule-nav" data-step="0">今天</button>
        <button type="button" class="schedule-control" data-action="schedule-nav" data-step="1" aria-label="${week?'下一周':'后一天'}">${icon('chevron')}</button>
        <h2 class="schedule-range">${range}</h2>
      </div>
      <div class="schedule-filters">
        <label class="field">${icon('calendar')}<input id="schedule-date" type="date" aria-label="排班日期" min="1900-01-01" max="9998-12-31" value="${date}"></label>
        ${doctorFilter}
      </div>
    </div>
    <div class="schedule-legend">
      ${canReadAppointments?'<span><i class="schedule-mark visit-mark"></i>诊疗与手术预约</span><span><i class="schedule-mark internal-mark"></i>内部排班</span>':''}
      <span><i class="schedule-mark slot-mark"></i>可预约时段</span>
      ${managers.size?'<span><i class="schedule-mark paused-mark"></i>未开放或已暂停</span>':''}
      ${rows.length?'':empty('所选日期暂无排班。')}
    </div>
    ${calendarGrid(dates,events,current,clinics.length>1,closures)}
  </section>`;
}

export const chairOptions = (choices,selected) => '<option value="">请选择牙椅</option>'+choices.map(item =>
  `<option value="${esc(item.id)}"${item.available?'':' disabled'}${item.available && item.id===selected?' selected':''}>牙椅 ${esc(item.code)}${item.available?'':'（占用中）'}</option>`
).join('');

export async function openSlotSchedule({api,state,show,notify,rerender},id,all) {
  const path = '/slots/'+id+'/schedule';
  const {slot,chairs} = await api(path);
  if (!slot.scheduleKind && !slot.available) throw new Error('该时段已不可预约，请刷新排班。');
  const clinic = state.stores.find(store => store.id===slot.clinicId)?.name;
  const timeRange = `${dateTime(slot.startAt)} – ${dateTime(slot.endAt)}`;
  const summary = details([['门店',clinic],['排班时段',timeRange]]);
  if (Date.parse(slot.startAt)<=Date.now()) {
    show('内部排班',summary+details([['排班名称',slot.scheduleTitle],['牙椅',slot.chairCode]]));
    return;
  }
  const duration = (Date.parse(slot.endAt)-Date.parse(slot.startAt))/60_000;
  const services = (await all(api,'/clinics/'+slot.clinicId+'/services',{includeStaffOnly:true,doctorId:slot.doctorId}))
    .filter(item => item.durationMinutes<=duration);
  const preferred = services.find(item=>item.staffOnly)?.id || '';
  const kind = slot.scheduleKind || (services.length?'SURGERY':'OTHER');
  const manager = managedClinics(state).some(store => store.id===slot.clinicId);
  show(slot.scheduleKind?'编辑排班':'添加排班',`${summary}<form id="slot-schedule-form" class="form-grid">
    <label>排班类型<select name="kind" class="list-input" aria-label="排班类型">${selectOptions([...(services.length?[['SURGERY','患者手术预约']]:[]),['OTHER','内部排班']],kind)}</select></label>
    ${services.length?'':'<p class="notice">暂无适配该医生和时长的手术项目。</p>'}
    <label data-internal-field>排班名称<input name="title" class="list-input" value="${esc(kind==='OTHER'?slot.scheduleTitle:'')}" maxlength="100"></label>
    <div class="form-grid" data-surgery-fields>
      <label>患者手机号<input name="mobile" class="list-input" type="tel" inputmode="numeric" pattern="1[0-9]{10}" maxlength="11"></label>
      <button type="button" class="btn" data-search-patient>查找患者</button>
      <label>患者<select name="patient" class="list-input" aria-label="患者"><option value="">请先查找患者</option></select></label>
      <label>手术项目<select name="service" class="list-input" aria-label="手术项目">
        ${selectOptions([['','请选择项目'],...services.map(item=>[item.id,item.name+' · '+item.durationMinutes+' 分钟 · '+money(item.referencePrice)])],preferred)}
      </select></label>
    </div>
    <p class="notice" id="slot-chair-count" role="status"></p>
    <label>牙椅<select name="chair" class="list-input" aria-label="牙椅" aria-describedby="slot-chair-count"></select></label>
    <p class="notice error" data-schedule-error role="alert" hidden></p>
    <div class="dialog-actions">
      ${slot.scheduleKind?'<button type="submit" class="btn" value="release" formnovalidate>释放时段</button>':''}
      ${manager && !slot.scheduleKind?`<button type="button" class="btn" data-action="slot-availability" data-id="${esc(id)}">暂停放号</button>`:''}
      <button type="submit" class="btn primary" value="save"></button>
    </div>
  </form>`);
  const form = document.querySelector('#slot-schedule-form');
  const {kind:kindInput,title,chair,mobile,patient,service} = form.elements;
  const inventory = form.querySelector('#slot-chair-count');
  const error = form.querySelector('[data-schedule-error]');
  const search = form.querySelector('[data-search-patient]');
  const save = form.querySelector('button[value="save"]');
  let operation;
  let matches = [];
  let searchedMobile = '';
  const showError = message => {error.textContent = message; error.hidden = !message;};

  function showChairs(choices, selected) {
    const available = choices.filter(item => item.available);
    inventory.textContent = `牙椅存量 ${choices.length} 张 · 本时段可用 ${available.length} 张`;
    chair.innerHTML = chairOptions(choices,selected);
  }
  function syncKind() {
    const surgery = kindInput.value==='SURGERY';
    form.querySelector('[data-surgery-fields]').hidden = !surgery;
    form.querySelector('[data-internal-field]').hidden = surgery;
    mobile.disabled = patient.disabled = service.disabled = !surgery;
    mobile.required = patient.required = service.required = chair.required = surgery;
    title.required = !surgery;
    save.textContent = surgery?'创建手术预约':'保存排班';
    showError('');
  }
  showChairs(chairs,slot.chairId);
  syncKind();
  kindInput.addEventListener('change',syncKind);
  mobile.addEventListener('input',() => {
    searchedMobile = '';
    matches = [];
    patient.innerHTML = '<option value="">请先查找患者</option>';
  });
  search.addEventListener('click',async () => {
    if (!mobile.reportValidity()) return;
    const phone = mobile.value;
    search.disabled = true;
    showError('');
    try {
      const candidates = await api('/slots/'+id+'/surgery-patients',{method:'POST',body:{mobile:phone}});
      if (!form.isConnected || phone!==mobile.value) return;
      matches = candidates;
      searchedMobile = phone;
      patient.innerHTML = selectOptions([['',candidates.length?'请选择患者':'未找到已建档患者'],
        ...candidates.map(item=>[item.id,item.name+(candidates.length>1?' · 档案尾号 '+item.id.slice(-6):'')])],candidates.length===1?candidates[0].id:'');
      if (!candidates.length) showError('该号码没有匹配的患者档案。请核对，或请患者先在小程序完善资料。');
    } catch (failure) {showError(failure.message);}
    finally {search.disabled = false;}
  });
  form.addEventListener('submit',async event => {
    event.preventDefault();
    if (form.inert) return;
    const release = event.submitter?.value==='release';
    const surgery = !release && kindInput.value==='SURGERY';
    if (surgery && (searchedMobile!==mobile.value || !matches.some(item=>item.id===patient.value))) {
      showError('请先查找并选择患者。');
      return;
    }
    const body = surgery ? {slotId:id,patientId:patient.value,patientMobile:mobile.value,serviceId:service.value,chairId:chair.value,expectedSlotVersion:slot.version}
      : {kind:release?'OPEN':'OTHER',title:release?null:title.value.trim(),chairId:release?null:chair.value || null,expectedVersion:slot.version};
    const endpoint = surgery ? '/appointments/surgery' : path;
    const fingerprint = JSON.stringify([endpoint,body]);
    if (operation?.fingerprint!==fingerprint) operation = {fingerprint,key:crypto.randomUUID()};
    error.hidden = true;
    form.inert = true;
    try {
      await api(endpoint,{method:surgery?'POST':'PUT',body,idempotencyKey:operation.key});
      if (form.isConnected) form.closest('dialog').close();
      notify(surgery?'手术预约已创建。':release?'时段已恢复为可预约。':'排班已保存。');
      await rerender();
    } catch (failure) {
      error.textContent = failure.message;
      error.hidden = false;
      if (failure.code==='CHAIR_TIME_CONFLICT') {
        const latest = await api(path).catch(() => null);
        if (latest) showChairs(latest.chairs,chair.value);
      }
    } finally {
      form.inert = false;
    }
  });
}
