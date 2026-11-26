import {details, empty, esc, icon, selectOptions, shift, tag, today} from './ui.js';
import {btn, cash, input, note, select, textarea} from './portal-ui.js';
import {clinics, services} from './portal-model.js';
import {allergyLabels,catalog,categories,feeText,newPlanItem,newPlanSession,noteKinds,palette,priorities,progress,readFee,recordGroups,subtotal} from './care-model.js';
import {chartEditor,chartSummary,surfaces} from './clinical-chart.js';

const heading=(name,sub,glyph)=>`<header class="care-heading"><span class="care-glyph">${icon(glyph)}</span><div><h3>${name}</h3><p>${sub}</p></div></header>`;
const careBox=(name,sub,glyph,body)=>`<section class="care-box">${heading(name,sub,glyph)}<div class="care-box-body">${body}</div></section>`;
const clinicalEditor=record=>recordGroups.map(([label,fields],index)=>`<fieldset class="medical-group"><legend>${label}</legend><div class="care-fields">
  ${index===0?select('过敏史状态','allergy',Object.entries(allergyLabels),record?.medical?.allergy||'unknown'):''}
  ${fields.map(([key,label,max])=>textarea(label,key,record?.medical?.[key],max,false)).join('')}</div></fieldset>`).join('');
const appointmentBand=(row,record,published=false)=>`<div class="care-identity"><span class="care-glyph">${icon('user')}</span><div><b>${esc(row.patientName)}</b><p>${esc([clinics[row.clinic],services[row.service],row.date+' '+row.time].join(' · '))}</p></div>${tag(published?'已发布':record?'草稿':'接诊中',published?'green':'blue')}</div>`;
const editable=items=>(items||[]).map(item=>({...item,positions:item.positions.join('、'),sessions:item.sessions.map(part=>({...part,minutes:part.minutes??'',fee:feeText(part.fee)}))}));
function faceSummary(item,positions) {
  return positions.flatMap(number=>{
    const marked=item.toothFaces?.[number];
    return marked?.length?[number+' 号牙：'+marked.map(face=>surfaces[face]).join('、')]:[];
  }).join('；');
}
export function workspaceHeader(row,record,mode) {
  const counts=progress(record?.items);
  const stage=record?.published?(counts.all&&counts.all===counts.done?4:counts.done?3:2):1;
  const steps=['制定方案','核对发布','实施治疗','完成'];
  return `<header class="care-workspace-header"><div><p>${icon('clinical')} 诊疗 / 治疗方案 / ${esc(row.number)} 号记录</p><h1>${esc(record?.summary?.label||'口腔诊疗方案')}</h1><small>${esc(row.patientName)} · ${esc(clinics[row.clinic])} · 陈知行医生 · ${esc(row.date+' '+row.time)}</small></div>
    <div class="care-workspace-tools"><ol class="care-steps" aria-label="方案流程">${steps.map((label,index)=>`<li class="${index+1<stage?'passed':index+1===stage?'current':''}" ${index+1===stage?'aria-current="step"':''}><i>${index+1<stage?icon('check'):index+1}</i>${label}</li>`).join('')}</ol>
    <div class="care-top-actions">${mode==='edit'?'':btn('查看费用明细','care-quote',row.id,'','list')}${btn('返回上页','care-back')}</div></div></header>`;
}
const paletteCards=active=>catalog.map(([category,name,group],index)=>({name,group,index})).filter(item=>item.group===active).map(item=>
  `<button type="button" class="palette-card" data-plan-action="catalog" data-catalog="${item.index}" aria-pressed="false">${icon(item.group==='whole'?'check':item.group==='surgery'?'clinical':item.group==='ortho'?'layers':'settings')}<b>${item.name}</b></button>`).join('');
function wholeStrip(items){
  return `<div class="care-whole"><span>全口 / 不限定牙位</span>${items.length?items.map(name=>tag(name,'blue')).join(''):tag('暂无全口项目')}</div>`;
}

export function careEditor(row,record){
  const medical=`<details class="care-record-panel" data-care-medical><summary>口腔病历与检查 <small>展开填写主诉、过敏史、检查与处置</small></summary>${clinicalEditor(record)}
    <fieldset class="medical-group"><legend>诊断结论与病历摘要</legend><div class="care-fields">
    ${input('诊断结论','diagnosis',`maxlength="120" value="${esc(record?.diagnosis)}"`)}
    ${textarea('病历记录','record',record?.record,1600,false)}</div></fieldset></details>`;
  const clinical=chartEditor(record?.teeth)+`<div data-whole-items>${wholeStrip([])}</div><section class="plan-palette"><div class="plan-attaching">${icon('list')} 正在添加到当前治疗方案</div>
    <div class="plan-palette-title"><div class="portal-segment">${Object.entries(palette).map(([key,label],index)=>`<button type="button" class="btn ${index===0?'selected':''}" data-plan-action="category" data-category="${key}" aria-pressed="${index===0}">${label}</button>`).join('')}</div></div>
    <div class="palette-target"><span data-plan-tooth>选一个项目，再点牙位；也可以先选牙</span><button type="button" class="text-btn" data-plan-action="unarm" hidden>取消选择</button></div>
    <div class="plan-palette-buttons" data-palette-cards>${paletteCards('restoration')}</div></section>`;
  const tasks=`<input type="hidden" name="planItems" value="${esc(JSON.stringify(editable(record?.items)))}">
    <div class="plan-list-head"><span class="plan-list-count" data-plan-count></span><button class="btn" type="button" data-plan-action="add">＋ 自定义项目</button></div>
    <div data-plan-list></div>
    <div class="plan-estimate"><div><strong>计划费用合计</strong><small>按分次金额自动计算</small></div><b data-plan-total aria-live="polite"></b></div>
    <div data-plan-fallback>${input('费用（元，0 表示无账单）','amount',`inputmode="decimal" value="${feeText(record?.items?.length?0:record?.amount)}"`)}</div>
    <details class="care-record-panel" data-care-narrative><summary>方案说明与复诊 <small>发布前核对</small></summary>
    ${input('方案名称','planTitle',`maxlength="100" value="${esc(record?.summary?.label)}" placeholder="例如：口腔检查与分阶段复评"`)}
    ${textarea('治疗目标','planGoal',record?.summary?.goal,600,false)}
    ${textarea('治疗方案','plan',record?.plan,1600,false)}
    ${textarea('风险、备选方案与知情说明','planAttention',record?.summary?.attention,800,false)}
    ${textarea('注意事项与复诊安排','instructions',record?.instructions,600,false)}
    ${input('建议复诊日期（选填）','followUp',`type="date" min="${today()}" max="${shift(today(),60)}" value="${esc(record?.followUp)}"`)}</details>
    ${note('发布时需要填写诊断结论、病历摘要和方案说明。存在分项时以分次费用合计生成演示账单；保存草稿不会生成账单。')}`;
  const notes=textarea('计划笔记（仅医生可见）','planNote',record?.summary?.note,500,false);
  return `<div class="care-layout care-plan-layout"><div class="care-plan-column">${careBox('牙位图','恒牙或乳牙 · 标记牙位及关联治疗','clinical',clinical)}${medical}</div>
    <div class="care-plan-column">${careBox('计划治疗项目','按顺序维护项目、费用与分次','list',tasks)}${careBox('临床笔记','计划 · 治疗 · 就诊','list',notes)}</div></div>`;
}
const value=(field,key,current,extra='')=>`<label>${field}<input class="list-input" data-plan-field="${key}" value="${esc(current)}" ${extra}></label>`;
function editItem(item,index,expanded){
  return `<article class="plan-item" data-item="${index}"><header><span class="plan-number" title="拖动调整顺序" draggable="true" data-drag-item="${index}">${index+1}</span><div><strong>${esc(item.name||'未命名项目')}</strong><small>陈医生 · <span data-item-position></span> · ${item.sessions.length} 次</small></div><span data-item-total>—</span>
    <div class="care-item-actions"><button type="button" class="text-btn" data-plan-action="prev" aria-label="上移项目 ${index+1}">↑</button><button type="button" class="text-btn" data-plan-action="next" aria-label="下移项目 ${index+1}">↓</button><button type="button" class="icon-button" aria-label="删除项目 ${index+1}" data-plan-action="remove">${icon('x')}</button></div></header>
    <details class="care-item-edit" ${expanded?'open':''}><summary>编辑项目与分次</summary><div class="plan-item-fields">
    ${value('项目名称','name',item.name,'maxlength="80"')}
    <label>分类<select class="list-input" data-plan-field="category">${selectOptions(Object.entries(categories),item.category)}</select></label>
    ${value('牙位（留空表示不限定）','positions',item.positions,'placeholder="例如 36、46"')}
    <p class="plan-span cell-sub" data-item-faces></p>
    <label>优先级<select class="list-input" data-plan-field="priority">${selectOptions(Object.entries(priorities),item.priority)}</select></label>
    <label class="plan-span">项目说明<textarea data-plan-field="description" rows="2" maxlength="500">${esc(item.description)}</textarea></label>
    </div><div class="session-editor-head"><b>分次安排</b><button type="button" class="text-btn" data-plan-action="add-session" ${item.sessions.length>=8?'disabled':''}>＋ 添加分次</button></div>
    <div class="edit-sessions">${item.sessions.map((session,sessionIndex)=>`<div class="edit-session" data-session="${sessionIndex}">
      <div class="session-caption"><span>第 ${sessionIndex+1} 次</span><button type="button" class="text-btn" data-plan-action="remove-session" ${item.sessions.length===1?'disabled':''}>删除本次</button></div>
      ${value('分次名称','label',session.label,'maxlength="80"')}
      <div class="session-fields">${value('计划日期','date',session.date,'type="date"')}${value('时长（分钟）','minutes',session.minutes,'inputmode="numeric" placeholder="选填"')}${value('费用（元）','fee',session.fee,'inputmode="decimal"')}</div>
      </div>`).join('')}</div></details></article>`;
}
export function bindCareEditor(panel){
  const store=panel.elements.planItems, area=panel.querySelector('[data-plan-list]');
  const fallback=panel.querySelector('[data-plan-fallback]'), price=panel.querySelector('[data-plan-total]');
  const count=panel.querySelector('[data-plan-count]');
  let items=JSON.parse(store.value), selected, armed=null, category='restoration', dragged=null;
  const expanded=new Set();
  const displayFee=session=>{try{return readFee(session.fee);}catch{return null;}};
  function refresh(){
    store.value=JSON.stringify(items);
    fallback.hidden=items.length>0;
    let amount=0, invalid=false, sessions=0;
    for (const [index,item] of items.entries()) {
      const fees=item.sessions.map(displayFee);
      const itemAmount=fees.reduce((sum,cents)=>sum+(cents??0),0);
      const itemInvalid=fees.includes(null);
      amount+=itemAmount;invalid||=itemInvalid;sessions+=fees.length;
      const el=area.querySelector('[data-item="'+index+'"]');
      el.querySelector('[data-item-total]').textContent=itemInvalid?'费用待核对':cash(itemAmount);
      el.querySelector('header strong').textContent=item.name||'未命名项目';
      el.querySelector('[data-item-position]').textContent=item.positions?'牙位 '+item.positions:'全口 / 不限定牙位';
      const faces=faceSummary(item,item.positions.split(/[、,，\s]+/).map(Number));
      el.querySelector('[data-item-faces]').textContent=faces||'尚未指定治疗牙面';
    }
    if (!items.length) {
      try {amount=readFee(panel.elements.amount.value);} catch {invalid=true;}
    }
    price.textContent=invalid?'—':cash(amount);
    count.textContent=items.length?items.length+' 个项目 · '+sessions+' 次治疗':'暂无分项';
    const whole=items.filter(item=>!item.positions.trim()).map(item=>item.name).filter(Boolean);
    panel.querySelector('[data-whole-items]').innerHTML=wholeStrip(whole);
    const teeth=items.flatMap(item=>item.positions.split(/[、,，\s]+/).map(Number)).filter(Boolean);
    panel.dispatchEvent(new CustomEvent('plan-teeth-changed',{detail:[...new Set(teeth)]}));
  }
  function paletteState(){
    panel.querySelector('[data-plan-tooth]').textContent=armed!==null?'已选「'+catalog[armed][1]+'」，点击牙位应用':
      selected?'已选 '+selected.number+' 号牙'+(selected.faces.length?' · '+selected.faces.map(face=>surfaces[face]).join('、'):''):'选一个项目，再点牙位；也可以先选牙';
    panel.dataset.surfaceContext=armed!==null?catalog[armed][1]:'';
    panel.querySelector('[data-plan-action="unarm"]').hidden=armed===null;
    panel.querySelectorAll('[data-plan-action="catalog"]').forEach(button=>{
      const active=Number(button.dataset.catalog)===armed;
      button.classList.toggle('armed',active);button.setAttribute('aria-pressed',String(active));
      button.disabled=items.length>=12;
    });
  }
  function render(){
    area.innerHTML=items.length?items.map((item,index)=>editItem(item,index,expanded.has(index))).join(''):empty('还未添加项目。可从左侧项目库选取，也可以添加自定义项目。');
    panel.querySelectorAll('[data-plan-action="add"],[data-plan-action="catalog"]').forEach(button=>{button.disabled=items.length>=12;});
    area.querySelectorAll('.care-item-edit').forEach(control=>control.addEventListener('toggle',()=>{
      const index=Number(control.closest('[data-item]').dataset.item);
      if (control.open) expanded.add(index);else expanded.delete(index);
    }));
    refresh();paletteState();
  }
  function append(index,tooth){
    if (items.length>=12) return;
    const [kind,name,,stages]=catalog[index]||['other','','other',[]];
    items.push(newPlanItem(kind,name,tooth?String(tooth.number):'',stages,tooth?.faces.length?{[tooth.number]:tooth.faces}:{}));expanded.add(items.length-1);
    armed=null;render();
  }
  function reorder(from,to){
    if (from===to||!items[from]||!items[to]) return;
    const openItems=new Set([...expanded].map(index=>items[index]));
    items.splice(to,0,items.splice(from,1)[0]);
    expanded.clear();
    items.forEach((item,index)=>{if(openItems.has(item)) expanded.add(index);});
    render();
  }
  panel.addEventListener('selected-tooth',event=>{
    selected=event.detail;
    if (selected&&armed!==null) append(armed,selected);else paletteState();
  });
  panel.addEventListener('input',event=>{
    const field=event.target, key=field.dataset.planField;
    if (key) {
      const item=items[field.closest('[data-item]').dataset.item], part=field.closest('[data-session]');
      (part?item.sessions[part.dataset.session]:item)[key]=field.value;refresh();
    } else if (field.name==='amount') refresh();
  });
  panel.addEventListener('click',event=>{
    const control=event.target.closest('[data-plan-action]');
    if (!control) return;
    const itemBox=control.closest('[data-item]'), index=Number(itemBox?.dataset.item), item=items[index];
    switch(control.dataset.planAction){
      case 'category':
        category=control.dataset.category;armed=null;
        panel.querySelectorAll('[data-category]').forEach(button=>{button.classList.toggle('selected',button===control);button.setAttribute('aria-pressed',String(button===control));});
        panel.querySelector('[data-palette-cards]').innerHTML=paletteCards(category);paletteState();return;
      case 'unarm': armed=null;paletteState();return;
      case 'catalog': {
        const selectedItem=Number(control.dataset.catalog);
        if(catalog[selectedItem][2]==='whole') append(selectedItem);
        else if(selected) append(selectedItem,selected);
        else {armed=armed===selectedItem?null:selectedItem;paletteState();}
        return;
      }
      case 'add':
        append(-1,selected);
        area.lastElementChild?.querySelector('[data-plan-field="name"]')?.focus();
        return;
      case 'prev': reorder(index,index-1);return;
      case 'next': reorder(index,index+1);return;
      case 'remove': items.splice(index,1);expanded.clear();items.forEach((_,index)=>expanded.add(index));break;
      case 'add-session': if(item.sessions.length<8) item.sessions.push(newPlanSession(item));break;
      case 'remove-session': if(item.sessions.length>1) item.sessions.splice(Number(control.closest('[data-session]').dataset.session),1);break;
    }
    render();
  });
  area.addEventListener('dragstart',event=>{
    const grip=event.target.closest('[data-drag-item]');
    if (!grip) return;
    dragged=Number(grip.dataset.dragItem);event.dataTransfer.effectAllowed='move';event.dataTransfer.setData('text/plain','reorder-plan');
  });
  area.addEventListener('dragover',event=>{if(dragged!==null&&event.target.closest('[data-item]')) event.preventDefault();});
  area.addEventListener('drop',event=>{
    const target=event.target.closest('[data-item]');
    if(!target||dragged===null) return;
    event.preventDefault();const from=dragged;dragged=null;reorder(from,Number(target.dataset.item));
  });
  area.addEventListener('dragend',()=>{dragged=null;});
  render();
}
function recordView(record){
  const rows=recordGroups.map(([name,keys])=>{
    const found=keys.filter(([key])=>record.medical?.[key]).map(([key,label])=>[label,record.medical[key]]);
    if (name==='就诊资料'&&record.medical?.allergy) found.push(['过敏史状态',allergyLabels[record.medical.allergy]]);
    return found.length?`<section class="medical-read"><h4>${name}</h4>${details(found)}</section>`:'';
  }).join('');
  return rows+`<section class="medical-read"><h4>诊断与摘要</h4>${details([['诊断结论',record.diagnosis],['病历记录',record.record]])}</section>`;
}
function publishedItems(row,record,role){
  if (!record.items?.length) return empty('这份旧方案没有分项记录，仍可查看方案正文和费用。');
  return record.items.map((item,index)=>{
    const {done,all}=progress([item]), next=item.sessions.findIndex(part=>!part.completedAt);
    return `<article class="plan-item published-item"><header><span class="plan-number">${index+1}</span><div><strong>${esc(item.name)}</strong><small>陈医生 · ${item.positions.length?'牙位 '+item.positions.join('、'):'全口 / 不限定牙位'}</small></div><b>${cash(subtotal(item))}</b>
    ${role==='doctor'?btn('记笔记','care-note',row.id+'/'+index,'quiet','list'):''}</header>
    <div class="published-tags">${tag(categories[item.category],'blue')}${tag(priorities[item.priority])}${tag(done===all?'全部完成':done+' / '+all+' 次完成',done===all?'green':'orange')}
    <span>${item.positions.length?'牙位 '+item.positions.join('、'):'不限定牙位'}</span></div>${faceSummary(item,item.positions)?'<p class="cell-sub">'+esc(faceSummary(item,item.positions))+'</p>':''}${item.description?'<p>'+esc(item.description)+'</p>':''}
    <ol class="care-stages">${item.sessions.map((part,stage)=>`<li><div><strong>${esc(part.label)}</strong><small>${esc([part.completedAt?'完成于 '+part.completedAt.split(' ')[0]:part.date?'计划 '+part.date:'日期待安排',part.minutes?part.minutes+' 分钟':'',cash(part.fee)].filter(Boolean).join(' · '))}</small>
    ${part.completionNote?'<p>'+esc(part.completionNote)+'</p>':''}</div><div>${tag(part.completedAt?'已完成':'待完成',part.completedAt?'green':'') }${role==='doctor'&&next===stage?btn('登记完成','care-complete',row.id+'/'+index+'/'+stage,'quiet'):''}</div></li>`).join('')}</ol></article>`;
  }).join('');
}
function noteView(row,record){
  const notes=[
    ...(record.notes||[]),
    ...(record.summary?.note?[{kind:'plan',value:record.summary.note,author:'陈知行',date:record.publishedAt||row.date}]:[]),
    ...(record.record?[{kind:'visit',value:record.record,author:'陈知行',date:record.publishedAt||row.date}]:[]),
    ...(record.items||[]).flatMap(item=>item.sessions.filter(part=>part.completedAt).map(part=>({kind:'treatment',item:item.name,value:part.completionNote||part.label+' 已完成',author:part.completedBy||'陈知行',date:part.completedAt})))
  ].sort((first,second)=>second.date.localeCompare(first.date));
  return `<div class="care-note-tabs"><div class="portal-segment">${[['all','全部'],...Object.entries(noteKinds)].map(([id,label],index)=>`<button type="button" class="btn ${index===0?'selected':''}" data-care-note-filter="${id}" aria-pressed="${index===0}">${label}</button>`).join('')}</div>${btn('＋ 添加笔记','care-note',row.id,'quiet')}</div>
    <div class="care-note-list">${notes.map(note=>`<article data-care-note-kind="${note.kind}"><b>${esc(note.author)}</b> ${tag(noteKinds[note.kind],'blue')}<small>${esc(note.date+(note.item?' · '+note.item:''))}</small><p>${esc(note.value)}</p></article>`).join('')}<p data-care-notes-empty ${notes.length?'hidden':''}>此分类暂无临床笔记。</p></div>`;
}
export function careView(row,record,role){
  const {done,all}=progress(record.items);
  const plan=`<div class="plan-estimate"><div><strong>${esc(record.summary?.label||'治疗方案')}</strong><small>${all?done+' / '+all+' 次治疗已完成':'费用为教学演示金额'}</small></div><b>${cash(record.amount)}</b></div>${publishedItems(row,record,role)}
    <details class="care-record-panel" ${role==='patient'?'open':''}><summary>治疗说明与复诊</summary>${details([['治疗目标',record.summary?.goal],['方案正文',record.plan],['风险与备选方案',record.summary?.attention],['注意事项',record.instructions],['建议复诊日期',record.followUp||'未安排']])}</details>
    ${record.followUp&&role==='patient'?btn('预约复诊','follow-book',row.id,'primary','calendar'):''}`;
  const chart=chartSummary(record.teeth,(record.items||[]).flatMap(item=>item.positions),true)+wholeStrip((record.items||[]).filter(item=>!item.positions.length).map(item=>item.name));
  return `<div class="care-layout care-plan-layout"><div class="care-plan-column">${careBox('牙位图','本次标记及治疗关联牙位','clinical',chart)}
    ${careBox('口腔病历','检查、评估与本次处置','clinical',recordView(record))}</div>
    <div class="care-plan-column">${careBox('计划治疗项目','尚有 '+(all-done)+' 次待完成','list',plan)}
    ${role==='doctor'?careBox('临床笔记','全部 · 计划 · 治疗 · 就诊','list',noteView(row,record)):''}</div></div>`;
}
export function bindCareNotes(container) {
  const buttons=[...container.querySelectorAll('[data-care-note-filter]')];
  if(!buttons.length) return;
  const notes=[...container.querySelectorAll('[data-care-note-kind]')];
  buttons.forEach(button=>button.addEventListener('click',()=>{
    const selected=button.dataset.careNoteFilter;
    buttons.forEach(item=>{item.classList.toggle('selected',item===button);item.setAttribute('aria-pressed',String(item===button));});
    notes.forEach(item=>{item.hidden=selected!=='all'&&selected!==item.dataset.careNoteKind;});
    container.querySelector('[data-care-notes-empty]').hidden=notes.some(item=>!item.hidden);
  }));
}
export function quoteDetails(row,record) {
  const charges=(record.items||[]).flatMap(item=>item.sessions.map(part=>[item.name,part.label,part.date||'待安排',cash(part.fee)]));
  const sheet=charges.length?`<div class="table-wrap"><table class="data portal-table"><thead><tr><th>治疗项目</th><th>分次</th><th>计划日期</th><th>费用</th></tr></thead><tbody>${charges.map(line=>'<tr>'+line.map(value=>'<td>'+esc(value)+'</td>').join('')+'</tr>').join('')}</tbody></table></div>`:empty('该方案采用整单金额，未记录分次费用。');
  return details([['患者',row.patientName],['方案',record.summary?.label||'口腔诊疗方案'],['合计',cash(record.amount)],['用途','教学演示费用明细']])+sheet;
}
