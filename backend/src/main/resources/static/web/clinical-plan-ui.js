import {dateTime, empty, esc, icon, money, tag} from './ui.js';
import {bindChart, chartEditor, decodeTeeth, isTooth} from './clinical-chart.js';

const fields = {
  title: '方案名称', diagnosis: '诊断结论', summary: '治疗方案说明',
  instructions: '注意事项与复诊安排', followUpDate: '建议复诊日期', clinicianNote: '临床笔记（仅本人可见）'
};
const field = (label,name,value='',attributes='') => `<label>${label}<input class="list-input" name="${name}" value="${esc(value)}" ${attributes}></label>`;
const textarea = (label,name,value='',max=4000) => `<label>${label}<textarea name="${name}" rows="3" maxlength="${max}">${esc(value)}</textarea></label>`;
const box = (title,subtitle,glyph,body) => `<section class="care-box"><header class="care-heading"><span class="care-glyph">${icon(glyph)}</span>
  <div><h2>${title}</h2><p>${subtitle}</p></div></header><div class="care-box-body">${body}</div></section>`;
const toChart = content => (content?.teeth || []).map(entry=>({...entry,number:Number(entry.number)}));
const planTotal = items => items.flatMap(item=>item.sessions).reduce((total, part)=>total + Math.round(Number(part.fee)*100),0)/100;
const makeSession = (name='',fee='0.00') => ({label:name,date:null,minutes:null,fee});
const planBadge = plan => plan.published ? tag('已发布','green') : plan.version ? tag('草稿','blue') : tag('待制定');
const publishLabel = plan => plan.publishedAt ? '发布更新' : '发布方案';

async function allServices(api,clinic) {
  const path = '/clinics/'+clinic+'/services';
  const size = 100;
  const query = {size,includeStaffOnly:true};
  const result = await api(path,{query});
  for (let page=1; page*size<result.total; page++) {
    result.items.push(...(await api(path,{query:{...query,page}})).items);
  }
  const unique = new Map();
  for (const service of result.items) {
    const key = JSON.stringify([service.name,service.referencePrice,service.toothRequired]);
    if (!unique.has(key)) unique.set(key,service);
  }
  return [...unique.values()];
}

export async function loadClinicalPlan(api,id) {
  const [visit,plan] = await Promise.all([api('/encounters/'+id),api('/encounters/'+id+'/plan')]);
  const [appointment,patient,services] = await Promise.all([
    api('/appointments/'+visit.appointmentId),
    api('/appointments/'+visit.appointmentId+'/patient-summary'),
    allServices(api,visit.clinicId)
  ]);
  return {visit,plan,appointment,patient,services};
}

function planHeader({visit,plan,appointment,patient}) {
  const stage = visit.status === 'COMPLETED' ? 4 : visit.treatments.some(item=>item.currentRevision.status==='CONFIRMED') && plan.publishedAt
    ? 3 : plan.publishedAt ? 2 : 1;
  return `<header class="care-workspace-header"><div><p>接诊工作台 / 病历与治疗方案</p><h1>病历与治疗方案 ${planBadge(plan)}</h1>
    <p>${esc([patient.name,appointment.clinicName,appointment.doctorName,dateTime(appointment.startAt)].join(' · '))}</p></div>
    <div class="care-workspace-tools"><ol class="care-steps" aria-label="方案流程">${['制定方案','核对发布','实施治疗','完成'].map((word,index)=>
      `<li class="${index+1<stage?'passed':index+1===stage?'current':''}" ${index+1===stage?'aria-current="step"':''}><i>${index+1<stage?icon('check'):index+1}</i>${word}</li>`).join('')}</ol>
    <div class="care-top-actions"><button type="button" class="btn" data-action="document" data-section="clinical" data-id="${visit.id}">接诊详情</button>
    <a class="btn" href="#plans">返回方案清单</a></div></div></header>`;
}

function planForm({plan,services}) {
  const content = plan.content || {};
  const catalog = services.map(service => `<button type="button" class="palette-card" data-service-id="${service.id}">
    ${icon('clinical')}<b>${esc(service.name)}</b><small>${money(service.referencePrice)}</small></button>`).join('');
  return `<form id="clinical-plan-form" class="form-grid" data-surface-context="治疗方案">
    <div class="care-layout care-plan-layout"><div class="care-plan-column">
      ${box('牙位图','在恒牙或乳牙图上选择牙齿和牙面','clinical',chartEditor(toChart(content))+
        '<div class="plan-palette" aria-label="门店治疗项目"><strong>门店治疗项目</strong><p data-selected-tooth>先选牙位，或直接添加全口项目。</p><div class="plan-palette-buttons">'+(catalog||empty('门店暂无已公开项目，可添加自定义项目。'))+'</div></div>')}
      ${box('诊断与评估','填写治疗方案的诊断依据','list',
        field(fields.diagnosis,'diagnosis',content.diagnosis,'maxlength="240"')+textarea(fields.summary,'summary',content.summary))}
      </div><div class="care-plan-column">
      ${box('计划治疗项目','核对牙位、分次及发布后生成的待支付费用','list',
        '<div class="plan-list-head"><span data-plan-count></span><button type="button" class="btn" data-plan-action="add-item">添加自定义项目</button></div><div data-plan-list></div><div class="plan-estimate"><strong>计划费用合计</strong><b data-plan-total aria-live="polite"></b></div>')}
      ${box('方案说明与复诊','发布前请核对本次方案','list',
        field(fields.title,'title',content.title,'maxlength="100"')+
        textarea(fields.instructions,'instructions',content.instructions,1200)+field(fields.followUpDate,'followUpDate',content.followUpDate,'type="date"'))}
      ${box('临床笔记','仅本人可见','list',textarea(fields.clinicianNote,'clinicianNote',plan.clinicianNote,1200))}
      </div></div>
    <div class="care-save-bar"><span data-plan-state role="status">${plan.published?'当前版本已发布':plan.publishedAt?'正在编辑草稿，患者可见已发布版本':''}</span>
      <p class="notice error" data-plan-error role="alert" hidden></p><div class="dialog-actions">
        <button type="submit" class="btn" value="draft">保存草稿</button><button type="submit" class="btn primary" value="publish">${publishLabel(plan)}</button></div></div>
  </form>`;
}

export function clinicalPlanHtml(model) {
  return `<div class="care-workspace">${planHeader(model)}${planForm(model)}</div>`;
}

function itemForm(item, index) {
  const teeth = Array.isArray(item.teeth) ? item.teeth.join('、') : item.teeth;
  return `<article class="plan-item" data-plan-item="${index}"><header>
    <span class="plan-number">${index+1}</span><strong>治疗项目 ${index+1}</strong>
    <div class="care-item-actions"><button type="button" class="btn" data-plan-action="up" aria-label="上移项目 ${index+1}" ${index===0?'disabled':''}>↑</button>
    <button type="button" class="btn" data-plan-action="down" aria-label="下移项目 ${index+1}">↓</button>
    <button type="button" class="btn" data-plan-action="remove-item">删除项目</button></div></header>
    <div class="care-fields">${field('项目名称','item-name',item.name,'maxlength="100" required')}${field('牙位（可留空）','item-teeth',teeth,'placeholder="例如 16、36"')}</div>
    <div class="session-editor-head"><strong>分次安排</strong><button type="button" class="text-btn" data-plan-action="add-session" ${item.sessions.length>=8?'disabled':''}>添加分次</button></div>
    ${item.sessions.map((session,part)=>`<div class="edit-session" data-plan-session="${part}"><div class="session-caption"><strong>第 ${part+1} 次</strong>
      <button type="button" class="text-btn" data-plan-action="remove-session" ${item.sessions.length===1?'disabled':''}>删除本次</button></div>
      ${field('分次名称','session-label',session.label,'maxlength="80"')}
      <div class="session-fields">${field('日期','session-date',session.date,'type="date"')}${field('时长（分钟）','session-minutes',session.minutes,'type="number" min="1" max="1440"')}
      ${field('参考费用（元）','session-fee',session.fee,'inputmode="decimal" maxlength="13" required')}</div></div>`).join('')}</article>`;
}

const tokens = value => Array.isArray(value) ? value : value.split(/[、,，\s]+/).filter(Boolean);
const feePattern = /^(0|[1-9][0-9]{0,9})(?:\.[0-9]{1,2})?$/;

export function mountClinicalPlan(container,{visit,plan,services},api,notify) {
  const form = container.querySelector('#clinical-plan-form');
  const list = form.querySelector('[data-plan-list]');
  const errorBox = form.querySelector('[data-plan-error]');
  const toothHint = form.querySelector('[data-selected-tooth]');
  let selected = null, armed = null, version = plan.version;
  let operation;
  const value = (node,name) => node.querySelector('[name="'+name+'"]').value.trim();
  const readItems = () => Array.from(list.querySelectorAll('[data-plan-item]'),item=>({
    name:value(item,'item-name'),teeth:value(item,'item-teeth'),
    sessions:Array.from(item.querySelectorAll('[data-plan-session]'),session=>({
      label:value(session,'session-label'),date:value(session,'session-date')||null,
      minutes:value(session,'session-minutes') ? Number(value(session,'session-minutes')) : null,
      fee:value(session,'session-fee')
    }))
  }));
  function refreshSummary(items = readItems()) {
    const sessions = items.flatMap(item=>item.sessions);
    form.querySelector('[data-plan-count]').textContent = items.length+' 个项目 · '+sessions.length+' 次';
    form.querySelector('[data-plan-total]').textContent = sessions.every(part=>feePattern.test(part.fee)) ? money(planTotal(items)) : '待核对';
    form.dispatchEvent(new CustomEvent('plan-teeth-changed',{detail:[...new Set(items.flatMap(item=>tokens(item.teeth).map(Number)).filter(isTooth))]}));
  }
  function renderItems(items) {
    list.innerHTML = items.map(itemForm).join('') || empty('从左侧选择门店项目，或添加自定义项目。');
    const down = list.querySelector('[data-plan-item]:last-child [data-plan-action="down"]');
    if (down) down.disabled = true;
    refreshSummary(items);
  }
  function selectionHint() {
    toothHint.textContent = armed ? '请点选牙位并确认牙面，以添加 '+armed.name
      : selected ? '已选牙位 '+selected : '先选牙位，或直接添加全口项目。';
    form.querySelectorAll('[data-service-id]').forEach(button=>button.classList.toggle('armed',button.dataset.serviceId===armed?.id));
  }
  const showError = message => { errorBox.textContent = message; errorBox.hidden = !message; };
  function addItem(service) {
    const items = readItems();
    if (items.length >= 30) throw new Error('每份方案最多 30 个治疗项目。');
    items.push({name:service?.name || '',teeth:selected ? [String(selected)] : [],
      sessions:[makeSession(service?.name,service?.referencePrice || '0.00')]});
    renderItems(items);
    list.querySelector('[data-plan-item]:last-child input')?.focus();
  }
  bindChart(form);
  form.addEventListener('selected-tooth',event=>{
    selected = event.detail?.number || null;
    if (selected && armed) {
      try { addItem(armed); showError(''); } catch (error) { showError(error.message); }
      armed = null;
    }
    selectionHint();
  });
  renderItems(plan.content?.items || []);
  form.addEventListener('input',event=>{
    if (event.target.closest('[data-plan-item]')) refreshSummary();
  });
  form.addEventListener('click',event=>{
    const button = event.target.closest('[data-plan-action], [data-service-id]');
    if (!button) return;
    showError('');
    try {
      if (button.dataset.serviceId) {
        const service = services.find(row=>row.id===button.dataset.serviceId);
        if (service.toothRequired && !selected) {
          armed = armed?.id === service.id ? null : service;
          selectionHint();
        } else {
          addItem(service); armed = null; selectionHint();
        }
        return;
      }
      const choice = button.dataset.planAction;
      if (choice === 'add-item') { addItem(); return; }
      const items = readItems();
      const index = Number(button.closest('[data-plan-item]').dataset.planItem);
      const item = items[index];
      if (choice === 'up' || choice === 'down') {
        const target = index + (choice==='up'?-1:1);
        if (target>=0 && target<items.length) [items[index],items[target]]=[items[target],items[index]];
      } else if (choice === 'remove-item') items.splice(index,1);
      else if (choice === 'add-session') item.sessions.push(makeSession());
      else if (choice === 'remove-session') item.sessions.splice(Number(button.closest('[data-plan-session]').dataset.planSession),1);
      renderItems(items);
    } catch (error) { showError(error.message); }
  });
  form.addEventListener('submit',async event=>{
    event.preventDefault();
    if (form.inert) return;
    const publish = event.submitter?.value === 'publish';
    showError('');
    try {
      const items = readItems().map(item=>({...item,teeth:[...new Set(tokens(item.teeth))]}));
      if (items.some(item=>item.teeth.some(tooth=>!isTooth(Number(tooth))))) throw new Error('请填写正确的 FDI 牙位编号。');
      if (items.some(item=>item.sessions.some(session=>!feePattern.test(session.fee)))) throw new Error('请填写非负金额，最多保留两位小数。');
      const content = Object.fromEntries(['title','diagnosis','summary','instructions','followUpDate']
        .map(name=>[name,form.elements[name].value.trim()]));
      content.followUpDate ||= null;
      content.items = items;
      content.teeth = decodeTeeth(form.elements.teeth.value).map(entry=>({...entry,number:String(entry.number)}));
      form.inert = true;
      const body = {expectedVersion:version,publish,content,clinicianNote:form.elements.clinicianNote.value.trim()};
      const fingerprint = JSON.stringify(body);
      if (operation?.fingerprint !== fingerprint) operation = {fingerprint,key:crypto.randomUUID()};
      const result = await api('/encounters/'+visit.id+'/plan',{method:'PUT',body,idempotencyKey:operation.key});
      if (result.version !== version+1) throw new Error('方案已有更新版本，请重新打开方案后核对。');
      version = result.version;
      const message = result.published ? '治疗方案已发布。有新增待支付费用时，患者会收到小程序提醒。' :
        result.publishedAt ? '修订草稿已保存，患者仍可查看上一个发布版本。' : '治疗方案草稿已保存。';
      form.querySelector('[data-plan-state]').textContent = message;
      form.querySelector('button[value="publish"]').textContent = publishLabel(result);
      container.querySelector('.care-workspace-header h1 .tag').outerHTML = planBadge(result);
      notify(message);
    } catch (error) { showError(error.message); }
    finally { form.inert = false; }
  });
}
