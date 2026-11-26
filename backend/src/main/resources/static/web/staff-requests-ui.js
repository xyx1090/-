import {action, dateTime, details, esc, heading, icon, selectOptions, table, tag} from './ui.js';

const statuses = {
  DRAFT:['草稿',''], SUBMITTED:['待审批','orange'], APPROVED:['已批准','green'], REJECTED:['已驳回','']
};
const planStatuses = {
  UNSTARTED:['待制定',''], DRAFT:['草稿','blue'], PUBLISHED:['已发布','green']
};
const orderNo = row => 'WL-' + String(row.requestNo).padStart(5,'0');
const badge = (types,status) => tag(...(types[status] || [status,'']));
const priority = value => value === 'URGENT' ? tag('加急','orange') : '普通';
const button = (kind, label, id, classes='btn') =>
  `<button type="button" class="${classes}" data-action="${kind}" data-id="${esc(id)}">${label}</button>`;
const selection = (name, value, options, extra='') =>
  `<select class="list-input" name="${name}" ${extra}>${selectOptions(options,value)}</select>`;
const notice = '<p class="notice error" data-material-error role="alert" hidden></p>';
const actions = buttons => `<div class="dialog-actions">${buttons}</div>`;
const submit = (name,mode,classes='btn primary') => `<button type="submit" class="${classes}" value="${mode}">${name}</button>`;

function list(title,description,id,tools,content) {
  return `<div class="page-head"><div><h1>${title}</h1><p>${description}</p></div><div class="tools">${tools}</div></div>
    <section class="card section-card">${heading(id,'','list')}${content}</section>`;
}

export async function planRegister({state,api,staff}, pager) {
  const manager = staff('CLINIC_MANAGER');
  const result = await api('/treatment-plans',{query:{scope:manager?'CLINIC':'SELF',clinicId:state.store,patientName:state.planPatient,page:state.number,size:15}});
  const search = `<form class="list-toolbar" id="plan-search" role="search"><div class="controls">
    <label class="field">${icon('search')}<input class="list-input" type="search" name="patientName" aria-label="患者姓名" placeholder="按患者姓名查找" value="${esc(state.planPatient)}" maxlength="50"></label>
    <button type="submit" class="btn">查找</button></div></form>`;
  const headers = ['患者','门店','接诊医生','接诊时间',...(manager?[]:['方案名称']),'方案状态','更新时间','操作'];
  const rows = result.items.map(row => [
    esc(row.patientName),esc(row.clinicName),esc(row.doctorName),dateTime(row.startedAt),...(manager?[]:[esc(row.title || '—')]),
    badge(planStatuses,row.status),dateTime(row.updatedAt),manager
      ? button('appointment','预约详情',row.appointmentId,'text-btn')
      : button('clinical-plan',row.status==='UNSTARTED'?'开具方案':'编辑方案',row.encounterId,'text-btn')
  ]);
  return list('治疗方案',manager?'查看获授权门店的方案进度。':'按患者查找本人接诊记录，开具或修改治疗方案。','方案清单',
    manager ? '' : `<a class="btn" href="#clinical">${icon('clinical')}接诊工作台</a>`,
    search+table(headers,rows,'没有符合条件的治疗方案或接诊记录。')+pager(result.page,result.total,result.size));
}

export async function materialRegister({state,api}, pager) {
  const manager = state.page === 'material-review';
  const result = await api('/material-requests',{query:{scope:manager?'CLINIC':'SELF',clinicId:state.store,page:state.number,size:15}});
  const rows = result.items.map(row => [
    `<strong>${orderNo(row)}</strong>`,esc(row.clinicName),esc(row.doctorName),row.itemCount,priority(row.priority),
    badge(statuses,row.status),dateTime(row.updatedAt),
    button('material-detail',manager&&row.status==='SUBMITTED'?'审批':'查看单据',row.id,'text-btn')
  ]);
  return list(manager?'物料审批':'物料申领',manager?'处理获授权门店的物料申请。':'填写门店、物料和数量，提交后可查看审批进度。',
    '申领单据',manager?'':action('material-new','新建领用申请','layers','primary'),
    table(['单号','收货门店','申请人','品项数','优先级','状态','更新时间','操作'],rows,'当前范围暂无物料单据。')+
    pager(result.page,result.total,result.size));
}

function bindWrite(form,path,method,makeBody,api,after) {
  const feedback = form.querySelector('[data-material-error]');
  let operation = null;
  form.addEventListener('submit',async event => {
    event.preventDefault();
    feedback.hidden = true;
    try {
      const body = makeBody(event.submitter.value);
      const fingerprint = JSON.stringify(body);
      if (operation?.fingerprint !== fingerprint) operation = {fingerprint,key:crypto.randomUUID()};
      form.inert = true;
      const result = await api(path,{method,body,idempotencyKey:operation.key});
      await after(result);
    } catch (error) {
      feedback.textContent = error.message;
      feedback.hidden = false;
    } finally {form.inert = false;}
  });
}

export async function openMaterialEditor(context,id) {
  const {api,state,show,rerender,notify} = context;
  const [catalog,current] = await Promise.all([
    api('/material-items'), id ? api('/material-requests/'+id) : null
  ]);
  const assigned = new Set(state.me.grants.filter(row => row.role==='DOCTOR' && !row.revokedAt).map(row => row.clinicId));
  const clinics = state.stores.filter(row => row.enabled && assigned.has(row.id));
  if (!current && !clinics.length) throw new Error('暂无可申领的门店。');
  if (!current && !catalog.length) throw new Error('物料目录尚未配置。');

  const row = current?.request;
  const existing = new Map((current?.lines || []).map(line=>[line.code,line]));
  const offered = new Set(catalog.map(item=>item.code));
  const items = catalog.concat((current?.lines || []).filter(line=>!offered.has(line.code)));
  const preferred = clinics.some(clinic=>clinic.id===state.store) ? state.store : clinics[0]?.id;
  const clinic = row
    ? `<p>收货门店 <strong>${esc(row.clinicName)}</strong></p>`
    : `<label>收货门店${selection('clinic',preferred,clinics.map(item=>[item.id,item.name]),'required')}</label>`;
  const quantities = table(['物料','单位','申领数量'],items.map(item=>[
    `<strong>${esc(item.name)}</strong><br><small class="muted">${esc(item.code)}${offered.has(item.code)?'':' · 已停用，请把数量改为 0'}</small>`,
    esc(item.unit),`<input class="list-input" data-material-qty="${esc(item.code)}" aria-label="${esc(item.name)}数量"
      type="number" step="1" min="0" max="9999" value="${existing.get(item.code)?.quantity || ''}">`
  ]),'暂无物料。');
  show(row?'编辑物料申请':'新建物料申领',`<form class="form-grid" id="material-editor">${clinic}
    <label>优先级${selection('priority',row?.priority || 'NORMAL',[['NORMAL','普通'],['URGENT','加急']])}</label>
    <label>申领用途<textarea name="purpose" rows="3" maxlength="500" placeholder="提交审批时必填">${esc(row?.purpose)}</textarea></label>
    ${quantities}${notice}${actions(submit('保存草稿','draft','btn')+submit('提交审批','submit'))}</form>`);
  const form = document.getElementById('material-editor');
  bindWrite(form,id?'/material-requests/'+id:'/material-requests',id?'PUT':'POST',mode=>{
    const fields = new FormData(form);
    const lines = [...form.querySelectorAll('[data-material-qty]')].filter(input=>Number(input.value)>0)
      .map(input=>({code:input.dataset.materialQty,quantity:Number(input.value)}));
    const purpose = fields.get('purpose').trim();
    if (!lines.length) throw new Error('请填写至少一种物料的申领数量。');
    if (mode==='submit' && !purpose) throw new Error('提交前请填写申领用途。');
    return {clinicId:row?.clinicId || fields.get('clinic'),priority:fields.get('priority'),purpose,submit:mode==='submit',
      expectedVersion:row?.version || 0,lines};
  },api,async ({request})=>{
    document.getElementById('dialog').close();
    if (!id) state.number=0;
    notify(`${orderNo(request)} ${request.status==='SUBMITTED'?'已提交审批':'已保存草稿'}。`);
    await rerender();
  });
}

export async function openMaterialDetail(context,id) {
  const {state,api,show,notify,rerender} = context;
  const {request:row,lines} = await api('/material-requests/'+id);
  const manager = state.page==='material-review';
  const header = details([['单号',orderNo(row)],['收货门店',row.clinicName],['申请医生',row.doctorName],
    ['优先级',row.priority==='URGENT'?'加急':'普通'],['申领用途',row.purpose || '—'],['状态',statuses[row.status]?.[0]],
    ['提交时间',dateTime(row.submittedAt)],['审批时间',dateTime(row.reviewedAt)],['审批意见',row.reviewNote || '—']]);
  const content = header + table(['物料','单位','申请数量'],lines.map(line=>[
    `<strong>${esc(line.name)}</strong> <small class="muted">${esc(line.code)}</small>`,esc(line.unit),line.quantity
  ]),'没有物料明细。');
  if (manager && row.status==='SUBMITTED') {
    show('审批物料申请',content+`<form class="form-grid" id="material-review-form">
      <label>审批意见<textarea name="note" rows="3" maxlength="500" placeholder="驳回时必填"></textarea></label>${notice}
      ${actions(submit('驳回申请','REJECTED','btn')+submit('批准申请','APPROVED'))}</form>`);
    const form = document.getElementById('material-review-form');
    bindWrite(form,'/material-requests/'+id+'/review','POST',decision=>{
      const note = new FormData(form).get('note').trim();
      if (decision==='REJECTED' && !note) throw new Error('请填写驳回原因。');
      return {decision,note,expectedVersion:row.version};
    },api,async ({request})=>{
      notify(`${orderNo(request)} ${statuses[request.status][0]}。`);
      await openMaterialDetail(context,id);
      await rerender();
    });
    return;
  }
  const editable = !manager && ['DRAFT','REJECTED'].includes(row.status);
  show('物料申请详情',content+(editable?actions(button('material-edit','编辑申请',row.id,'btn primary')):''));
}
