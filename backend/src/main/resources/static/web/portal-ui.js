import {avatar, empty, esc, icon, selectOptions, tag, tile, today} from './ui.js';
import {appointmentOrder, clinics, queue, services, states} from './portal-model.js';
import {lowCount} from './supply-model.js';
import {progress} from './care-model.js';

export const brand = `<div class="brand"><img src="/web/tooth.svg" alt=""><div class="brand-copy"><b>Dental Cloud</b><small>连锁口腔诊疗平台</small></div></div>`;
export const menus = {
  admin:[['overview','运营总览','home'],['agenda','诊疗日历','calendar'],['appointments','预约总览','list'],['requests','资源审批','layers'],['inventory','资源台账','store'],['supply-orders','耗材申请与调拨','layers'],['supply-stock','耗材库存台账','store'],['invoices','发票审核','wallet'],['activity','操作记录','list']],
  doctor:[['queue','接诊工作台','home'],['agenda','诊疗日历','calendar'],['appointments','预约患者','list'],['patient-chart','患者诊疗档案','users'],['records','病历与方案','clinical'],['followups','复诊随访','bell'],['resources','器械与手术室','layers'],['supply-orders','我的耗材申领','layers'],['supply-stock','耗材库存台账','store']],
  patient:[['patient','就诊首页','home'],['appointments','我的预约','calendar'],['plans','我的治疗方案','clinical'],['history','我的就诊记录','list'],['bills','费用与发票','wallet']]
};
const navGroups = {admin:{overview:'运营管理',agenda:'门诊排班',requests:'资源与耗材',invoices:'财务与记录'},
  doctor:{queue:'就诊安排','patient-chart':'患者管理',resources:'资源与耗材'},patient:{patient:'就诊服务',bills:'财务服务'}};
export const cash = cents => new Intl.NumberFormat('zh-CN',{style:'currency',currency:'CNY'}).format((cents || 0)/100);
export const badge = status => tag(...(states[status] || [status || '—','']));
export const btn = (label,action,id='',kind='',glyph='') => `<button type="button" class="btn ${kind}" data-action="${action}" data-id="${esc(id)}">${glyph?icon(glyph):''}${label}</button>`;
export const go = (route,label,kind='quiet') => `<a class="btn ${kind}" href="#${route}">${label}${icon('chevron')}</a>`;
export const note = text => `<p class="notice">${esc(text)}</p>`;
export const title = (kicker,header,subtitle,extra='') => `<div class="page-head"><div><div class="eyebrow">${kicker}</div><h1>${esc(header)}</h1><p>${esc(subtitle)}</p></div><div class="tools">${extra}</div></div>`;
export const card = (caption,sub,body,extra='') => `<section class="card section-card"><header class="card-head"><div><h2>${caption}</h2><p>${sub}</p></div>${extra}</header>${body}</section>`;
export const input = (label,name,attrs='') => `<label>${label}<input class="list-input" name="${name}" ${attrs}></label>`;
export const select = (label,name,entries,value='') => `<label>${label}<select class="list-input" name="${name}" required>${selectOptions(entries,value)}</select></label>`;
export const textarea = (label,name,value='',limit=600,required=true) => `<label>${label}<textarea name="${name}" aria-label="${esc(label)}" rows="3" maxlength="${limit}" ${required?'required':''}>${esc(value)}</textarea></label>`;
export const submit = (label,value='',kind='primary') => `<button class="btn ${kind}" type="submit" name="mode" value="${value}">${label}</button>`;
export const typeName = type => type === 'room'?'手术室':'医疗器械';
const text = (label,action,id) => btn(label,action,id,'quiet');
const grid = (headers,rows,message) => rows.length ? `<div class="table-wrap" tabindex="0" aria-label="业务数据"><table class="data portal-table"><thead><tr>${headers.map(label=>`<th scope="col">${label}</th>`).join('')}</tr></thead><tbody>${rows.map(row=>`<tr>${row.map(value=>`<td>${value}</td>`).join('')}</tr>`).join('')}</tbody></table></div>` : empty(message);
const strong = value => `<strong>${esc(value)}</strong>`;
const small = value => `<span class="cell-sub">${esc(value)}</span>`;
const buttons = items => `<div class="row-actions">${items.filter(Boolean).join('')}</div>`;
const metrics = items => `<div class="grid kpis portal-kpis">${items.map(([label,value,glyph,caption])=>`<section class="card kpi"><header>${label}${tile(glyph)}</header><div class="metric">${value}</div><div class="metric-foot">${caption}</div></section>`).join('')}</div>`;
const shortcuts = items => `<div class="portal-shortcuts">${items.map(([label,description,glyph,route,number])=>`<a class="portal-shortcut" href="#${route}">${tile(glyph)}<span><b>${label}</b><small>${description}</small></span>${number==null?'':`<strong>${number}</strong>`}${icon('chevron')}</a>`).join('')}</div>`;

export function chrome(account,route){
  const list = menus[account.role], label = list.find(item=>item[0]===route)[1];
  return {label,
    side:brand+`<nav class="nav">${list.map(([key,name,glyph])=>`${navGroups[account.role][key]?'<div class="nav-label portal-nav-group">'+navGroups[account.role][key]+'</div>':''}<a class="nav-item ${key===route?'active':''}" href="#${key}" title="${name}" ${key===route?'aria-current="page"':''}>${icon(glyph)}<span class="nav-text">${name}</span></a>`).join('')}</nav><div class="portal-side-note">${icon('info')}<div><strong>教学演示</strong><small>仅保存在当前浏览器</small>${account.role==='doctor'?'<a class="text-btn" href="/#login">登录数据库工作台</a>':''}</div></div><div class="account">${avatar(account.initial)}<span class="account-copy"><b>${account.name}</b><small>${account.title}测试账号</small></span></div>`,
    top:`<div class="left"><button type="button" class="icon-button" data-action="sidebar" aria-label="展开或折叠菜单">${icon('layout')}</button><div class="crumb"><span class="parent">工作台</span>${icon('chevron')}<strong>${label}</strong></div></div><div class="top-center">${tag('教学演示 · 不产生真实交易','blue')}</div><div class="right"><span class="top-date">${today()}</span>${btn('切换账号','clinic-login','','quiet')}${btn('退出登录','logout','','','user')}</div>`
  };
}

function appointmentTable(rows,role){
  return grid([role==='patient'?'预约号':'患者','预约时间','门店 / 项目','状态','操作'],rows.map(row=>[
    role==='patient'?strong(row.number+' 号')+small('陈知行医生'):`<span class="table-person">${avatar(row.patientName.slice(0,1))}${strong(row.patientName)}</span>${small('预约号 '+row.number)}`,
    strong(row.date)+small(row.time+' · 北京时间'),strong(services[row.service])+small(clinics[row.clinic]),badge(row.state),
    buttons([text('详情','visit',row.id),role==='doctor'&&row.state==='called'&&text('开始接诊','start',row.id),role==='doctor'&&row.state==='treating'&&text('开具病历','edit-record',row.id),
      role!=='doctor'&&row.state==='booked'&&row.date===today()&&text('签到','checkin',row.id),role!=='doctor'&&['booked','waiting'].includes(row.state)&&text('取消','cancel',row.id)])
  ]),'没有符合条件的预约。');
}
const activityTable = rows => grid(['时间','操作人','操作','说明'],rows.map(row=>[esc(row.time),esc(row.actor),strong(row.label),esc(row.description)]),'暂无操作。可切换医生或患者完成一项业务。');

function adminHome(data){
  const date=today(), visits=data.appointments.filter(row=>row.date===date&&row.state!=='cancelled');
  const requests=data.requests.filter(row=>row.state==='pending').length;
  const invoices=data.bills.filter(row=>row.invoice?.state==='pending').length;
  const requested=data.supply.orders.filter(row=>['submitted','approved'].includes(row.state)).length;
  const paid=data.bills.filter(row=>row.paidAt?.startsWith(date)).reduce((sum,row)=>sum+row.amount,0);
  const bars=['booked','waiting','called','treating','done'].map(status=>{
    const count=visits.filter(row=>row.state===status).length;
    return `<div class="status-bar"><span>${states[status][0]}</span><div class="portal-track"><i style="width:${visits.length?100*count/visits.length:0}%"></i></div><b>${count}</b></div>`;
  }).join('');
  return title('OPERATIONS / 工作台','运营总览','统一掌握各门店的预约、资源和财务处理进度。',go('agenda','打开诊疗日历','primary'))+
    metrics([['今日预约',visits.length,'calendar','两家演示门店'],['待审批资源',requests,'layers','器械及手术室'],['待审核发票',invoices,'list','患者已提交申请'],['今日模拟实收',cash(paid),'wallet','仅统计已模拟支付']])+
    `<div class="grid analysis-grid">${card('今日就诊进度','按当前预约状态统计',bars)}${card('待办中心','先处理影响就诊的事项',shortcuts([['资源预约审批','按门店和预约时段审核','layers','requests',requests],['耗材待处理','审核门店申领及中心仓发货','layers','supply-orders',requested],['门店低库存','查看低于安全线的品项','store','supply-stock',lowCount(data.supply)],['发票申请','核对已支付账单与抬头','wallet','invoices',invoices]]))}</div>`+card('最近操作','预约、诊疗、耗材与收费活动',activityTable(data.activity.slice(0,6)),go('activity','查看全部'));
}
function doctorHome(data,account,voice){
  const list=queue(data,account.id,today()), active=list.find(row=>['called','treating'].includes(row.state));
  const waiting=list.filter(row=>row.state==='waiting'), focus=active||waiting[0];
  const todayVisits=data.appointments.filter(row=>row.doctor===account.id&&row.date===today()&&row.state!=='cancelled').sort(appointmentOrder);
  const controls=`<label class="voice-switch"><input type="checkbox" id="voice-call" ${voice?'checked':''}> 语音播报</label><button type="button" class="btn primary" data-action="call" ${active||!waiting.length?'disabled':''}>${icon('bell')}呼叫下一位</button>`;
  const action=active?.state==='called'?btn('开始接诊','start',active.id,'primary','check'):active?btn('开具病历与方案','edit-record',active.id,'primary','clinical'):'';
  const banner=`<section class="call-panel"><div class="call-index">${esc(focus?.number||'—')}</div><div><small>${active?.state==='called'?'已呼叫，请患者进入诊室':active?'正在接诊':'下一位候诊患者'}</small><h2>${esc(focus?.patientName||'暂无候诊')}</h2><p>${focus?esc(clinics[focus.clinic]+' · '+focus.time+' · '+services[focus.service]):'患者签到后会出现在队列里。'}</p></div><div class="call-actions">${action}</div></section>`;
  return title('CLINICAL / 医生工作台','接诊工作台','处理候诊叫号、接诊以及诊疗方案。',controls)+metrics([['今日预约',todayVisits.length,'calendar','含已签到与待到诊'],['候诊人数',waiting.length,'users','按预约时间排序'],['正在接诊',active?.state==='treating'?1:0,'clinical','当前医生'],['今日完成',todayVisits.filter(row=>row.state==='done').length,'check','病历与方案已发布']])+banner+card('今日预约与候诊','本医生的全部当日预约，含未签到患者',appointmentTable(todayVisits,'doctor'),go('appointments','全部日期'));
}
function patientHome(data,account){
  const visits=data.appointments.filter(row=>row.patient===account.id);
  const active=visits.find(row=>['called','treating'].includes(row.state))||visits.filter(row=>['booked','waiting'].includes(row.state)&&row.date>=today()).sort(appointmentOrder)[0];
  const balance=data.bills.filter(row=>row.patient===account.id&&row.state==='unpaid').length;
  const upcoming=active?`<div class="patient-visit"><span class="patient-icon">${icon('calendar')}</span><div>${badge(active.state)}<h2>${esc(services[active.service])}</h2><p>${esc(active.date+'　'+active.time+' · '+clinics[active.clinic]+' · 陈知行医生')}</p></div><div>${active.state==='booked'&&active.date===today()?btn('到店签到','checkin',active.id,'primary','check'):go('appointments','查看预约')}</div></div>`:empty('还没有未来的预约，选一个时段开始。');
  return title('PATIENT / 就诊服务','你好，'+account.name,'在这里管理预约、治疗方案与费用。',btn('预约挂号','book','','primary','calendar'))+
    `<div class="upcoming">${card('最近一次待诊','叫号后状态会在这里更新',upcoming)}</div>`+
    card('常用服务','快速进入就诊各环节',shortcuts([['我的预约','查看日期、门店和候诊状态','calendar','appointments',null],['治疗方案','查看医生已发布的方案和复诊提醒','clinical','plans',null],['费用与发票','模拟缴费，申请演示发票','wallet','bills',balance]]));
}
function appointments(data,account,filters){
  const {role,id}=account;
  const rows=data.appointments.filter(row=>(role==='admin'||(role==='doctor'?row.doctor===id:row.patient===id))&&(!filters.date||row.date===filters.date)&&(!filters.status||row.state===filters.status)&&
    (!filters.query||[row.patientName,row.number,services[row.service],clinics[row.clinic]].some(value=>value.includes(filters.query)))).sort(appointmentOrder);
  const options=['booked','waiting','called','treating','done','cancelled'].map(state=>[state,states[state][0]]);
  const toolbar=`<form id="visit-filters" class="visit-filters">${input('预约日期','date',`type="date" value="${esc(filters.date)}"`)}${select('状态','status',[['','全部状态'],...options],filters.status).replace(' required','')}${input('搜索','query',`value="${esc(filters.query)}" placeholder="姓名、编号、项目或门店"`)}${submit('筛选')}${btn('重置','clear-filters')}</form>`;
  return title('APPOINTMENTS / 预约',role==='doctor'?'预约患者':role==='admin'?'预约总览':'我的预约','查看挂号、签到和接诊状态。',role==='patient'?btn('预约挂号','book','','primary','calendar'):'')+
    card('预约列表','共 '+rows.length+' 条结果',toolbar+appointmentTable(rows,role));
}
function records(data,account){
  const mine=account.role==='patient';
  const cards=data.records.flatMap(record=>{
    const row=data.appointments.find(item=>item.id===record.appointment);
    if (!row||!(mine?row.patient===account.id&&record.published:row.doctor===account.id)) return [];
    const stages=progress(record.items);
    return [card(esc(mine?services[row.service]:row.patientName),esc(row.date+' · '+clinics[row.clinic]),`<div class="plan-overline">${tag(record.published?'已发布':'草稿',record.published?'green':'orange')} ${stages.all?tag(stages.done+' / '+stages.all+' 次完成','blue'):''}</div>
      <h3>${esc(record.summary?.label||record.diagnosis||'未命名治疗方案')}</h3>${record.summary?.label&&record.diagnosis?`<p class="cell-sub">${esc(record.diagnosis)}</p>`:''}<p class="plan-intro">${esc(record.summary?.goal||record.plan)}</p>
      <div class="dialog-actions">${record.published?btn('查看方案','plan',row.id):btn('继续编辑','edit-record',row.id,'primary')}</div>`)];
  });
  return title('CLINICAL / 治疗记录',mine?'我的治疗方案':'病历与治疗方案',mine?'查看医生已发布的治疗方案和复诊建议。':'查阅已发布记录，继续填写病历草稿。')+(cards.length?`<div class="grid portal-record-grid">${cards.join('')}</div>`:card('治疗方案','接诊完成后自动显示',empty('还没有可查看的方案。')));
}
function segments(options,current){
  return `<div class="portal-segment">${options.map(([id,label])=>`<button type="button" class="btn ${current===id?'selected':''}" data-action="select-filter" data-id="${id}" aria-pressed="${current===id}">${label}</button>`).join('')}</div>`;
}
function resources(data,account,route,filter){
  const doctor=account.role==='doctor', approval=route==='requests';
  const requests=data.requests.filter(row=>(!doctor||row.doctor===account.id)&&(filter!=='pending'||row.state==='pending')).sort((a,b)=>b.date.localeCompare(a.date)||a.start.localeCompare(b.start));
  const table=grid(['资源','预约时段','用途','状态','操作'],requests.map(row=>{
    const resource=data.resources.find(item=>item.id===row.resource);
    return [strong(resource.name)+small(typeName(resource.type)+' · '+clinics[resource.clinic]),esc(row.date)+small(row.start+' – '+row.end),`<span class="truncate-cell">${esc(row.purpose)}</span>`,badge(row.state),text(approval&&row.state==='pending'?'审批':'详情','request',row.id)];
  }),'没有符合条件的预约申请。');
  if (approval) return title('RESOURCES / 审批','资源预约审批','审核医生提交的医疗器械和手术室预约。')+card('申请列表','待审批时段会临时保留，驳回后释放',table,segments([['all','全部'],['pending','仅待审批']],filter));
  const items=data.resources.filter(item=>(!doctor||item.enabled)&&(filter==='all'||item.type===filter)).map(item=>{
    const reserved=data.requests.filter(row=>row.resource===item.id&&['approved','pending'].includes(row.state)&&row.date>=today()).sort((a,b)=>(a.date+a.start).localeCompare(b.date+b.start))[0];
    return card(esc(item.name),esc(item.code+' · '+typeName(item.type)),`<div class="resource-meta">${tile(item.type==='room'?'store':'layers')}<div>${strong(clinics[item.clinic])}${small(item.location)}</div></div><div class="resource-foot">${item.enabled?tag(reserved?'有预约安排':'可申请','green'):tag('已停用')}${doctor?text('申请预约','reserve',item.id):text(item.enabled?'停用':'启用','resource-toggle',item.id)}</div>${reserved?small('最近安排 '+reserved.date+'　'+reserved.start+'–'+reserved.end):''}`);
  });
  return title('RESOURCES / 门诊资源',doctor?'器械与手术室':'资源台账',doctor?'选择资源和预约时段，提交后由管理员审批。':'查看各门店资源、状态与最近安排。',segments([['all','全部资源'],['device','医疗器械'],['room','手术室']],filter))+
    `<div class="grid portal-resource-grid">${items.join('')||empty('该分类没有可查看的资源。')}</div>`+(doctor?card('我的申请','查看审批结果和预约时段',table):'');
}
function bills(data,account){
  const mine=account.role==='patient', rows=data.bills.filter(row=>mine?row.patient===account.id:row.invoice);
  const table=grid(['账单','金额','付款状态','发票状态','操作'],rows.map(row=>{
    const visit=data.appointments.find(item=>item.id===row.appointment);
    return [strong(row.id.toUpperCase())+small(services[visit.service]+' · '+(mine?visit.date:visit.patientName)),strong(cash(row.amount)),badge(row.state),row.invoice?badge(row.invoice.state):tag('未申请'),
      buttons([text(!mine&&row.invoice?.state==='pending'?'审核':'详情','bill-detail',row.id),mine&&row.state==='unpaid'&&text('模拟支付','pay-dialog',row.id),mine&&row.state==='paid'&&!row.invoice&&text('申请发票','new-invoice',row.id),row.invoice?.state==='issued'&&text('下载凭证','download-invoice',row.id)])];
  }),'暂无账单或发票申请。');
  return title('BILLING / 费用与发票',mine?'费用与发票':'发票审核',mine?'按钮付款为教学演示，不会扣款。':'核对账单与发票抬头，签发演示凭证。')+
    (mine?metrics([['待支付账单',rows.filter(row=>row.state==='unpaid').length,'wallet','可点击模拟支付'],['已模拟支付',cash(rows.filter(row=>row.state==='paid').reduce((sum,row)=>sum+row.amount,0)),'check','没有真实交易'],['发票待处理',rows.filter(row=>row.invoice?.state==='pending').length,'clock','等待管理员审核'],['已开具',rows.filter(row=>row.invoice?.state==='issued').length,'list','可下载演示凭证']]):'')+
    card(mine?'我的账单':'发票申请列表',mine?'支付后可申请发票':'演示凭证不具备税务效力',table);
}
export function page(data,account,route,filters){
  switch(route){
    case 'overview': return adminHome(data);
    case 'queue': return doctorHome(data,account,filters.voice);
    case 'patient': return patientHome(data,account);
    case 'appointments': return appointments(data,account,filters);
    case 'records': case 'plans': return records(data,account);
    case 'requests': case 'inventory': case 'resources': return resources(data,account,route,filters.filter);
    case 'invoices': case 'bills': return bills(data,account);
    case 'activity': return title('OPERATIONS / 操作日志','操作记录','查看三种演示角色最近执行的业务。')+card('活动日志','按记录时间倒序',activityTable(data.activity));
  }
}
