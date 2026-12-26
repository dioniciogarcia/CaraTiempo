// Browser regression test: mobile/desktop sign-out, including offline server.
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
const {chromium}=createRequire(process.env.PLAYWRIGHT_FROM||import.meta.url)('playwright');
const server=createServer(async(req,res)=>{
 try{
  const path=new URL(req.url,'http://localhost').pathname;
  const file=path==='/accounts'?'/accounts.html':path;
  const data=await readFile(new URL('../public'+file,import.meta.url));
  res.writeHead(200,{'Content-Type':file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':file.endsWith('.json')?'application/json':'text/html'});res.end(data);
 }catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const base='http://127.0.0.1:'+server.address().port;
const browser=await chromium.launch({...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{}),headless:true,args:['--no-sandbox']});
try{
 for(const desktop of [false,true]){
  const context=await browser.newContext({viewport:desktop?{width:1280,height:800}:{width:390,height:844},locale:'en-US',reducedMotion:'reduce'});
  let failed=!desktop,revoked=[];
  await context.addInitScript(()=>localStorage.setItem('ct.token','test-session'));
  const page=await context.newPage();
  await page.route('**/api/**',async route=>{
   const path=new URL(route.request().url()).pathname;
   const result=path==='/api/me'?{username:'testuser'}:path==='/api/friends'?{friends:[]}:path==='/api/calls'?{calls:[]}:path==='/api/missed'?{missed:[]}:path==='/api/devices'?{devices:[],current:''}:{ok:true};
   if(path==='/api/logout'){
    revoked.push(route.request().headers()['authorization']);
    if(failed)return route.abort();
   }
   await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(result)});
  });
  await page.goto(base+'/accounts');
  await page.locator('#friends .recents-empty').waitFor();
  if(desktop){await page.locator('.me-row').click();await page.locator('#settingsSignOut').click()}
  else{await page.locator('#me').click();await page.locator('#logout').click()}
  await page.locator('#login').waitFor({state:'visible'});
  assert.equal(await page.evaluate(()=>localStorage.getItem('ct.token')),null);
  assert.equal(await page.evaluate(()=>document.getElementById('lobby').hidden),true);
  await page.waitForFunction(()=>localStorage.getItem('vr2.push')==='false');
  if(failed)await page.locator('#login [data-message]').waitFor({state:'visible'});
  // A local logout must still attempt revocation using the old token.
  for(let i=0;i<50&&!revoked.length;i++)await new Promise(r=>setTimeout(r,50));
  assert.deepEqual(revoked,['Bearer test-session']);
  await context.close();
 }
 console.log('Mobile offline and desktop online sign-out passed.');
}finally{await browser.close();server.close()}
