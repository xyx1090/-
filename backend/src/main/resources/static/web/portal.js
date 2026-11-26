import {details, esc, icon, saveFile, shift, today} from './ui.js';
import {accounts, apply, bookingSlots, clinics, seed, services, states} from './portal-model.js';
import {badge, btn, cash, chrome, input, menus, note, page, select, submit, textarea, typeName} from './portal-ui.js';
import {animateClinic,clinicAuth,clinicHome,clinicSection,publicSections} from './clinic-site.js';
import {authenticateDemo,demoAccount} from './demo-accounts.js';
import {publicDirectory,staffPage,webRequest} from './web-session.js';
import {applySupply,seedSupply} from './supply-model.js';
import {supplyAction,supplyPage,supplyRoutes} from './supply-ui.js';
import {bindChart,bindChartReview} from './clinical-chart.js';
import {chartPerson,clinicalPage,clinicalRoutes} from './clinical-ui.js';
import {demoCare,noteKinds} from './care-model.js';
import {bindCareEditor,bindCareNotes,careEditor,careView,quoteDetails,workspaceHeader} from './care-ui.js';
import {bookingSchedule, showBookingSlots} from './booking-ui.js';

const store = 'dental.portal.demo.v1', session = 'dental.portal.identity.v1';
const shell = document.getElementById('shell'), main = document.getElementById('main');
const modal = document.getElementById('dialog'), toast = document.getElementById('toast');
const side = document.getElementById('side'), top = document.getElementById('top');
const demo = ['localhost','127.0.0.1','[::1]'].includes(location.hostname) && new URLSearchParams(location.search).get('demo')==='1';
if (!demo) window.addEventListener('pageshow', event=>{if(event.persisted) location.reload();});
const state = {id:demo?initialIdentity():'',me:null,directory:{},date:'',status:'',query:'',filter:'all',voice:false};
const current = () => demo?demoAccount(state.id):null;
const stamp = () => new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',dateStyle:'short',timeStyle:'medium'}).format(new Date());
let lastPage = '', careReturn = '', toastTimer;

function initialIdentity(){
  try {return sessionStorage.getItem(session)||'';} catch {return '';}
}
function read(){
  const stored=localStorage.getItem(store);
  const data=stored?JSON.parse(stored):seed(today());
  const sample=data.records.find(record=>record.appointment==='visit-5');
  const hydrated=sample&&demoCare(sample,data.appointments.find(row=>row.id==='visit-5')?.date||today());
  if (!data.supply) {
    data.supply=seedSupply(today());
    localStorage.setItem(store,JSON.stringify(data));
  } else if (hydrated) localStorage.setItem(store,JSON.stringify(data));
  return data;
}
function notify(message){
  toast.textContent=message;toast.hidden=false;
  clearTimeout(toastTimer);toastTimer=setTimeout(()=>{toast.hidden=true;},4800);
}
function formError(scope,message){
  const output=scope.querySelector('.form-error');
  if (output) {output.textContent=message;output.hidden=false;} else notify(message);
}
function openAuth(mode,booking=false){
  show(mode==='register'?'注册患者账号':'登录 Dental Cloud',clinicAuth(mode,{demo,booking}));
  modal.classList.add('clinic-auth');
  const panel=modal.querySelector('#clinic-auth-form');
  panel.addEventListener('submit',async event=>{
    event.preventDefault();
    const fields=Object.fromEntries(new FormData(panel));
    delete fields.mode;
    const submitButton=panel.querySelector('[type="submit"]');
    submitButton.disabled=true;
    try {
      if(demo&&mode==='login'){
        const account=await authenticateDemo(fields);
        read();
        sessionStorage.setItem(session,account.id);
        state.id=account.id;
        state.voice=false;
        careReturn='';
        shell.classList.remove('nav-open','collapsed');
        if(account.role!=='patient') history.replaceState(null,'','#'+menus[account.role][0][0]);
        else if(!publicSections.has(location.hash.slice(1))) history.replaceState(null,'',location.pathname+location.search);
      }else{
        const {me}=await webRequest('/auth/web/'+mode,'POST',fields);
        if(demo){location.replace('/');return;}
        state.me=me;
        const destination=staffPage(me);
        if(destination){location.assign('/web/management.html?account=web#'+destination);return;}
      }
      if(modal.open) modal.close();
      lastPage='';
      render();
      if((current()?.role==='patient'||state.me)&&booking) notify('已登录。点击「预约就诊」选择可预约时段。');
    }catch(error){formError(panel,error.message);}
    finally{submitButton.disabled=false;}
  });
  panel.elements.username.focus();
}
function openLinkedAuth(){
  const route=location.hash.slice(1);
  if(route!=='login'&&route!=='register') return;
  const url=new URL(location.href);
  const preset=demo&&route==='login'?accounts.find(account=>account.id===url.searchParams.get('test')):null;
  url.searchParams.delete('test');
  url.hash='';
  history.replaceState(null,'',url);
  if((demo&&route==='login')||(!current()&&!state.me)) {
    openAuth(route);
    if(preset) fillDemo(preset);
  }
}
function fillDemo(account){
  const panel=document.getElementById('clinic-auth-form');
  panel.elements.username.value=account.username;
  panel.elements.password.value=account.password;
  panel.querySelector('.form-error').hidden=true;
  panel.querySelector('button[type="submit"]').focus();
}
async function logout(){
  if(!demo) await webRequest('/auth/web/session','DELETE');
  if (modal.open) modal.close();
  if(demo) sessionStorage.removeItem(session);
  state.id='';state.me=null;state.voice=false;lastPage='';careReturn='';clearFilters();
  shell.classList.remove('nav-open','collapsed');
  history.replaceState(null,'',location.pathname+location.search);
  render();
  window.scrollTo(0,0);
}
function clearFilters(){Object.assign(state,{date:'',query:'',status:'',filter:'all',supplyQuery:'',supplySite:'',supplyState:'',agendaDate:'',agendaView:'week',agendaClinic:'',agendaStatus:'',patientQuery:''});}
const isPublic = (account,requested) => !account || account.role==='patient'&&publicSections.has(requested);
function render(){
  const account=current();
  const [requested,planId]=location.hash.slice(1).split('/');
  if (isPublic(account,requested)){
    const patient=demo?(account&&{demo:true}):state.me;
    const section=clinicSection(requested);
    document.title=section?section.title+' · Dental Cloud':'Dental Cloud · 口腔诊疗';
    shell.className='shell public-shell';side.innerHTML='';top.innerHTML='';
    main.innerHTML=clinicHome(patient,state.directory,requested);
    animateClinic(main);
    lastPage='';
    return;
  }
  const route=menus[account.role].some(row=>row[0]===requested)?requested:menus[account.role][0][0];
  if (lastPage!==route) {lastPage=route;clearFilters();}
  const bars=chrome(account,route);
  shell.classList.remove('public-shell');side.innerHTML=bars.side;top.innerHTML=bars.top;
  document.title=bars.label+' · Dental Cloud';
  try {
    const data=read();
    if ((route==='records'||route==='plans')&&planId) {renderCare(data,planId);return;}
    main.innerHTML=supplyRoutes.has(route)?supplyPage(data.supply,account,route,state):clinicalRoutes.has(route)?clinicalPage(data,account,route,state):page(data,account,route,state);
  }
  catch (error) {main.innerHTML=note('无法读取演示数据：'+error.message);}
  document.getElementById('visit-filters')?.addEventListener('submit',event=>{
    event.preventDefault();
    const fields=Object.fromEntries(new FormData(event.target));
    Object.assign(state,{date:fields.date,status:fields.status,query:fields.query.trim()});render();
  });
  document.getElementById('supply-filters')?.addEventListener('submit',event=>{
    event.preventDefault();
    const filter=key=>event.target.querySelector('[data-supply-filter="'+key+'"]').value;
    Object.assign(state,{supplySite:filter('site'),supplyState:filter('state'),supplyQuery:filter('query').trim()});
    render();
  });
  document.getElementById('chart-filter')?.addEventListener('submit',event=>{
    event.preventDefault();
    state.patientQuery=(new FormData(event.target).get('patientQuery')||'').trim();render();
  });
}
function show(heading,body,wide=false){
  modal.classList.remove('clinic-auth');
  modal.classList.toggle('care-dialog',wide);
  modal.innerHTML=`<header class="dialog-head"><h2 id="dialog-title">${heading}</h2><button type="button" class="icon-button" data-action="close" aria-label="关闭">${icon('x')}</button></header>${body}`;
  if (!modal.open) modal.showModal();
  bindChartReview(modal);
}
function form(heading,fields,handler,buttons=submit('提交'),wide=false){
  show(heading,`<form id="portal-form" class="form-grid">${fields}<p class="notice error form-error" role="alert" hidden></p><div class="dialog-actions">${buttons}${btn('返回','close')}</div></form>`,wide);
  const panel=document.getElementById('portal-form');
  panel.addEventListener('submit',event=>{
    event.preventDefault();
    try {handler({...Object.fromEntries(new FormData(panel)),mode:event.submitter?.value});}
    catch (error) {formError(panel,error.message);}
  });
  return panel;
}
function change(intent,fields={}){
  const data=read();
  const time=stamp(), account=current();
  const supply=intent.startsWith('supply-');
  const message=supply?applySupply(data.supply,account,intent,fields,time):apply(data,account,intent,fields,time);
  if (supply) {
    data.activity.unshift({time,actor:account.name,label:message,description:fields.id||'耗材管理'});
    data.activity=data.activity.slice(0,150);
  }
  localStorage.setItem(store,JSON.stringify(data));
  if (modal.open) modal.close();
  render();notify(message);
  return message;
}
function book(previous=null,preferred=''){
  const date=today(), selected=preferred>=date?preferred:date;
  const doctor = accounts.find(account=>account.role==='doctor');
  const fields=select('门店','clinic',[['','请选择门店'],...Object.entries(clinics)],previous?.clinic)+
    select('诊疗项目','service',[['','请选择服务'],...Object.entries(services)],previous?'follow':'')+
    select('医生','doctorId',[['','请选择医生'],[doctor.id,doctor.name]])+bookingSchedule(date,shift(date,60));
  const panel=form('预约挂号',fields,fields=>change('book',fields),submit('确认预约'));
  const fieldsByName=panel.elements;
  const schedule=panel.querySelector('.booking-schedule');
  const button=panel.querySelector('button[type="submit"]');
  fieldsByName.date.value=selected;
  function refresh(field){
    if (field==='time') {button.disabled=false;return;}
    if (field==='clinic') fieldsByName.service.value='';
    if (field==='clinic'||field==='service') fieldsByName.doctorId.value='';
    fieldsByName.service.disabled=!fieldsByName.clinic.value;
    fieldsByName.doctorId.disabled=!fieldsByName.service.value;
    schedule.hidden=!fieldsByName.doctorId.value;
    button.disabled=true;
    const available=!schedule.hidden&&fieldsByName.date.checkValidity()?bookingSlots(read(),fieldsByName.date.value,current().id):[];
    showBookingSlots(schedule,'time',available.map(time=>({id:time,label:time,remaining:1})),
      available.length?'':'该日期暂无可约时段。');
  }
  panel.addEventListener('change',event=>refresh(event.target.name));
  refresh();
}
function visit(data,id){
  const row=data.appointments.find(item=>item.id===id), account=current();
  if (!row || account.role==='patient'&&row.patient!==account.id || account.role==='doctor'&&row.doctor!==account.id) throw new Error('没有权限查看该预约。');
  return row;
}
const recordFor=(data,id)=>data.records.find(row=>row.appointment===id);
function visitDetails(data,id){
  const row=visit(data,id);
  const buttons=(current().role==='doctor'&&row.state==='treating'?btn('开具病历与方案','edit-record',id,'primary'):'')+
    (current().role!=='admin'&&recordFor(data,id)?.published?btn('查看治疗方案','plan',id):'');
  show('预约详情',details([['患者',row.patientName],['预约号',row.number],['门店',clinics[row.clinic]],['医生','陈知行'],['诊疗项目',services[row.service]],['时间',row.date+' '+row.time]])+badge(row.state)+(buttons?`<div class="dialog-actions">${buttons}</div>`:''));
}
function editRecord(data,id){
  const row=visit(data,id), record=recordFor(data,id);
  if (current().role!=='doctor'||row.state!=='treating') throw new Error('只能为当前接诊患者开具病历。');
  openCare(id);
}
function viewPlan(data,id){
  const row=visit(data,id), record=recordFor(data,id);
  if (!record?.published||current().role==='admin') throw new Error('该方案尚未发布或不可查看。');
  openCare(row.id);
}
function openCare(id){
  const currentHash=location.hash.slice(1);
  if(!currentHash.includes('/')) careReturn=currentHash;
  if(modal.open) modal.close();
  const target=(current().role==='doctor'?'records':'plans')+'/'+id;
  if(currentHash===target) render();else location.hash=target;
}
function renderCare(data,id){
  const row=visit(data,id), account=current(), record=recordFor(data,id);
  if(account.role==='admin'||account.role==='patient'&&!record?.published||!record?.published&&row.state!=='treating') throw new Error('此方案暂不可查看。');
  const editing=!record?.published;
  document.title=(editing?'编辑治疗方案':'病历与治疗方案')+' · Dental Cloud';
  main.innerHTML=`<section class="care-workspace">${workspaceHeader(row,record,editing?'edit':'view')}${editing?
    `<form id="care-form" class="form-grid">${careEditor(row,record)}<div class="care-save-bar"><p class="notice error form-error" role="alert" hidden></p><div class="dialog-actions">${submit('保存草稿','draft','')}${submit('发布方案并完成接诊','publish')}</div></div></form>`:
    careView(row,record,account.role)}</section>`;
  if(!editing){bindCareNotes(main);bindChartReview(main);return;}
  const panel=document.getElementById('care-form');
  panel.addEventListener('submit',event=>{
    event.preventDefault();
    try{change('record',{...Object.fromEntries(new FormData(panel)),id,mode:event.submitter?.value});}
    catch(error){
      if (/过敏|诊断|病历/.test(error.message)) panel.querySelector('[data-care-medical]').open=true;
      if (/方案|治疗目标|复诊|知情/.test(error.message)) panel.querySelector('[data-care-narrative]').open=true;
      formError(panel,error.message);
    }
  });
  bindChart(panel);bindCareEditor(panel);
}
function reserve(data,id){
  const resource=data.resources.find(row=>row.id===id);
  if (!resource?.enabled) throw new Error('资源不可预约。');
  const date=today();
  const fields=details([['资源',resource.name],['类型',typeName(resource.type)],['门店',clinics[resource.clinic]]])+
    input('日期','date',`type="date" min="${date}" max="${shift(date,60)}" value="${shift(date,1)}" required`)+
    `<div class="pair">${input('开始时间','start','type="time" value="10:00" required')}${input('结束时间','end','type="time" value="11:00" required')}</div>`+textarea('申请用途','purpose','',350);
  form('申请资源预约',fields,fields=>change('reserve',{...fields,resource:id}),submit('提交预约申请'));
}
function request(data,id){
  const row=data.requests.find(item=>item.id===id);
  if (!row||current().role==='patient'||current().role==='doctor'&&current().id!==row.doctor) throw new Error('没有权限查看该申请。');
  const resource=data.resources.find(item=>item.id===row.resource);
  const info=details([['资源',resource.name],['申请人','陈知行'],['门店',clinics[resource.clinic]],['时段',row.date+' '+row.start+'–'+row.end],['用途',row.purpose],['处理意见',row.reply||'—']])+badge(row.state);
  if (current().role==='admin'&&row.state==='pending') form('审批资源预约',info+textarea('审批意见（驳回时必填）','reply','',250,false),
    fields=>change('resource-decision',{id,reply:fields.reply,decision:fields.mode}),submit('批准预约','approved')+submit('驳回申请','rejected',''));
  else show('资源预约详情',info);
}
function bill(data,id){
  const row=data.bills.find(item=>item.id===id), account=current();
  if (!row||account.role==='doctor'||account.role==='patient'&&row.patient!==account.id) throw new Error('没有权限查看该账单。');
  return row;
}
function invoiceDetail(data,id){
  const row=bill(data,id), found=data.appointments.find(item=>item.id===row.appointment), invoice=row.invoice;
  const body=details([['账单编号',row.id.toUpperCase()],['项目',services[found.service]],['金额',cash(row.amount)],['缴费状态',states[row.state][0]],['支付时间',row.paidAt||'—'],['发票抬头',invoice?.title],['类型',invoice?.type==='company'?'单位':invoice?'个人':'—'],['税号',invoice?.tax||'—'],['发票状态',invoice?states[invoice.state][0]:'未申请'],['凭证编号',invoice?.number||'—'],['驳回原因',invoice?.reply||'—']]);
  if (current().role==='admin'&&invoice?.state==='pending') form('审核发票申请',body+textarea('审批意见（驳回时必填）','reply','',250,false),
    fields=>change('invoice-decision',{id,reply:fields.reply,decision:fields.mode}),submit('开具演示发票','issued')+submit('驳回申请','rejected',''));
  else show('账单与发票详情',body);
}
function newInvoice(id){
  const panel=form('申请发票',note('申请由管理员审核。演示发票不用于报销。')+select('发票类型','type',[['personal','个人'],['company','单位']])+
    input('发票抬头','title',`required maxlength="100" value="${esc(current().name)}"`)+`<div id="tax-field" hidden>${input('单位税号','tax','maxlength="40" placeholder="输入单位纳税识别号"')}</div>`,
    fields=>change('invoice',{...fields,id}),submit('提交发票申请'));
  panel.elements.type.addEventListener('change',()=>{
    const business=panel.elements.type.value==='company';
    panel.querySelector('#tax-field').hidden=!business;panel.elements.tax.required=business;
    if (business&&panel.elements.title.value===current().name) panel.elements.title.value='';
  });
}
function downloadInvoice(data,id){
  const row=bill(data,id), invoice=row.invoice;
  if (invoice?.state!=='issued') throw new Error('发票尚未开具。');
  saveFile(invoice.number+'.txt',['Dental Cloud · 演示发票凭证','此凭证仅用于教学演示，不作报销或税务用途。','凭证编号：'+invoice.number,'发票抬头：'+invoice.title,'账单编号：'+row.id.toUpperCase(),'金额：'+cash(row.amount),invoice.tax?'单位税号：'+invoice.tax:''].filter(Boolean).join('\r\n'),'text/plain;charset=utf-8');
}
function announce(message){
  if (!state.voice||!('speechSynthesis' in window)||!('SpeechSynthesisUtterance' in window)) return;
  try {const speech=new SpeechSynthesisUtterance(message);speech.lang='zh-CN';window.speechSynthesis.speak(speech);} catch {}
}
document.addEventListener('click',async event=>{
  const control=event.target.closest('[data-action]');
  if (!control) return;
  const {action,id}=control.dataset;
  try {
    if (action==='clinic-login'||action==='clinic-register'){
      openAuth(action==='clinic-login'?'login':'register');return;
    }
    if (action==='clinic-book'){
      if (!state.me&&!current()) {openAuth('login',true);return;}
      if (!demo) {location.assign('/web/management.html?account=web&book=1#appointments');return;}
      if(current().role!=='patient') return;
      history.pushState(null,'','#appointments');
      render();
      window.scrollTo(0,0);
      book();
      return;
    }
    if (action==='fill'){
      const account=accounts.find(item=>item.id===id);
      if(!account) return;
      if(demo) fillDemo(account);
      else location.assign('/?demo=1&test='+encodeURIComponent(account.id)+'#login');
      return;
    }
    if (action==='password'){
      const input=document.getElementById('login-password'), visible=input.type==='password';
      input.type=visible?'text':'password';control.textContent=visible?'隐藏':'显示';control.setAttribute('aria-pressed',String(visible));return;
    }
    if (action==='close') {modal.close();return;}
    if (action==='logout') {await logout();return;}
    if (!current()) return;
    if (action==='sidebar') {shell.classList.toggle(innerWidth<=1000?'nav-open':'collapsed');return;}
    if (action==='select-filter') {state.filter=id;render();return;}
    if (action==='clear-filters') {clearFilters();render();return;}
    if (action==='agenda-nav') {state.agendaDate=id==='today'?today():shift(state.agendaDate||today(),(id==='previous'?-1:1)*(state.agendaView==='day'?1:7));render();return;}
    if (action==='agenda-view') {state.agendaView=id;render();return;}
    const data=read();
    if (action.startsWith('supply-')) {
      supplyAction(data.supply,current(),action,id,state,{show,form,change});
      return;
    }
    switch(action){
      case 'book': book();break;
      case 'visit': visitDetails(data,id);break;
      case 'checkin': case 'start': case 'resource-toggle': change(action,{id});break;
      case 'cancel': form('取消预约',note('取消后所占用的时段会释放。'),()=>change('cancel',{id}),submit('确认取消'));break;
      case 'call': announce(change('call'));break;
      case 'edit-record': editRecord(data,id);break;
      case 'plan': viewPlan(data,id);break;
      case 'care-back': {
        const fallback=current().role==='doctor'?'records':'plans';
        location.hash=menus[current().role].some(([key])=>key===careReturn)?careReturn:fallback;
        break;
      }
      case 'care-quote': {
        const row=visit(data,id), record=recordFor(data,id);
        if(record?.published&&current().role!=='admin') show('费用明细',quoteDetails(row,record));
        break;
      }
      case 'care-note': {
        if(current().role!=='doctor') return;
        const [visitId,index]=id.split('/');
        const row=visit(data,visitId), record=recordFor(data,visitId);
        if(!record?.published) return;
        const item=index===undefined?null:record.items?.[index];
        form('添加临床笔记',details([['患者',row.patientName],['关联项目',item?.name||'整份方案']])+select('笔记分类','kind',Object.entries(noteKinds),item?'treatment':'plan')+
          textarea('笔记内容（仅医生可见）','note','',500),fields=>change('care-note',{...fields,id:visitId,itemIndex:index}),submit('保存笔记'));
        break;
      }
      case 'care-complete': {
        const [visitId,itemIndex,sessionIndex]=id.split('/');
        const row=visit(data,visitId), item=recordFor(data,visitId)?.items?.[itemIndex], stage=item?.sessions?.[sessionIndex];
        if (current().role!=='doctor'||!stage||stage.completedAt) return;
        form('登记分次完成',details([['患者',row.patientName],['治疗项目',item.name],['分次',stage.label]])+textarea('完成备注（患者可见，选填）','note','',300,false),
          fields=>{change('complete-care-session',{...fields,id:visitId,itemIndex,sessionIndex});viewPlan(read(),visitId);},submit('确认完成'));
        break;
      }
      case 'chart-person': chartPerson(data,current(),id,show);break;
      case 'follow-contact': {
        const row=visit(data,id), record=recordFor(data,id);
        if (current().role!=='doctor'||!record?.published||!record.followUp) return;
        form('记录复诊联系',details([['患者',row.patientName],['建议日期',record.followUp]])+textarea('联系结果或备注','note','',300),
          fields=>change('followup-contact',{...fields,id}),submit('保存联系记录'));
        break;
      }
      case 'follow-book': {
        const row=visit(data,id), record=recordFor(data,id);
        if (current().role==='patient'&&record?.published&&record.followUp) book(row,record.followUp);
        break;
      }
      case 'reserve': reserve(data,id);break;
      case 'request': request(data,id);break;
      case 'pay-dialog': form('模拟支付',details([['应付金额',cash(bill(data,id).amount)],['交易方式','教学模拟，不扣款']]),()=>change('pay',{id}),submit('确认模拟支付'));break;
      case 'new-invoice': newInvoice(id);break;
      case 'bill-detail': invoiceDetail(data,id);break;
      case 'download-invoice': downloadInvoice(data,id);break;
    }
  } catch (error) {notify(error.message);}
});
document.addEventListener('change',event=>{
  const target=event.target;
  if (target.id==='voice-call') state.voice=target.checked;
  if (target.dataset.agenda==='date'&&target.value&&target.checkValidity()) {state.agendaDate=target.value;render();}
  if (target.dataset.agenda==='clinic') {state.agendaClinic=target.value;render();}
  if (target.dataset.agenda==='status') {state.agendaStatus=target.value;render();}
});
window.addEventListener('hashchange',()=>{
  if(modal.open) modal.close();
  shell.classList.remove('nav-open');
  render();
  main.focus({preventScroll:true});
  window.scrollTo(0,0);
  openLinkedAuth();
});
document.querySelector('.skip')?.addEventListener('click',event=>{
  event.preventDefault();
  main.focus();
});
window.addEventListener('storage',event=>{if(event.key===store&&current()&&!modal.open) render();});
render();
openLinkedAuth();
if(!demo){
  webRequest('/auth/web/session').then(({me})=>{
    if(state.me || !me) return;
    const destination=staffPage(me);
    if(destination) location.replace('/web/management.html?account=web#'+destination);
    else {state.me=me;render();}
  }).catch(()=>{});
  publicDirectory().then(directory=>{
    state.directory=directory;
    if(!modal.open&&['#clinic-doctors','#clinic-locations'].includes(location.hash)) render();
  }).catch(()=>{});
}
