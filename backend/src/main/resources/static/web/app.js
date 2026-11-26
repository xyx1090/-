import {action, avatar, csv, empty, esc, heading, icon, saveFile, selectOptions, shift, today} from './ui.js';
import {aggregate, bindChart, dashboard, tasksHtml} from './dashboard.js';
import {all, business, loadClinics, openAppointment, openDocument, writeAppointment, openRecordForm} from './business.js';
import {staffIdentityText, staffPage, webRequest} from './web-session.js';
import {callNext, startQueuedEncounter} from './doctor-ui.js';
import {clinicalPlanHtml, loadClinicalPlan, mountClinicalPlan} from './clinical-plan-ui.js';
import {openMaterialDetail, openMaterialEditor} from './staff-requests-ui.js';
import {openSlotSchedule} from './schedule-ui.js';
import {openScheduleManagement, openSlotAvailability} from './schedule-management-ui.js';

const groups = [
  ['总览',[['dashboard','经营工作台','home']]],
  ['诊疗运营',[['clinical','接诊工作台','clinical'],['appointments','预约管理','calendar'],['patients','患者档案','users'],['plans','治疗方案','list'],['billing','收费账单','wallet']]],
  ['门店管理',[['material-requests','物料申领','layers'],['material-review','物料审批','layers'],['stores','门店目录','store'],['doctors','医生与排班','user'],['reports','经营报表','bars']]]
];
const pages = groups.flatMap(group => group[1]);
const main = document.querySelector('#main'), shell = document.querySelector('#shell'), dialog = document.querySelector('#dialog'), toast = document.querySelector('#toast');
window.addEventListener('pageshow', event=>{if(event.persisted) location.reload();});
const state = {date:today(),days:7,store:'',stores:[],me:null,staffIdentity:null,page:'dashboard',number:0,filter:'',filterDate:'',model:null,rows:[],serial:0,voiceCall:false};
state.schedule = {date:today(),view:'week',doctor:''};
state.planPatient = '';
function visibleGroups(){
  const active = state.me?.grants.filter(grant=>!grant.revokedAt) || [];
  const manager = active.some(grant=>grant.role==='CLINIC_MANAGER');
  const admin = active.some(grant=>grant.role==='CHAIN_ADMIN');
  const allowed = new Set(manager ? ['dashboard','appointments','patients','plans','billing','material-review','stores','doctors','reports'] :
    admin ? ['dashboard','stores','doctors','reports'] : []);
  if (state.me?.doctorId && active.some(grant=>grant.role==='DOCTOR')) {
    for (const page of ['appointments','patients','clinical','plans','material-requests','doctors']) allowed.add(page);
  }
  return groups.map(([label,items])=>[label,items.filter(([key])=>allowed.has(key))]).filter(([,items])=>items.length);
}
const planId = () => location.hash.match(/^#(?:clinical|plans)\/([0-9a-f-]{36})$/i)?.[1];
const route = () => visibleGroups().flatMap(([,items])=>items).find(row => row[0] === (planId() ? 'plans' : location.hash.slice(1)))?.[0]
  || staffPage(state.me) || 'appointments';

async function api(path, options = {}) {
  const {query,body,method = 'GET',idempotencyKey} = options;
  const url = new URL('/api/v1'+path,location.origin);
  for (const [key,value] of Object.entries(query || {})) {
    if (value === undefined || value === null || value === '') continue;
    for (const part of Array.isArray(value) ? value : [value]) url.searchParams.append(key,part);
  }
  const headers = {'Accept':'application/json','X-Dental-Web':'1'};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') headers['Idempotency-Key'] = idempotencyKey || crypto.randomUUID();
  const response = await fetch(url,{method,headers,body:body === undefined ? undefined : JSON.stringify(body),cache:'no-store'});
  const data = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) {
    const error = new Error(data?.message || data?.error?.message || `请求未完成（${response.status}）`);
    error.status = response.status;
    error.code = data?.code;
    if (response.status === 401) location.replace('/web/staff-login.html');
    throw error;
  }
  return data;
}

const sectionFor = page => groups.find(group => group[1].some(item => item[0] === page))?.[0];
function renderChrome() {
  const {role,name} = state.staffIdentity;
  const initial = [...(name==='姓名未登记' ? role : name)][0];
  const current = pages.find(row => row[0] === state.page);
  document.title = `${current[1]} · Dental Cloud`;
  document.querySelector('#side').innerHTML = `<a class="brand" href="#${staffPage(state.me)}"><img src="/web/tooth.svg" alt=""><span class="brand-copy"><b>Dental Cloud</b><small>连锁牙科管理平台</small></span></a>
    <nav class="nav">${visibleGroups().map(([label,items]) => `<section aria-label="${label}"><div class="nav-label">${label}</div>${items.map(([page,text,glyph]) => `<a class="nav-item ${page === state.page?'active':''}" href="#${page}" title="${text}" ${page === state.page?'aria-current="page"':''}>${icon(glyph)}<span class="nav-text">${text}</span></a>`).join('')}</section>`).join('')}</nav>
    <button class="account" title="${esc(staffIdentityText(role,name))}" aria-label="账号与身份" data-action="profile" type="button">${avatar(initial)}<span class="account-copy"><b>${esc(role)}</b><small>${esc(name)}</small></span>${icon('chevron')}</button>`;
  const blueDot = state.model?.tasks[0].value ? '<i class="notification-dot"></i>' : '';
  document.querySelector('#top').innerHTML = `<div class="left"><button type="button" class="icon-button" data-action="sidebar" title="展开或折叠导航" aria-label="展开或折叠导航">${icon('layout')}</button><div class="crumb"><span class="parent">${sectionFor(state.page)}</span>${icon('chevron')}<strong>${current[1]}</strong></div></div>
    <label class="field scope">${icon('store')}<select id="store" aria-label="切换门店">${selectOptions([['','全部可用门店'],...state.stores.map(store => [store.id,store.name])],state.store)}</select></label>
    <div class="right"><button class="search-button" type="button" data-action="search" aria-label="搜索功能">${icon('search')}<span class="search-label">搜索功能</span><kbd>Ctrl K</kbd></button><button class="icon-button" type="button" data-action="notifications" title="运营提醒" aria-label="运营提醒">${icon('bell')}${blueDot}</button><button class="icon-button" type="button" data-action="help" title="帮助中心" aria-label="帮助中心">${icon('help')}</button><button class="icon-button" type="button" data-action="profile" title="账号与身份" aria-label="账号与身份">${avatar(initial)}</button></div>`;
}
function notify(text) {
  toast.textContent = text; toast.hidden = false; clearTimeout(notify.timer);
  notify.timer = setTimeout(() => {toast.hidden = true;},3800);
}
function show(title, body) {
  dialog.innerHTML = `<header class="dialog-head"><h2 id="dialog-title">${esc(title)}</h2><button class="icon-button" type="button" data-action="close" aria-label="关闭">${icon('x')}</button></header>${body}`;
  if (!dialog.open) dialog.showModal();
}
function profile() {
  const {role,name} = state.staffIdentity;
  show('账号与身份',`<p class="dialog-copy">${esc(staffIdentityText(role,name))}</p><div class="dialog-actions">${action('logout','退出登录','user')}</div>`);
}
function navigate(page, filter = '', filterDate = '') {
  state.filter = filter; state.filterDate = filterDate; state.number = 0;
  shell.classList.remove('nav-open');
  if (state.page === page && location.hash === '#'+page) render();
  else { navigate.inFlight = page; location.hash = page; }
}

const staff = (...roles) => state.me?.grants.some(grant => !grant.revokedAt && roles.includes(grant.role));
function clinicIds() {return (state.store ? [state.store] : state.stores.map(store => store.id));}
const context = {state, api, staff, clinicIds, notify, show, navigate, rerender:() => render()};

async function render() {
  const serial = ++state.serial;
  state.page = route();
  state.rows = [];
  renderChrome();
  if (state.page !== 'dashboard') {
    main.innerHTML = `<section class="card section-card">${empty('正在读取页面…')}</section>`;
    try {
      const encounterId = state.page === 'plans' && state.me?.doctorId && staff('DOCTOR') ? planId() : null;
      if (encounterId) {
        const model = await loadClinicalPlan(api,encounterId);
        if (serial === state.serial) {
          main.innerHTML = clinicalPlanHtml(model);
          mountClinicalPlan(main,model,api,notify);
        }
        return;
      }
      const html = await business(context);
      if (serial === state.serial) main.innerHTML = html;
    } catch (error) {
      if (serial !== state.serial) return;
      main.innerHTML = `<section class="card section-card">${heading('读取未完成','','info')}${empty(error.message)}${action('refresh','重试','refresh')}</section>`;
    }
    return;
  }
  state.model = null;
  main.innerHTML = dashboard(null,[],state);
  try {
    let appointments = [], message = '', data;
    if (!staff('CHAIN_ADMIN','CLINIC_MANAGER') || !clinicIds().length) {
      if (serial !== state.serial) return;
      main.innerHTML = dashboard(null,[],state,staff('CHAIN_ADMIN','CLINIC_MANAGER') ? '暂无可统计门店。' : '当前身份没有经营数据权限，可从左侧进入相应业务页面。');
      return;
    }
    const query = {scope:'STAFF',clinicId:state.store,from:`${state.date}T00:00:00+08:00`,to:`${shift(state.date,1)}T00:00:00+08:00`,size:50};
    const [report,list] = await Promise.all([api('/reports/dashboard',{query:{clinicIds:clinicIds(),date:state.date,days:state.days}}),staff('CLINIC_MANAGER')?api('/appointments',{query}).catch(() => null):null]);
    data = report;
    if (list) {
      appointments = list.items.sort((first,second) => first.startAt.localeCompare(second.startAt)).slice(0,5);
      appointments = await Promise.all(appointments.map(async row => ({...row,patientName:(await api(`/appointments/${row.id}/patient-summary`).catch(() => null))?.name})));
    } else message = '患者预约明细仅供有权限的门店员工查看。';
    if (serial !== state.serial) return;
    const model = aggregate(data);
    state.model = model; state.rows = appointments;
    main.innerHTML = dashboard(model,appointments,state,message);
    bindChart(main,model);
  } catch (error) {
    if (serial !== state.serial) return;
    main.innerHTML = dashboard(null,[],state,error.message);
  }
}

function search() {
  show('搜索功能','<label class="form-grid">输入模块名称<input id="search-query" class="list-input" placeholder="例如：预约、账单、门店" autocomplete="off" autofocus></label><div class="dialog-list" id="search-results"></div>');
  const input = dialog.querySelector('#search-query');
  function update() {
    const value = input.value.trim().toLowerCase();
    const choices = visibleGroups().flatMap(([,items])=>items).filter(([id,label]) => !value || label.includes(value) || id.includes(value));
    dialog.querySelector('#search-results').innerHTML = choices.map(([id,label,glyph]) => `<button type="button" class="task" data-action="search-result" data-page="${id}">${icon(glyph)}<span>${label}</span></button>`).join('') || empty('没有找到匹配的模块。');
  }
  input.addEventListener('input',update); update(); input.focus();
}
function exportDashboard() {
  if (!state.model) {notify('没有可导出的经营数据。');return;}
  const source = '业务数据库';
  saveFile(`Dental-Cloud-经营报表-${state.date}.csv`,csv([
    ['来源','日期','净实收（元）','就诊人数','预约人数','新增患者','小程序演示缴费（元）','小程序演示缴费笔数','营业额（元）'],
    ...state.model.points.map(row => [source,row.day,row.netRevenue.toFixed(2),row.visits,row.appointments,row.new,row.demoPaymentAmount.toFixed(2),row.demoPaymentCount,row.revenue.toFixed(2)]),
    [],['门店','区间净实收（元）','目标完成率','较上一同长度区间','区间营业额（元）'],
    ...state.model.ranking.map(row => [row.name,row.netRevenue.toFixed(2),row.achieved == null ? '未配置' : `${row.achieved.toFixed(1)}%`,row.change == null ? '—' : `${row.change.toFixed(1)}%`,row.revenue.toFixed(2)])
  ]),'text/csv;charset=utf-8');
  notify(`${source}报表已开始下载。`);
}

document.addEventListener('change',event => {
  const element = event.target;
  switch (element.id) {
    case 'voice-call': state.voiceCall = element.checked; break;
    case 'store': state.store = element.value; state.schedule.doctor = ''; state.number = 0; render(); break;
    case 'schedule-date': if (element.value && element.checkValidity()) {state.schedule.date = element.value; render();} break;
    case 'schedule-doctor': state.schedule.doctor = element.value; render(); break;
    case 'report-date': if (element.value && element.checkValidity()) {state.date = element.value; render();} break;
    case 'report-days': state.days = Number(element.value); render(); break;
    case 'list-filter': state.filter = element.value; state.number = 0; render(); break;
    case 'list-date': state.filterDate = element.value; state.number = 0; render(); break;
    case 'quarter-year': if (element.value && element.checkValidity()) {state.year = Number(element.value); render();} break;
    case 'quarter-number': state.quarter = Number(element.value); render(); break;
  }
});
document.addEventListener('submit',event => {
  if (event.target.id !== 'plan-search') return;
  event.preventDefault();
  state.planPatient = event.target.elements.patientName.value.trim();
  state.number = 0;
  render();
});
document.addEventListener('keydown',event => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {event.preventDefault();search();}
});
window.addEventListener('hashchange',() => {
  if (navigate.inFlight !== route()) {state.number = 0;state.filter = '';state.filterDate = '';}
  navigate.inFlight = '';
  shell.classList.remove('nav-open'); window.scrollTo(0,0); render();
});
document.addEventListener('click',async event => {
  const control = event.target.closest('[data-action]');
  if (!control) return;
  const {action: kind,id,page,filter} = control.dataset;
  try {
    switch (kind) {
      case 'sidebar': shell.classList.toggle(innerWidth <= 1000 ? 'nav-open' : 'collapsed'); break;
      case 'refresh': await render(); if (state.model || state.page !== 'dashboard') notify('页面已刷新。'); break;
      case 'export': exportDashboard(); break;
      case 'profile': profile(); break;
      case 'search': search(); break;
      case 'close': dialog.close(); break;
      case 'help': show('帮助中心','<p class="dialog-copy">用顶部切换器筛选门店，用日期和范围查看经营趋势。支持 Ctrl+K 搜索模块。记录和可执行操作由账号权限决定。</p>'); break;
      case 'notifications': show('运营提醒',state.model ? `<div class="task-list">${tasksHtml(state.model.tasks)}</div>` : empty('请在经营工作台加载数据后查看提醒。')); break;
      case 'logout':
        await webRequest('/auth/web/session','DELETE'); location.replace('/web/staff-login.html'); break;
      case 'task': case 'search-result':
        if (dialog.open) dialog.close(); navigate(page,filter,kind === 'task' && page === 'appointments' ? state.date : '');break;
      case 'previous': state.number = Math.max(0,state.number-1); render(); break;
      case 'next': state.number++; render(); break;
      case 'schedule-view': state.schedule.view = control.dataset.view; render(); break;
      case 'schedule-nav': {
        const step = Number(control.dataset.step);
        state.schedule.date = step ? shift(state.schedule.date,step*(state.schedule.view === 'week' ? 7 : 1)) : today();
        render();
        break;
      }
      case 'schedule-day': state.schedule.date = control.dataset.date; state.schedule.view = 'day'; render(); break;
      case 'slot-schedule': await openSlotSchedule(context,id,all); break;
      case 'schedule-manage': await openScheduleManagement(context,control.dataset.operation,all); break;
      case 'slot-availability': await openSlotAvailability(context,id); break;
      case 'appointment': await openAppointment(context,id); break;
      case 'appointment-write': control.disabled = true; await writeAppointment(context,id,control.dataset.operation); break;
      case 'document': await openDocument(context,id,control.dataset.section); break;
      case 'record-form': await openRecordForm(context,id,control.dataset.operation); break;
      case 'clinical-plan':
        if (dialog.open) dialog.close();
        location.hash = 'plans/'+id;
        break;
      case 'material-new': await openMaterialEditor(context); break;
      case 'material-edit': await openMaterialEditor(context,id); break;
      case 'material-detail': await openMaterialDetail(context,id); break;
      case 'queue-call': control.disabled = true; await callNext(context,id); break;
      case 'queue-start': control.disabled = true; await startQueuedEncounter(context,id); break;
      case 'quarter-export': {
        control.disabled = true;
        const year = state.year || Number(state.date.slice(0,4)), quarter = state.quarter || Math.ceil(Number(state.date.slice(5,7))/3);
        const report = await api('/reports/quarterly/exports',{method:'POST',body:{clinicIds:clinicIds(),year,quarter}});
        saveFile(`Dental-Cloud-${year}-Q${quarter}.json`,JSON.stringify(report,null,2),'application/json');
        notify('季度报表已开始下载。');break;
      }
    }
  } catch (error) {notify(error.message || '操作暂未完成。');}
  finally {if (control.isConnected) control.disabled = false;}
});

try {
  const {me,staffIdentity} = await webRequest('/auth/web/session');
  if (!staffPage(me)) location.replace('/web/staff-login.html');
  else {
    state.me = me;
    state.staffIdentity = staffIdentity || {role:'员工',name:'姓名未登记'};
    state.stores = await loadClinics(api, me);
    state.store = state.stores.length === 1 ? state.stores[0].id : '';
    await render();
  }
} catch (error) {
  main.innerHTML = `<section class="card section-card">${empty(error.message)}<a class="btn" href="/web/staff-login.html">返回登录</a></section>`;
}
