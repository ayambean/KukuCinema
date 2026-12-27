/** Drive the real service cookie, remote controls and TV confirmation with a deterministic test player. */
const path=require('path'),os=require('os'),assert=require('assert');
const {chromium,webkit}=require(require.resolve('playwright',{paths:[process.cwd(),path.join(os.homedir(),'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules')]}));
const engine=process.argv[2]||'chromium';
(async()=>{
 const browser=engine==='webkit'?await webkit.launch({headless:true}):await chromium.launch({headless:true,channel:'chrome'});
 const page=await browser.newPage({viewport:{width:393,height:852},isMobile:true,hasTouch:true});
 const failures=[];
 page.on('pageerror',e=>failures.push(e.message));
 page.setDefaultTimeout(9000);
 const el=id=>page.locator('#'+id),click=id=>el(id).click();
 const shot=async name=>{
  await page.evaluate(()=>document.getElementById('toast').textContent='');
  await page.waitForTimeout(160);await page.screenshot({path:(process.env.KUKU_TEST_PNG||'build/v162-')+engine+'-'+name+'.png'});
 };
 try{
  await require('./test_loopback.cjs').openFixture(page);
  await el('password').fill('fixture-control-only');await click('loginButton');await el('functionDock').waitFor();
  await click('nav-playback');await page.waitForFunction(()=>live.remoteReady&&live.controlId&&live.currentPlayback.expectedEnd);
  await el('remoteConsole').evaluate(e=>e.scrollIntoView({block:'start'}));await shot('remote');
  await click('remotePlay');
  await page.waitForFunction(()=>live.currentPlayback.status==='paused'&&!live.currentPlayback.expectedEnd);
  assert.equal(await el('remotePlay').textContent(),'继续播放');
  await click('remotePlay');await page.waitForFunction(()=>live.currentPlayback.status==='playing'&&!!live.currentPlayback.expectedEnd);
  await click('remoteForward');await page.waitForFunction(()=>live.currentPlayback.positionMs===24000);
  await click('remoteSend');await el('familySearchInput').fill('小鹿');
  await shot('send');
  await el('familyBody').getByRole('button',{name:'送到电视',exact:true}).click();
  await page.waitForFunction(()=>document.getElementById('familyMessage').textContent.includes('等待遥控器确认'));
  assert.deepEqual(failures,[]);
  console.log(engine+' authenticated browser to mock player: pause, ETA, resume, seek, and TV confirmation request passed');
 }catch(e){
  console.log('Remote diagnostics',failures,await page.evaluate(()=>['toast','familyMessage','remoteEta'].map(id=>document.getElementById(id)?.textContent)));
  throw e;
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)});
