import {esc, icon, money} from './ui.js';
import {webRequest} from './web-session.js';

const brand = '<div class="brand"><img src="/web/tooth.svg" alt=""><div class="brand-copy"><b>Dental Cloud</b><small>连锁口腔诊疗平台</small></div></div>';

const sections = {
  'clinic-about':{title:'诊所简介',label:'ABOUT THE CLINIC',icon:'store',summary:'了解 Dental Cloud 的诊疗服务与到诊流程。'},
  'clinic-services':{title:'诊疗项目',label:'DENTAL SERVICES',icon:'clinical',summary:'查询各门店提供的诊疗项目及参考价。'},
  'clinic-doctors':{title:'医师简介',label:'DENTAL TEAM',icon:'users',summary:'了解医师的诊疗方向、所属门店和出诊信息。'},
  'clinic-locations':{title:'门店信息',label:'OUR CLINICS',icon:'home',summary:'查询门店地址、营业时间与预约方式。'},
  'clinic-faq':{title:'就诊指南',label:'PATIENT GUIDE',icon:'calendar',summary:'查看从预约、到诊签到到诊后复诊的完整流程。'}
};
const clinicSection = route => Object.hasOwn(sections,route)?sections[route]:null;

const guideSteps = [
  ['预约前','在微信中打开 Dental Cloud 小程序，选择诊疗项目、门店和时段，提交后在「我的预约」查看状态。初诊可准备既往口腔影像、治疗记录及正在使用的药物清单。'],
  ['到诊与候诊','按预约时间到店，向前台核对预约信息。签到后查看候诊状态，并按门店叫号安排进入诊室。'],
  ['诊后与复诊','在 Dental Cloud 小程序查看就诊记录与费用。需要复查时，可按医生给出的时间范围重新选择时段。']
];
const faq = [
  ['如何修改或取消预约？','在「我的预约」打开预约详情，查看当前状态是否允许改约或取消。若页面没有相应操作，请与预约门店联系。'],
  ['每次治疗都能当天完成吗？','治疗的次数和间隔由医师结合面诊情况决定。请与接诊医师确认后续安排。'],
  ['哪里可以查看费用？','在小程序的「就诊记录 → 费用账单」查看账单明细。具体费用以诊所核对后的账单为准。']
];

const arrowLink = (href,label,classes='clinic-link') => `<a class="${classes}" href="${href}">${label}${icon('chevron')}</a>`;
const sectionUrl = route => '#'+route;
const homeHref = '/';
const bookingId = 'clinic-booking';
const bookingHref = sectionUrl(bookingId);
const book = () => arrowLink(bookingHref, '小程序预约', 'clinic-button');
const bookingCode = () => '<img class="clinic-qr" src="/web/patient-miniprogram-code.png" alt="Dental Cloud 患者小程序码，用微信扫一扫打开" width="308" height="284" loading="lazy">';
const heading = (label,title,summary='') => `<div class="clinic-section-heading"><p class="clinic-eyebrow">${label}</p><h2>${title}</h2>${summary?`<p>${summary}</p>`:''}</div>`;
const figure = () => '<figure class="clinic-hero-image"><img src="/web/clinic-hero.jpg" alt="明亮整洁的口腔诊疗室，室内配备牙科治疗椅" fetchpriority="high"><figcaption>诊疗空间示意</figcaption></figure>';

const bookingSteps = [
  {title:'打开患者小程序', summary:'扫码登录，核对就诊资料。', detail:'使用微信扫一扫打开 Dental Cloud 患者端。登录后，在「我的」补全姓名和联系方式。'},
  {title:'选择门店与时间', summary:'挑选项目、医生与可约时段。', detail:'在小程序首页进入预约，依次选择门店、诊疗项目、医生和可约时段。'},
  {title:'确认并管理预约', summary:'提交预约，随时查看状态。', detail:'核对信息后提交预约。在「我的预约」查看详情，并按预约状态办理确认、改约或取消。'}
];

const bookingDetail = ({title,detail}) => `<h3>${title}</h3><p>${detail}</p>`;

function bookingGuide() {
  return `<section id="${bookingId}" class="clinic-booking" aria-labelledby="clinic-booking-title" tabindex="-1">
    <div class="clinic-wrap">
      <div class="clinic-booking-head">
        <h2 id="clinic-booking-title">把下一次就诊，<br><span>从容安排好。</span></h2>
        <p>通过微信小程序选择就诊门店、医生和合适的时间，预约和后续管理都可在患者端完成。</p>
      </div>
      <ol class="clinic-booking-steps" aria-label="小程序预约步骤">
        ${bookingSteps.map((step,index)=>`<li><button type="button" data-booking-step="${index}" aria-pressed="${index===0}" aria-controls="clinic-booking-detail">
          <span class="clinic-step-number" aria-hidden="true">${String(index+1).padStart(2,'0')}</span>
          <strong>${step.title}</strong><span>${step.summary}</span>
        </button></li>`).join('')}
      </ol>
      <div class="clinic-booking-panel">
        <div>
          <div id="clinic-booking-detail" aria-live="polite">${bookingDetail(bookingSteps[0])}</div>
          <div class="clinic-booking-actions">
            <button type="button" data-booking-move="-1" disabled>← 上一步</button>
            <button type="button" data-booking-move="1">下一步 →</button>
          </div>
        </div>
        <figure class="clinic-booking-code">${bookingCode()}
          <figcaption><strong>Dental Cloud · 患者端</strong><span>微信扫一扫，预约或管理就诊。</span></figcaption>
        </figure>
      </div>
    </div>
  </section>`;
}

function overview() {
  return `<section class="clinic-hero" aria-labelledby="clinic-heading"><div class="clinic-wrap clinic-hero-grid">
    <div class="clinic-hero-copy" data-reveal>
      <p class="clinic-eyebrow">DENTAL CLOUD · 口腔诊疗</p>
      <h1 id="clinic-heading">每一次微笑，<br>都值得用心照护</h1>
      <p>从日常口腔检查到持续复诊，在微信小程序选择合适的门店和时段。</p>
      <div class="clinic-hero-actions">${book()}${arrowLink(sectionUrl('clinic-services'),'了解诊疗项目')}</div>
    </div>
    ${figure()}
  </div></section>
  <section class="clinic-wrap clinic-section clinic-index" aria-label="诊所栏目">
    ${Object.entries(sections).map(([route,section])=>`<a class="clinic-index-item" href="${sectionUrl(route)}" data-reveal>
      <span class="clinic-card-icon">${icon(section.icon)}</span>
      <span class="clinic-index-copy"><strong>${section.title}</strong><span>${section.summary}</span></span>
      <span class="clinic-index-open">查看详情 ${icon('chevron')}</span>
    </a>`).join('')}
  </section>${bookingGuide()}`;
}

function about() {
  return `<section class="clinic-wrap clinic-section clinic-about-body" data-reveal>
    ${heading('CLINIC PROFILE','从初诊到复诊的口腔照护')}
    <div class="clinic-detail-copy"><h3>诊疗项目</h3><p>各门店公布可预约的诊疗项目与参考价格。初诊时，接诊医师会了解您的口腔情况，沟通适合的诊疗安排。</p>
    <h3>到诊与复诊</h3><p>通过 Dental Cloud 微信小程序选择门店、医生和时段。到达门店后由前台登记签到，诊后可在小程序查询就诊与费用记录。</p></div>
  </section>`;
}

function directoryCards(label, title, summary, directory, cards, emptyText, columns) {
  const message = directory?.error || (directory ? emptyText : '正在读取资料…');
  return `<section class="clinic-wrap clinic-section">
    ${heading(label, title, summary)}
    ${cards ? `<div class="clinic-grid ${columns}">${cards}</div>` : `<p role="status">${esc(message)}${directory?.error ? ' <button class="text-btn" id="clinic-retry" type="button">重试</button>' : ''}</p>`}
  </section>`;
}

function treatments(directory) {
  const cards = (directory?.services || []).map(item => `<article class="clinic-card" data-reveal>
    <div class="clinic-card-icon">${icon('clinical')}</div><h3>${esc(item.name)}</h3>
    <dl class="clinic-info-list"><div><dt>所属门店</dt><dd>${esc(item.clinic)}</dd></div>
    ${item.description ? `<div><dt>项目说明</dt><dd>${esc(item.description)}</dd></div>` : ''}
    <div><dt>参考价格</dt><dd>${money(item.referencePrice)}</dd></div></dl>
  </article>`).join('');
  return directoryCards('DENTAL SERVICES','查看诊疗项目','具体费用以就诊后确认的账单为准。',directory,cards,'暂无已公布的诊疗项目。','two');
}

function team(directory) {
  const cards = (directory?.doctors || []).map(person => `<article class="clinic-card" data-reveal>
    <div class="clinic-card-icon">${icon('user')}</div>
    <h3>${esc(person.displayName)}</h3><p class="clinic-specialty">${esc(person.title || '医师')}</p>
    <dl class="clinic-info-list"><div><dt>所属门店</dt><dd>${esc(person.clinic)}</dd></div></dl>
  </article>`).join('');
  return directoryCards('DENTAL TEAM','认识医师团队','在小程序选择门店与医生，可以查看可预约时段。',directory,cards,'暂无已公布的医师资料。','three');
}

function locations(directory) {
  const cards = (directory?.locations || []).map(item => `<article class="clinic-card" data-reveal>
    <div class="clinic-card-icon">${icon('store')}</div><h3>${esc(item.name)}</h3>
    <dl class="clinic-info-list"><div><dt>门店地址</dt><dd>${esc(item.address || '待公布')}</dd></div><div><dt>营业时间</dt><dd>${esc(item.businessHoursText || '待公布')}</dd></div>${item.contactPhone ? `<div><dt>门店电话</dt><dd>${esc(item.contactPhone)}</dd></div>` : ''}</dl>
  </article>`).join('');
  return directoryCards('OUR LOCATIONS','选择方便的就诊门店','可预约时段在小程序中查询。',directory,cards,'暂无已公布的门店资料。','two');
}

function guide() {
  return `<section class="clinic-wrap clinic-section">
    ${heading('VISIT STEPS','就诊流程')}
    <div class="clinic-grid three">${guideSteps.map(([title,copy])=>`<article class="clinic-card" data-reveal><h3>${title}</h3><p>${copy}</p></article>`).join('')}</div>
  </section>
  <section class="clinic-wrap clinic-section clinic-faq" data-reveal>${heading('QUESTIONS','常见问题')}
    <div>${faq.map(([title,copy])=>`<details><summary>${title}${icon('chevron')}</summary><p>${copy}</p></details>`).join('')}</div>
  </section>`;
}

const detailBodies = {'clinic-about':about,'clinic-services':treatments,'clinic-doctors':team,'clinic-locations':locations,'clinic-faq':guide};

function clinicFooter() {
  return `<footer class="clinic-footer">
    <div class="clinic-wrap">
      <div class="clinic-footer-inner">
        <div class="clinic-footer-brand">
          <a href="${homeHref}" aria-label="Dental Cloud 首页"><b>Dental Cloud</b><span>连锁口腔诊疗平台</span></a>
          <p>查看门店、医生及口腔诊疗项目，<br>通过微信小程序安排就诊。</p>
        </div>
        <nav aria-label="页脚导航">
          <h2>探索 Dental Cloud</h2>
          <ul><li><a href="${homeHref}">首页</a></li>
            ${Object.entries(sections).map(([key,item])=>`<li><a href="${sectionUrl(key)}">${item.title}</a></li>`).join('')}
            <li><a href="/web/staff-login.html">员工工作台</a></li>
          </ul>
        </nav>
        <div>
          <h2>门诊信息</h2>
          <div id="clinic-footer-locations"><p>正在读取门诊资料…</p></div>
          ${arrowLink(sectionUrl('clinic-locations'),'全部门诊','clinic-footer-link')}
        </div>
        <div class="clinic-footer-booking">
          <h2>微信小程序预约</h2>
          ${bookingCode()}
          <p>微信扫一扫，预约或管理就诊。</p>
          ${arrowLink(bookingHref,'查看预约指引','clinic-footer-link')}
        </div>
      </div>
      <div class="clinic-footer-bottom"><small>© ${new Date().getFullYear()} Dental Cloud</small><a href="${bookingHref}">安排下一次到访 ↑</a></div>
    </div>
  </footer>`;
}

function footerLocations(items) {
  return items.slice(0,2).map(item=>`<div class="clinic-footer-location">
    <h3>${esc(item.name)}</h3>
    ${item.address ? `<p>${esc(item.address)}</p>` : ''}
    ${item.contactPhone ? `<p>${esc(item.contactPhone)}</p>` : ''}
    ${item.businessHoursText ? `<p>${esc(item.businessHoursText)}</p>` : ''}
  </div>`).join('') || '<p>暂无已公布的门诊资料。</p>';
}

function clinicHome(route) {
  const section = clinicSection(route);
  return `<div class="clinic-site">
  <header class="clinic-header">
    <div class="clinic-wrap clinic-header-inner">
      <a class="clinic-brand" href="${homeHref}" aria-label="Dental Cloud 首页">${brand}</a>
      <nav class="clinic-nav" aria-label="诊所导航">
        ${Object.entries(sections).map(([key,item])=>`<a href="${sectionUrl(key)}"${key===route?' aria-current="page"':''}>${item.title}</a>`).join('')}
      </nav>
      <div class="clinic-account"><a class="clinic-button outline" href="/web/staff-login.html">员工登录</a></div>
    </div>
  </header>
  <main>
  ${section?`<section class="clinic-detail-hero"><div class="clinic-wrap" data-reveal>
    <div class="clinic-crumb"><a href="${homeHref}">首页</a>${icon('chevron')}<span>${section.title}</span></div>
    <p class="clinic-eyebrow">${section.label}</p><h1>${section.title}</h1><p>${section.summary}</p>
  </div></section>
  <div id="clinic-detail-content">${detailBodies[route](null)}</div>
  <div class="clinic-wrap clinic-detail-actions" data-reveal>${book()}${arrowLink(homeHref,'返回首页')}</div>`:overview()}
  </main>
  ${clinicFooter()}
  </div>`;
}

let viewer;
function animateClinic(container) {
  viewer?.disconnect();
  if (!('IntersectionObserver' in window) || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  viewer = new IntersectionObserver(entries=>{
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      entry.target.classList.add('clinic-in-view');
      viewer.unobserve(entry.target);
    }
  }, {threshold:.12});
  container.querySelectorAll('[data-reveal]').forEach(element=>viewer.observe(element));
}

const directoryPaths = {'clinic-services':'services', 'clinic-doctors':'doctors', 'clinic-locations':'locations'};
const container = document.getElementById('clinic-home');
let renderId = 0;

async function all(path) {
  const size = 100;
  const first = await webRequest(`${path}?page=0&size=${size}`);
  const items = [...first.items];
  for (let page = 1; page * size < first.total; page++) {
    items.push(...(await webRequest(`${path}?page=${page}&size=${size}`)).items);
  }
  return items;
}

let locationsRequest;
function getLocations() {
  locationsRequest ??= all('/clinics').catch(error => {
    locationsRequest = undefined;
    throw error;
  });
  return locationsRequest;
}

async function directoryFor(kind, locations) {
  if (kind === 'locations') return {locations};
  const rows = [];
  // Fetch one clinic at a time to avoid one public page monopolizing server connections.
  for (const clinic of locations) {
    const path = `/clinics/${encodeURIComponent(clinic.id)}/${kind}`;
    const items = kind === 'doctors' ? await webRequest(path) : await all(path);
    rows.push(...items.map(item => ({...item, clinic:clinic.name})));
  }
  return {[kind]:rows};
}

async function render() {
  const current = ++renderId;
  const route = location.hash.slice(1);
  if (route === 'login' || route === 'register') {
    location.replace(route === 'login' ? '/web/staff-login.html' : '/#clinic-faq');
    return;
  }
  const title = clinicSection(route)?.title || '口腔诊疗';
  document.title = `Dental Cloud · ${title}`;
  container.innerHTML = clinicHome(route);
  animateClinic(container);
  const locations = getLocations();
  locations.then(items => {
    if (current === renderId) document.getElementById('clinic-footer-locations').innerHTML = footerLocations(items);
  }, () => {
    if (current === renderId) document.getElementById('clinic-footer-locations').textContent = '暂时无法读取门诊资料。';
  });
  const kind = Object.hasOwn(directoryPaths, route) ? directoryPaths[route] : '';
  if (!kind) return;
  const directory = await locations.then(items => directoryFor(kind,items)).catch(error => ({error:error.message}));
  if (current !== renderId) return;
  const content = document.getElementById('clinic-detail-content');
  content.innerHTML = detailBodies[route](directory);
  animateClinic(container);
  document.getElementById('clinic-retry')?.addEventListener('click', render);
}

container.addEventListener('click', event => {
  const control = event.target.closest('[data-booking-step], [data-booking-move]');
  if (!control) return;
  const guide = document.getElementById(bookingId);
  const selected = guide.querySelector('[data-booking-step][aria-pressed="true"]');
  const step = control.dataset.bookingStep === undefined
    ? Number(selected.dataset.bookingStep) + Number(control.dataset.bookingMove)
    : Number(control.dataset.bookingStep);
  const item = bookingSteps[step];
  if (!item) return;
  for (const button of guide.querySelectorAll('[data-booking-step]')) {
    button.setAttribute('aria-pressed', String(Number(button.dataset.bookingStep) === step));
  }
  guide.querySelector('#clinic-booking-detail').innerHTML = bookingDetail(item);
  guide.querySelector('[data-booking-move="-1"]').disabled = step === 0;
  guide.querySelector('[data-booking-move="1"]').disabled = step === bookingSteps.length-1;
});

let activePage;
function navigateClinic() {
  const hash = location.hash.slice(1);
  const page = clinicSection(hash) ? hash : '';
  if (page !== activePage || hash === 'login' || hash === 'register') {
    activePage = page;
    render();
  }
  if (hash === bookingId) {
    const target = document.getElementById(bookingId);
    target.focus({preventScroll:true});
    target.scrollIntoView();
  } else {
    window.scrollTo(0,0);
  }
}

window.addEventListener('hashchange', navigateClinic);
navigateClinic();
