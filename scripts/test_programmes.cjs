// Real APK pages and authenticated Android handlers. The paired computer is a synthetic programme fixture.
const path=require('path'),os=require('os'),assert=require('assert');
const {chromium,webkit}=require(require.resolve('playwright',{paths:[process.cwd(),path.join(os.homedir(),'.cache/codex-runtimes/codex-primary-runtime/dependencies/node')]}));
const engine=process.argv[2]||'chromium',prefix=(process.env.KUKU_TEST_PNG||'build/v162-')+engine;
(async()=>{
 const browser=engine==='webkit'?await webkit.launch({headless:true}):await chromium.launch({headless:true,channel:'chrome'});
 try{
  const page=await browser.newPage({viewport:{width:1280,height:625}});
  page.setDefaultTimeout(8500);
  const at=id=>page.locator('#'+id),click=id=>at(id).click();
  const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('dialog',d=>d.accept());
  const screenshot=name=>page.screenshot({path:prefix+'-'+name+'.png'});
  const fits=async id=>{assert(await at(id).evaluate(e=>e.scrollWidth<=e.clientWidth+2),id+' fits')};
  const message=async s=>page.waitForFunction(t=>document.getElementById('programmeMessage').textContent.includes(t),s);
  await require('./test_loopback.cjs').openFixture(page);
  const base=new URL(page.url()).origin;
  for(const [w,h,theme] of [[1280,625,'night'],[960,420,'day'],[854,390,'night'],[1280,625,'day']]){
   await page.setViewportSize({width:w,height:h});
   await page.goto(base+'/?tv=1&night='+(theme==='night'?'1':'0'));
   await page.waitForFunction(()=>!document.querySelector('#loginButton').disabled);
   await at('password').focus();await page.waitForTimeout(120);
   for(const id of ['loginCard','pageScroll','loginButton','password'])await fits(id);
   const button=await at('loginButton').boundingBox();
   assert(button.y>=0&&button.y+button.height<h,'TV password action fits '+[w,h,JSON.stringify(button)]);
   await screenshot('gate-'+w+'-'+theme);
   assert(await at('dashboard').isHidden());
  }
  await page.setViewportSize({width:375,height:784});await page.goto(base+'/');
  const previewCall=()=>page.evaluate(()=>fetch('/api/metadata/preview',{method:'POST',body:JSON.stringify({title:'小熊'}),headers:{'Content-Type':'application/json'}}).then(r=>r.status));
  assert.equal(await previewCall(),401);
  await at('password').fill('workflow-fixture-only');await click('loginButton');await at('functionDock').waitFor();
  assert.equal(await previewCall(),400);
  await click('nav-settings');
  assert(!await at('expandedMetadata').isChecked());
  await at('expandedMetadata').check();await at('tryProgramme').waitFor();
  assert(await at('onlineMetadata').isChecked());
  await at('programmeSettings').evaluate(e=>e.scrollIntoView({block:'center'}));await fits('pageScroll');await screenshot('settings-metadata');
  const query=async title=>{await at('programmeTitle').fill(title);await click('programmeSearch')};
  await click('tryProgramme');await query('小熊');await message('同名版本');
  await fits('programmeDialog');await screenshot('programmes-years');
  await at('programmeYears').getByRole('button',{name:'2015 年版'}).click();
  await message('已找到');assert.equal(await at('programmeName').textContent(),'小熊 (2015)');
  assert(await at('programmeApply').isHidden());assert(await at('programmeImage').evaluate(i=>i.complete&&i.naturalWidth>0));
  await query('无效');await message('未找到');assert(await at('programmeResult').isHidden());
  await query('错误封面');await message('JPG');
  await query('超时');await at('programmeTitle').fill('另一个节目');await page.waitForTimeout(720);
  assert(await at('programmeResult').isHidden(),'stale lookup dropped');
  await click('closeProgramme');await click('nav-library');
  const card=at('library').locator('.seriesBox').first(),action=name=>card.getByRole('button',{name,exact:true});
  await action('匹配中文资料').click();await query('小熊旅行记');
  await at('programmeApply').waitFor();await fits('programmeDialog');await screenshot('programmes-apply');
  await click('programmeApply');await at('programmeDialog').waitFor({state:'hidden'});await action('还原自动资料').waitFor();
  assert.equal(await card.locator('h3').textContent(),'小熊旅行记');
  assert.equal(await card.locator('a.programmeCredit').first().getAttribute('href'),'https://www.bluey.tv/');
  await fits('pageScroll');await fits('library');
  await click('nav-settings');await at('onlineMetadata').uncheck();await at('tryProgramme').waitFor({state:'hidden'});
  assert(!await at('expandedMetadata').isChecked());assert.equal(await previewCall(),400);
  await click('nav-library');await action('还原自动资料').click();
  await action('还原自动资料').waitFor({state:'hidden'});assert.equal(await card.locator('h3').textContent(),'小熊安全屋');
  assert.deepEqual(errors,[]);console.log('PASS '+engine+' TV gate, permissions, ambiguity, timely cancellation, durable cover, manual undo');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
