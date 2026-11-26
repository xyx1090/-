const assert = require('node:assert/strict');
const {readFile,mkdir} = require('node:fs/promises');
const path = require('node:path');
const http = require('node:http');
const {once} = require('node:events');

const runtime = path.join(process.env.USERPROFILE,'.cache','codex-runtimes','codex-primary-runtime','dependencies','node','node_modules','playwright');
const {chromium} = require(process.env.DENTAL_PLAYWRIGHT || runtime);
const edge = path.join(process.env['ProgramFiles(x86)'] || process.env.ProgramFiles,'Microsoft','Edge','Application','msedge.exe');
const root = path.resolve(__dirname,'../../backend/src/main/resources/static');
const types = {'.html':'text/html;charset=utf-8','.css':'text/css;charset=utf-8','.js':'text/javascript;charset=utf-8','.svg':'image/svg+xml','.jpg':'image/jpeg'};

async function main(){
  const server=http.createServer(async (request,response)=>{
    const pathname=new URL(request.url,'http://localhost').pathname;
    if (pathname!=='/'&&!/^\/web\/[\w.-]+\.(?:js|css|svg|html|jpg)$/.test(pathname)){response.writeHead(404).end();return;}
    const source=path.join(root,pathname==='/'?'index.html':pathname.slice(1));
    try {const body=await readFile(source);response.writeHead(200,{'Content-Type':types[path.extname(source)]}).end(body);}
    catch {response.writeHead(404).end();}
  }).listen(0,'127.0.0.1');
  await once(server,'listening');
  let browser;
  try {
    browser=await chromium.launch({executablePath:process.env.DENTAL_BROWSER || edge,headless:true});
    const page=await browser.newPage({viewport:{width:1440,height:900},acceptDownloads:true});
    page.setDefaultTimeout(6500);
    const errors=[];
    page.on('pageerror',error=>errors.push(error.message));
    const open=async label=>{await page.locator('nav').getByRole('link',{name:label,exact:true}).click();};
    const click=async label=>{await page.getByRole('button',{name:label,exact:true}).click();};
    const dialog=page.getByRole('dialog'), care=page.locator('.care-workspace'), surface=page.locator('.surface-dialog');
    async function login(role,stayOnHome=false){
      if(!await dialog.isVisible()) await click('登录');
      await dialog.locator('.demo-account').filter({has:page.getByText(role,{exact:true})}).click();
      await click('登录工作台');
      if(role==='患者'&&!stayOnHome) await page.getByRole('link',{name:'我的预约',exact:true}).click();
    }
    const base='http://127.0.0.1:'+server.address().port;
    await page.goto(base+'/?demo=1#invoices');
    await page.locator('.clinic-hero h1').waitFor();
    assert.equal(await page.locator('.sidebar nav').count(),0);
    const output=path.resolve('.cache/web-preview');
    await mkdir(output,{recursive:true});
    await page.locator('.clinic-hero img').evaluate(image=>image.decode());
    await page.screenshot({path:path.join(output,'clinic-home.png'),fullPage:true,animations:'disabled'});
    await page.locator('.clinic-index-item').filter({hasText:'诊所简介'}).click();
    await page.getByRole('heading',{name:'诊所简介',exact:true}).waitFor();
    await page.getByText('累计服务客户',{exact:true}).waitFor();
    await page.locator('.clinic-facts').getByText('18 位',{exact:true}).waitFor();
    await page.screenshot({path:path.join(output,'clinic-about.png'),fullPage:true,animations:'disabled'});
    for(const title of ['诊疗项目','医师简介','门店信息','就诊指南']){
      await page.getByRole('navigation',{name:'诊所导航'}).getByRole('link',{name:title,exact:true}).click();
      await page.getByRole('heading',{name:title,exact:true}).waitFor();
    }
    await page.getByRole('link',{name:'返回首页',exact:true}).click();
    await page.locator('.clinic-hero h1').waitFor();
    const booking = page.locator('.clinic-hero').getByRole('button',{name:'预约就诊'});
    await booking.click();
    await dialog.getByRole('heading',{name:'登录 Dental Cloud'}).waitFor();
    await page.screenshot({path:path.join(output,'portal-login.png'),fullPage:true});
    await page.getByLabel('账号',{exact:true}).fill('admin');
    await page.getByLabel('密码',{exact:true}).fill('wrong');
    await click('登录工作台');
    await page.getByRole('alert').filter({hasText:'账号或密码不正确'}).waitFor();

    await login('管理员');
    await page.getByRole('heading',{name:'运营总览',exact:true}).waitFor();
    await page.goto(base+'/#login');
    await dialog.locator('.demo-account').filter({has:page.getByText('医生',{exact:true})}).click();
    await dialog.getByRole('heading',{name:'登录 Dental Cloud'}).waitFor();
    assert.equal(await dialog.getByLabel('账号',{exact:true}).inputValue(),'doctor');
    await click('登录工作台');
    await page.getByRole('heading',{name:'接诊工作台',exact:true}).waitFor();
    assert.equal(await page.locator('nav').getByRole('link',{name:'资源审批',exact:true}).count(),0);
    await page.reload();
    await page.getByRole('heading',{name:'接诊工作台',exact:true}).waitFor();
    await click('切换账号');
    await login('管理员');
    await page.getByRole('heading',{name:'运营总览',exact:true}).waitFor();
    await click('切换账号');
    await login('医生');
    await page.getByRole('heading',{name:'接诊工作台',exact:true}).waitFor();
    await click('退出登录');

    await login('患者',true);
    await page.locator('.clinic-hero h1').waitFor();
    assert.equal(await dialog.isVisible(),false);
    await booking.click();
    assert.equal(new URL(page.url()).hash,'#appointments');
    await dialog.getByLabel('门店').selectOption('west');
    await dialog.getByLabel('诊疗项目').selectOption('ortho');
    await dialog.getByLabel('医生').selectOption('doctor');
    await dialog.getByRole('radio',{name:/10:30.*余 1 号/}).check();
    await dialog.getByRole('button',{name:'确认预约'}).click();
    await open('我的预约');
    const patientBooking=page.getByRole('row').filter({hasText:'正畸咨询'});
    await patientBooking.getByRole('button',{name:'签到',exact:true}).click();
    await patientBooking.getByText('候诊中',{exact:true}).waitFor();
    assert.equal(await page.getByRole('row').filter({hasText:'王予安'}).count(),0);
    await click('退出登录');

    await login('医生');
    await page.getByRole('heading',{name:'接诊工作台',exact:true}).waitFor();
    await open('诊疗日历');
    const calendar=page.locator('.agenda-grid');
    await calendar.waitFor();
    assert.equal(await calendar.locator('thead th').count(),8);
    await page.screenshot({path:path.join(output,'portal-agenda.png'),fullPage:true});
    await click('日视图');
    assert.equal(await calendar.locator('thead th').count(),2);
    await page.getByLabel('门店',{exact:true}).selectOption('west');
    await calendar.getByText('周慕晴',{exact:true}).waitFor();
    assert.equal(await calendar.getByText('张佳禾',{exact:true}).count(),0);
    await calendar.getByRole('button',{name:/周慕晴/}).click();
    await dialog.getByRole('heading',{name:'预约详情'}).waitFor();
    await dialog.getByRole('button',{name:'关闭'}).click();
    await open('接诊工作台');
    await click('呼叫下一位');
    await page.locator('.call-panel').getByText('李以宁',{exact:true}).waitFor();
    assert.equal(await page.getByRole('button',{name:'呼叫下一位'}).isDisabled(),true);
    await page.locator('.call-panel').getByRole('button',{name:'开始接诊'}).click();
    await page.locator('.call-panel').getByRole('button',{name:'开具病历与方案'}).click();
    await care.locator('[data-care-medical] summary').click();
    await care.locator('[data-care-narrative] summary').click();
    await care.getByLabel('诊断结论').fill('浏览器演示诊断');
    await care.getByLabel('病历记录').fill('已核对预约并完成示例接诊。');
    await care.getByLabel('治疗方案').fill('演示方案：安排复诊说明。');
    await care.getByLabel('主诉',{exact:true}).fill('教学样例：希望查看前一次检查结果。');
    await care.getByLabel('口内外检查').fill('教学样例：记录指定牙位。');
    await care.getByLabel('过敏史状态').selectOption('reported');
    await care.getByLabel('方案名称').fill('口腔复评示例计划');
    await care.getByLabel('治疗目标').fill('分两次完成教学记录。');
    await care.getByLabel('风险、备选方案与知情说明').fill('教学演示；实际安排需由接诊医生核对。');
    await care.getByRole('button',{name:'乳牙',exact:true}).click();
    await care.getByRole('button',{name:'牙位 55',exact:true}).click();
    await surface.getByText(/右上第二乳磨牙/).waitFor();
    await surface.locator('[data-tooth-state]').selectOption('observe');
    await surface.getByRole('button',{name:'确认牙面'}).click();
    await care.getByRole('button',{name:'恒牙',exact:true}).click();
    await care.getByRole('button',{name:'树脂充填',exact:true}).click();
    await care.getByText('已选「树脂充填」，点击牙位应用',{exact:true}).waitFor();
    await care.getByRole('button',{name:'牙位 36',exact:true}).click();
    await surface.getByRole('heading',{name:'选择牙面'}).waitFor();
    await surface.getByText(/树脂充填 · 牙齿 36 · 左下恒第一磨牙/).waitFor();
    await surface.getByRole('button',{name:'咬合视图：咬合面',exact:true}).click();
    await surface.getByRole('button',{name:'M 近中面',exact:true}).click();
    assert.equal(await surface.locator('[data-surface-key="O"][aria-pressed="true"]').count(),3);
    await surface.getByRole('status').filter({hasText:'已选 2 个牙面'}).waitFor();
    await surface.getByLabel('牙位备注').fill('示例牙位备注');
    await page.screenshot({path:path.join(output,'portal-tooth-surface.png')});
    await surface.getByRole('button',{name:'确认牙面'}).click();
    await care.getByRole('button',{name:'全口',exact:true}).click();
    await care.getByRole('button',{name:'口腔清洁',exact:true}).click();
    await care.getByRole('button',{name:'上移项目 2',exact:true}).click();
    assert.equal(await care.locator('[data-item="0"]').getByLabel('项目名称').inputValue(),'口腔清洁');
    await care.getByRole('button',{name:'删除项目 1',exact:true}).click();
    await care.getByRole('button',{name:'修复',exact:true}).click();
    await care.getByLabel('计划笔记（仅医生可见）').fill('初始计划笔记，不对外显示。');
    const careItem=care.locator('[data-item="0"]');
    assert.equal(await careItem.getByLabel('牙位（留空表示不限定）').inputValue(),'36');
    await careItem.locator('[data-item-faces]').filter({hasText:'36 号牙：近中面、咬合面 / 切缘'}).waitFor();
    await careItem.getByLabel('费用（元）',{exact:true}).first().fill('142.50');
    await careItem.getByRole('button',{name:'＋ 添加分次'}).click();
    const secondStage=careItem.locator('[data-session="1"]');
    await secondStage.getByLabel('分次名称').fill('复评阶段');
    await secondStage.getByLabel('时长（分钟）').fill('25');
    await secondStage.getByLabel('费用（元）',{exact:true}).fill('80.00');
    await care.locator('[data-plan-total]').filter({hasText:/222\.50/}).waitFor();
    const nextDay=await page.evaluate(()=>{
      const day=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
      return new Date(Date.parse(day+'T12:00:00Z')+86400000).toISOString().slice(0,10);
    });
    await care.getByLabel('建议复诊日期（选填）').fill(nextDay);
    await care.getByRole('button',{name:'保存草稿'}).click();
    await click('退出登录');
    await login('患者');
    await open('我的治疗方案');
    assert.equal(await page.getByText('浏览器演示诊断',{exact:true}).count(),0);
    await click('退出登录');
    await login('医生');
    await page.locator('.call-panel').getByRole('button',{name:'开具病历与方案'}).click();
    await care.locator('[data-care-medical] summary').click();
    await care.locator('[data-care-narrative] summary').click();
    await care.locator('.care-item-edit summary').click();
    assert.equal(await care.getByLabel('治疗方案').inputValue(),'演示方案：安排复诊说明。');
    await care.getByRole('button',{name:'牙位 36 拟处理',exact:true}).click();
    assert.equal(await surface.getByLabel('牙位备注').inputValue(),'示例牙位备注');
    assert.equal(await surface.locator('[data-surface-key="M"][aria-pressed="true"]').count(),3);
    await surface.getByRole('button',{name:'清除选择'}).click();
    await surface.getByRole('status').filter({hasText:'未指定牙面'}).waitFor();
    await surface.getByRole('button',{name:'取消',exact:true}).click();
    await care.getByRole('button',{name:'牙位 36 拟处理',exact:true}).click();
    await surface.getByRole('status').filter({hasText:'已选 2 个牙面'}).waitFor();
    await surface.getByRole('button',{name:'取消',exact:true}).click();
    assert.equal(await care.getByLabel('主诉',{exact:true}).inputValue(),'教学样例：希望查看前一次检查结果。');
    assert.equal(await care.locator('[data-session="1"]').getByLabel('费用（元）',{exact:true}).inputValue(),'80.00');
    await care.locator('.care-item-edit summary').click();
    await care.getByRole('button',{name:'恒牙',exact:true}).click();
    await care.locator('[data-care-medical] summary').click();
    await care.locator('[data-care-narrative] summary').click();
    await page.evaluate(()=>{document.activeElement?.blur();window.scrollTo(0,0);});
    await page.screenshot({path:path.join(output,'portal-odontogram.png')});
    await care.getByRole('button',{name:'发布方案并完成接诊'}).click();
    await care.getByRole('alert').filter({hasText:/补充已报告的过敏原/}).waitFor();
    await care.getByLabel('过敏原与反应').fill('教学样例：过敏原待核实。');
    await care.getByRole('button',{name:'发布方案并完成接诊'}).click();
    await care.getByRole('heading',{name:'计划治疗项目'}).waitFor();
    await care.getByRole('button',{name:'返回上页'}).click();
    assert.equal(await page.getByRole('button',{name:'呼叫下一位'}).isEnabled(),true);
    await page.screenshot({path:path.join(output,'portal-doctor.png'),fullPage:true});
    await open('患者诊疗档案');
    await page.getByLabel('搜索患者').fill('李以宁');
    await click('查询');
    await click('打开档案');
    await dialog.getByText('发布治疗方案',{exact:true}).first().waitFor();
    await dialog.getByText('示例牙位备注',{exact:true}).waitFor();
    await dialog.getByRole('button',{name:'关闭'}).click();
    await open('病历与方案');
    await page.locator('.portal-record-grid section').filter({hasText:'口腔复评示例计划'}).getByRole('button',{name:'查看方案'}).click();
    await care.getByRole('button',{name:'登记完成',exact:true}).click();
    await dialog.getByLabel('完成备注（患者可见，选填）').fill('教学样例：首阶段已登记完成。');
    await dialog.getByRole('button',{name:'确认完成'}).click();
    await care.getByText('1 / 2 次完成',{exact:true}).waitFor();
    await care.getByRole('button',{name:'记笔记',exact:true}).click();
    await dialog.getByLabel('笔记内容（仅医生可见）').fill('测试医生内部笔记。');
    await dialog.getByRole('button',{name:'保存笔记'}).click();
    await care.getByRole('button',{name:'治疗',exact:true}).click();
    await care.getByText('测试医生内部笔记。',{exact:true}).waitFor();
    assert.equal(await care.getByText('初始计划笔记，不对外显示。',{exact:true}).isVisible(),false);
    await care.getByRole('button',{name:'查看费用明细',exact:true}).click();
    await dialog.getByText('复评阶段',{exact:true}).waitFor();
    await dialog.getByRole('button',{name:'关闭'}).click();
    await open('复诊随访');
    await click('记录联系');
    await dialog.getByLabel('联系结果或备注').fill('课堂演示：已确认收到复诊提醒');
    await dialog.getByRole('button',{name:'保存联系记录'}).click();
    await page.getByText(/最近联系：课堂演示/).waitFor();
    await open('器械与手术室');
    await page.locator('.portal-resource-grid section').filter({hasText:'数字口内扫描仪'}).getByRole('button',{name:'申请预约'}).click();
    await dialog.getByLabel('申请用途').fill('试验器械时段');
    await dialog.getByRole('button',{name:'提交预约申请'}).click();
    await page.getByText('试验器械时段',{exact:true}).waitFor();
    await page.locator('.portal-resource-grid section').filter({hasText:'数字口内扫描仪'}).getByRole('button',{name:'申请预约'}).click();
    await dialog.getByLabel('申请用途').fill('冲突申请');
    await dialog.getByRole('button',{name:'提交预约申请'}).click();
    await dialog.getByRole('alert').filter({hasText:'已有申请或预约'}).waitFor();
    await dialog.getByRole('button',{name:'关闭'}).click();
    await click('退出登录');

    await login('患者');
    await open('我的治疗方案');
    await page.getByText('浏览器演示诊断',{exact:true}).waitFor();
    await page.locator('.portal-record-grid section').filter({hasText:'浏览器演示诊断'}).getByRole('button',{name:'查看方案'}).click();
    await care.getByText('示例牙位备注',{exact:true}).waitFor();
    await care.getByRole('button',{name:'牙位 36 拟处理',exact:true}).click();
    await surface.getByRole('heading',{name:'查看牙面'}).waitFor();
    await surface.getByRole('status').filter({hasText:'已选 2 个牙面'}).waitFor();
    assert.equal(await surface.getByRole('button',{name:'确认牙面'}).count(),0);
    await surface.getByRole('button',{name:'关闭',exact:true}).click();
    await care.getByText('教学样例：首阶段已登记完成。',{exact:true}).waitFor();
    await care.getByText('1 / 2 次完成',{exact:true}).waitFor();
    await care.getByText('55 号牙',{exact:true}).waitFor();
    assert.equal(await care.getByText('测试医生内部笔记。',{exact:true}).count(),0);
    await page.screenshot({path:path.join(output,'portal-care-plan.png'),fullPage:true});
    await care.getByRole('button',{name:'预约复诊'}).click();
    assert.equal(await dialog.getByLabel('诊疗项目').inputValue(),'follow');
    await dialog.getByLabel('医生').selectOption('doctor');
    assert.equal(await dialog.getByLabel('日期',{exact:true}).inputValue(),nextDay);
    await dialog.getByRole('radio',{name:/09:00.*余 1 号/}).check();
    await dialog.getByRole('button',{name:'确认预约'}).click();
    await open('我的就诊记录');
    await page.locator('.clinical-timeline').getByText('发布治疗方案',{exact:true}).first().waitFor();
    await page.locator('.clinical-timeline').getByText('建议复诊',{exact:true}).waitFor();
    await page.locator('.clinical-timeline').getByText('完成一次治疗',{exact:true}).first().waitFor();
    await open('费用与发票');
    const charge=page.getByRole('row').filter({hasText:'222.50'});
    await charge.getByRole('button',{name:'模拟支付'}).click();
    await dialog.getByRole('button',{name:'确认模拟支付'}).click();
    await charge.getByText('已支付',{exact:true}).waitFor();
    assert.equal(await charge.getByRole('button',{name:'模拟支付'}).count(),0);
    await charge.getByRole('button',{name:'申请发票'}).click();
    await dialog.getByLabel('发票类型').selectOption('company');
    await dialog.getByLabel('发票抬头').fill('演示单位');
    await dialog.getByLabel('单位税号').fill('DEMO-1234');
    await dialog.getByRole('button',{name:'提交发票申请'}).click();
    await charge.getByText('待审批',{exact:true}).waitFor();
    await click('退出登录');

    await login('管理员');
    await page.getByRole('heading',{name:'运营总览'}).waitFor();
    await page.screenshot({path:path.join(output,'portal-admin.png'),fullPage:true});
    await open('资源审批');
    const request=page.getByRole('row').filter({hasText:'试验器械时段'});
    await request.getByRole('button',{name:'审批'}).click();
    await dialog.getByRole('button',{name:'批准预约'}).click();
    await request.getByText('已通过',{exact:true}).waitFor();
    await open('发票审核');
    await page.getByRole('row').filter({hasText:'222.50'}).getByRole('button',{name:'审核'}).click();
    await dialog.getByText('演示单位',{exact:true}).waitFor();
    await dialog.getByRole('button',{name:'开具演示发票'}).click();
    await click('退出登录');

    await login('患者');
    await open('费用与发票');
    await page.reload();
    await charge.getByText('已开具',{exact:true}).waitFor();
    const downloaded=page.waitForEvent('download');
    await charge.getByRole('button',{name:'下载凭证'}).click();
    assert.match((await downloaded).suggestedFilename(),/^DEMO-.*\.txt$/);
    assert.equal(await page.locator('nav').getByText('耗材库存台账',{exact:true}).count(),0);
    await click('退出登录');

    await login('医生');
    await open('我的耗材申领');
    await click('新建领用申请');
    await dialog.getByLabel('收货门店').selectOption('west');
    await dialog.getByLabel('一次性检查手套数量').fill('5');
    await dialog.getByLabel('口腔隔离膜数量').fill('2');
    await dialog.getByLabel('申请原因').fill('增加当周诊疗备货');
    await dialog.getByRole('button',{name:'保存草稿'}).click();
    const supplyOrder=page.getByRole('row').filter({hasText:'SUP-0002'});
    await supplyOrder.getByText('草稿',{exact:true}).waitFor();
    await supplyOrder.getByRole('button',{name:'查看单据'}).click();
    await dialog.getByRole('button',{name:'编辑并提交'}).click();
    await dialog.getByRole('button',{name:'提交审批'}).click();
    await supplyOrder.getByText('待审批',{exact:true}).waitFor();
    await click('退出登录');

    await login('管理员');
    await open('耗材申请与调拨');
    await supplyOrder.getByRole('button',{name:'审核'}).click();
    await dialog.getByLabel('一次性检查手套数量').fill('4');
    await dialog.getByRole('button',{name:'批准并预留库存'}).click();
    await supplyOrder.getByText('待发货',{exact:true}).waitFor();
    const supplySnapshot=()=>page.evaluate(()=>JSON.parse(localStorage.getItem('dental.portal.demo.v1')).supply);
    assert.equal((await supplySnapshot()).ledger.filter(row=>row.reference==='SUP-0002').length,0);
    await open('耗材库存台账');
    const warehouseGloves=page.getByRole('row').filter({hasText:'连锁中心仓'}).filter({hasText:'DC-001'});
    await warehouseGloves.getByText('92 / 4 盒',{exact:true}).waitFor();
    await open('耗材申请与调拨');
    await supplyOrder.getByRole('button',{name:'发货'}).click();
    await dialog.getByRole('button',{name:'确认发货出库'}).click();
    await supplyOrder.getByText('待收货',{exact:true}).waitFor();
    assert.deepEqual((await supplySnapshot()).ledger.filter(row=>row.reference==='SUP-0002').map(row=>[row.location,row.delta]),[['warehouse',-4],['warehouse',-2]]);
    await click('退出登录');

    await login('医生');
    await open('我的耗材申领');
    await supplyOrder.getByRole('button',{name:'确认收货'}).click();
    await dialog.getByLabel('一次性检查手套数量').fill('3');
    await dialog.getByRole('button',{name:'确认实收入库'}).click();
    await dialog.getByRole('alert').filter({hasText:'差异原因'}).waitFor();
    await dialog.getByLabel('收货说明（实收与发货不一致时必填）').fill('实际少收到一盒');
    await dialog.getByRole('button',{name:'确认实收入库'}).click();
    await supplyOrder.getByText('差异收货',{exact:true}).waitFor();
    await supplyOrder.getByRole('button',{name:'查看单据'}).click();
    await dialog.getByText('实际少收到一盒',{exact:true}).waitFor();
    await page.screenshot({path:path.join(output,'supply-order.png'),fullPage:true});
    await dialog.getByRole('button',{name:'关闭'}).click();
    await open('耗材库存台账');
    await page.getByLabel('地点',{exact:true}).selectOption('west');
    await page.getByLabel('搜索',{exact:true}).fill('DC-001');
    await click('筛选');
    const clinicGloves=page.getByRole('row').filter({hasText:'城西口腔中心'}).filter({hasText:'DC-001'});
    assert.equal(await page.locator('main tbody tr').count(),1);
    await clinicGloves.getByRole('button',{name:'库存卡'}).click();
    await dialog.getByText('13 盒',{exact:true}).waitFor();
    await dialog.getByRole('button',{name:'关闭'}).click();
    assert.deepEqual((await supplySnapshot()).ledger.filter(row=>row.reference==='SUP-0002'&&row.location==='west').map(row=>row.delta),[3,2]);
    const csvDownload=page.waitForEvent('download');
    await click('导出库存');
    assert.match((await csvDownload).suggestedFilename(),/耗材库存.*\.csv$/);
    await click('退出登录');

    await login('管理员');
    await open('耗材库存台账');
    await page.screenshot({path:path.join(output,'supply-stock.png'),fullPage:true});
    await click('登记库存变动');
    await dialog.getByLabel('操作类型').selectOption('issue');
    await dialog.getByLabel('数量（盘点时填实点总数）').fill('999');
    await dialog.getByLabel('原因或业务凭据').fill('测试库存不足');
    await dialog.getByRole('button',{name:'确认登记'}).click();
    await dialog.getByRole('alert').filter({hasText:'变动后库存'}).waitFor();
    await dialog.getByLabel('操作类型').selectOption('count');
    await dialog.getByLabel('数量（盘点时填实点总数）').fill('90');
    await dialog.getByLabel('原因或业务凭据').fill('实际盘点九十盒');
    await dialog.getByRole('button',{name:'确认登记'}).click();
    assert.equal((await supplySnapshot()).ledger.at(-1).after,90);
    await page.setViewportSize({width:390,height:844});
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'Unexpected horizontal mobile overflow');

    await click('退出登录');
    let webMe=null;
    const registrations=[];
    const clinic={id:'clinic-a',enabled:true,name:'联调示例门店',address:'联调示例地址',businessHoursText:'09:00–17:00'};
    const slotDay=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',dateStyle:'short'}).format(new Date(Date.now()+86400000));
    const slots=[
      {id:'slot-a',available:true,startAt:slotDay+'T10:00:00+08:00',endAt:slotDay+'T10:30:00+08:00',doctorId:'doctor-a'},
      {id:'slot-b',available:true,startAt:slotDay+'T10:30:00+08:00',endAt:slotDay+'T11:00:00+08:00',doctorId:'doctor-a'},
      {id:'slot-c',available:true,startAt:slotDay+'T11:00:00+08:00',endAt:slotDay+'T11:30:00+08:00',doctorId:'doctor-a'}
    ];
    let submittedWebBooking, submittedReschedule, webAppointment, doctorAppointmentsQuery;
    await page.route('**/api/v1/**',async route=>{
      const request=route.request(), endpoint=new URL(request.url()).pathname.slice('/api/v1'.length);
      if(request.headers()['x-dental-web']!=='1') {await route.fulfill({status:403,json:{message:'Missing web header'}});return;}
      const lists={
        '/clinics':{items:[clinic],total:1},
        '/clinics/clinic-a/doctors':[{id:'doctor-a',displayName:'联调医师',title:'口腔全科'},{id:'doctor-b',displayName:'未排班医师'}],
        '/clinics/clinic-a/services':{items:[{id:'service-a',name:'检查',referencePrice:100}]},
        '/appointments':{items:webAppointment?[webAppointment]:[],total:webAppointment?1:0},
        '/appointments/web-appointment':webAppointment,
        '/appointments/web-appointment/patient-summary':{name:'联调患者',mobile:'19900000001'},
        '/me/patient':{name:'联调患者',mobile:'19900000001'}
      };
      if(endpoint==='/auth/web/register'){
        registrations.push(request.postDataJSON());
        webMe={userId:'web-a',patientId:'patient-a',doctorId:null,grants:[]};
      }
      if(endpoint==='/auth/web/session'&&request.method()==='DELETE'){
        webMe=null;
        await route.fulfill({status:204});
        return;
      }
      if(endpoint==='/auth/web/login'){
        const doctor=request.postDataJSON().username==='web-doctor';
        webMe={userId:'web-staff',patientId:null,doctorId:doctor?'doctor-a':null,
          grants:[{role:doctor?'DOCTOR':'CHAIN_ADMIN',clinicId:doctor?clinic.id:null,revokedAt:null}]};
      }
      if(endpoint==='/clinics/clinic-a/slots'){
        const query=new URL(request.url()).searchParams;
        const available=slots.filter(slot=>slot.available&&slot.doctorId===query.get('doctorId')&&Date.parse(slot.startAt)>=Date.parse(query.get('from'))&&Date.parse(slot.startAt)<Date.parse(query.get('to')));
        await route.fulfill({status:200,json:{items:available.slice(0,Number(query.get('size'))),total:available.length}});
        return;
      }
      if(endpoint==='/appointments'&&request.method()==='POST'){
        submittedWebBooking=request.postDataJSON();
        if(submittedWebBooking.slotId==='slot-a'){
          slots[0].available=false;
          await route.fulfill({status:409,json:{code:'SLOT_UNAVAILABLE',message:'该时段已被预约，请重新选择。'}});
          return;
        }
        const booked=slots.find(slot=>slot.id===submittedWebBooking.slotId);
        booked.available=false;
        webAppointment={id:'web-appointment',clinicId:clinic.id,clinicName:clinic.name,doctorId:booked.doctorId,doctorName:'联调医师',
          serviceId:submittedWebBooking.serviceId,serviceNameSnapshot:'检查',patientId:'patient-a',startAt:booked.startAt,status:'BOOKED',version:1};
      }
      if(endpoint==='/appointments'&&request.method()==='GET'&&webMe?.doctorId){
        doctorAppointmentsQuery=new URL(request.url()).searchParams;
        const visible=webAppointment?.doctorId===webMe.doctorId&&doctorAppointmentsQuery.get('scope')==='STAFF';
        await route.fulfill({status:200,json:{items:visible?[webAppointment]:[],total:visible?1:0}});
        return;
      }
      if(endpoint==='/appointments/web-appointment/reschedule'&&request.method()==='POST') submittedReschedule=request.postDataJSON();
      await route.fulfill({status:200,json:endpoint.startsWith('/auth/web/')?{me:webMe}:lists[endpoint]||{items:[],total:0}});
    });
    const patientPassword='browser-integration-1!';
    async function registerPatient(profile){
      await dialog.getByRole('heading',{name:'注册患者账号'}).waitFor();
      assert.equal(await dialog.getByLabel('手机验证码').count(),0);
      await dialog.getByLabel('姓名').fill(profile.name);
      await dialog.getByLabel('账号').fill(profile.username);
      await dialog.getByLabel('手机号').fill(profile.mobile);
      await dialog.getByLabel('密码',{exact:true}).fill(patientPassword);
      await dialog.getByRole('button',{name:'创建患者账号'}).click();
      await page.locator('.clinic-account').getByRole('link',{name:'我的预约'}).waitFor();
      assert.deepEqual(registrations.at(-1),{...profile,password:patientPassword});
    }
    await page.goto(base+'/?demo=1#register');
    await registerPatient({name:'演示患者',username:'demo-new-patient',mobile:'19900000009'});
    assert.equal(new URL(page.url()).searchParams.has('demo'),false);
    assert.equal(await page.evaluate(()=>localStorage.getItem('dental.portal.account.v1:demo-patient:demo-new-patient')),null);
    await click('退出登录');
    await page.locator('.clinic-account').getByRole('button',{name:'注册',exact:true}).waitFor();
    await page.goto(base+'/#clinic-locations');
    await page.getByRole('heading',{name:clinic.name}).waitFor();
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'Unexpected horizontal homepage overflow');
    await page.screenshot({path:path.join(output,'clinic-locations-mobile.png'),fullPage:true,animations:'disabled'});
    await page.getByRole('link',{name:'返回首页',exact:true}).click();
    await page.locator('.clinic-hero h1').waitFor();
    await page.screenshot({path:path.join(output,'clinic-home-mobile.png'),fullPage:true,animations:'disabled'});
    await page.locator('.clinic-account').getByRole('button',{name:'注册',exact:true}).click();
    await registerPatient({name:'联调患者',username:'web-patient',mobile:'19900000001'});
    assert.equal(await page.locator('.demo-account').count(),0);
    await page.locator('.clinic-hero').getByRole('button',{name:'预约就诊'}).click();
    await dialog.getByRole('heading',{name:'新建预约'}).waitFor();
    const serviceChoice=dialog.getByRole('combobox',{name:/^服务/});
    const doctorChoice=dialog.getByRole('combobox',{name:/^医生/});
    assert.ok(await serviceChoice.isDisabled());
    assert.ok(await doctorChoice.isDisabled());
    await dialog.getByRole('combobox',{name:/^门店/}).selectOption('clinic-a');
    await serviceChoice.selectOption('service-a');
    assert.equal(await dialog.getByRole('group',{name:'可预约时段'}).isVisible(),false);
    await doctorChoice.selectOption('doctor-b');
    await dialog.getByText('近 30 天暂无可约时段，可选择其他日期查询。').waitFor();
    assert.ok(await dialog.getByRole('button',{name:'提交预约'}).isDisabled());
    await doctorChoice.selectOption('doctor-a');
    await dialog.getByRole('radio',{name:/10:00–10:30.*余 1 号/}).check();
    assert.equal(await dialog.getByLabel('日期',{exact:true}).inputValue(),slotDay);
    await dialog.getByRole('button',{name:'提交预约'}).click();
    await page.getByRole('status').filter({hasText:'该时段已被预约'}).waitFor();
    assert.ok(await dialog.getByRole('button',{name:'提交预约'}).isDisabled());
    assert.equal(await dialog.getByRole('radio',{name:/10:00–10:30/}).count(),0);
    await dialog.getByRole('radio',{name:/10:30–11:00.*余 1 号/}).check();
    await dialog.getByRole('button',{name:'提交预约'}).click();
    await page.getByRole('status').filter({hasText:'预约已提交'}).waitFor();
    assert.deepEqual(submittedWebBooking,{serviceId:'service-a',slotId:'slot-b'});
    await page.getByRole('button',{name:'详情',exact:true}).click();
    await dialog.getByRole('button',{name:'改约',exact:true}).click();
    await dialog.getByRole('radio',{name:/11:00–11:30.*余 1 号/}).check();
    assert.equal(await serviceChoice.inputValue(),'service-a');
    assert.equal(await doctorChoice.inputValue(),'doctor-a');
    await dialog.getByLabel('改约原因').fill('调整就诊时间');
    await dialog.getByRole('button',{name:'提交改约'}).click();
    await page.getByRole('status').filter({hasText:'改约已提交'}).waitFor();
    assert.deepEqual(submittedReschedule,{targetServiceId:'service-a',targetSlotId:'slot-c',reason:'调整就诊时间',expectedVersion:1});
    for(const [username,destination] of [['web-doctor','#clinical'],['web-admin','#dashboard']]){
      webMe=null;
      await page.goto(base+'/');
      await page.locator('.clinic-account').getByRole('button',{name:'登录',exact:true}).click();
      await dialog.getByLabel('账号').fill(username);
      await dialog.getByLabel('密码',{exact:true}).fill('browser-integration-1!');
      await dialog.getByRole('button',{name:'登录工作台'}).click();
      await page.waitForURL(url=>url.pathname==='/web/management.html'&&url.hash===destination);
      await page.locator('.sidebar nav').waitFor({state:'attached'});
      if(username==='web-doctor'){
        await page.getByRole('heading',{name:'待就诊预约'}).waitFor();
        await page.getByRole('row',{name:/联调患者.*检查/}).waitFor();
        assert.equal(doctorAppointmentsQuery.get('status'),'BOOKED');
        assert.equal(doctorAppointmentsQuery.get('clinicId'),clinic.id);
        await page.getByRole('button',{name:'刷新预约'}).click();
        await page.getByRole('row',{name:/联调患者.*检查/}).waitFor();
      }
    }
    assert.deepEqual(errors,[]);
    console.log('PASS: clinic homepage, patient web registration and booking route, demo role isolation, calendar, clinical care, queue, billing and inventory.');
  } finally {
    await browser?.close();
    server.close();
  }
}
main().catch(error=>{console.error(error);process.exitCode=1;});
