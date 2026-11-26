import {clinics} from './portal-model.js';

export const locations = {warehouse:'连锁中心仓',...clinics};
export const products = [
  {id:'gloves',code:'DC-001',name:'一次性检查手套',unit:'盒',minimum:12},
  {id:'film',code:'DC-002',name:'口腔隔离膜',unit:'卷',minimum:6},
  {id:'tip',code:'DC-003',name:'一次性吸唾管',unit:'包',minimum:8},
  {id:'mirror',code:'DC-004',name:'一次性口镜',unit:'盒',minimum:6},
  {id:'resin',code:'DC-005',name:'复合树脂',unit:'支',minimum:4},
  {id:'kit',code:'DC-006',name:'无菌护理包',unit:'包',minimum:10}
];
export const flow = {
  draft:['草稿',''], submitted:['待审批','orange'], approved:['待发货','blue'],
  shipped:['待收货','blue'], received:['已收货','green'], partial:['差异收货','orange'], rejected:['已驳回','']
};
export const movements = {opening:'期初结存',receive:'手工入库',issue:'诊疗领用',count:'盘点调整',ship:'调拨出库',transfer:'调拨收货'};
const initial = {warehouse:[96,36,45,30,26,70],central:[28,12,7,11,5,9],west:[10,9,11,7,3,14]};

export function seedSupply(day) {
  const time=day+' 08:00:00';
  return {
    ledger:Object.entries(initial).flatMap(([location,counts])=>products.map((product,index)=>({
      location,product:product.id,kind:'opening',delta:counts[index],after:counts[index],time,who:'开账',reference:'OPEN',reason:'演示期初数量'
    }))),
    orders:[{id:'SUP-0001',location:'central',doctor:'doctor',name:'陈知行',created:time,state:'submitted',priority:'normal',
      reason:'补充近期预约增加的诊疗耗材',items:[{product:'tip',requested:12},{product:'kit',requested:10}],
      events:[{time,who:'陈知行',label:'提交申请',note:'演示补货单'}]}]
  };
}
export function balances(supply) {
  const result=Object.fromEntries(Object.keys(locations).map(location=>[location,Object.fromEntries(products.map(item=>[item.id,0]))]));
  supply.ledger.forEach(item=>{result[item.location][item.product]=item.after;});
  return result;
}
export const reserved = (supply,id,exclude='') => supply.orders.filter(order=>order.id!==exclude&&order.state==='approved').reduce((sum,order)=>
  sum+(order.items.find(item=>item.product===id)?.approved||0),0);
export const lowCount = supply => {
  const stock=balances(supply);
  return Object.keys(clinics).reduce((count,location)=>count+products.filter(product=>stock[location][product.id]<product.minimum).length,0);
};
const fail=message=>{throw new Error(message);};
const string=(value,condition='请填写原因或说明。')=>{
  const result=String(value||'').trim();
  if (!result||result.length>300) fail(condition);
  return result;
};
function quantity(value,zero=false) {
  if (!/^\d{1,5}$/.test(String(value??'')) || (!zero&&Number(value)===0)) fail(zero?'数量应是 0–99999 的整数。':'数量应是 1–99999 的整数。');
  return Number(value);
}
export function applySupply(supply,account,intent,fields,time) {
  const allow=role=>{if (account.role!==role) fail('当前身份没有此操作权限。');};
  const stock=balances(supply);
  const mark=(order,label,note='')=>{order.events.push({time,who:account.name,label,note});return label;};
  const orderById=()=>{
    const order=supply.orders.find(item=>item.id===fields.id);
    if (!order||account.role==='doctor'&&order.doctor!==account.id) fail('没有找到可操作的领用单。');
    return order;
  };
  const post=(location,id,kind,delta,reference,reason)=>{
    const after=stock[location][id]+delta;
    if (after<0 || after>99999) fail('变动后的库存必须在 0–99999 之间。');
    stock[location][id]=after;
    supply.ledger.push({location,product:id,kind,delta,after,time,who:account.name,reference,reason});
  };
  switch(intent) {
    case 'supply-order': {
      allow('doctor');
      if (!Object.hasOwn(clinics,fields.location)) fail('请选择收货门店。');
      const reason=string(fields.reason);
      const items=products.filter(item=>String(fields['item-'+item.id]??'').trim()!=='').map(item=>({
        product:item.id,requested:quantity(fields['item-'+item.id],true)
      })).filter(item=>item.requested>0);
      if (!items.length) fail('至少填一项大于 0 的申领数量。');
      let order;
      if (fields.id) {
        order=orderById();
        if (!['draft','rejected'].includes(order.state)) fail('当前状态不能修改。');
        Object.assign(order,{location:fields.location,priority:fields.priority==='urgent'?'urgent':'normal',reason,items});
      } else {
        order={id:'SUP-'+String(supply.orders.length+1).padStart(4,'0'),location:fields.location,doctor:account.id,name:account.name,created:time,
          priority:fields.priority==='urgent'?'urgent':'normal',reason,items,events:[]};
        supply.orders.push(order);
      }
      order.state=fields.mode==='submit'?'submitted':'draft';
      return mark(order,order.state==='submitted'?'提交领用申请':'保存领用草稿');
    }
    case 'supply-review': {
      allow('admin');
      const order=orderById();
      if (order.state!=='submitted') fail('该申请不在待审批状态。');
      if (fields.mode==='reject') {
        const note=string(fields.note,'驳回时请填写原因。');
        order.state='rejected';
        return mark(order,'驳回领用申请',note);
      }
      if (fields.mode!=='approve') fail('请选择审批结果。');
      const approved=order.items.map(item=>{
        const count=quantity(fields['item-'+item.product],true);
        if (count>item.requested || count>stock.warehouse[item.product]-reserved(supply,item.product,order.id)) fail('批准数量不能超过申请量或中心仓可分配库存。');
        return count;
      });
      if (!approved.some(count=>count>0)) fail('审批通过时至少批准一种耗材。');
      order.items.forEach((item,index)=>{item.approved=approved[index];});
      order.state='approved';
      return mark(order,'批准领用申请',String(fields.note||'').trim().slice(0,300));
    }
    case 'supply-ship': {
      allow('admin');
      const order=orderById();
      if (order.state!=='approved') fail('只有已批准的申请可以发货。');
      if (order.items.some(item=>stock.warehouse[item.product]<item.approved)) fail('中心仓库存不足，无法发货。');
      for (const item of order.items) if(item.approved) post('warehouse',item.product,'ship',-item.approved,order.id,'向 '+locations[order.location]+' 发货');
      order.state='shipped';
      return mark(order,'中心仓已发货');
    }
    case 'supply-receive': {
      allow('doctor');
      const order=orderById();
      if (order.state!=='shipped') fail('只有已发货的申请可以收货。');
      const items=order.items.filter(item=>item.approved>0);
      const actual=items.map(item=>{
        const count=quantity(fields['item-'+item.product],true);
        if (count>item.approved || stock[order.location][item.product]+count>99999) fail('实收不能超过发货量或导致库存超出上限。');
        return count;
      });
      const discrepancy=items.some((item,index)=>item.approved!==actual[index]);
      const note=discrepancy?string(fields.note,'数量不一致时必须填写差异原因。'):String(fields.note||'').trim().slice(0,300);
      items.forEach((item,index)=>{
        item.received=actual[index];
        if (item.received) post(order.location,item.product,'transfer',item.received,order.id,note||'确认收货');
      });
      order.state=discrepancy?'partial':'received';
      return mark(order,discrepancy?'门店确认差异收货':'门店确认收货',note);
    }
    case 'supply-adjust': {
      allow('admin');
      const {location,product,kind}=fields;
      if (!Object.hasOwn(locations,location)||!products.some(item=>item.id===product)||!['receive','issue','count'].includes(kind)) fail('请选择有效的库存操作。');
      const value=quantity(fields.amount,kind==='count');
      const reason=string(fields.reason);
      const delta=kind==='receive'?value:kind==='issue'?-value:value-stock[location][product];
      if (location==='warehouse'&&stock[location][product]+delta<reserved(supply,product)) fail('变动后库存低于已批准的待发数量，无法保存。');
      post(location,product,kind,delta,'STK-'+String(supply.ledger.length+1).padStart(4,'0'),reason);
      return movements[kind]+'已登记';
    }
    default:fail('不支持的耗材操作。');
  }
}
