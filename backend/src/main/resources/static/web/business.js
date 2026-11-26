import {action, count, dateTime, details, empty, esc, heading, icon, money, selectOptions, shift, status, table, tag, time, today} from './ui.js';
import {appointmentTable} from './dashboard.js';
import {bookingSchedule, showBookingSlots} from './booking-ui.js';
import {doctorWorkspace, planButton} from './doctor-ui.js';
import {materialRegister, planRegister} from './staff-requests-ui.js';
import {chairOptions, doctorSchedule} from './schedule-ui.js';

const sections = {
  appointments:['预约管理','查看预约安排、确认状态和到诊记录。','calendar'],patients:['患者档案','从预约进入有权限的患者资料。','users'],
  clinical:['接诊管理','查看授权范围内的就诊记录和诊疗结果。','clinical'],billing:['收费账单','查看账单项目、收退款及结算状态。','wallet'],
  stores:['门店目录','浏览门店资料、服务项目和营业时间。','store'],
  reports:['经营报表','按季度汇总门店运营数据和财务流水。','bars']
};
const display = (page, content, trailing = '') => {
  const [title,subtitle,glyph] = sections[page];
  return `<div class="page-head"><div><div class="eyebrow">DENTAL CLOUD / WORKSPACE</div><h1>${title}</h1><p>${subtitle}</p></div><div class="tools">${trailing}</div></div><section class="card section-card">${heading(title,'',glyph)}${content}</section>`;
};
const blurb = text => `<div class="notice">${esc(text)}</div>`;
const link = (page, text) => `<a class="text-btn" href="#${page}">${text} ${icon('chevron')}</a>`;
const detailButton = (section,id) => `<button type="button" data-action="document" data-section="${section}" data-id="${esc(id)}" class="text-btn">详情</button>`;
const recordButton = (operation,id,text) => `<button type="button" class="btn" data-action="record-form" data-id="${esc(id)}" data-operation="${operation}">${text}</button>`;
const pager = (page,total,size) => {
  const pages = Math.max(1,Math.ceil(total/size));
  return `<div class="pagination"><span>共 ${count(total)} 条 · ${page+1} / ${pages}</span><button class="btn" type="button" data-action="previous" ${page === 0?'disabled':''}>上一页</button><button class="btn" type="button" data-action="next" ${page+1 >= pages?'disabled':''}>下一页</button></div>`;
};
const filterMenu = (values,selected,title) => `<label class="field"><select id="list-filter" aria-label="${title}">${selectOptions(values,selected)}</select></label>`;
const datePicker = (date,title) => `<label class="field">${icon('calendar')}<input class="list-input" type="date" id="list-date" aria-label="${title}" value="${esc(date)}"></label>`;
const dateBounds = date => date ? {from:`${date}T00:00:00+08:00`,to:`${shift(date,1)}T00:00:00+08:00`} : {};
const visibleStores = state => state.stores.filter(store => !state.store || state.store === store.id);
const nameFor = (state,id) => state.stores.find(store => store.id === id)?.name || '所属门店';
const canManage = (state,clinicId) => state.me?.grants.some(grant => !grant.revokedAt && grant.role === 'CLINIC_MANAGER' && grant.clinicId === clinicId);
const isPending = row => row.status === 'BOOKED' && row.confirmationStatus !== 'CONFIRMED';

export async function all(api,path,query={}) {
  const size = 100;
  const first = await api(path,{query:{...query,page:0,size}});
  const result = [...first.items];
  for (let page = 1; page*size < first.total; page++) {
    result.push(...(await api(path,{query:{...query,page,size}})).items);
  }
  return result;
}
const withPatientNames = (api,rows) => Promise.all(rows.map(async row => ({...row,
  patientName:(await api(`/appointments/${row.id}/patient-summary`).catch(() => null))?.name})));
export async function loadClinics(api,me) {
  const active = me.grants.filter(item => !item.revokedAt);
  const admin = active.some(item => item.role === 'CHAIN_ADMIN');
  const stores = await all(api,'/clinics',{includeDisabled:admin || undefined});
  const assigned = new Set(active.map(item => item.clinicId).filter(Boolean));
  return admin || !assigned.size ? stores : stores.filter(store => assigned.has(store.id));
}

export async function business({state,api,staff,clinicIds}) {
  const {page,store,number,filter,filterDate} = state, size = 15;
  const restrict = note => display(page,blurb(note));
  switch(page) {
    case 'appointments': {
      const options = [['','全部状态'],['PENDING','待确认'],['BOOKED','预约中'],['CHECKED_IN','已到诊'],['IN_TREATMENT','就诊中'],['COMPLETED','已完成'],['NO_SHOW','未到诊'],['PATIENT_CANCELLED','患者取消'],['CLINIC_CANCELLED','门店取消'],['RESCHEDULED','已改约']];
      const controls = `<div class="list-toolbar"><div class="controls">${filterMenu(options,filter,'预约状态')}${datePicker(filterDate,'预约日期')}</div></div>`;
      if (!staff('CLINIC_MANAGER','DOCTOR')) return restrict('有权限的门店经理和医生可以打开预约明细。');
      const query = {scope:'STAFF',clinicId:store,status:filter === 'PENDING'?'BOOKED':filter,...dateBounds(filterDate)};
      let result;
      if (filter === 'PENDING') {
        const candidates = (await all(api,'/appointments',query)).filter(isPending);
        result = {items:candidates.slice(number*size,(number+1)*size),total:candidates.length};
      } else result = await api('/appointments',{query:{...query,page:number,size}});
      result.items = await withPatientNames(api,result.items);
      state.rows = result.items;
      return display(page,controls+appointmentTable(result.items,'没有符合条件的预约记录。',true)+pager(number,result.total,size));
    }
    case 'patients':
      return display(page,blurb('员工可从预约详情查看与其工作相关的患者资料。')+link('appointments','前往预约管理'));
    case 'plans': return planRegister({state,api,staff},pager);
    case 'material-requests':
    case 'material-review': return materialRegister({state,api},pager);
    case 'clinical': {
      if (!staff('DOCTOR')) return restrict('接诊明细供接诊医生查看。');
      const [result,upcoming,queue] = await Promise.all([
        api('/encounters',{query:{scope:'STAFF',clinicId:store,page:number,size}}),
        api('/appointments',{query:{scope:'STAFF',clinicId:store,status:'BOOKED',from:dateBounds(shift(today(),1)).from,size}}),
        api('/doctor-queue')
      ]);
      const schedule = appointmentTable(await withPatientNames(api,upcoming.items),'暂无后续日期的待就诊预约。',true);
      const encounters = table(['接诊时间','门店','状态','操作'],result.items.map(row => [dateTime(row.startedAt),esc(nameFor(state,row.clinicId)),status(row.status),
        `<div class="row-actions">${detailButton('clinical',row.id)}${planButton(row.id,row.status==='IN_PROGRESS'?'开具病历与方案':'编辑治疗方案')}</div>`
      ]),'当前范围暂无接诊记录。');
      return doctorWorkspace(state,queue,schedule,encounters+pager(number,result.total,size));
    }
    case 'billing': {
      if (!staff('CLINIC_MANAGER')) return restrict('收费细目供该门店经理查看。');
      const controls = `<div class="list-toolbar">${filterMenu([['','全部账单'],['REVIEW','待复核']],filter,'账单状态')}</div>`;
      const displayStatus = row => row.needsReview ? tag('待复核','orange') : status(row.settlementStatus);
      const query = {scope:'STAFF',clinicId:store};
      let result;
      if (filter === 'REVIEW') {
        const candidates = (await all(api,'/invoices',query)).filter(row => row.needsReview && row.documentStatus === 'CONFIRMED');
        result = {items:candidates.slice(number*size,(number+1)*size),total:candidates.length};
      } else result = await api('/invoices',{query:{...query,page:number,size}});
      return display(page,controls+table(['账单日期','门店','账单金额','实收','状态','操作'],result.items.map(row => [dateTime(row.confirmedAt),esc(nameFor(state,row.clinicId)),money(row.totalAmount),money(row.receivedAmount),displayStatus(row),detailButton('billing',row.id)]),'没有符合条件的账单。')+pager(number,result.total,size));
    }
    case 'stores': {
      const rows = visibleStores(state).map(row => [`<strong>${esc(row.name)}</strong>`,esc(row.address || '—'),esc(row.businessHoursText || '09:00–18:00'),row.enabled === false?tag('停用'):tag('营业','green'),detailButton('store',row.id)]);
      return display(page,table(['门店','地址','营业时间','状态','操作'],rows,'没有可查看的门店。'));
    }
    case 'doctors': {
      const ownDoctorId = staff('DOCTOR') && !staff('CLINIC_MANAGER','CHAIN_ADMIN') ? state.me.doctorId : undefined;
      return doctorSchedule(state,visibleStores(state),api,(path,query) => all(api,path,query),{
        ownDoctorId,canReadAppointments:staff('DOCTOR','CLINIC_MANAGER')
      });
    }
    case 'reports': {
      if (!staff('CHAIN_ADMIN','CLINIC_MANAGER')) return restrict('经营报表供连锁管理员和被授权的门店经理查看。');
      if (!clinicIds().length) return display(page,empty('没有可统计的门店。'));
      const year = state.year || Number(state.date.slice(0,4)), quarter = state.quarter || Math.ceil(Number(state.date.slice(5,7))/3);
      const controls = `<div class="list-toolbar"><div class="controls"><label class="field">年份 <input type="number" id="quarter-year" aria-label="年份" min="2000" max="2100" value="${year}"></label><label class="field"><select id="quarter-number" aria-label="季度">${selectOptions([1,2,3,4].map(value => [value,`第 ${value} 季度`]),quarter)}</select></label></div>${action('quarter-export','导出季度报表','download','primary')}</div>`;
      const report = await api('/reports/quarterly',{query:{clinicIds:clinicIds(),year,quarter}});
      return display(page,controls+blurb(report.metricNote)+table(['门店','预约','到诊','患者取消','实收','退款','净实收'],[...report.clinics.map(row => [esc(nameFor(state,row.clinicId)), row.summary]),['<strong>合计</strong>',report.summary]].map(([name,row]) => [name,count(row.appointmentCount),count(row.arrivalCount),count(row.patientCancellationCount),money(row.receivedAmount),money(row.refundedAmount),money(row.netReceivedAmount)]),'本季度暂无报表。'));
    }
  }
}

export async function openAppointment({state,api,staff,show},id) {
  const row = await api(`/appointments/${id}`);
  if (!row) throw new Error('没有找到这条预约。');
  const patient = await api(`/appointments/${id}/patient-summary`).catch(() => null);
  const manager = canManage(state,row.clinicId);
  const ownsVisit = staff('DOCTOR') && state.me?.doctorId === row.doctorId;
  const button = (operation,text) => `<button type="button" class="btn primary" data-action="appointment-write" data-id="${esc(id)}" data-operation="${operation}">${text}</button>`;
  const beforeStart = Date.parse(row.startAt) > Date.now();
  const actions = (isPending(row) && beforeStart && manager?button('confirm','确认预约'):'')+
    (row.status === 'BOOKED' && manager?recordButton('check-in',id,'登记到诊'):'')+
    (row.status === 'BOOKED' && manager?recordButton('cancel',id,'取消预约'):'')+
    (row.status === 'BOOKED' && (manager || ownsVisit) && beforeStart?recordButton('reschedule',id,state.page==='doctors'?'修改预约':'改约'):'')+
    (manager && isPending(row)?recordButton('contact',id,'记录回访'):'')+
    (manager && row.status === 'COMPLETED' && row.encounterId?recordButton('invoice',row.encounterId,'生成账单'):'')+
    (row.status === 'CHECKED_IN' && ownsVisit?button('encounter','开始接诊'):'')+
    (row.encounterId && ownsVisit?planButton(row.encounterId,row.status==='IN_TREATMENT'?'开具病历与方案':'编辑治疗方案'):'');
  show('预约详情',details([['患者',patient?.name],['手机号',patient?.mobile],['门店',row.clinicName],['医生',row.doctorName],
    ['预约类型',row.appointmentKind==='SURGERY'?'手术':'普通诊疗'],['预约项目',row.serviceNameSnapshot],['预约时间',dateTime(row.startAt)],
    ['牙椅',row.chairCode || (row.status==='BOOKED'?'待签到分配':'—')],['备注',patient?.selfNote || '—'],['改约至',row.rescheduledTo ? `${row.rescheduledTo.clinicName} · ${dateTime(row.rescheduledTo.startAt)}` : '—']])+status(row.status,row.confirmationStatus)+(actions?`<div class="dialog-actions">${actions}</div>`:''));
}

export async function writeAppointment(context,id,operation) {
  const {state,api,notify,rerender,staff} = context;
  const row = await api(`/appointments/${id}`);
  const body = {occurredAt:new Date().toISOString(),expectedVersion:row.version};
  if (operation === 'confirm') body.source = 'STAFF_EXPLICIT_RESPONSE';
  if (operation === 'encounter') {
    if (!staff('DOCTOR')) throw new Error('当前身份没有接诊权限。');
    await api(`/appointments/${id}/encounter`,{method:'POST',body});
  } else await api(`/appointments/${id}/${operation}`,{method:'POST',body});
  notify('预约已更新。'); await openAppointment(context,id); await rerender();
}

export async function openDocument({state,api,show},id,section) {
  if (section === 'store') {
    const row = state.stores.find(store => store.id === id);
    if (!row) throw new Error('没有找到门店。');
    const services = (await api(`/clinics/${id}/services`,{query:{size:100}}).catch(() => null))?.items || [];
    show(row.name,details([['地址',row.address || '示例门店'],['营业时间',row.businessHoursText || '09:00–18:00'],['电话',row.contactPhone]])+table(['服务项目','参考价格'],services.map(item => [esc(item.name),money(item.referencePrice)]),'暂无可查看的服务项目。'));
    return;
  }
  if (section === 'billing') {
    const row = await api(`/invoices/${id}`);
    const mayEdit = canManage(state,row.clinicId) && row.documentStatus === 'CONFIRMED';
    const buttons = mayEdit ? (row.needsReview?recordButton('review',id,'复核账单'):'')+
      (!row.needsReview && row.settlementStatus === 'PENDING'?recordButton('receipt',id,'登记线下收款'):'')+
      (Number(row.receivedAmount) > Number(row.refundedAmount)?recordButton('refund',id,'登记退款'):'') : '';
    show('账单详情',details([['所属门店',nameFor(state,row.clinicId)],['账单金额',money(row.totalAmount)],['实收',money(row.receivedAmount)],['退款',money(row.refundedAmount)],['账单时间',dateTime(row.confirmedAt)],['复核备注',row.reviewReason]])+table(['项目','数量','金额'],row.items.map(item => [esc(item.serviceNameSnapshot),count(item.quantity),money(item.amount)]),'没有账单明细。')+(buttons?`<div class="dialog-actions">${buttons}</div>`:''));
  } else {
    const row = await api(`/encounters/${id}`);
    const mayEdit = row.status === 'IN_PROGRESS' && state.me?.doctorId === row.doctorId;
    const items = row.treatments.map(({currentRevision:item}) => [esc(item.serviceNameSnapshot),esc(item.toothPositions.join('、') || '—'),count(item.quantity),tag(({DRAFT:'草稿',CONFIRMED:'已确认',VOIDED:'已作废'})[item.status] || item.status)]);
    show('接诊详情',details([['门店',nameFor(state,row.clinicId)],['接诊时间',dateTime(row.startedAt)],['结束时间',dateTime(row.completedAt)],['接诊记录',row.result?.result?.clinicalSummary]])+status(row.status)+table(['项目','牙位','数量','状态'],items,'未记录实际治疗项目。')+
      `<div class="dialog-actions">${planButton(id,mayEdit?'开具病历与方案':'编辑治疗方案')}${mayEdit?recordButton('treatment',id,'记录治疗')+recordButton('complete',id,'完成接诊'):''}</div>`);
  }
}

function onSubmit(formId,submit,notify) {
  document.getElementById(formId).addEventListener('submit',async event => {
    event.preventDefault(); const button = event.submitter;
    try {button.disabled = true;await submit(Object.fromEntries(new FormData(event.target)));}
    catch (error) {notify(error.message);} finally {button.disabled = false;}
  });
}
const submitButton = text => `<div class="dialog-actions"><button type="submit" class="btn primary">${text}</button></div>`;
const input = (label,name,attributes = '') => `<label>${label}<input class="list-input" name="${name}" ${attributes}></label>`;
const textarea = (label,name,max = 500) => `<label>${label}<textarea name="${name}" rows="3" maxlength="${max}" required></textarea></label>`;
const select = (label,name,values) => `<label>${label}<select class="list-input" name="${name}" aria-label="${esc(label)}" required>${selectOptions(values,'')}</select></label>`;

export async function openRecordForm(context,id,operation) {
  const {state,api,show,notify,rerender} = context;
  const now = () => new Date().toISOString();
  async function submitPanel(title,fields,send,onDone) {
    show(title,`<form id="record-editor" class="form-grid">${fields}${submitButton(title)}</form>`);
    onSubmit('record-editor',async (values,form) => {
      await send(values,form);
      notify('已保存。');
      if (onDone) await onDone(); else document.getElementById('dialog').close();
      await rerender();
    },notify);
  }
  const post = (target,body) => api(target,{method:'POST',body});
  if (operation==='check-in') {
    const path = `/appointments/${id}`;
    const [row,chairs] = await Promise.all([api(path),api(path+'/check-in')]);
    const summary = details([['预约项目',row.serviceNameSnapshot],['预约时间',dateTime(row.startAt)]]);
    let fields = details([['牙椅',row.chairCode || '门店尚未配置牙椅']]);
    if (row.appointmentKind!=='SURGERY' && chairs.length) {
      fields = `<label>牙椅<select name="chairId" class="list-input" aria-label="牙椅" required>${chairOptions(chairs)}</select></label>`;
    }
    show('登记到诊',`<form id="record-editor" class="form-grid">${summary}${fields}${submitButton('确认签到')}</form>`);
    onSubmit('record-editor',async values => {
      await post(path+'/check-in',{chairId:values.chairId || null,expectedVersion:row.version,occurredAt:now()});
      notify('已登记到诊。');
      await openAppointment(context,id);
      await rerender();
    },notify);
    return;
  }
  if (['cancel','contact','reschedule'].includes(operation)) {
    const path = `/appointments/${id}`;
    const row = await api(path);
    const after = () => openAppointment(context,id);
    if (operation === 'cancel') {
      const fields = select('原因分类','reasonCode',[['SCHEDULE_CONFLICT','时间冲突'],['ILLNESS','身体原因'],['TRANSPORT','交通原因'],['COST','费用原因'],['CLINIC_UNAVAILABLE','门店无法接诊'],['OTHER','其他']])+textarea('说明','reason');
      return submitPanel('取消预约',fields,values => post(`${path}/cancel`,{...values,type:'CLINIC',expectedVersion:row.version,occurredAt:now()}),after);
    }
    if (operation === 'contact') {
      const fields = select('联系渠道','channel',[['PHONE','电话'],['IN_PERSON','当面'],['OTHER','其他']])+select('联系结果','outcome',[['UNREACHABLE','未接通'],['CONTACTED','已联系'],['CONFIRMED','明确确认'],['RESCHEDULE_INTENT','有改约意向'],['DECLINED','拒绝']])+input('联系备注','note','maxlength="500"');
      return submitPanel('记录回访',fields,values => post(`${path}/contacts`,{...values,expectedVersion:row.version,occurredAt:now()}),after);
    }
    return bookingPanel(context,row);
  }
  if (['treatment','complete','invoice'].includes(operation)) {
    const path = `/encounters/${id}`;
    const after = () => openDocument(context,id,'clinical');
    if (operation === 'invoice') {
      const choices = await all(api,`${path}/billable-treatments`);
      if (!choices.length) throw new Error('当前接诊没有可出账的已确认治疗项目。');
      const fields = blurb('按当前参考价生成账单。请核对以下项目及金额。')+table(['项目','数量','参考单价'],choices.map(item => [esc(item.serviceName),count(item.quantity),money(item.referencePrice)]),'');
      return submitPanel('确认生成账单',fields,() => post('/invoices',{encounterId:id,items:choices.map(item => ({treatmentRevisionId:item.treatmentRevisionId,unitPrice:item.referencePrice,priceReason:null}))}));
    }
    const row = await api(path);
    if (operation === 'complete') {
      const types = row.treatments.some(item => item.currentRevision.status === 'CONFIRMED') ? [['TREATMENT','已开展治疗']] : [['CONSULTATION_ONLY','仅咨询'],['NO_TREATMENT','未治疗']];
      return submitPanel('完成接诊',select('接诊结果','resultType',types)+textarea('接诊小结','clinicalSummary',4000),values => post(`${path}/complete`,{result:values,completedAt:now(),expectedVersion:row.version}),after);
    }
    const treatmentServices = await all(api,`/clinics/${row.clinicId}/services`,{includeStaffOnly:true});
    if (!treatmentServices.length) throw new Error('门店未配置治疗服务。');
    const fields = select('治疗项目','serviceId',treatmentServices.map(item => [item.id,item.name+(item.toothRequired?' · 需填写牙位':'')]))+
      input('牙位（用逗号分隔）','teeth','placeholder="例如：11, 12"')+input('数量','quantity','type="number" min="1" max="10000" value="1" required')+textarea('治疗记录','resultNote',2000);
    return submitPanel('确认治疗记录',fields,({teeth,quantity,...values}) => post(`${path}/treatments`,{...values,toothPositions:teeth.trim().split(/[,，\s]+/).filter(Boolean),quantity:Number(quantity),performedAt:now(),status:'CONFIRMED'}),after);
  }
  const path = `/invoices/${id}`;
  const row = await api(path), after = () => openDocument(context,id,'billing');
  if (operation === 'review') return submitPanel('复核并保留账单',textarea('复核说明','reason'),values => post(`${path}/review`,{...values,decision:'KEEP_EXISTING',expectedVersion:row.version}),after);
  if (operation === 'receipt') {
    const fields = blurb('此处只登记已经收到的线下款项。')+details([['应收金额',money(row.totalAmount)]])+
      select('支付方式','method',[['CASH','现金'],['BANK_TRANSFER','银行转账'],['OTHER_OFFLINE','其他线下支付']])+input('收款备注','methodNote','maxlength="200"');
    return submitPanel('登记线下收款',fields,values => post(`${path}/receipts`,{...values,amount:row.totalAmount,expectedInvoiceVersion:row.version,occurredAt:now()}),after);
  }
  if (operation === 'refund') {
    const receipts = row.receipts.filter(item => item.valid);
    if (!receipts.length) throw new Error('没有对应的有效收款记录。');
    const fields = blurb('此处只登记已经线下完成的退款。')+select('对应收款','receiptId',receipts.map(item => [item.id,`${dateTime(item.occurredAt)} · ${money(item.amount)}`]))+
      input('退款金额（元）','amount','inputmode="decimal" pattern="(0|[1-9][0-9]{0,9})[.][0-9]{2}" placeholder="0.00" required')+textarea('退款原因','reason');
    return submitPanel('登记退款',fields,values => post(`${path}/refunds`,{...values,expectedInvoiceVersion:row.version,occurredAt:now()}),after);
  }
}
async function bookingPanel({state,api,show,notify,rerender},original) {
  const manager = canManage(state,original.clinicId);
  const surgery = original.appointmentKind==='SURGERY';
  const clinics = state.stores.filter(store => store.enabled && ((manager && !surgery) || store.id===original.clinicId));
  if (!clinics.length) throw new Error('暂无可预约门店。');
  const day = today();
  const localDate = value => new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',dateStyle:'short'}).format(new Date(value));
  const originalDate = localDate(original.startAt);
  const presetClinic = original.clinicId;
  show(state.page==='doctors'?'修改预约':'改约',`<form id="booking" class="form-grid">
    ${details([['当前预约',original.serviceNameSnapshot],['当前时段',dateTime(original.startAt)+'–'+time(original.endAt)]])}
    ${surgery?details([['保留牙椅',original.chairCode]]):''}
    <label>门店<select name="clinic" class="list-input" required>${selectOptions([['','请选择门店'],...clinics.map(store => [store.id,store.name])],presetClinic)}</select></label>
    ${select('服务','serviceId',[])}${select('医生','doctorId',[])}${bookingSchedule(day)}
    ${textarea('改约原因','reason')}${submitButton('提交改约')}
  </form>`);
  const form = document.getElementById('booking');
  const {clinic,serviceId,doctorId,date} = form.elements;
  const schedule = form.querySelector('.booking-schedule');
  const submit = form.querySelector('button[type="submit"]');
  const dialog = form.closest('dialog');
  let revision = 0, operation;
  let services = [];
  const active = current => current === revision && form.isConnected && dialog.open;
  const setOptions = (control,caption,options=[],selected='') => {
    control.innerHTML = selectOptions([['',caption],...options],selected);
    control.disabled = options.length === 0;
  };

  async function refresh(field,preset = null) {
    const current = ++revision;
    const base = `/clinics/${clinic.value}`;
    const previousDoctor = doctorId.value;
    submit.disabled = true;
    showBookingSlots(schedule,'slotId',[]);
    if (field === 'clinic' || field === 'serviceId') {
      setOptions(doctorId,'请先选择服务');
      schedule.hidden = true;
    }
    if (field === 'clinic') date.value = preset ? originalDate : '';
    try {
      if (field === 'clinic') {
        setOptions(serviceId,clinic.value?'正在加载服务…':'请先选择门店');
        if (!clinic.value) return;
        const entries = await all(api,`${base}/services`,{includeStaffOnly:surgery});
        if (!active(current)) return;
        services = entries;
        setOptions(serviceId,services.length?'请选择服务':'该门店暂无可预约服务',
          services.map(item => [item.id,`${item.name} · ${item.durationMinutes} 分钟 · ${money(item.referencePrice)}`]),preset?.serviceId);
      }
      if (field === 'clinic' || field === 'serviceId') {
        if (!serviceId.value) return;
        setOptions(doctorId,'正在加载医生…');
        const eligible = await api(`${base}/doctors`,{query:{serviceId:serviceId.value,includeStaffOnly:surgery}});
        if (!active(current)) return;
        const doctors = manager ? eligible : eligible.filter(item => item.id===original.doctorId);
        setOptions(doctorId,doctors.length?'请选择医生':'暂无可接诊此项目的医生',
          doctors.map(doctor => [doctor.id,[doctor.displayName,doctor.title].filter(Boolean).join(' · ')]),
          preset?.doctorId || (field === 'serviceId' ? previousDoctor || (clinic.value===original.clinicId ? original.doctorId : '') : ''));
      }
      schedule.hidden = !doctorId.value;
      if (!doctorId.value) return;
      const query = {doctorId:doctorId.value,serviceId:serviceId.value,includeScheduleBlocks:surgery};
      const slotsPath = `${base}/slots`;
      showBookingSlots(schedule,'slotId',[],'正在查询号源…');
      if (!date.value && field !== 'date') {
        const {items} = await api(slotsPath,{query:{...query,from:new Date().toISOString(),to:dateBounds(shift(day,30)).from,size:1}});
        if (!active(current)) return;
        date.value = items.length ? localDate(items[0].startAt) : day;
        if (!items.length) {
          showBookingSlots(schedule,'slotId',[],'近 30 天暂无可约时段，可选择其他日期查询。');
          return;
        }
      }
      if (!date.checkValidity()) {
        showBookingSlots(schedule,'slotId',[],'请选择今天或之后的日期。');
        return;
      }
      const slots = await all(api,slotsPath,{...query,...dateBounds(date.value)});
      if (!active(current)) return;
      const options = slots.filter(slot => slot.doctorId === query.doctorId && slot.available && Date.parse(slot.startAt) > Date.now())
        .map(slot => ({id:slot.id,label:`${time(slot.startAt)}–${time(slot.endAt)}`,remaining:Number(slot.available)}));
      const duration = services.find(item => item.id===serviceId.value)?.durationMinutes;
      if (clinic.value===original.clinicId && doctorId.value===original.doctorId && date.value===originalDate && serviceId.value!==original.serviceId
          && Date.parse(original.endAt)-Date.parse(original.startAt)>=duration*60_000) {
        options.unshift({id:original.slotId,label:`${time(original.startAt)}–${time(original.endAt)}（保留当前时段）`});
      }
      showBookingSlots(schedule,'slotId',options,options.length?'':'该医生当天暂无可约时段，请选择其他日期。');
    } catch (error) {
      if (!active(current)) return;
      if (!schedule.hidden) showBookingSlots(schedule,'slotId',[],'号源加载失败，请重新选择日期或医生。');
      else if (serviceId.disabled) setOptions(serviceId,'服务加载失败，请重新选择门店');
      else setOptions(doctorId,'医生加载失败，请重新选择服务');
      notify(error.message);
    }
  }
  form.addEventListener('change',event => {
    const field = event.target.name;
    if (field === 'slotId') submit.disabled = false;
    else if (['clinic','serviceId','doctorId','date'].includes(field)) refresh(field);
  });
  form.addEventListener('submit',async event => {
    event.preventDefault();
    if (submit.disabled) return;
    const fields = Object.fromEntries(new FormData(form));
    if (!fields.clinic || !fields.serviceId || !fields.doctorId || !fields.slotId) return;
    submit.disabled = true;
    form.inert = true;
    try {
      const body = {targetServiceId:fields.serviceId,targetSlotId:fields.slotId,reason:fields.reason,expectedVersion:original.version};
      const fingerprint = JSON.stringify(body);
      if (operation?.fingerprint!==fingerprint) operation = {fingerprint,key:crypto.randomUUID()};
      const result = await api(`/appointments/${original.id}/reschedule`,{method:'POST',body,idempotencyKey:operation.key});
      if (state.page==='doctors' && form.isConnected) {
        state.schedule.date = localDate(result.replacement.startAt);
        if (state.store && state.store!==result.replacement.clinicId) state.store = result.replacement.clinicId;
        if (state.schedule.doctor && state.schedule.doctor!==result.replacement.doctorId) state.schedule.doctor = result.replacement.doctorId;
      }
      if (form.isConnected) dialog.close();
      notify('改约已提交。');
      await rerender();
    } catch (error) {
      if (active(revision) && ['SLOT_UNAVAILABLE','CUTOFF_PASSED'].includes(error.code)) await refresh('date');
      notify(error.message);
    } finally {
      form.inert = false;
      submit.disabled = !form.querySelector('input[name="slotId"]:checked');
    }
  });
  await refresh('clinic',original);
}
