// Chromium and WebKit exercise the real Android handler on an isolated socket.
const path=require('path'),os=require('os'),fs=require('fs'),assert=require('assert');
const {chromium,webkit}=require(require.resolve('playwright',{paths:[process.cwd(),path.join(os.homedir(),'.cache/codex-runtimes/codex-primary-runtime/dependencies/node')]}));
const engine=process.argv[2]||'chromium';
(async()=>{
 const browser=engine==='webkit'?await webkit.launch({headless:true}):await chromium.launch({headless:true,channel:'chrome'});
 const page=await browser.newPage({viewport:{width:393,height:852},hasTouch:true,isMobile:true,acceptDownloads:true});
 page.setDefaultTimeout(8500);const errors=[];
 page.on('pageerror',e=>errors.push(e.message));
 page.on('dialog',d=>d.accept());
 page.on('response',r=>{if(r.status()>=400&&r.status()!==401&&!(r.status()===400&&r.url().endsWith('/series/cover')))errors.push(r.status()+' '+r.url())});
 const at=id=>page.locator('#'+id),click=id=>at(id).click();
 const shot=async name=>{await page.evaluate(()=>document.getElementById('toast').textContent='');await page.waitForTimeout(140);await page.screenshot({path:(process.env.KUKU_TEST_PNG||'build/v162-')+engine+'-'+name+'.png'})};
 const waitText=(id,text)=>page.waitForFunction(([i,t])=>document.getElementById(i).textContent.includes(t),[id,text]);
 const check=async(...ids)=>{for(const id of ids)assert(await at(id).evaluate(e=>e.scrollWidth<=e.clientWidth+2),id+' horizontal overflow '+JSON.stringify(await at(id).evaluate(e=>[e.scrollWidth,e.clientWidth])))};
 const save=async()=>{await click('familyApply');await at('familySheet').waitFor({state:'hidden'})};
 const parent='workflow-fixture-only',phrase='kuku-browser-test-secret';
 try{
  await require('./test_loopback.cjs').openFixture(page);
  await at('password').fill(parent);await click('loginButton');await at('functionDock').waitFor();
  await page.evaluate(()=>document.querySelector('#toast').textContent='');
  await check('pageScroll');await shot('library');
  const card=at('library').locator('.seriesBox').first(),button=name=>card.getByRole('button',{name,exact:true});
  const key=await page.evaluate(()=>live.series[0].key);
  const before=await page.evaluate(()=>[live.catalogRevision,live.items.map(e=>e.id),live.series[0].title]);
  await button('更换封面').click();await at('coverFile').setInputFiles('app/assets/app-icon.png');
  await page.waitForFunction(()=>!document.getElementById('coverSave').disabled);
  await check('coverDialog');await shot('cover-preview');
  // Wait for the actual upload, separately from the redraw. A cold native image
  // decoder can start slowly, and the loopback proxy has its own 15 s cutoff.
  const [uploaded]=await Promise.all([
   page.waitForResponse(r=>r.request().method()==='POST'&&new URL(r.url()).pathname==='/api/series/cover',{timeout:16500}),
   click('coverSave')
  ]);
  assert.equal(uploaded.status(),200,'Cover upload HTTP '+uploaded.status()+' in '+engine);
  await at('coverDialog').waitFor({state:'hidden'});await button('恢复原封面').waitFor();
  await page.waitForFunction(()=>document.querySelector('.withCover img').naturalWidth>0);
  await check('pageScroll','library');await card.evaluate(e=>e.scrollIntoView({block:'center'}));await shot('cover');
  assert.deepEqual(await page.evaluate(()=>[live.items.map(e=>e.id),live.series[0].title]),before.slice(1));
  assert(await page.evaluate(()=>live.series[0].curated&&live.series[0].artSource==='家长上传'));
  const guard=await page.evaluate(async([key,revision])=>{
   const post=body=>fetch('/api/series/cover',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}).then(r=>r.status);
   return [await post({key,revision,action:'restore'}),await post({key,revision:live.catalogRevision,action:'set',data:'data:text/html;base64,YQ=='}),
           await post({key,revision:live.catalogRevision,action:'set',data:'/9j/'+('Q'.repeat(110000))})]
  },[key,before[0]]);
  assert.deepEqual(guard,[400,400,400]);
  await button('恢复原封面').click();await button('恢复原封面').waitFor({state:'hidden'});
  assert(await page.evaluate(()=>!live.series[0].curated&&!live.series[0].poster));
  await click('openFamilyLists');await at('familySearchInput').waitFor();
  const body=at('familyBody'),add=async title=>{
   await at('familySearchInput').fill(title);await body.getByRole('button',{name:'添加',exact:true}).first().click()
  };
  await add('小狐狸');await add('小熊');
  await body.getByRole('button',{name:'上移'}).click();
  await body.getByRole('button',{name:'设为最后一集'}).last().click();
  await waitText('familyBody','指定最后一集');
  await at('familyBody').evaluate(e=>e.scrollTop=0);await shot('list');
  await click('list-tab-bedtime');await add('萤火虫');
  await click('list-tab-favorites');await add('小熊');await save();
  assert.deepEqual(await page.evaluate(async()=>{const r=await api('lists');return [r.tonight.length,r.tonight[1]===r.finalId,r.favorites.length,r.bedtime.length]}),[2,true,1,1]);
  await click('nav-time');await at('fitMode').selectOption('flex');await at('flexMinutes').fill('3');await click('saveFit');
  await page.waitForFunction(()=>live.fitMode==='flex'&&live.flexMinutes===3);
  await at('bedtimeEnabled').check();await click('saveBedtime');await page.waitForFunction(()=>live.bedtimeEnabled);
  await at('familyTime').evaluate(e=>e.scrollIntoView({block:'start'}));await shot('fit');
  await at('bedtimeEnabled').evaluate(e=>e.closest('.familyBox').scrollIntoView({block:'center'}));await shot('bedtime');
  await click('openSchedule');await at('scheduleEnabled').check();
  const slot=async(id,index,start,end,minutes)=>{
   const inputs=at('slots-'+id).locator('.slotRow').nth(index).locator('input');
   await inputs.nth(0).fill(start);await inputs.nth(1).fill(end);await inputs.nth(2).fill(String(minutes));
  };
  await slot('weekday',0,'17:30','18:00',15);
  await slot('weekend',0,'09:30','10:00',10);
  await at('slots-weekend').locator('..').getByRole('button',{name:'添加时段'}).click();
  await slot('weekend',1,'18:30','19:00',15);
  await slot('holiday',0,'19:00','19:30',15);
  await at('holidayDates').fill('2027-01-01，2027-01-02');
  for(const [width,height] of [[320,560],[732,360],[393,852]]){
   await page.setViewportSize({width,height});await page.waitForTimeout(220);await check('familySheet','familyBody');
   assert(await at('familyApply').isVisible());assert(await at('familyClose').isVisible());
  }
  await at('familyBody').evaluate(e=>e.scrollTop=0);await shot('calendar');await slot('holiday',0,'19:00','00:00',15);await save();
  await page.waitForFunction(()=>live.schedule&&live.schedule.enabled&&live.schedule.holidays.length===2);
  assert.deepEqual(await page.evaluate(()=>[live.schedule.weekend.length,live.schedule.weekend[1].start,live.schedule.holiday[0].end]),[2,'18:30','24:00']);
  await click('nav-playback');await click('grantFive');await page.waitForFunction(()=>live.bonusMinutes===5);
  await click('grantEpisode');await page.waitForFunction(()=>live.extraEpisode===true);
  await click('resetGrant');await page.waitForFunction(()=>!live.extraEpisode&&!live.bonusMinutes);
  await at('remoteConsole').evaluate(e=>e.scrollIntoView({block:'start'}));await shot('grants');
  await click('nav-library');await click('openOffline');await waitText('familyBody','可用');
  await check('familyBody');await shot('offline');await click('familyClose');await click('openAudit');
  await waitText('familyMessage','尚未检查');await click('familyApply');await waitText('familyMessage','体检完成');await check('familyBody');
  await shot('audit');await click('familyClose');
  await click('nav-settings');await page.locator('#backupTools summary').click();
  await at('backupAdmin').fill(parent);await at('backupPhrase').fill(phrase);
  const ready=page.waitForEvent('download');await click('backupDownload');const download=await ready;
  const bytes=fs.readFileSync(await download.path());assert(bytes.slice(0,7).toString()==='KUKU16\n');assert(!bytes.includes(Buffer.from('小狐狸')));
  await at('backupFile').setInputFiles({name:'test.kuku',mimeType:'application/octet-stream',buffer:bytes});
  await at('backupAdmin').fill(parent);await at('backupPhrase').fill(phrase);await click('backupPreview');
  await waitText('restoreNotice','3 集');await at('backupReview').scrollIntoViewIfNeeded();await shot('restore');
  await at('restoreCheck').check();await click('backupApply');await waitText('backupStatus','已恢复');
  assert.strictEqual(await at('backupAdmin').inputValue(),'');assert.strictEqual(await at('backupPhrase').inputValue(),'');
  await page.setViewportSize({width:320,height:560});
  for(const tab of ['library','playback','history','sources','time','settings']){
   await click('nav-'+tab);await page.waitForTimeout(75);await check('pageScroll','panel-'+tab);
  }
  assert.deepEqual(errors,[]);console.log(engine+' 1.6 console: lists, final selection, calendar, grants, cache, audit, encrypted browser download and restore passed');
 }catch(e){
  console.error('UI diagnostic',engine,await page.evaluate(()=>['coverError','familyMessage','backupStatus','toast'].map(id=>document.getElementById(id)?.textContent)),errors);
  await shot('failure');throw e;
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)});
