import {esc,icon,selectOptions} from './ui.js';

export const surfaces = {M:'近中面',D:'远中面',O:'咬合面 / 切缘',B:'唇 / 颊面',L:'舌 / 腭面'};
const keys=Object.keys(surfaces);
const quadrants={1:'右上',2:'左上',3:'左下',4:'右下',5:'右上',6:'左上',7:'左下',8:'右下'};
const adults=['','中切牙','侧切牙','尖牙','第一前磨牙','第二前磨牙','第一磨牙','第二磨牙','第三磨牙'];
const deciduous=['','乳中切牙','乳侧切牙','乳尖牙','第一乳磨牙','第二乳磨牙'];
const explanation={M:'朝向牙列中线的一面',D:'远离牙列中线的一面',O:'咀嚼面或前牙切缘',B:'朝向嘴唇或脸颊的一面',L:'朝向舌头或上腭的一面'};
const shape={
  left:'M29 37 L68 67 V105 L26 140 Q19 130 21 113 L24 58 Q25 45 29 37Z',
  right:'M141 37 L102 67 V105 L144 140 Q152 131 150 113 L147 58 Q146 45 141 37Z',
  top:'M29 37 Q39 20 66 20 H104 Q131 20 141 37 L102 67H68Z',
  bottom:'M26 140 68 105H102L144 140Q134 151 110 151H60Q36 151 26 140Z',
  center:'M68 67H102V105H68Z'
};
const sideShape={top:'M31 54Q42 30 57 24Q87 11 114 24Q129 30 139 54Z',
  left:'M31 54 52 64 48 128 26 141Q20 124 25 92Z',
  right:'M139 54 118 64 122 128 144 141Q150 124 145 92Z',
  middle:'M31 54H139L118 64 122 128 144 141Q125 156 85 156Q45 156 26 141L48 128 52 64Z'};
const letter=(code,names)=>code==='B'?'V':code==='O'&&names.O==='切缘'?'I':code;
function anatomy(number){
  const first=Math.trunc(number/10), index=number%10;
  const anterior=index<=3, upper=[1,2,5,6].includes(first), primary=first>=5;
  return {title:(quadrants[first]||'')+(primary?'':'恒')+((primary?deciduous:adults)[index]||''), left:[2,3,6,7].includes(first)?'D':'M',
    names:{M:'近中面',D:'远中面',O:anterior?'切缘':'咬合面',B:anterior?'唇面':'颊面',L:upper?'腭面':'舌面'}};
}
function surfaceControl(code,names,x,y,d,view,editing){
  const display=letter(code,names);
  const label=esc(view+'：'+names[code]);
  return `<g data-surface-key="${code}" class="surface-region" role="button" ${editing?'tabindex="0"':'aria-disabled="true"'} aria-label="${label}" aria-pressed="false">
    <title>${label}</title><path d="${d}"/><text x="${x}" y="${y}" aria-hidden="true">${display}</text></g>`;
}
function views(names,left,editing){
  const right=left==='M'?'D':'M';
  const face=(code,x,y,d,view)=>surfaceControl(code,names,x,y,d,view,editing);
  return `<div class="surface-views"><figure><figcaption>咬合视图</figcaption><svg class="surface-map" viewBox="0 0 170 170" aria-label="牙面俯视示意图">
    ${face('B',85,46,shape.top,'咬合视图')}${face(left,48,89,shape.left,'咬合视图')}${face('O',85,93,shape.center,'咬合视图')}${face(right,124,89,shape.right,'咬合视图')}${face('L',85,133,shape.bottom,'咬合视图')}
    <path class="surface-contour" d="M29 37Q39 20 66 20H104Q131 20 141 37Q145 45 147 58L150 113Q152 131 144 140Q134 151 110 151H60Q36 151 26 140Q19 130 21 113L24 58Q25 45 29 37Z"/>
    </svg></figure><figure><figcaption>横向视图</figcaption><svg class="surface-map" viewBox="0 0 170 170" aria-label="牙冠侧面示意图">
    <path class="surface-gum" d="M14 47Q26 52 37 48M134 48Q145 52 156 47"/>
    ${face('O',85,42,sideShape.top,'横向视图')}${face(left,36,102,sideShape.left,'横向视图')}${face(right,134,102,sideShape.right,'横向视图')}${face('B',85,106,sideShape.middle,'横向视图')}
    <path class="surface-contour" d="M31 54Q42 30 57 24Q87 11 114 24Q129 30 139 54L145 92Q150 124 144 141Q125 156 85 156Q45 156 26 141Q20 124 25 92Z"/>
    </svg></figure></div>`;
}

export function openToothSurface({number,item,context='',states,confirm}){
  const editing=typeof confirm==='function';
  const {title,names,left}=anatomy(number), picked=new Set(item?.faces||[]);
  const modal=document.createElement('dialog');
  modal.className='surface-dialog';modal.setAttribute('aria-labelledby','surface-title');
  const stage=editing?(item?.state||(context?'plan':'')):'';
  const options=selectOptions([['','不标记'],...Object.entries(states).map(([key,[label]])=>[key,label])],stage);
  modal.innerHTML=`<header class="surface-header"><span class="surface-icon">${icon('clinical')}</span><div><h2 id="surface-title">${editing?'选择牙面':'查看牙面'}</h2><p>${context?esc(context)+' · ':''}牙齿 ${number} · ${title}</p></div>
    <button type="button" class="icon-button" data-surface-act="cancel" aria-label="关闭牙面详情">${icon('x')}</button></header>
    <div class="surface-body">${views(names,left,editing)}
    <div class="surface-choices" aria-label="可选牙面">${keys.map(code=>`<button type="button" data-surface-key="${code}" aria-label="${letter(code,names)} ${names[code]}" aria-pressed="false" ${editing?'':'disabled'}><b>${letter(code,names)}</b><span>${names[code]}</span></button>`).join('')}</div>
    <p class="surface-tip">${icon('info')} <span data-surface-hint>${editing?'可点图中的区域或下方按钮，多选牙面。':'高亮区域为医生已记录的牙面。'}</span></p>
    ${editing?`<div class="surface-metadata"><label>处理状态<select class="list-input" data-tooth-state>${options}</select></label><label>牙位备注<input class="list-input" data-tooth-note value="${esc(item?.note)}" maxlength="200" placeholder="选填"></label></div>`:item?.note?`<p class="surface-read-note">备注：${esc(item.note)}</p>`:''}
    </div><footer class="surface-footer"><span data-surface-count role="status"></span><div>${editing?'<button type="button" class="btn quiet" data-surface-act="clear">清除选择</button>':''}<button type="button" class="btn" data-surface-act="cancel">${editing?'取消':'关闭'}</button>${editing?'<button type="button" class="btn primary" data-surface-act="confirm">确认牙面</button>':''}</div></footer>`;
  const state=modal.querySelector('[data-tooth-state]'), note=modal.querySelector('[data-tooth-note]');
  const refresh=()=>{
    modal.querySelectorAll('[data-surface-key]').forEach(node=>{
      const marked=picked.has(node.dataset.surfaceKey);
      node.classList.toggle('surface-selected',marked);
      node.setAttribute('aria-pressed',String(marked));
    });
    const selected=keys.filter(key=>picked.has(key)).map(key=>names[key]);
    modal.querySelector('[data-surface-count]').textContent=selected.length?'已选 '+selected.length+' 个牙面：'+selected.join('、'):'未指定牙面';
  };
  function toggle(control){
    if(!editing) return;
    const key=control.dataset.surfaceKey;
    if(picked.has(key)) picked.delete(key);else picked.add(key);
    if(picked.size&&!state.value) state.value=context?'plan':'observe';
    modal.querySelector('[data-surface-hint]').textContent=names[key]+'：'+explanation[key]+'。';
    refresh();
  }
  modal.addEventListener('click',event=>{
    const region=event.target.closest('[data-surface-key]');
    const action=event.target.closest('[data-surface-act]')?.dataset.surfaceAct;
    if(region) toggle(region);
    if(action==='cancel') modal.close();
    if(action==='clear'&&editing) {picked.clear();refresh();}
    if(action==='confirm'){
      const value={number,state:state.value||((picked.size||note.value.trim())?(context?'plan':'observe'):''),faces:keys.filter(key=>picked.has(key)),note:note.value.trim()};
      modal.close();
      confirm(value);
    }
  });
  modal.addEventListener('keydown',event=>{
    if(!['Enter',' '].includes(event.key)||event.target.tagName.toLowerCase()!=='g') return;
    event.preventDefault();toggle(event.target);
  });
  modal.addEventListener('close',()=>modal.remove(),{once:true});
  document.body.append(modal);
  refresh();
  modal.showModal();
}
