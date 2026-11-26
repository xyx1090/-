import {isTooth,surfaces} from './clinical-chart.js';

export const recordGroups = [
  ['就诊资料',[
    ['complaint','主诉',240],['history','现病史',800],['background','既往史与既往口腔治疗',600],['medication','当前用药',300],['allergyNote','过敏原与反应',300]
  ]],
  ['检查与评估',[
    ['examination','口内外检查',800],['imaging','影像与辅助检查结果',800],['assessment','诊断依据与补充判断',600]
  ]],
  ['本次处置',[
    ['procedure','本次已做的处置',900],['advice','本次医嘱与复诊重点',600]
  ]]
];
export const allergyLabels={unknown:'未核实 / 患者不详',none:'本次问诊未报告过敏',reported:'患者报告有过敏史'};
export const categories={exam:'检查与评估',preventive:'预防与维护',restoration:'修复',periodontal:'牙周',endodontic:'牙髓治疗',surgery:'手术',ortho:'正畸',other:'其他'};
export const palette={restoration:'修复',surgery:'手术',endodontic:'牙髓治疗',ortho:'正畸',whole:'全口'};
export const catalog=[
  ['restoration','树脂充填','restoration'],['restoration','临时充填','restoration'],['restoration','树脂嵌体','restoration',['取模与准备','试戴与戴入']],
  ['restoration','陶瓷嵌体','restoration',['取模与准备','试戴与戴入']],['restoration','二硅酸锂冠','restoration',['取模','戴冠']],
  ['restoration','氧化锆冠','restoration',['取模','戴冠']],['restoration','树脂贴面','restoration'],['restoration','瓷贴面','restoration',['取模','试戴与戴入']],
  ['restoration','固定桥评估','restoration'],['restoration','修复体复查','restoration'],['surgery','拔牙评估','surgery'],
  ['surgery','术后复查','surgery'],['surgery','种植评估','surgery'],['endodontic','牙髓专科评估','endodontic'],
  ['endodontic','根管治疗记录','endodontic',['阶段一','阶段二','复评']],['endodontic','根管治疗复查','endodontic'],
  ['ortho','正畸咨询','ortho'],['ortho','正畸复诊','ortho'],['ortho','保持器复查','ortho'],
  ['exam','首次检查','whole'],['exam','影像检查','whole'],['preventive','口腔清洁','whole'],['periodontal','牙周复评','whole']
];
export const priorities={routine:'常规',priority:'优先',review:'复评后决定'};
export const noteKinds={plan:'计划',treatment:'治疗',visit:'就诊'};
const fail=message=>{throw new Error(message);};
function text(value,label,max,required=false) {
  const result=typeof value==='string'?value.trim():'';
  if (required&&!result||result.length>max) fail('请核对「'+label+'」，长度最多 '+max+' 字。');
  return result;
}
export function readFee(value) {
  if (!/^\d{1,6}(?:\.\d{1,2})?$/.test(String(value??''))) fail('费用必须为非负金额，最多两位小数。');
  const [whole,fraction='']=String(value).split('.');
  return Number(whole)*100+Number(fraction.padEnd(2,'0'));
}
export const feeText = cents => ((cents||0)/100).toFixed(2);
export const subtotal = item => item.sessions.reduce((sum,session)=>sum+session.fee,0);
export const total = items => items.reduce((sum,item)=>sum+subtotal(item),0);
export const progress = items => {
  const sessions=(items||[]).flatMap(item=>item.sessions);
  return {done:sessions.filter(session=>session.completedAt).length, all:sessions.length};
};
const defaultStage = date => ({label:'第 1 次',minutes:'',fee:'0.00',date:date||''});
export const newPlanItem = (category='other',name='',positions='',stages=[],toothFaces={}) => ({category,name,positions,toothFaces,priority:'routine',description:'',sessions:stages.length?stages.map(label=>({...defaultStage(''),label})):[defaultStage('')]});
export const newPlanSession = item => ({...defaultStage(''),label:'第 '+(item.sessions.length+1)+' 次'});
function positions(value) {
  const tokens=String(value||'').trim().split(/[\s,，、]+/).filter(Boolean);
  if (tokens.length>32||tokens.some(token=>!(/^\d\d$/.test(token)&&isTooth(Number(token))))) fail('牙位请填有效的 FDI 两位编号，例如 36、46；不限牙位时留空。');
  return [...new Set(tokens.map(Number))];
}
function plannedDate(value) {
  if (!value) return '';
  const day=new Date(value+'T00:00:00Z');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)||!Number.isFinite(day.valueOf())||day.toISOString().slice(0,10)!==value) fail('分次计划日期无效。');
  return value;
}
export function readCare(fields,publish) {
  const medical={};
  for (const [,group] of recordGroups) for (const [key,label,max] of group) medical[key]=text(fields[key],label,max);
  medical.allergy=Object.hasOwn(allergyLabels,fields.allergy)?fields.allergy:'unknown';
  if (publish&&medical.allergy==='reported'&&!medical.allergyNote) fail('请补充已报告的过敏原；不清楚时可以注明待核实。');
  const summary={label:text(fields.planTitle,'方案名称',100),goal:text(fields.planGoal,'治疗目标',600),attention:text(fields.planAttention,'风险、备选方案与知情说明',800),note:text(fields.planNote,'计划内部笔记',500)};
  let source;
  try {source=JSON.parse(fields.planItems||'[]');} catch {fail('无法读取分项治疗计划。');}
  if (!Array.isArray(source)||source.length>12) fail('最多记录 12 个治疗项目。');
  const items=source.map((item,index)=>{
    if (!item||!Object.hasOwn(categories,item.category)||!Object.hasOwn(priorities,item.priority)||!Array.isArray(item.sessions)||!item.sessions.length||item.sessions.length>8) fail('请核对第 '+(index+1)+' 个项目和分次安排。');
    const teeth=positions(item.positions);
    const toothFaces=Object.fromEntries(teeth.flatMap(number=>{
      const faces=item.toothFaces?.[number];
      if (!Array.isArray(faces)||!faces.length) return [];
      if (faces.length>5||faces.some(face=>!Object.hasOwn(surfaces,face))) fail('请核对 '+number+' 号牙的治疗牙面。');
      return [[number,[...new Set(faces)]]];
    }));
    return {name:text(item.name,'项目名称',80,true),category:item.category,priority:item.priority,positions:teeth,toothFaces,description:text(item.description,'项目说明',500),
      sessions:item.sessions.map(session=>{
        const minutes=String(session?.minutes??'').trim();
        if (minutes&&!/^(?:[1-9]\d{0,2})$/.test(minutes)) fail('预计时长应为 1–999 分钟。');
        return {label:text(session?.label,'分次名称',80,true),minutes:minutes?Number(minutes):null,date:plannedDate(session?.date||''),fee:readFee(session?.fee),completedAt:''};
      })};
  });
  const amount=items.length?total(items):readFee(fields.amount);
  if (amount>99999999) fail('演示计划总价不能超过 ¥999,999.99。');
  return {medical,summary,items,amount};
}
export function demoCare(record,day) {
  if (record.appointment!=='visit-5'||record.diagnosis!=='示例随访记录'||record.amount!==18000||record.items) return false;
  Object.assign(record,{
    medical:{complaint:'患者希望核对上次就诊后的情况，并了解本次检查结果。',history:'本次为教学示例复诊。',background:'既往诊疗记录见对应预约。',medication:'本次未登记用药。',allergy:'unknown',
      examination:'示例牙位 36 已在牙位图标注，实际检查所见由接诊医生填写。',imaging:'本例未录入影像结果。',procedure:'完成示例资料核对和口腔检查。',advice:'下次就诊时携带前次检查资料。'},
    summary:{label:'示例口腔检查与复评计划',goal:'复核既往记录，补充检查后与患者确认下一步安排。',attention:'本计划用于课程展示，不作为诊疗建议。'},
    teeth:[{number:36,state:'observe',faces:['O'],note:'示例：建议复诊时复核此牙位。'}],
    items:[
      {name:'口腔检查',category:'exam',priority:'routine',positions:[],description:'核对既往资料并记录本次检查所见。',sessions:[{label:'首次检查',minutes:30,date:'',fee:6000,completedAt:day+' 14:00:00'}]},
      {name:'牙位复评',category:'exam',priority:'review',positions:[36],description:'根据后续检查决定是否调整方案。',sessions:[{label:'复诊复评',minutes:30,date:'',fee:12000,completedAt:''}]}
    ]
  });
  return true;
}
