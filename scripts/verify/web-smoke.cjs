const assert = require('node:assert/strict');
const path = require('node:path');
const {randomBytes,randomUUID} = require('node:crypto');
const runtime = path.join(process.env.USERPROFILE, '.cache', 'codex-runtimes', 'codex-primary-runtime', 'dependencies', 'node', 'node_modules', 'playwright');
const {chromium} = require(process.env.DENTAL_PLAYWRIGHT || runtime);
const edge = path.join(process.env['ProgramFiles(x86)'] || process.env.ProgramFiles, 'Microsoft', 'Edge', 'Application', 'msedge.exe');
const root = path.resolve(__dirname, '../..');
const base = 'http://127.0.0.1:8080';
const values = new Map();
const app = {resumeBooking: '', recordTab: 'appointment'};
let captured, redirect, moved, receipt;
const reminders = [];
global.getApp = () => app;
global.Page = spec => { captured = spec; };
global.wx = {
  getDeviceInfo: () => ({platform:'devtools'}),
  getAccountInfoSync: () => ({miniProgram:{envVersion:'develop'}}),
  getStorageSync: key => values.get(key),
  setStorageSync: (key, value) => values.set(key, value),
  removeStorageSync: key => values.delete(key),
  getRandomValues: ({length, success}) => success({randomValues: Uint8Array.from(randomBytes(length)).buffer}),
  request({url, method, header, data, success, fail}) {
    if (method !== 'GET' && data !== undefined) header['Content-Type'] = 'application/json';
    fetch(url, {method, headers: header, body: method === 'GET' || data === undefined ? undefined : JSON.stringify(data)})
      .then(async response => success({statusCode:response.status, data: await response.json().catch(() => null)})).catch(fail);
  },
  showToast({title}) { reminders.push(title); },
  switchTab: ({url}) => { moved = url; },
  navigateTo: ({url,success}) => {
    moved = url;
    success?.({eventChannel:{emit: (event,value) => {if (event==='receipt') receipt = value;}}});
  },
  redirectTo: ({url}) => { redirect = url; },
  setNavigationBarTitle() {}
};

function loadPage(name) {
  require(path.join(root,'patient-miniprogram','pages',name,'index.js'));
  const page = captured;
  page.data = structuredClone(page.data);
  page.setData = updates => Object.assign(page.data, updates);
  return page;
}

async function verifyBookingRules(manager, booking, openSchedule) {
  await openSchedule(manager);
  const dialog = manager.locator('#dialog');
  const clinic = booking.data.clinics[booking.data.clinicIndex].id;
  const doctor = booking.data.doctors[booking.data.doctorIndex].id;
  const {bounds,day,plusDays} = require(path.join(root,'patient-miniprogram','shared','display.js'));
  const miniApi = require(path.join(root,'patient-miniprogram','shared','api.js'));
  const weekday = new Date(day()+'T12:00:00Z').getUTCDay();
  let source = plusDays(day(),21-(weekday+6)%7);
  let target = plusDays(source,7);
  const findSlots = date => miniApi.list('/clinics/'+clinic+'/slots',{doctorId:doctor,...bounds(date)});
  const weekHasSlots = date => manager.evaluate(async ({clinic,doctor,from,to}) => {
    const query = new URLSearchParams({doctorId:doctor,from,to,includeClosed:true,size:100});
    const response = await fetch('/api/v1/clinics/'+clinic+'/slots?'+query,{headers:{'X-Dental-Web':'1'}});
    if (!response.ok) throw new Error('Unable to read manager slot fixtures: '+response.status);
    return (await response.json()).items.some(item=>item.status!=='RETIRED');
  },{clinic,doctor,from:bounds(date).from,to:bounds(plusDays(date,7)).from});
  while (await weekHasSlots(source) || await weekHasSlots(target)) {
    source = plusDays(source,7);
    target = plusDays(source,7);
  }
  const recorded = [];
  try {
    await manager.getByLabel('排班日期').fill(source);
    await manager.getByRole('button',{name:'新增号源',exact:true}).click();
    await dialog.locator('[name=doctor]').selectOption(doctor);
    assert.equal(await dialog.getByLabel('放号日期').inputValue(),source);
    await dialog.getByLabel('开始时间').fill('13:00');
    await dialog.getByLabel('结束时间').fill('14:00');
    await dialog.getByRole('button',{name:'发布号源'}).click();
    await manager.getByText('号源已发布。',{exact:true}).waitFor();
    const [slot] = await findSlots(source);
    assert.ok(slot);
    recorded.push(slot.id);
    await manager.locator(`.available-slot[data-id="${slot.id}"]`).click();
    await dialog.getByRole('button',{name:'暂停放号',exact:true}).click();
    await dialog.getByRole('button',{name:'暂停放号',exact:true}).click();
    await manager.locator(`.closed-slot[data-id="${slot.id}"]`).click();
    assert.equal((await findSlots(source)).length,0);
    await dialog.getByRole('button',{name:'恢复放号',exact:true}).click();
    await manager.locator(`.available-slot[data-id="${slot.id}"]`).waitFor();

    await manager.getByRole('button',{name:'停诊设置',exact:true}).click();
    await dialog.locator('[name=doctor]').selectOption(doctor);
    await dialog.getByRole('button',{name:'设为停诊',exact:true}).click();
    await manager.locator('.schedule-closure').filter({hasText:'陈知行停诊'}).waitFor();
    assert.equal((await findSlots(source)).length,0);
    await manager.getByRole('button',{name:'停诊设置',exact:true}).click();
    await dialog.locator('[name=doctor]').selectOption(doctor);
    await dialog.getByRole('button',{name:'恢复放号',exact:true}).click();
    await manager.locator(`.available-slot[data-id="${slot.id}"]`).waitFor();

    await manager.getByRole('button',{name:'复制上周排班',exact:true}).click();
    await dialog.locator('[name=doctor]').selectOption(doctor);
    await dialog.getByLabel('目标周选一天').fill(target);
    await dialog.getByRole('button',{name:'复制排班',exact:true}).click();
    const copied = await manager.getByText(/新增 \d+ 个号源，跳过 \d+ 个。/).textContent();
    const [copy] = await findSlots(target);
    assert.ok(copy);
    recorded.push(copy.id);
    assert.equal(copied,'新增 1 个号源，跳过 0 个。');

    await manager.getByRole('button',{name:'预约规则',exact:true}).click();
    assert.equal(await dialog.getByLabel('开始营业').inputValue(),'09:00');
    await dialog.getByLabel('诊疗项目').selectOption({label:'演示树脂补牙'});
    assert.equal(await dialog.getByLabel('项目时长（分钟）').inputValue(),'45');
    assert.ok(await dialog.getByLabel('陈知行',{exact:true}).isChecked());
    await manager.keyboard.press('Escape');
  } finally {
    for (const id of recorded) {
      const path = base+'/api/v1/slots/'+id;
      const response = await manager.request.get(path+'/schedule',{headers:{'X-Dental-Web':'1'}});
      const {slot} = await response.json();
      if (slot) {
        const result = await manager.request.put(path,{headers:{'X-Dental-Web':'1','Idempotency-Key':randomUUID()},
          data:{startAt:slot.startAt,endAt:slot.endAt,expectedVersion:slot.version,status:'RETIRED'}});
        assert.ok(result.ok(),'clean up test slot');
      }
    }
  }
}

(async () => {
  const browser = await chromium.launch({executablePath: process.env.DENTAL_BROWSER || edge, headless: true});
  const callMessages = require(path.join(root,'patient-miniprogram','shared','call-messages.js'));
  const errors = [];
  try {
    const openSchedule = async page => {
      await page.getByRole('navigation').getByRole('link',{name:'医生与排班'}).click();
      await page.getByRole('region',{name:'排班时间网格'}).waitFor();
    };
    const doctor = await browser.newPage();
    doctor.on('pageerror', error => errors.push(error.message));
    await doctor.goto(base + '/');
    await doctor.getByRole('heading', {name:/每一次微笑/}).waitFor();
    const nav = doctor.getByRole('navigation', {name:'诊所导航'});
    await nav.getByRole('link', {name:'诊所简介'}).click();
    await doctor.getByRole('heading', {name:'诊所简介', level:1}).waitFor();
    await nav.getByRole('link', {name:'诊疗项目'}).click();
    await doctor.getByRole('heading', {name:'演示口腔检查'}).first().waitFor();
    await nav.getByRole('link', {name:'医师简介'}).click();
    await doctor.getByRole('heading', {name:'陈知行'}).first().waitFor();
    await nav.getByRole('link', {name:'门店信息'}).click();
    await doctor.getByRole('heading', {name:'演示甲诊所'}).waitFor();
    await doctor.locator('main').getByRole('link', {name:'小程序预约'}).click();
    await doctor.getByText(/在微信中打开 Dental Cloud 小程序/).waitFor();
    assert.equal(await doctor.locator('form').count(), 0);
    await doctor.getByRole('link', {name:'员工登录'}).click();
    await doctor.getByRole('heading', {name:'员工工作台'}).waitFor();
    assert.equal(await doctor.getByRole('button',{name:'注册'}).count(), 0);
    await doctor.getByRole('heading', {name:'演示员工账号'}).waitFor();
    assert.equal(await doctor.locator('#staff-demo-list button').count(), 7);
    await doctor.getByText('医生 · 陈知行', {exact:true}).waitFor();
    await doctor.getByText('演示甲诊所经理 · 林雅宁', {exact:true}).waitFor();
    assert.equal(await doctor.getByText('已核对的演示密码：DentalBooking123!').count(), 0);
    await doctor.getByLabel('演示员工密码', {exact:true}).fill('DentalBooking123!');
    await doctor.getByRole('button', {name:'显示演示密码'}).click();
    await doctor.getByText('已核对的演示密码：DentalBooking123!').waitFor();
    await doctor.getByLabel('账号', {exact:true}).fill('dental-booking-demo');
    await doctor.getByLabel('密码', {exact:true}).fill('DentalBooking123!');
    await doctor.getByRole('button',{name:'登录工作台'}).click();
    await doctor.getByText('请在 Dental Cloud 微信小程序登录患者账号。').waitFor();
    await doctor.getByRole('button', {name:/dental-booking-doctor-1/}).click();
    assert.equal(await doctor.getByLabel('账号', {exact:true}).inputValue(), 'dental-booking-doctor-1');
    assert.equal(await doctor.getByLabel('密码', {exact:true}).inputValue(), 'DentalBooking123!');
    await doctor.getByRole('button',{name:'登录工作台'}).click();
    await doctor.getByRole('heading',{name:'待就诊预约'}).waitFor();
    await doctor.locator('#side .account-copy').getByText('陈知行',{exact:true}).waitFor();
    await doctor.locator('#side .account').click();
    await doctor.locator('#dialog').getByText('医生 · 陈知行',{exact:true}).waitFor();
    await doctor.keyboard.press('Escape');

    const profile = loadPage('profile');
    profile.setData({mode:'password'});
    await profile.password({detail:{value:{username:'dental-booking-demo',password:'DentalBooking123!'}}});
    assert.ok(profile.data.profile, profile.data.error);
    const booking = loadPage('booking');
    await booking.onLoad();
    const clinic = booking.data.clinics.findIndex(row => row.name === '演示甲诊所');
    assert.ok(clinic >= 0, booking.data.error);
    await booking.selectClinic(clinic);
    const exam = booking.data.services.findIndex(row => row.name === '演示口腔检查');
    const filling = booking.data.services.findIndex(row => row.name === '演示树脂补牙');
    await booking.onService({detail:{value:exam}});
    await booking.onDoctor({detail:{value:booking.data.doctors.findIndex(row => row.displayName === '陈知行')}});
    assert.ok(booking.data.slots.length, booking.data.error);
    const selected = booking.data.slots[0];
    booking.choose({currentTarget:{dataset:{id:selected.id}}});
    await booking.onService({detail:{value:filling}});
    assert.equal(booking.data.slotId,'');
    assert.deepEqual(booking.data.doctors.map(row=>row.displayName),['陈知行']);
    assert.ok(booking.data.slots.length);
    assert.ok(booking.data.slots.every(row=>Date.parse(row.endAt)-Date.parse(row.startAt)>=45*60_000));
    const surgerySlot = row => Date.parse(row.endAt)-Date.parse(row.startAt)>=60*60_000;
    if (!booking.data.slots.some(surgerySlot)) {
      const {plusDays} = require(path.join(root,'patient-miniprogram','shared','display.js'));
      await booking.slots(plusDays(booking.data.date,1));
    }
    const slotId = booking.data.slots.find(surgerySlot)?.id;
    assert.ok(slotId,'expected a one-hour demo slot');
    const bookingDate = booking.data.date;
    await booking.onService({detail:{value:exam}});
    await booking.slots(bookingDate);
    await openSchedule(doctor);
    await doctor.getByLabel('排班日期').fill(booking.data.date);
    const freeSlot = doctor.locator('button.available-slot[data-id="'+slotId+'"]');
    await freeSlot.click();
    await doctor.getByRole('heading',{name:'添加排班'}).waitFor();
    await doctor.getByText(/牙椅存量 3 张/).waitFor();
    await doctor.getByLabel('排班类型').selectOption('OTHER');
    await doctor.getByLabel('排班名称').fill('演示设备维护');
    await doctor.getByLabel('牙椅',{exact:true}).selectOption({label:'牙椅 01'});
    await doctor.getByRole('button',{name:'保存排班'}).click();
    const surgery = doctor.locator('button.internal-slot[data-id="'+slotId+'"]');
    await surgery.click();
    assert.equal(await doctor.getByLabel('牙椅',{exact:true}).locator('option:checked').textContent(),'牙椅 01');
    await doctor.getByRole('button',{name:'释放时段'}).click();
    await freeSlot.waitFor();

    const details = loadPage('detail');
    await freeSlot.click();
    await doctor.getByLabel('患者手机号').fill(profile.data.profile.mobile);
    await doctor.getByRole('button',{name:'查找患者'}).click();
    await doctor.getByLabel('患者',{exact:true}).selectOption({label:profile.data.profile.name});
    await doctor.getByLabel('手术项目').selectOption({label:'演示口腔手术 · 60 分钟 · ¥300.00'});
    await doctor.getByLabel('牙椅',{exact:true}).selectOption({label:'牙椅 01'});
    await doctor.getByRole('button',{name:'创建手术预约'}).click();
    await doctor.getByText('手术预约已创建。').waitFor();
    const miniApi = require(path.join(root,'patient-miniprogram','shared','api.js'));
    const surgeryRow = (await miniApi.list('/appointments',{scope:'SELF',status:'BOOKED'}))
      .find(row=>row.slotId===slotId && row.appointmentKind==='SURGERY');
    assert.ok(surgeryRow);
    details.onLoad({kind:'appointment',id:surgeryRow.id});
    await details.onShow();
    assert.equal(details.data.item.chairCode,'01');
    assert.equal(details.data.item.serviceNameSnapshot,'演示口腔手术');
    await details.cancel();
    assert.equal(details.data.item.status,'PATIENT_CANCELLED');
    await doctor.reload();
    await doctor.getByLabel('排班日期').fill(booking.data.date);
    await freeSlot.waitFor();

    booking.choose({currentTarget:{dataset:{id:slotId}}});
    await booking.submit();
    assert.match(redirect || '', /kind=appointment&id=/, booking.data.error);
    const originalId = redirect.split('id=')[1];
    await doctor.getByRole('navigation').getByRole('link',{name:'接诊工作台'}).click();
    await doctor.getByRole('heading',{name:'待就诊预约'}).waitFor();
    await openSchedule(doctor);
    await doctor.locator('.schedule-event[data-id="'+originalId+'"]').click();
    await doctor.getByRole('heading',{name:'预约详情'}).waitFor();
    await doctor.locator('#dialog').getByText(profile.data.profile.name,{exact:true}).waitFor();
    await doctor.getByRole('button',{name:'修改预约',exact:true}).click();
    await doctor.getByLabel('服务',{exact:true}).selectOption({label:'演示超声波洁牙 · 30 分钟 · ¥158.00'});
    await doctor.getByLabel(/保留当前时段/).check();
    await doctor.getByLabel('改约原因').fill('演示患者更换预约服务');
    await doctor.getByRole('button',{name:'提交改约'}).click();
    await doctor.getByText('改约已提交。').waitFor();
    details.onLoad({kind:'appointment',id:originalId});
    await details.onShow();
    const id = details.data.item.rescheduledTo.appointmentId;
    assert.notEqual(id,originalId);
    await doctor.locator('.schedule-event[data-id="'+id+'"]').waitFor();
    await doctor.getByRole('navigation').getByRole('link',{name:'接诊工作台'}).click();
    details.onLoad({kind:'appointment',id});
    await details.onShow();
    assert.equal(details.data.item.serviceNameSnapshot,'演示超声波洁牙');
    assert.equal(details.data.registration.status,'PENDING');
    await details.payFee();
    assert.equal(details.data.registration.status,'PAID',details.data.feeError);
    details.showBills();
    assert.equal(moved,'/pages/bills/index');
    const bills = loadPage('bills');
    await bills.onShow();
    const fee = bills.data.rows.find(row=>row.kind==='REGISTRATION');
    assert.equal(fee.status,'PAID');
    await bills.reimburse({currentTarget:{dataset:{id:fee.id}}});
    assert.equal(moved,'/pages/reimbursement/index');
    assert.equal(receipt.amount,'10.00');
    assert.equal(receipt.demo,true);
    await details.confirm();
    assert.equal(details.data.item.confirmationStatus,'CONFIRMED',details.data.error);
    const manager = await browser.newPage();
    manager.on('pageerror', error => errors.push(error.message));
    await manager.goto(base + '/web/staff-login.html');
    await manager.getByLabel('账号', {exact:true}).fill('dental-demo-manager-1');
    await manager.getByLabel('密码', {exact:true}).fill('DentalBooking123!');
    await manager.getByRole('button', {name:'登录工作台'}).click();
    await manager.locator('#side .account-copy').getByText('林雅宁',{exact:true}).waitFor();
    await manager.getByRole('navigation').getByRole('link', {name:'预约管理'}).click();
    await manager.getByLabel('预约日期', {exact:true}).fill(booking.data.date);
    await manager.getByLabel('预约状态',{exact:true}).selectOption('BOOKED');
    await manager.locator('[data-id="' + id + '"]').first().click();
    await manager.getByRole('heading',{name:'预约详情'}).waitFor();
    await manager.keyboard.press('Escape');
    await verifyBookingRules(manager,booking,openSchedule);
    const {day} = require(path.join(root,'patient-miniprogram','shared','display.js'));
    if (booking.data.date!==day()) {
      await details.cancel();
      assert.equal(details.data.item.status,'PATIENT_CANCELLED');
      assert.deepEqual(errors,[]);
      bills.onHide();
      console.log('PASS: project filters, slot rules, surgery, registration payment, reimbursement and future appointment visibility. Same-day workflow requires a slot today.');
      return;
    }
    await manager.getByRole('navigation').getByRole('link',{name:'预约管理'}).click();
    await manager.getByLabel('预约日期',{exact:true}).fill(booking.data.date);
    await manager.getByLabel('预约状态',{exact:true}).selectOption('BOOKED');
    await manager.locator('[data-id="' + id + '"]').first().click();
    await manager.getByRole('button', {name:'登记到诊'}).click();
    await manager.getByLabel('牙椅',{exact:true}).selectOption({label:'牙椅 01'});
    await manager.getByRole('button',{name:'确认签到'}).click();
    await manager.locator('#dialog').getByText('已到诊', {exact:true}).waitFor();

    await doctor.keyboard.press('Escape');
    await doctor.getByRole('button',{name:'刷新预约'}).click();
    await doctor.getByRole('button',{name:'呼叫下一位'}).click();
    await doctor.getByText('已呼叫，请患者进入诊室').waitFor();
    await profile.onShow();
    await callMessages.refresh();
    const pendingCalls = profile.data.unreadCalls;
    assert.ok(pendingCalls>0);
    profile.records({currentTarget:{dataset:{kind:'encounter'}}});
    assert.equal(moved,'/pages/records/index');
    assert.equal(app.recordTab,'encounter');
    profile.receipts();
    assert.equal(moved,'/pages/bills/index');
    assert.equal(app.billSelection.status,'PAID');
    profile.messages();
    assert.equal(moved,'/pages/messages/index');
    profile.onHide();
    callMessages.start();
    const messages = loadPage('messages');
    await messages.onShow();
    const notice = messages.data.rows.find(row=>row.appointmentId===id);
    assert.ok(notice?.active);
    assert.equal(notice.read,false);
    assert.equal(notice.clinicName,'演示甲诊所');
    assert.equal(notice.doctorName,'陈知行');
    assert.ok(reminders.includes('已叫到 '+notice.numberLabel+' 号，请到诊室'));
    await messages.open({currentTarget:{dataset:{id:notice.id}}});
    assert.equal(moved,'/pages/detail/index?kind=appointment&id='+id);
    const opened = await callMessages.load(0);
    assert.equal(opened.unread,pendingCalls-1);
    assert.equal(opened.items.find(row=>row.id===notice.id).read,true);
    messages.onHide();
    callMessages.stop();
    await doctor.reload();
    await doctor.getByText('已呼叫，请患者进入诊室').waitFor();
    await doctor.screenshot({path:path.join(root,'.cache','doctor-queue.png'),animations:'disabled'});
    await doctor.locator('.call-panel').getByRole('button',{name:'开始接诊'}).click();
    await doctor.locator('.call-panel').getByRole('button',{name:'开具病历与方案'}).click();
    assert.equal((await callMessages.load(0)).items.find(row=>row.id===notice.id).active,false);
    const encounterId = new URL(doctor.url()).hash.split('/').at(-1);
    await doctor.getByRole('heading',{name:/病历与治疗方案/,level:1}).waitFor();
    await doctor.getByRole('button',{name:'牙位 36',exact:true}).click();
    await doctor.locator('.surface-choices [data-surface-key="O"]').click();
    await doctor.getByRole('button',{name:'确认牙面'}).click();
    await doctor.getByRole('button',{name:/演示树脂补牙/}).click();
    await doctor.getByLabel('方案名称',{exact:true}).fill('36 号牙修复方案');
    await doctor.getByLabel('诊断结论',{exact:true}).fill('课程示例诊断');
    await doctor.getByLabel('治疗方案说明',{exact:true}).fill('课程示例治疗计划');
    await doctor.getByLabel('临床笔记（仅本人可见）',{exact:true}).fill('仅医生可见的课程笔记');
    await doctor.getByRole('button',{name:'保存草稿'}).click();
    await doctor.locator('[data-plan-state]').filter({hasText:'治疗方案草稿已保存。'}).waitFor();
    await doctor.evaluate(() => window.scrollTo(0,0));
    await doctor.screenshot({path:path.join(root,'.cache','doctor-treatment-plan.png'),animations:'disabled',fullPage:true});
    details.onLoad({kind:'encounter',id:encounterId});
    await details.onShow();
    assert.equal(details.data.item.plan,null);
    await doctor.getByRole('button',{name:'发布方案'}).click();
    await doctor.locator('[data-plan-state]').filter({hasText:'治疗方案已发布。'}).waitFor();
    await details.onShow();
    assert.equal(details.data.item.plan.title,'36 号牙修复方案');
    assert.equal(details.data.item.plan.items[0].teethText,'36');
    assert.deepEqual(details.data.item.plan.teeth[0].faces,['O']);
    assert.equal(details.data.item.plan.clinicianNote,undefined);
    await messages.onShow();
    const paymentNotice = messages.data.rows.find(row=>row.appointmentId===id && row.type==='BILL');
    assert.ok(paymentNotice?.active);
    await messages.open({currentTarget:{dataset:{id:paymentNotice.id}}});
    messages.onHide();
    assert.equal(moved,'/pages/bills/index');
    await bills.onShow();
    const planFee = bills.data.rows.find(row=>row.id===paymentNotice.billId);
    assert.equal(planFee.status,'PENDING');
    await bills.pay({currentTarget:{dataset:{id:planFee.id}}});
    assert.equal(bills.data.rows.find(row=>row.id===planFee.id)?.status,'PAID');
    bills.onHide();
    await doctor.reload();
    await doctor.getByLabel('方案名称',{exact:true}).waitFor();
    assert.equal(await doctor.getByLabel('方案名称',{exact:true}).inputValue(),'36 号牙修复方案');
    await doctor.getByRole('button',{name:'接诊详情'}).click();
    await doctor.getByRole('button',{name:'完成接诊'}).click();
    await doctor.locator('#record-editor select[name="resultType"]').selectOption('CONSULTATION_ONLY');
    await doctor.getByLabel('接诊小结',{exact:true}).fill('本次课程演示已结束。');
    await doctor.getByRole('button',{name:'完成接诊',exact:true}).click();
    await doctor.locator('#dialog').getByText('已完成',{exact:true}).waitFor();
    await doctor.keyboard.press('Escape');
    await doctor.getByRole('navigation').getByRole('link',{name:'治疗方案'}).click();
    await doctor.getByLabel('患者姓名').fill(profile.data.profile.name);
    await doctor.getByRole('button',{name:'查找',exact:true}).click();
    const historyPlan = doctor.locator('main button[data-action="clinical-plan"][data-id="'+encounterId+'"]');
    await historyPlan.waitFor();
    assert.equal(await historyPlan.textContent(),'编辑方案');
    const planPatients = await doctor.locator('main tbody tr td:first-child').allTextContents();
    assert.ok(planPatients.every(name => name.includes(profile.data.profile.name)));
    await historyPlan.click();
    await doctor.getByLabel('方案名称',{exact:true}).waitFor();
    assert.equal(await doctor.getByLabel('方案名称',{exact:true}).inputValue(),'36 号牙修复方案');
    const savedPlanPath = '/api/v1/encounters/'+encounterId+'/plan';
    const planRequest = (page,body) => page.evaluate(async ({path, body, key}) => {
      const headers = {'X-Dental-Web':'1',Accept:'application/json'};
      let options = {headers,cache:'no-store'};
      if (body) {
        headers['Content-Type'] = 'application/json';
        headers['Idempotency-Key'] = key;
        options = {...options,method:'PUT',body:JSON.stringify(body)};
      }
      const response = await fetch(path,options);
      return {status:response.status,data:await response.json()};
    },{path:savedPlanPath,body,key:body && randomUUID()});
    const originalResponse = await planRequest(doctor);
    assert.equal(originalResponse.status,200);
    const oldPlan = originalResponse.data;
    await doctor.getByLabel('方案名称',{exact:true}).fill('36 号牙修复方案（更新）');
    await doctor.getByRole('button',{name:'保存草稿'}).click();
    await doctor.locator('[data-plan-state]').filter({hasText:'修订草稿已保存'}).waitFor();
    await details.onShow();
    assert.equal(details.data.item.plan.title,'36 号牙修复方案');
    await doctor.reload();
    await doctor.getByLabel('方案名称',{exact:true}).waitFor();
    assert.equal(await doctor.getByLabel('方案名称',{exact:true}).inputValue(),'36 号牙修复方案（更新）');
    await doctor.getByRole('button',{name:'发布更新'}).click();
    await doctor.locator('[data-plan-state]').filter({hasText:'治疗方案已发布'}).waitFor();
    await details.onShow();
    assert.equal(details.data.item.plan.title,'36 号牙修复方案（更新）');
    assert.equal(details.data.item.plan.items[0].teethText,'36');
    assert.equal(details.data.item.summary,'本次课程演示已结束。');
    assert.equal(details.data.item.plan.clinicianNote,undefined);
    const revisedResponse = await planRequest(doctor);
    assert.equal(revisedResponse.status,200);
    const revisedPlan = revisedResponse.data;
    assert.equal(revisedPlan.version,oldPlan.version+2);
    const writeDraft = (page, version) => planRequest(page,{
      expectedVersion:version,publish:false,content:revisedPlan.content,clinicianNote:revisedPlan.clinicianNote
    });
    assert.equal((await writeDraft(doctor,oldPlan.version)).status,409);
    assert.ok([403,404].includes((await writeDraft(manager,revisedPlan.version)).status));

    await manager.keyboard.press('Escape');
    await manager.getByRole('navigation').getByRole('link',{name:'治疗方案'}).click();
    await manager.locator('main button[data-action="appointment"][data-id="'+id+'"]').waitFor();
    assert.equal(await manager.getByText('36 号牙修复方案（更新）',{exact:true}).count(),0);
    const managerB = await browser.newPage();
    managerB.on('pageerror', error => errors.push(error.message));
    await managerB.goto(base+'/web/staff-login.html');
    await managerB.getByLabel('账号',{exact:true}).fill('dental-demo-manager-2');
    await managerB.getByLabel('密码',{exact:true}).fill('DentalBooking123!');
    await managerB.getByRole('button',{name:'登录工作台'}).click();
    await managerB.locator('#side .account-copy').getByText('许文清',{exact:true}).waitFor();
    await managerB.getByRole('navigation').getByRole('link',{name:'治疗方案'}).click();
    await managerB.getByRole('heading',{name:'方案清单'}).waitFor();
    assert.equal(await managerB.locator('button[data-action="appointment"][data-id="'+id+'"]').count(),0);

    const scheduledVisit = page => page.locator('.schedule-event[data-id="'+id+'"]');
    const [slotRequest] = await Promise.all([
      doctor.waitForRequest(request => /\/clinics\/[^/]+\/slots$/.test(new URL(request.url()).pathname)),
      openSchedule(doctor)
    ]);
    assert.equal(new URL(slotRequest.url()).searchParams.get('doctorId'),
      booking.data.doctors.find(row => row.displayName === '陈知行').id);
    assert.equal(await doctor.locator('.schedule-column-head').count(),7);
    await doctor.getByLabel('排班日期').fill(booking.data.date);
    await scheduledVisit(doctor).waitFor();
    assert.equal(await doctor.getByLabel('筛选医生').count(),0);
    assert.equal(await doctor.locator('.schedule-event:not([title*="陈知行"])').count(),0);
    await doctor.getByRole('button',{name:'日视图'}).click();
    await doctor.locator('.single-day').waitFor();
    assert.equal(await doctor.locator('.schedule-column-head').count(),1);
    await doctor.getByRole('button',{name:'前一天'}).click();
    await doctor.locator('.schedule-column-head:not([data-date="'+booking.data.date+'"])').waitFor();
    assert.equal(await scheduledVisit(doctor).count(),0);
    await doctor.getByRole('button',{name:'后一天'}).click();
    await scheduledVisit(doctor).click();
    assert.equal(await doctor.locator('.schedule-event:not([title*="陈知行"])').count(),0);
    await doctor.getByRole('heading',{name:'预约详情'}).waitFor();
    await doctor.keyboard.press('Escape');

    await openSchedule(manager);
    await manager.getByLabel('排班日期').fill(booking.data.date);
    await scheduledVisit(manager).waitFor();
    await manager.getByLabel('筛选医生').selectOption({label:'李清禾'});
    await manager.locator('#schedule-doctor option:checked').filter({hasText:'李清禾'}).waitFor({state:'attached'});
    assert.equal(await scheduledVisit(manager).count(),0);
    assert.equal(await manager.locator('.schedule-event:not([title*="李清禾"])').count(),0);
    await manager.getByLabel('筛选医生').selectOption({label:'全部医生'});
    await scheduledVisit(manager).waitFor();
    await manager.setViewportSize({width:1440,height:960});
    await manager.screenshot({path:path.join(root,'.cache','doctor-schedule.png'),animations:'disabled'});
    await openSchedule(managerB);
    await managerB.getByLabel('排班日期').fill(booking.data.date);
    await managerB.locator('.schedule-column-head[data-date="'+booking.data.date+'"]').waitFor();
    assert.equal(await scheduledVisit(managerB).count(),0);
    assert.equal(await managerB.locator('#schedule-doctor option').filter({hasText:'陈知行'}).count(),0);

    await doctor.getByRole('navigation').getByRole('link',{name:'物料申领'}).click();
    await doctor.getByRole('button',{name:'新建领用申请'}).click();
    await doctor.getByLabel('申领用途',{exact:true}).fill('课程联调：补充一次性物料');
    await doctor.getByLabel('一次性检查手套数量',{exact:true}).fill('4');
    await doctor.getByRole('button',{name:'保存草稿'}).click();
    const draftRow = doctor.locator('tbody tr').filter({hasText:'草稿'}).first();
    const draftButton = draftRow.getByRole('button',{name:'查看单据'});
    const materialId = await draftButton.getAttribute('data-id');
    await draftButton.click();
    await doctor.getByRole('button',{name:'编辑申请'}).click();
    assert.equal(await doctor.getByLabel('一次性检查手套数量',{exact:true}).inputValue(),'4');
    await doctor.getByLabel('一次性吸唾管数量',{exact:true}).fill('6');
    await doctor.getByRole('button',{name:'提交审批'}).click();
    const material = page => page.locator('button[data-action="material-detail"][data-id="'+materialId+'"]');
    await material(doctor).waitFor();

    await managerB.getByRole('navigation').getByRole('link',{name:'物料审批'}).click();
    await managerB.locator('tbody tr').getByText('演示乙诊所',{exact:true}).first().waitFor();
    assert.equal(await material(managerB).count(),0);
    await manager.getByRole('navigation').getByRole('link',{name:'物料审批'}).click();
    await material(manager).click();
    await manager.getByLabel('审批意见',{exact:true}).fill('课程联调审批通过');
    await manager.getByRole('button',{name:'批准申请'}).click();
    await manager.locator('#dialog').getByText('已批准',{exact:true}).waitFor();
    await doctor.reload();
    await doctor.locator('tbody tr').filter({has:material(doctor)}).getByText('已批准',{exact:true}).waitFor();
    await profile.logout();
    profile.setData({mode:'password'});
    await profile.password({detail:{value:{username:'dental-history-demo',password:'DentalBooking123!'}}});
    const records = loadPage('records');
    await records.onShow();
    await records.choose({currentTarget:{dataset:{kind:'encounter'}}});
    assert.ok(records.data.rows.length, records.data.error);
    await records.choose({currentTarget:{dataset:{kind:'invoice'}}});
    assert.ok(records.data.rows.length, records.data.error);
    for (const row of records.data.rows) {
      details.onLoad({kind:'invoice',id:row.id});
      await details.onShow();
      if (details.data.item?.receipts.length) break;
    }
    assert.ok(details.data.item?.receipts.some(row=>row.time && row.price && row.method),details.data.error);
    assert.deepEqual(errors, []);
    console.log('PASS: profile shortcuts, receipt details, patient call reminders, clinic isolation and shared workflows.');
  } finally { callMessages.stop(); await browser.close(); }
})().catch(error => {console.error(error);process.exitCode=1;});
