import {shift} from './ui.js';
import {decodeTeeth} from './clinical-chart.js';
import {noteKinds,readCare} from './care-model.js';

export const accounts = [
  {id:'admin', username:'admin', password:'Dental123!', role:'admin', title:'管理员', name:'林主任', initial:'管', summary:'经营总览 · 资源审批 · 发票审核', icon:'layout'},
  {id:'doctor', username:'doctor', password:'Dental123!', role:'doctor', title:'医生', name:'陈知行', initial:'医', summary:'预约患者 · 叫号接诊 · 病历与方案', icon:'clinical'},
  {id:'patient', username:'patient', password:'Dental123!', role:'patient', title:'患者', name:'李以宁', initial:'患', summary:'在线挂号 · 治疗方案 · 缴费开票', icon:'user'}
];
export const clinics = {'central':'滨江旗舰店','west':'城西口腔中心'};
export const services = {'exam':'口腔检查','clean':'超声波洁牙','follow':'牙周复查','restore':'树脂修复','ortho':'正畸咨询'};
export const times = ['09:00','09:30','10:00','10:30','11:00','13:30','14:00','14:30','15:00','15:30','16:00'];
export const states = {
  booked:['已预约','blue'], waiting:['候诊中','orange'], called:['已叫号','blue'], treating:['接诊中','green'], done:['已完成','teal'], cancelled:['已取消',''],
  pending:['待审批','orange'], approved:['已通过','green'], rejected:['已驳回',''], unpaid:['待支付','orange'], paid:['已支付','green'], issued:['已开具','teal']
};
export const initialResources = [
  {id:'room-a',name:'口腔手术室 A',type:'room',clinic:'central',code:'OR-01',location:'三层 · 手术区',enabled:true},
  {id:'room-b',name:'口腔手术室 B',type:'room',clinic:'west',code:'OR-02',location:'二层 · 手术区',enabled:true},
  {id:'scanner-a',name:'数字口内扫描仪',type:'device',clinic:'central',code:'EQ-01',location:'二层 · 器械中心',enabled:true},
  {id:'xray-a',name:'口腔 CBCT 影像设备',type:'device',clinic:'central',code:'EQ-02',location:'一层 · 影像室',enabled:true},
  {id:'scanner-b',name:'超声骨刀',type:'device',clinic:'west',code:'EQ-03',location:'二层 · 器械中心',enabled:true}
];
export function seed(day) {
  const rows = [
    ['visit-1','patient','李以宁',day,'09:00','exam','waiting','central'],
    ['visit-2','patient-a','王予安',day,'09:30','clean','waiting','central'],
    ['visit-3','patient-b','张佳禾',day,'10:00','ortho','booked','central'],
    ['visit-4','patient-c','周慕晴',day,'11:00','restore','booked','west'],
    ['visit-5','patient','李以宁',shift(day,-4),'14:00','follow','done','west'],
    ['visit-6','patient-a','王予安',shift(day,-1),'13:30','clean','done','central']
  ];
  return {
    appointments:rows.map(([id,patient,patientName,date,time,service,state,clinic],index) => ({id,patient,patientName,date,time,service,state,clinic,doctor:'doctor',number:String(index+1).padStart(3,'0')})),
    records:[{appointment:'visit-5',diagnosis:'示例随访记录',record:'已完成口腔检查。',plan:'按示例安排复诊；详情以实际医生建议为准。',instructions:'复诊时携带上次检查记录。',amount:18000,published:true}],
    bills:[{id:'bill-1',appointment:'visit-5',patient:'patient',amount:18000,state:'unpaid',paidAt:null,invoice:null},{id:'bill-2',appointment:'visit-6',patient:'patient-a',amount:26000,state:'paid',paidAt:shift(day,-1)+' 13:40',invoice:null}],
    resources:initialResources.map(item => ({...item})),
    requests:[{id:'request-1',resource:'room-a',doctor:'doctor',date:shift(day,1),start:'10:00',end:'11:00',purpose:'教学示例手术排班',state:'pending',reply:''}],
    activity:[]
  };
}

const fail = message => {throw new Error(message);};
const clean = (value, limit = 500, required = true) => {
  const text = typeof value === 'string' ? value.trim() : '';
  if ((required && !text) || text.length > limit) fail('请填写有效内容，最多 '+limit+' 字。');
  return text;
};
const clock = value => typeof value === 'string' && /^(?:[01]\d|2[0-3]):[0-5]\d$/.test(value);
const dayCheck = (date, now) => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date || '') || date < now || date > shift(now,60)) fail('请选择未来 60 天内的日期。');
  const parsed = new Date(date + 'T00:00:00Z');
  if (Number.isNaN(parsed.getTime()) || parsed.toISOString().slice(0,10) !== date) fail('请选择有效日期。');
};
const nextId = (rows,prefix) => {
  let number = rows.length+1;
  while (rows.some(row => row.id === prefix+'-'+number)) number++;
  return prefix+'-'+number;
};
export const bookingSlots = (data,date,patient = 'patient') => times.filter(time => !data.appointments.some(row =>
  row.date === date && row.time === time && row.state !== 'cancelled' && (row.doctor === 'doctor' || row.patient === patient)
));
const eligible = ['waiting','called','treating'];
export const appointmentOrder = (first,second) => (first.date+first.time+first.number).localeCompare(second.date+second.time+second.number);
export const queue = (data,doctor,date) => data.appointments.filter(row => row.doctor === doctor && row.date === date && eligible.includes(row.state)).sort(appointmentOrder);
const active = rows => rows.find(row => row.state === 'called' || row.state === 'treating');
const pick = (items,id,message) => items.find(row => row.id === id) || fail(message);
const hasConflict = (data,candidate) => data.requests.some(row => row.id !== candidate.id && row.resource === candidate.resource && row.date === candidate.date &&
  (row.state === 'pending' || row.state === 'approved') && candidate.start < row.end && candidate.end > row.start);

export function apply(data,account,intent,fields,stamp) {
  const day = stamp.slice(0,10), role = account.role;
  const allow = (...roles) => {if (!roles.includes(role)) fail('当前身份无法执行该操作。');};
  const visit = () => {
    const row = pick(data.appointments,fields.id,'未找到预约。');
    if (role === 'doctor' && row.doctor !== account.id || role === 'patient' && row.patient !== account.id) fail('没有权限查看该预约。');
    return row;
  };
  const bill = () => {
    const row = pick(data.bills,fields.id,'未找到账单。');
    if (role === 'patient' && row.patient !== account.id) fail('只能处理自己的账单。');
    return row;
  };
  const log = (label,description) => {data.activity.unshift({time:stamp,actor:account.name,label,description}); data.activity = data.activity.slice(0,150); return label;};
  switch (intent) {
    case 'book': {
      allow('patient');
      dayCheck(fields.date,day);
      if (!Object.hasOwn(clinics,fields.clinic) || !Object.hasOwn(services,fields.service) || fields.doctorId !== 'doctor' || !bookingSlots(data,fields.date,account.id).includes(fields.time)) fail('门店、服务、医生或时段不可用，请重新选择。');
      const id = nextId(data.appointments,'visit'), number = id.split('-').at(-1).padStart(3,'0');
      data.appointments.push({id,number,patient:account.id,patientName:account.name,doctor:fields.doctorId,date:fields.date,time:fields.time,clinic:fields.clinic,service:fields.service,state:'booked'});
      return log('预约成功',fields.date+' '+fields.time+' · '+clinics[fields.clinic]);
    }
    case 'cancel': {
      allow('patient','admin');
      const row = visit();
      if (!['booked','waiting'].includes(row.state)) fail('当前预约不能取消。');
      row.state = 'cancelled';
      return log('已取消预约',row.patientName+' · '+services[row.service]);
    }
    case 'checkin': {
      allow('patient','admin');
      const row = visit();
      if (row.state !== 'booked' || row.date !== day) fail('只能对当天的未签到预约签到。');
      row.state = 'waiting';
      row.checkedInAt = stamp;
      return log('签到成功，已进入候诊队列',row.patientName+' · '+row.number+' 号');
    }
    case 'call': {
      allow('doctor');
      const rows = queue(data,account.id,day);
      if (active(rows)) fail('请先完成当前患者的接诊。');
      const next = rows[0];
      if (!next) fail('暂无已签到的候诊患者。');
      next.state = 'called';
      next.calledAt = stamp;
      return log('已呼叫 '+next.number+' 号 '+next.patientName,clinics[next.clinic]);
    }
    case 'start': {
      allow('doctor');
      const row = visit();
      if (row.state !== 'called') fail('请先叫号。');
      row.state = 'treating';
      row.startedAt = stamp;
      return log('已开始接诊',row.patientName);
    }
    case 'record': {
      allow('doctor');
      const row = visit();
      if (row.state !== 'treating') fail('请先开始接诊。已发布的记录不可重复开具。');
      const followUp=fields.followUp||'';
      if (followUp) dayCheck(followUp,day);
      const publishing=fields.mode==='publish';
      const care=readCare(fields,publishing);
      const current = {appointment:row.id,diagnosis:clean(fields.diagnosis,120,publishing),record:clean(fields.record,1600,publishing),plan:clean(fields.plan,1600,publishing),instructions:clean(fields.instructions,600,false),
        ...care,teeth:decodeTeeth(fields.teeth),followUp,published:publishing};
      data.records = [...data.records.filter(record => record.appointment !== row.id),current];
      if (current.published) {
        row.state = 'done';
        current.publishedAt = stamp;
        if (current.amount > 0) data.bills.push({id:nextId(data.bills,'bill'),appointment:row.id,patient:row.patient,amount:current.amount,state:'unpaid',paidAt:null,invoice:null});
      }
      return log(current.published ? '方案已发布，接诊已完成' : '病历和方案草稿已保存',row.patientName);
    }
    case 'complete-care-session': {
      allow('doctor');
      const row=visit();
      const record=data.records.find(item=>item.appointment===row.id);
      const item=record?.items?.[fields.itemIndex];
      if (!record?.published||!item) fail('分次进度只能在已发布的方案中登记。');
      const next=item.sessions.findIndex(session=>!session.completedAt);
      if (next<0||String(next)!==String(fields.sessionIndex)) fail('请选择此项目下一项尚未完成的分次。');
      const note=clean(fields.note,300,false);
      Object.assign(item.sessions[next],{completedAt:stamp,completionNote:note,completedBy:account.name});
      return log('已登记治疗进度',row.patientName+' · '+item.name+' / '+item.sessions[next].label);
    }
    case 'care-note': {
      allow('doctor');
      const row=visit(), record=data.records.find(item=>item.appointment===row.id);
      if (!record?.published||!Object.hasOwn(noteKinds,fields.kind)) fail('当前方案无法添加笔记。');
      const linked=fields.itemIndex==null?null:record.items?.[fields.itemIndex];
      if (fields.itemIndex!=null&&!linked) fail('治疗项目不存在。');
      const value=clean(fields.note,500);
      record.notes=[...(record.notes||[]),{kind:fields.kind,value,item:linked?.name||'',author:account.name,date:stamp}];
      return log('已添加临床笔记',row.patientName+' · '+noteKinds[fields.kind]);
    }
    case 'followup-contact': {
      allow('doctor');
      const row=visit();
      const record=data.records.find(item=>item.appointment===row.id);
      if (!record?.published||!record.followUp) fail('该治疗方案没有安排复诊。');
      const note=clean(fields.note,300);
      record.contacts=[...(record.contacts||[]),{time:stamp,note}];
      return log('已记录复诊联系',row.patientName);
    }
    case 'reserve': {
      allow('doctor');
      dayCheck(fields.date,day);
      const resource = pick(data.resources,fields.resource,'未找到该资源。');
      if (!resource.enabled || !clock(fields.start) || !clock(fields.end) || fields.start >= fields.end) fail('请核对资源、开始和结束时间。');
      const item = {id:nextId(data.requests,'request'),resource:resource.id,doctor:account.id,date:fields.date,start:fields.start,end:fields.end,purpose:clean(fields.purpose,350),state:'pending',reply:''};
      if (hasConflict(data,item)) fail('该资源时段已有申请或预约，请修改时间。');
      data.requests.push(item);
      return log('已提交资源预约申请',resource.name+' · '+fields.date);
    }
    case 'resource-decision': {
      allow('admin');
      const row = pick(data.requests,fields.id,'未找到预约申请。');
      if (row.state !== 'pending') fail('该申请已处理。');
      const resource = pick(data.resources,row.resource,'未找到资源。');
      if (fields.decision === 'approved') {
        if (row.date < day || !resource.enabled || hasConflict(data,row)) fail('当前时段或资源不可用，无法批准。');
        row.state = 'approved';
      } else if (fields.decision === 'rejected') {
        row.reply = clean(fields.reply,250);
        row.state = 'rejected';
      } else fail('请选择审批结果。');
      return log(row.state === 'approved' ? '已批准资源预约' : '已驳回资源申请',resource.name);
    }
    case 'resource-toggle': {
      allow('admin');
      const row = pick(data.resources,fields.id,'未找到资源。');
      if (row.enabled && data.requests.some(item => item.resource === row.id && item.date >= day && ['pending','approved'].includes(item.state))) fail('资源有未处理或已确认的安排，暂不能停用。');
      row.enabled = !row.enabled;
      return log(row.enabled ? '资源已启用' : '资源已停用',row.name);
    }
    case 'pay': {
      allow('patient');
      const row = bill();
      if (row.state !== 'unpaid') fail('这笔账单已支付，请勿重复提交。');
      row.state = 'paid'; row.paidAt = stamp;
      return log('模拟支付成功',row.id.toUpperCase());
    }
    case 'invoice': {
      allow('patient');
      const row = bill();
      if (row.state !== 'paid' || row.invoice) fail('仅已支付且未申请的账单可申请发票。');
      row.invoice = {title:clean(fields.title,100),type:fields.type === 'company'?'company':'personal',tax:fields.type === 'company'?clean(fields.tax,40):'',state:'pending',number:'',reply:''};
      return log('已提交发票申请',row.id.toUpperCase());
    }
    case 'invoice-decision': {
      allow('admin');
      const row = bill();
      if (row.invoice?.state !== 'pending') fail('这份发票申请已处理。');
      if (fields.decision === 'issued') {
        row.invoice.state = 'issued'; row.invoice.number = 'DEMO-'+day.replaceAll('-','')+'-'+row.id.split('-').at(-1).padStart(4,'0');
        row.invoice.issuedAt = stamp;
      } else if (fields.decision === 'rejected') {
        row.invoice.reply = clean(fields.reply,250); row.invoice.state = 'rejected';
      } else fail('请选择审核结果。');
      return log(fields.decision === 'issued' ? '已开具演示发票' : '已驳回发票申请',row.id.toUpperCase());
    }
    default: fail('不支持的操作。');
  }
}
