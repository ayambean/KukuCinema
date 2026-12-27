// Run from the isolated Android 9 APK workflow only.
const path=require('path'),os=require('os'),assert=require('assert');
const {chromium,webkit}=require(require.resolve('playwright',{paths:[process.cwd(),path.join(os.homedir(),'.cache/codex-runtimes/codex-primary-runtime/dependencies/node')]}));
const engine=process.argv[2]||'chromium';
(async()=>{
 const browser=engine==='webkit'?await webkit.launch({headless:true}):await chromium.launch({headless:true,channel:'chrome'});
 try{
  const page=await browser.newPage({viewport:{width:360,height:780},hasTouch:true,isMobile:true});
  const at=id=>page.locator('#'+id),button=name=>at('familyBody').getByRole('button',{name,exact:true});
  const waitText=async(id,word)=>{
   try{await page.waitForFunction(([q,t])=>document.getElementById(q).textContent.includes(t),[id,word])}
   catch(e){console.error('Waiting for',word,await page.evaluate(()=>['familyHeading','familyMessage','programSummary'].map(id=>document.getElementById(id).textContent)));throw e}
  };
  const errors=[],applied=[];
  page.setDefaultTimeout(6500);
  page.on('pageerror',e=>errors.push(String(e)));
  page.on('request',req=>{
   if(req.url().endsWith('/api/audit/links')&&req.postDataJSON().action==='apply')applied.push(req.postDataJSON().selected);
  });
  await require('./test_loopback.cjs').openFixture(page);
  assert.equal(await page.evaluate(()=>fetch('/api/audit/links',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'}).then(r=>r.status)),401);
  await at('password').fill('workflow-fixture-only');await at('loginButton').click();await at('functionDock').waitFor();
  await at('openAudit').click();await button('预览折叠').click();await waitText('familyMessage','已选 0 / 125');
  assert(await at('familyApply').isDisabled());
  assert.equal(await page.locator('.linkPair').count(),12);
  await page.locator('.linkPair summary').first().click();
  assert.equal(await page.locator('.linkPair img').count(),0);
  assert((await page.locator('.linkPair').first().textContent()).includes('旧地址有进度'));
  await page.locator('.linkPair input').first().check();
  assert(await at('familyBody').evaluate(e=>e.clientWidth+1>=e.scrollWidth&&e.clientHeight>150));
  await page.screenshot({path:(process.env.KUKU_TEST_PNG||'build/v162-')+engine+'-pairs.png'});
  await button('下一页').click();await page.locator('.linkPair input').first().check();
  await waitText('familyMessage','已选 2 / 125');await button('上一页').click();
  assert(await page.locator('.linkPair input').first().isChecked());
  page.once('dialog',d=>d.dismiss());await at('familyApply').click();assert.equal(applied.length,0);
  await button('全选 125 组').click();await waitText('familyMessage','已选 125 / 125');
  await button('清空选择').click();assert(await at('familyApply').isDisabled());
  await button('全选 125 组').click();page.on('dialog',d=>d.accept());await at('familyApply').click();
  await waitText('programSummary','已折叠 125');await waitText('familyHeading','折叠旧地址完成');
  await button('返回体检').click();await button('预览撤销').click();await waitText('familyMessage','已选 0 / 125');
  await page.locator('.linkPair input').first().check();await at('familyApply').click();
  await waitText('programSummary','已折叠 124');await button('返回体检').click();await button('预览撤销').click();
  await button('全选 124 组').click();await at('familyApply').click();await waitText('programSummary','250 集已选');
  assert.deepEqual(applied.map(v=>v.length),[125,1,124]);assert.deepEqual(errors,[]);
  console.log(engine+' reversible links: authenticated preview, mobile layout, selection, cancel, batch fold, partial and full undo passed');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
