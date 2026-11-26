import {esc,icon,tag} from './ui.js';
import {openToothSurface,surfaces} from './tooth-surface.js';
export {surfaces};

export const quadrants = [
  ['右上',[18,17,16,15,14,13,12,11]],
  ['左上',[21,22,23,24,25,26,27,28]],
  ['右下',[48,47,46,45,44,43,42,41]],
  ['左下',[31,32,33,34,35,36,37,38]]
];
const pediatric=[
  ['右上',[55,54,53,52,51]],['左上',[61,62,63,64,65]],['右下',[85,84,83,82,81]],['左下',[71,72,73,74,75]]
];
const ids=new Set([...quadrants,...pediatric].flatMap(([,teeth])=>teeth));
export const isTooth = number => ids.has(number);
export const toothStates = {observe:['观察','blue'],plan:['拟处理','orange'],done:['已处理','green']};
function toothArt(number,item) {
  const end=number%10, primary=number>50, molar=primary?end>=4:end>=6, canine=end===3, incisor=end<=2;
  const crown=molar?'M3 10C2 5 6 2 11 5c3 2 5 1 7-1 4-2 8 0 7 6l-2 8c-2 3-17 3-19 0z':
    canine?'M5 12 12 3q2-3 4 0l7 9-2 7q-6 4-14 0z':incisor?'M5 5q9-2 18 0l-1 13q-8 5-16 0z':'M6 9q3-6 8-4 6-2 8 4l-1 10q-7 4-14 0z';
  const roots=molar?'M5 17c0 10 1 20 5 25 3 3 2-9 4-13 2 4 4 16 6 13 4-7 4-17 3-25':
    incisor||canine?'M7 17c1 8 3 21 6 28 1 2 2 2 3 0 4-12 4-22 5-28':'M7 17c0 10 2 20 5 28 2 4 3-2 3-7 0 6 2 11 4 6 2-8 3-20 3-27';
  const occlusal=molar?'M4 8q1-4 6-4h10q5 0 6 5l-1 10q-1 5-6 5H9q-6 0-6-6z':
    canine?'M14 4q2 0 10 9 2 2 0 4l-8 7q-2 2-4 0l-8-7q-2-2 0-4z':incisor?'M5 7q9-3 18 0l1 12q-10 5-20 0z':'M7 5q8-3 14 1l3 12q-1 7-10 7-9 0-10-6z';
  const surfacePaths={B:'M7 7h14l-3 4h-8z',L:'M10 18h8l4 4H6z',M:'M6 8 10 12v5l-4 4z',D:'M22 8l-4 4v5l4 4z',O:'M10 11h8v7h-8z'};
  return `<svg class="tooth-side-art" viewBox="0 0 28 48" aria-hidden="true"><path class="tooth-root" d="${roots}"/><path class="tooth-crown" d="${crown}"/></svg><svg class="tooth-top-art" viewBox="0 0 28 28" aria-hidden="true"><path class="tooth-outline" d="${occlusal}"/>${Object.entries(surfacePaths).map(([key,shape])=>`<path class="tooth-face ${item?.faces.includes(key)?'marked':''}" d="${shape}"/>`).join('')}</svg>`;
}
export function decodeTeeth(raw) {
  if (!raw) return [];
  let values;
  try {values=typeof raw==='string'?JSON.parse(raw):raw;} catch {throw new Error('牙位记录格式不正确。');}
  if (!Array.isArray(values)||values.length>52) throw new Error('牙位记录超出范围。');
  const seen=new Set();
  return values.map(item=>{
    const number=Number(item?.number), state=item?.state, note=String(item?.note??'').trim();
    const faces=item?.faces;
    if (!ids.has(number)||seen.has(number)||!Object.hasOwn(toothStates,state)||!Array.isArray(faces)||faces.length>5||faces.some(face=>!Object.hasOwn(surfaces,face))||note.length>200) throw new Error('请核对牙位、牙面和备注。');
    seen.add(number);
    return {number,state,faces:[...new Set(faces)],note};
  });
}
function grid(teeth,interactive,primary=false,planned=[]) {
  const grouped=new Map(teeth.map(item=>[item.number,item]));
  return `<div class="tooth-scroll"><div class="tooth-map ${primary?'primary-teeth':''}" aria-label="${primary?'乳牙':'恒牙'}牙位图，医师视角">${(primary?pediatric:quadrants).map(([title,items])=>`<div class="tooth-quadrant"><strong>${title}</strong><div>${items.map(number=>{
    const item=grouped.get(number), label='牙位 '+number+(item?' '+toothStates[item.state][0]:'');
    const content=toothArt(number,item)+`<b>${number}</b>${planned.includes(number)?'<i class="planned-tooth-dot" aria-hidden="true"></i>':''}`;
    return interactive?`<button type="button" class="tooth-cell ${item?.state||''}" data-tooth="${number}" aria-label="${label}" aria-pressed="false" title="${label}">${content}</button>`:`<button type="button" class="tooth-cell ${item?.state||''}" data-view-tooth="${number}" aria-label="${label}" title="${label}">${content}</button>`;
  }).join('')}</div></div>`).join('')}</div></div>`;
}
const legend = `<div class="tooth-legend">${Object.values(toothStates).map(([label,tone])=>tag(label,tone)).join('')}<span>FDI 编号 · 医师视角</span></div>`;
export function chartEditor(teeth=[]) {
  return `<details class="chart-editor" open><summary>牙位图 <span>选择牙齿，标记状态和牙面</span></summary><input type="hidden" name="teeth" value="${esc(JSON.stringify(teeth))}"><div class="chart-switch"><div class="portal-segment"><button type="button" class="btn selected" data-dentition="adult" aria-pressed="true">恒牙</button><button type="button" class="btn" data-dentition="primary" aria-pressed="false">乳牙</button></div>${legend}</div><div data-tooth-grid>${grid(teeth,true)}</div><p class="tooth-panel" data-tooth-panel>点击牙齿查看放大的牙面示意图。</p></details>`;
}
export function bindChart(panel) {
  const editor=panel.querySelector('.chart-editor');
  if (!editor) return;
  const field=panel.elements.teeth, chart=editor.querySelector('[data-tooth-grid]'), controls=editor.querySelector('[data-tooth-panel]');
  let active, primary=false, planned=[];
  const render=()=>{
    const items=decodeTeeth(field.value), found=items.find(item=>item.number===active);
    chart.innerHTML=grid(items,true,primary,planned);
    chart.querySelector('[data-tooth="'+active+'"]')?.setAttribute('aria-pressed','true');
    controls.textContent=active?(active+' 号牙 · '+(found?.faces.length?found.faces.map(face=>surfaces[face]).join('、'):'未指定牙面')):'点击牙齿查看放大的牙面示意图。';
  };
  chart.addEventListener('click',event=>{
    const selected=event.target.closest('[data-tooth]');
    if (!selected) return;
    const number=Number(selected.dataset.tooth), recorded=decodeTeeth(field.value).find(item=>item.number===number);
    openToothSurface({number,item:recorded,context:panel.dataset.surfaceContext,states:toothStates,confirm:value=>{
      const items=decodeTeeth(field.value).filter(item=>item.number!==number);
      if(value.state) items.push(value);
      field.value=JSON.stringify(items);
      active=number;render();
      editor.dispatchEvent(new CustomEvent('selected-tooth',{bubbles:true,detail:{number,faces:value.faces}}));
      chart.querySelector('[data-tooth="'+active+'"]')?.focus();
    }});
  });
  function selectDentition(usePrimary) {
    primary=usePrimary;
    editor.querySelectorAll('[data-dentition]').forEach(item=>{
      const pressed=(item.dataset.dentition==='primary')===primary;
      item.classList.toggle('selected',pressed);item.setAttribute('aria-pressed',String(pressed));
    });
  }
  editor.querySelectorAll('[data-dentition]').forEach(button=>button.addEventListener('click',()=>{
    selectDentition(button.dataset.dentition==='primary');active=undefined;
    editor.dispatchEvent(new CustomEvent('selected-tooth',{bubbles:true,detail:null}));
    render();
  }));
  panel.addEventListener('plan-teeth-changed',event=>{
    planned=event.detail;
    chart.querySelectorAll('[data-tooth]').forEach(button=>{
      const has=planned.includes(Number(button.dataset.tooth)), dot=button.querySelector('.planned-tooth-dot');
      if (has&&!dot) {const marker=document.createElement('i');marker.className='planned-tooth-dot';marker.setAttribute('aria-hidden','true');button.append(marker);}
      if (!has&&dot) dot.remove();
    });
  });
  panel.addEventListener('focus-plan-tooth',event=>{
    active=event.detail;selectDentition(active>50);render();
    chart.querySelector('[data-tooth="'+active+'"]')?.focus();
  });
}
export function chartSummary(value,planned=[],emptyChart=false) {
  const teeth=decodeTeeth(value).sort((a,b)=>a.number-b.number);
  if (!teeth.length&&!planned.length&&!emptyChart) return '';
  return `<section class="chart-summary" data-chart-record="${esc(JSON.stringify(teeth))}"><h3>本次牙位记录</h3>${legend}${emptyChart||teeth.some(item=>item.number<50)||planned.some(number=>number<50)?grid(teeth,false,false,planned):''}${teeth.some(item=>item.number>50)||planned.some(number=>number>50)?'<p class="cell-sub">乳牙</p>'+grid(teeth,false,true,planned):''}<ul>${teeth.map(item=>`<li><strong>${item.number} 号牙</strong> ${tag(...toothStates[item.state])}${item.faces.length?'<span>'+item.faces.map(face=>surfaces[face]).join('、')+'</span>':''}${item.note?'<p>'+esc(item.note)+'</p>':''}</li>`).join('')}</ul></section>`;
}
export function bindChartReview(scope) {
  scope.querySelectorAll('[data-chart-record]').forEach(chart=>chart.addEventListener('click',event=>{
    const control=event.target.closest('[data-view-tooth]');
    if(!control) return;
    const number=Number(control.dataset.viewTooth);
    const item=decodeTeeth(chart.dataset.chartRecord).find(record=>record.number===number);
    openToothSurface({number,item,states:toothStates});
  }));
}
