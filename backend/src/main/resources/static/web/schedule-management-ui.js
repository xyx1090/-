import {details, dateTime, esc, selectOptions, shift, today} from './ui.js';

export function managedClinics(state, clinics = state.stores) {
  return clinics.filter(clinic => clinic.enabled && state.me.grants.some(grant =>
    grant.role === 'CLINIC_MANAGER' && grant.clinicId === clinic.id && !grant.revokedAt));
}

const titles = {add:'新增号源',copy:'复制上周排班',closure:'停诊设置',rules:'预约规则'};
const localClock = value => new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit'}).format(value);
const dateField = (label,date) => `<label>${label}<input class="list-input" name="day" type="date" min="${today()}" value="${date}" required></label>`;
const timeField = (label,name,value) => `<label>${label}<input class="list-input" name="${name}" type="time" value="${esc(value)}" required></label>`;
const action = label => `<button type="submit" class="btn primary">${label}</button>`;
const doctorOptions = doctors => doctors.map(doctor => [doctor.id,doctor.displayName]);

export async function openScheduleManagement({state,api,show,notify,rerender}, mode, all) {
  const clinics = managedClinics(state);
  if (!clinics.length) throw new Error('当前账号没有可管理的营业门店。');
  const date = state.schedule.date < today() ? today() : state.schedule.date;
  show(titles[mode],`<form id="schedule-management" class="form-grid">
    <label>门店<select class="list-input" name="clinic">${selectOptions(clinics.map(clinic => [clinic.id,clinic.name]),state.store)}</select></label>
    <div class="form-grid" data-fields></div><p class="notice error" role="alert" hidden></p>
  </form>`);
  const form = document.querySelector('#schedule-management');
  const fields = form.querySelector('[data-fields]');
  const error = form.querySelector('[role="alert"]');
  const clinicSelect = form.elements.clinic;
  let clinic, doctors, services, revision = 0, retry;
  const showError = message => {error.hidden = !message; error.textContent = message;};
  const base = () => '/clinics/'+clinic.id;
  const doctorField = (required,selected) => `<label>医生<select class="list-input" name="doctor" ${required?'required':''}>
    ${selectOptions([['',required?'请选择医生':'全店医生'],...doctorOptions(doctors)],selected)}</select></label>`;
  const defaultDay = () => date === today() && clinic.bookingClose &&
    localClock(Date.now()) >= clinic.bookingClose.slice(0,5) ? shift(date,1) : date;

  async function loadRule() {
    const selected = form.elements.service?.value;
    const panel = fields.querySelector('[data-rule]');
    const current = ++revision;
    if (!selected) {panel.innerHTML = ''; return;}
    panel.textContent = '正在加载项目规则…';
    const rule = await api('/services/'+selected+'/booking-rule');
    if (current !== revision || !form.isConnected) return;
    panel.innerHTML = `<input type="hidden" name="serviceVersion" value="${rule.service.version}">
      <label>项目时长（分钟）<input class="list-input" type="number" name="duration" min="5" max="240" value="${rule.service.durationMinutes}" required></label>
      <label class="schedule-check"><input type="checkbox" name="allDoctors" ${rule.allDoctors?'checked':''}> 全部门店医生均可接诊</label>
      <fieldset class="schedule-qualifications" ${rule.allDoctors?'hidden disabled':''}><legend>可接诊医生</legend>
        ${doctors.map(doctor => `<label class="schedule-check"><input type="checkbox" name="qualifiedDoctor" value="${esc(doctor.id)}" ${rule.doctorIds.includes(doctor.id)?'checked':''}> ${esc(doctor.displayName)}</label>`).join('') || '请先为门店分配医生。'}
      </fieldset><div class="dialog-actions">${action('保存项目规则')}</div>`;
    const save = panel.querySelector('button');
    save.value = 'rule';
    save.formNoValidate = true;
  }

  async function loadClosure() {
    const day = form.elements.day.value;
    const doctor = form.elements.doctor.value;
    const row = fields.querySelector('[data-closure]');
    const current = ++revision;
    row.textContent = '';
    if (!day || !form.elements.day.checkValidity()) return;
    const closures = await api(base()+'/booking-closures',{query:{from:day,to:day}});
    if (current !== revision || !form.isConnected) return;
    row.textContent = closures.some(item => (item.doctorId || '') === doctor) ? '当前范围已停诊。'
      : closures.some(item => !item.doctorId) ? '全店已停诊。' : '当前范围未设置停诊。';
  }

  async function refresh() {
    const current = ++revision;
    clinic = clinics.find(item => item.id === clinicSelect.value);
    fields.textContent = '正在加载门店设置…';
    showError('');
    const [roster,catalog] = await Promise.all([
      api(base()+'/doctors'), mode==='rules' ? all(api,base()+'/services',{includeStaffOnly:true}) : []
    ]);
    if (current !== revision || !form.isConnected) return;
    doctors = roster;
    services = catalog;
    const selected = doctors.some(doctor => doctor.id===state.schedule.doctor) ? state.schedule.doctor : '';
    if (mode==='add') {
      const opens = clinic.bookingOpen?.slice(0,5) || '';
      const closes = clinic.bookingClose?.slice(0,5) || '';
      const next = defaultDay();
      const start = next===today() && localClock(Date.now())>=opens ? '' : opens;
      fields.innerHTML = `${doctorField(true,selected)}${dateField('放号日期',next)}
        <p class="notice">${opens ? '营业时间 '+opens+'–'+closes : '请先在预约规则中配置营业时间。'}</p>
        <div class="schedule-form-times">${timeField('开始时间','start',start)}${timeField('结束时间','end','')}</div>
        <div class="dialog-actions">${action('发布号源')}</div>`;
    } else if (mode==='copy') {
      fields.innerHTML = `${doctorField(false,selected)}${dateField('目标周选一天',defaultDay())}
        <p class="notice">复制上一周的普通号源。已过期、冲突或停诊的时段会跳过。</p>
        <div class="dialog-actions">${action('复制排班')}</div>`;
    } else if (mode==='closure') {
      fields.innerHTML = `${doctorField(false,selected)}${dateField('停诊日期',defaultDay())}
        <p class="notice" data-closure role="status"></p>
        <p class="notice">有有效预约时，请先处理这些预约。</p>
        <div class="dialog-actions"><button type="submit" value="reopen" class="btn">恢复放号</button>
        <button type="submit" value="close" class="btn primary">设为停诊</button></div>`;
      await loadClosure();
    } else {
      fields.innerHTML = `<div class="schedule-form-times">${timeField('开始营业','opens',clinic.bookingOpen?.slice(0,5) || '')}
        ${timeField('结束营业','closes',clinic.bookingClose?.slice(0,5) || '')}</div>
        <div class="dialog-actions"><button type="submit" value="hours" class="btn primary" formnovalidate>保存营业时间</button></div>
        <label>诊疗项目<select name="service" class="list-input">${selectOptions([['','选择项目编辑时长和接诊医生'],
          ...services.map(item => [item.id,item.name+(item.staffOnly?'（院内安排）':'')])],'')}</select></label>
        <div class="form-grid" data-rule></div>`;
    }
  }

  form.addEventListener('change',async event => {
    showError('');
    try {
      const name = event.target.name;
      if (name==='clinic') await refresh();
      if (mode==='closure' && ['day','doctor'].includes(name)) await loadClosure();
      if (name==='service') await loadRule();
      if (name==='allDoctors') {
        const picker = fields.querySelector('fieldset');
        picker.hidden = picker.disabled = event.target.checked;
      }
    } catch (failure) {showError(failure.message);}
  });
  form.addEventListener('submit',async event => {
    event.preventDefault();
    if (form.inert) return;
    const values = Object.fromEntries(new FormData(form));
    const command = event.submitter?.value;
    const doctorId = values.doctor || undefined;
    let path, method = 'PUT', body, query, message;
    if (mode==='add') {
      method = 'POST';
      path = base()+'/slots';
      body = {doctorId,startAt:values.day+'T'+values.start+':00+08:00',endAt:values.day+'T'+values.end+':00+08:00'};
      message = '号源已发布。';
    } else if (mode==='copy') {
      method = 'POST';
      path = base()+'/slots/copy-week';
      body = {targetWeek:values.day,doctorId};
    } else if (mode==='closure') {
      path = base()+'/booking-closures/'+values.day;
      query = {doctorId,closed:command==='close'};
      message = command==='close'?'已设置停诊。':'已恢复所选范围的放号。';
    } else if (command==='hours') {
      if (!form.elements.opens.reportValidity() || !form.elements.closes.reportValidity()) return;
      path = base()+'/booking-hours';
      body = {opensAt:values.opens,closesAt:values.closes,expectedVersion:clinic.version};
      message = '营业时间已保存。';
    } else {
      if (!values.serviceVersion || !form.elements.duration.reportValidity()) return;
      path = '/services/'+values.service+'/booking-rule';
      body = {durationMinutes:Number(values.duration),allDoctors:Boolean(values.allDoctors),
        doctorIds:new FormData(form).getAll('qualifiedDoctor'),expectedVersion:Number(values.serviceVersion)};
      message = '项目预约规则已保存。';
    }
    const fingerprint = JSON.stringify([path,body,query]);
    if (retry?.fingerprint!==fingerprint) retry = {fingerprint,key:crypto.randomUUID()};
    form.inert = true;
    showError('');
    try {
      const result = await api(path,{method,body,query,idempotencyKey:retry.key});
      if (command==='hours') state.stores = state.stores.map(store => store.id===result.id ? result : store);
      if (mode==='copy') message = `新增 ${result.added} 个号源，跳过 ${result.skipped} 个。`;
      if (values.day) {
        state.schedule.date = values.day;
        if (state.store && state.store!==clinic.id) {state.store = clinic.id; state.schedule.doctor = '';}
        if (doctorId && state.schedule.doctor) state.schedule.doctor = doctorId;
      }
      if (form.isConnected) form.closest('dialog').close();
      if (mode==='add' && !result.available) message = '已保存时段，目前没有匹配该医生和时长的项目。';
      notify(message);
      await rerender();
    } catch (failure) {showError(failure.message);}
    finally {form.inert = false;}
  });
  await refresh();
}

export async function openSlotAvailability({state,api,show,notify,rerender}, id) {
  const {slot} = await api('/slots/'+id+'/schedule');
  if (!managedClinics(state).some(clinic => clinic.id===slot.clinicId) || slot.scheduleKind ||
      !['OPEN','CLOSED'].includes(slot.status) || Date.parse(slot.startAt)<=Date.now()) {
    throw new Error('该号源无法调整开放状态，请刷新排班。');
  }
  const open = slot.status==='CLOSED';
  const title = open?'恢复放号':'暂停放号';
  show(title,`<form id="slot-availability" class="form-grid">
    ${details([['排班时段',dateTime(slot.startAt)+' – '+dateTime(slot.endAt)]])}
    <p class="notice">已有预约会保留。</p><p class="notice error" role="alert" hidden></p>
    <div class="dialog-actions">${action(title)}</div>
  </form>`);
  const form = document.querySelector('#slot-availability');
  const key = crypto.randomUUID();
  form.addEventListener('submit',async event => {
    event.preventDefault();
    if (form.inert) return;
    form.inert = true;
    try {
      await api('/slots/'+id,{method:'PUT',idempotencyKey:key,body:{startAt:slot.startAt,endAt:slot.endAt,
        expectedVersion:slot.version,status:open?'OPEN':'CLOSED'}});
      if (form.isConnected) form.closest('dialog').close();
      notify(open?'号源已恢复开放。':'号源已暂停开放。');
      await rerender();
    } catch (error) {
      const notice = form.querySelector('[role="alert"]');
      notice.hidden = false;
      notice.textContent = error.message;
    } finally {form.inert = false;}
  });
}
