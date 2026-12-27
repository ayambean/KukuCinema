// Only the loopback JUnit fixture launches this script. No real accounts, no household TV.
const path=require('path'),os=require('os');
const {chromium,webkit}=require(require.resolve('playwright',{paths:[process.cwd(),path.join(os.homedir(),'.cache/codex-runtimes/codex-primary-runtime/dependencies/node')]}));
const engine=process.argv[2]||'chromium';
const assert=require('assert'),fs=require('fs');
(async()=>{
 const browser=engine==='webkit'?await webkit.launch({headless:true}):await chromium.launch({headless:true,channel:'chrome'});
 const page=await browser.newPage({viewport:{width:393,height:852},hasTouch:true,isMobile:true});
 page.setDefaultTimeout(7000);const errors=[],chunks=[],calls=[],verified=[];
 page.on('pageerror',e=>{errors.push(e.message);console.error(e.message)});
 page.on('dialog',d=>d.accept());
 page.on('response',r=>{if(r.status()>=400&&r.status()!==401)errors.push(r.status()+' '+r.url())});
 const at=id=>page.locator('#'+id),shot=async name=>{await page.waitForTimeout(150);await page.screenshot({path:(process.env.KUKU_TEST_PNG||'build/v162-')+(engine==='webkit'?'webkit-':'')+name+'.png'})};
 const checkBounds=async id=>assert(await at(id).evaluate(el=>el.scrollWidth<=el.clientWidth+1),id+' fits the viewport');
 const waitText=async (id,txt)=>page.waitForFunction(([q,t])=>document.getElementById(q).textContent.includes(t),[id,txt]);
 const fixture={name:'01. 森林散步.mp4',mimeType:'video/mp4',buffer:fs.readFileSync('build/chapters.mp4')};
 let pauseOnce=true;
 try{
  await require('./test_loopback.cjs').openFixture(page,async(req,url)=>{
   calls.push(url.pathname);
   if(url.pathname==='/api/phone/chunk'){
    const {offset,verify}=req.postDataJSON();if(verify)verified.push(offset);else chunks.push(offset);
    if(pauseOnce){pauseOnce=false;await at('phoneStop').click()}
   }
  });
  await at('password').fill('workflow-fixture-only');await at('loginButton').click();await at('functionDock').waitFor();
  await at('nav-playback').click();await page.evaluate(()=>document.querySelector('#toast').textContent='');await shot('parent-ready');await at('finishEpisode').click();await waitText('finishEpisode','取消');
  await at('finishEpisode').click();await waitText('finishEpisode','看完这集');
  await at('finishEpisode').click();await waitText('finishEpisode','取消');
  await page.evaluate(()=>document.querySelector('#toast').textContent='');await at('finishEpisode').scrollIntoViewIfNeeded();await shot('parent-finish');
  await at('nav-settings').click();
  for(const key of ['fixedNumbers','bearGreeting','speakCovers','gentleKeys','restScreen'])await at(key).check();
  await at('childSave').click();await page.waitForFunction(()=>live.fixedNumbers&&live.speakCovers&&live.gentleKeys&&live.showNumbers&&live.restScreen);
  await page.evaluate(()=>{document.querySelector('#toast').textContent='';document.querySelector('#childOptions').scrollIntoView()});await shot('child-settings');
  await at('nav-sources').click(); await at('openPhone').click();await waitText('phoneSpace','已预留');
  await page.evaluate(()=>document.getElementById('phoneFiles').addEventListener('change',e=>{window.heldVideo=e.target.files[0]},{capture:true,once:true}));
  await at('phoneFiles').setInputFiles(fixture);await waitText('phoneNotice','已暂停');
  assert.deepEqual(chunks,[0]);
  // A mobile photo picker can supply the same video with a different timestamp.
  await page.evaluate(()=>{const i=document.getElementById('phoneFiles');if(window.heldVideo){const dt=new DataTransfer();const file=window.heldVideo;dt.items.add(new File([file],file.name,{type:file.type,lastModified:file.lastModified+60000}));i.files=dt.files;i.dispatchEvent(new Event('change'))}});
  await waitText('phoneNotice','已就绪');
  assert(chunks.length>1&&chunks[1]===384*1024,'restarted at the persisted offset');
  assert.deepEqual(verified,[chunks[1]-32768],'verified the stored tail with the reselected file');
  assert(await page.evaluate(()=>live.series.length===1),'not approved at upload');
  await at('phoneAlbum').fill('森林故事');await shot('inbox');await checkBounds('phoneDialog');
  await at('phoneApprove').click();await waitText('phoneNotice','已加入');await at('closePhone').click();
  await at('nav-library').click();await page.waitForFunction(()=>live.series.length===2);
  const card=page.locator('.seriesBox').filter({hasText:'森林故事'}).last();
  await card.getByText('编辑名称 / 简介').click();await at('seriesNumber').fill('36');
  await at('seriesForm').locator('[type=submit]').click();await page.waitForFunction(()=>live.series[1].storyNumber===36);
  await card.locator('summary').first().click();await card.locator('.seasonGroup summary').first().click();
  await card.getByText('拆分合集').click();await at('partMinutes').fill('0.1');await at('partsEven').click();
  await waitText('partsCount','2 集');await at('partsRows').fill('00:00 开场\n00:08 树林\n00:05 下雨');assert(await at('partsSave').isDisabled());
  await at('partsAuto').click();await waitText('partsCount','3 集');assert((await at('partsRows').inputValue()).includes('小雨'));
  await checkBounds('partsDialog');await shot('parts');
  for(const [width,height] of [[320,560],[732,360],[393,852]]){
   await page.setViewportSize({width,height});await page.waitForTimeout(70);
   await checkBounds('partsDialog');await checkBounds('partsBody');
   const submit=await at('partsSave').boundingBox(),close=await at('partsClose').boundingBox();
   assert(submit.y+submit.height<=height&&close.y>=0,'both buttons fit');
   assert(await at('partsBody').evaluate(el=>el.clientHeight>95),'editor can scroll');
  }
  await at('partsSave').click();await page.waitForFunction(()=>live.series[1].count===3);
  await page.evaluate(()=>document.querySelector('#toast').textContent='');await card.locator('.partActions').first().scrollIntoViewIfNeeded();await shot('after-parts');
  for(const width of [320,393,1024]){
   await page.setViewportSize({width,height:800});await page.waitForTimeout(140);
   await checkBounds('pageScroll');await checkBounds('library');
  }
  await card.getByText('调整分集').first().click();await at('partsRestore').click();await page.waitForFunction(()=>live.series[1].count===1);
  await card.getByText('移出片单').first().click();await page.waitForFunction(()=>live.series.length===1);
  await at('nav-sources').click();await at('openPhone').click();await at('phoneList').getByText('删除副本').click();
  await waitText('phoneList','还是空的');await at('closePhone').click();
  await page.setViewportSize({width:393,height:852});await page.evaluate(()=>document.querySelector('#toast').textContent='');
  await at('nav-history').click();await at('historyClear').click();
  assert.equal(await at('clearScope').inputValue(),'history');
  await checkBounds('clearDialog');await at('clearScope').selectOption('progress');await shot('clear');
  await at('clearCancel').click();await at('historyClear').click();assert.equal(await at('clearScope').inputValue(),'history');
  await at('clearCancel').click();
  assert.deepEqual(errors,[]);
  console.log(engine+' to APK HTTP: settings, schedule/cancel, '+chunks.length+' chunks, paused/resumed, approval, numbering, embedded chapters, restore, deletion and responsive bounds passed.');
 }catch(e){
  console.error('Last calls',calls.slice(-8),await page.locator('body').innerText().then(t=>t.slice(-500)).catch(()=>''));
  await shot('workflow-error');throw e;
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)});
