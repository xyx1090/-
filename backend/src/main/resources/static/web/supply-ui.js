import {csv,details,empty,esc,icon,saveFile,selectOptions,tag,tile,today} from './ui.js';
import {btn,card,input,note,select,submit,textarea,title} from './portal-ui.js';
import {clinics} from './portal-model.js';
import {balances,flow,locations,movements,products,reserved} from './supply-model.js';

export const supplyRoutes = new Set(['supply-orders','supply-stock']);
const productFor = id => products.find(product=>product.id===id);
const labelled = (first,second) => `<strong>${esc(first)}</strong><span class="cell-sub">${esc(second)}</span>`;
const badge = state => tag(...flow[state]);
const needed = (count,minimum) => count===0?'缺货':count<minimum?'低于警戒':'库存正常';
const status = (count,threshold) => tag(needed(count,threshold),count<=0?'orange':count<threshold?'orange':'green');
const warehouse = 'warehouse';
const stepLabels=['提交申请','审批通过','发货出库','门店收货'];
const steps={draft:0,submitted:1,approved:2,shipped:3,received:4,partial:4,rejected:1};
function table(headers,rows,msg) {
  if (!rows.length) return empty(msg);
  return `<div class="table-wrap" tabindex="0" aria-label="耗材数据"><table class="data portal-table supply-table"><thead><tr>${headers.map(name=>`<th scope="col">${name}</th>`).join('')}</tr></thead><tbody>${rows.map(row=>`<tr>${row.map(cell=>`<td>${cell}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`;
}
const search = placeholder => `<label class="list-field">搜索<input class="list-input" data-supply-filter="query" type="search" value="${esc(placeholder.value)}" placeholder="${placeholder.text}"></label>`;
const filter = (name,key,options,value) => `<label class="list-field"><span>${name}</span><select class="list-input" aria-label="${name}" data-supply-filter="${key}">${selectOptions(options,value)}</select></label>`;
const filterForm = (site,status,field) => `<form id="supply-filters" class="visit-filters supply-filters">${site}${status}${field}${submit('筛选')}</form>`;
function stats(items){
  return `<div class="grid kpis portal-kpis">${items.map(([label,count,small,glyph])=>`<section class="card kpi"><header>${label}${tile(glyph)}</header><div class="metric">${count}</div><div class="metric-foot">${small}</div></section>`).join('')}</div>`;
}
function orderRows(supply,account,filters){
  const searchTerm=filters.supplyQuery.trim().toLowerCase();
  return supply.orders.filter(order=>(account.role==='admin'||order.doctor===account.id)&&(!filters.supplySite||order.location===filters.supplySite)&&
    (!filters.supplyState||order.state===filters.supplyState)&&(!searchTerm||[order.id,order.name,order.reason,...order.items.map(item=>productFor(item.product).name)].some(value=>value.toLowerCase().includes(searchTerm))))
    .sort((a,b)=>b.created.localeCompare(a.created)||b.id.localeCompare(a.id));
}
function stockRows(stock,filters){
  const searchTerm=filters.supplyQuery.trim().toLowerCase();
  return Object.entries(locations).filter(([site])=>!filters.supplySite||site===filters.supplySite).flatMap(([site,name])=>
    products.filter(item=>(!searchTerm||(item.name+' '+item.code).toLowerCase().includes(searchTerm))&&
      (!filters.supplyState||stock[site][item.id]<item.minimum)).map(item=>({site,name,item,quantity:stock[site][item.id]}))
  );
}
export function supplyPage(supply,account,route,filters){
  const doctor=account.role==='doctor', stock=balances(supply);
  const siteFilter=filter('地点','site',[['','全部地点'],...Object.entries(route==='supply-stock'?locations:clinics)],filters.supplySite);
  if (route==='supply-stock'){
    const rows=stockRows(stock,filters);
    const tools=btn('导出库存','supply-export','','','download')+(doctor?'':btn('登记库存变动','supply-adjust','','primary','layers'));
    const toolbar=filterForm(siteFilter,filter('库存状态','state',[['','全部状态'],['low','缺货及低库存']],filters.supplyState),search({value:filters.supplyQuery,text:'品名或物料编码'}));
    return title('SUPPLY / 库存管理','耗材库存台账','按地点查看中心仓和门店的在手库存、警戒线及库存流水。',tools)+
      card('现有库存','共 '+rows.length+' 条库存记录',toolbar+table(['地点','耗材','现有库存','安全库存','可分配 / 待发','状态','操作'],rows.map(({site,name,item,quantity})=>{
        const hold=site===warehouse?reserved(supply,item.id):0;
        return [esc(name),labelled(item.name,item.code),'<strong>'+quantity+'</strong> '+item.unit,item.minimum+' '+item.unit,site===warehouse?`${quantity-hold} / ${hold} ${item.unit}`:'—',
          status(quantity,item.minimum),btn('库存卡','supply-card',site+'/'+item.id,'quiet')];
      }),'没有符合条件的库存记录。'));
  }
  const allowed=supply.orders.filter(order=>!doctor||order.doctor===account.id);
  const count=state=>allowed.filter(order=>order.state===state).length;
  const rows=orderRows(supply,account,filters);
  const toolbar=filterForm(siteFilter,filter('单据状态','state',[['','全部状态'],...Object.entries(flow).map(([id,[label]])=>[id,label])],filters.supplyState),search({value:filters.supplyQuery,text:'单号、耗材或申请人'}));
  return title('SUPPLY / 耗材申领',doctor?'我的耗材申领':'耗材申请与调拨',doctor?'填写耗材和数量，查看审批与发货状态，收到后确认数量。':'集中处理各门店领用申请、调拨发货和到货差异。',doctor?btn('新建领用申请','supply-new','','primary','layers'):'')+
    stats([['待审批',count('submitted'),'已提交的领用单','list'],['待发货',count('approved'),'已分配中心仓库存','layers'],['待收货',count('shipped'),'请按实收数量确认','clock'],['收货差异',count('partial'),'有差异说明的已收货单','info']])+
    card('耗材单据','共 '+rows.length+' 条记录',toolbar+table(['单号','收货门店','申请人','品项数','优先级','状态','操作'],rows.map(order=>[
      labelled(order.id,order.created),esc(locations[order.location]),esc(order.name),order.items.length+' 种',tag(order.priority==='urgent'?'加急':'常规',order.priority==='urgent'?'orange':''),
      badge(order.state),btn(doctor&&order.state==='shipped'?'确认收货':!doctor&&order.state==='submitted'?'审核':!doctor&&order.state==='approved'?'发货':'查看单据','supply-detail',order.id,'quiet')
    ]),'没有符合条件的领用单。'));
}
const qtyInput = (id,value,min=0,max=99999,required=false) => `<input class="list-input quantity-input" aria-label="${esc(productFor(id).name+'数量')}" name="item-${id}" type="number" min="${min}" max="${max}" step="1" value="${esc(value)}" ${required?'required':''}>`;

function editor(supply,order,{form,change}){
  const stock=balances(supply);
  const site=order?.location||'central';
  const fields=select('收货门店','location',Object.entries(clinics),site)+select('优先级','priority',[['normal','常规'],['urgent','加急']],order?.priority)+
    table(['耗材','单位','门店现有','申请数量'],products.map(item=>[labelled(item.name,item.code),item.unit,
      `<span data-current-stock="${item.id}">${stock[site][item.id]}</span>`,qtyInput(item.id,order?.items.find(line=>line.product===item.id)?.requested??'')]),'没有可选择的耗材。')+
    textarea('申请原因','reason',order?.reason,300);
  const panel=form(order?'修改领用申请':'新建耗材领用申请',fields,values=>change('supply-order',{...values,id:order?.id}),submit('保存草稿','draft','')+submit('提交审批','submit'));
  panel.elements.location.addEventListener('change',()=>panel.querySelectorAll('[data-current-stock]').forEach(cell=>{cell.textContent=stock[panel.elements.location.value][cell.dataset.currentStock];}));
}
function orderDetails(supply,order,account,controls){
  const {show,form,change}=controls;
  const data=balances(supply), admin=account.role==='admin', review=admin&&order.state==='submitted', receiving=!admin&&order.state==='shipped';
  const statusSteps=`<ol class="supply-steps">${stepLabels.map((label,index)=>`<li class="${steps[order.state]>index?'done':''}"><i>${steps[order.state]>index?icon('check'):index+1}</i><span>${label}</span></li>`).join('')}</ol>`;
  const header=details([['单据号',order.id],['申请人',order.name],['收货门店',locations[order.location]],['申请原因',order.reason]])+badge(order.state)+statusSteps;
  const trail=`<section class="supply-trail"><h3>单据处理记录</h3><ol>${order.events.map(event=>`<li><b>${esc(event.label)}</b> <small>${esc(event.time+' · '+event.who)}</small>${event.note?`<p>${esc(event.note)}</p>`:''}</li>`).join('')}</ol></section>`;
  if (review){
    const fields=table(['耗材','申请','可分配','批准数量'],order.items.map(item=>{
      const available=Math.max(0,data[warehouse][item.product]-reserved(supply,item.product,order.id)), cap=Math.min(item.requested,available);
      return [esc(productFor(item.product).name),item.requested,available,qtyInput(item.product,cap,0,cap,true)];
    }),'没有耗材。')+textarea('审批意见（驳回时必填）','note','',300,false);
    form('审核耗材领用申请',header+fields+trail,values=>change('supply-review',{...values,id:order.id}),submit('批准并预留库存','approve')+submit('驳回申请','reject',''));
    return;
  }
  if (receiving){
    const fields=table(['耗材','发货数量','实收数量'],order.items.filter(item=>item.approved>0).map(item=>[esc(productFor(item.product).name),item.approved,qtyInput(item.product,item.approved,0,item.approved,true)]),'没有已发货的耗材。')+
      textarea('收货说明（实收与发货不一致时必填）','note','',300,false);
    form('确认耗材收货',header+fields+trail,values=>change('supply-receive',{...values,id:order.id}),submit('确认实收入库'));
    return;
  }
  const fields=table(['耗材','申请量','批准量','实收量'],order.items.map(item=>[esc(productFor(item.product).name),item.requested,item.approved??'—',item.received??'—']),'没有耗材。');
  if (admin&&order.state==='approved'){
    form('确认调拨发货',header+fields+note('确认后扣减中心仓库存。门店确认收货时才增加门店库存。')+trail,()=>change('supply-ship',{id:order.id}),submit('确认发货出库'));
    return;
  }
  const action=account.role==='doctor'&&['draft','rejected'].includes(order.state)?`<div class="dialog-actions">${btn('编辑并提交','supply-edit',order.id,'primary')}</div>`:'';
  show('耗材单据详情',header+fields+trail+action);
}
function cardDetails(supply,id,{show}){
  const [site,key]=id.split('/'), item=productFor(key);
  if (!item||!Object.hasOwn(locations,site)) throw new Error('没有找到库存卡。');
  const available=balances(supply)[site][key], rows=supply.ledger.filter(row=>row.location===site&&row.product===key).slice().reverse();
  show('耗材库存卡',details([['耗材',item.name],['地点',locations[site]],['当前库存',available+' '+item.unit]])+
    table(['时间 / 单号','类型 / 原因','变动','结存','操作人'],rows.map(row=>[
      labelled(row.time,row.reference),labelled(movements[row.kind],row.reason),(row.delta>0?'+':'')+row.delta,row.after,esc(row.who)
    ]),'暂无流水。'));
}
function adjust(supply,{form,change}){
  const stock=balances(supply);
  const fields=select('地点','location',Object.entries(locations))+select('耗材','product',products.map(item=>[item.id,item.name+' · '+item.unit]))+
    `<p class="notice" id="stock-before"></p>`+select('操作类型','kind',[['receive','手工入库'],['issue','诊疗领用'],['count','盘点调整']])+
    input('数量（盘点时填实点总数）','amount','type="number" min="0" max="99999" step="1" required')+textarea('原因或业务凭据','reason','',300);
  const panel=form('登记库存变动',fields,values=>change('supply-adjust',values),submit('确认登记'));
  const showStock=()=>{const {location,product}=panel.elements;panel.querySelector('#stock-before').textContent='当前库存：'+stock[location.value][product.value]+' '+productFor(product.value).unit;};
  panel.addEventListener('change',showStock);showStock();
}
export function supplyAction(supply,account,action,id,filters,controls){
  if (!['admin','doctor'].includes(account.role)) throw new Error('当前身份无权查看耗材业务。');
  const order=supply.orders.find(row=>row.id===id&&(account.role==='admin'||row.doctor===account.id));
  switch(action){
    case 'supply-new': if(account.role==='doctor') editor(supply,null,controls);break;
    case 'supply-edit': if(account.role==='doctor'&&order&&['draft','rejected'].includes(order.state)) editor(supply,order,controls);break;
    case 'supply-detail': if(order) orderDetails(supply,order,account,controls);break;
    case 'supply-card': cardDetails(supply,id,controls);break;
    case 'supply-adjust': if(account.role==='admin') adjust(supply,controls);break;
    case 'supply-export': {
      const rows=stockRows(balances(supply),filters);
      saveFile('Dental-Cloud-耗材库存-'+today()+'.csv',csv([['地点','编码','耗材','单位','库存','安全库存','状态'],...rows.map(({name,item,quantity})=>[name,item.code,item.name,item.unit,quantity,item.minimum,needed(quantity,item.minimum)])]),'text/csv;charset=utf-8');
      break;
    }
  }
}
