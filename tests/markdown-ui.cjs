
'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const root=process.env.LIFELAB_ASSETS||path.join(__dirname,'../app/src/main/assets');
const fakePNG=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+AZKYAAAAASUVORK5CYII=','base64');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH,args:['--no-sandbox']});
 const context=await browser.newContext({viewport:{width:360,height:800},isMobile:true,hasTouch:true,locale:'en-US',acceptDownloads:true});
 await context.setOffline(true);
 const p=await context.newPage(),errors=[];
 p.on('pageerror',e=>errors.push(e.message));p.on('dialog',d=>d.accept());
 p.setDefaultTimeout(6000);
 const click=(act,id)=>p.locator('[data-act='+JSON.stringify(act)+']'+(id?'[data-id='+JSON.stringify(id)+']':'')).first().click();
 const back=()=>p.evaluate(()=>window.appBack());
 try{
  await p.goto(pathToFileURL(path.join(root,'index.html')).href);
  await click('nav','notes');await click('noteManage');
  const content='# Synthetic heading\n\n**bold** and *emphasis*\n\n1. step\n> quote\n';
  await p.locator('#markdown-import').setInputFiles({name:'synthetic.md',mimeType:'text/markdown',buffer:Buffer.from(content)});
  await p.locator('[data-editor=body]').waitFor();
  assert.equal(await p.locator('[data-editor=body]').inputValue(),content);
  await p.locator('#editor-files').setInputFiles([
   {name:'fixture.png',mimeType:'image/png',buffer:fakePNG},
   {name:'fixture.pdf',mimeType:'application/pdf',buffer:Buffer.from('%PDF-1.4 synthetic')},
  ]);
  await p.locator('.writing-attachment').nth(1).waitFor();
  await back();
  const id=await p.evaluate(()=>JSON.parse(localStorage.getItem('lifelab.v1')).notes[0].id);
  await click('note',id);
  assert.equal(await p.locator('.writing-reading strong').textContent(),'bold');
  assert.equal(await p.locator('.writing-reading em').textContent(),'emphasis');
  assert.equal(await p.locator('.writing-reading ol li').textContent(),'step');
  assert.equal(await p.locator('.writing-reading blockquote').textContent(),'quote');
  assert.equal(await p.locator('img.note-image').count(),1);
  await back();await click('noteManage');await click('manageNote',id);
  const out=p.waitForEvent('download');await click('exportMarkdown',id);const file=await out;
  assert.match(file.suggestedFilename(),/\.md$/);assert.equal(fs.readFileSync(await file.path(),'utf8'),content);
  const state=await p.evaluate(()=>JSON.parse(localStorage.getItem('lifelab.v1')));
  assert.deepEqual(state.notes[0].attachments.map(a=>a.name),['fixture.png','fixture.pdf']);
  assert.equal(state.notes[0].attachments[0].data,fakePNG.toString('base64'));
  assert.deepEqual(errors,[]);
  console.log('PASS exact Markdown import/export, heading/emphasis/list/quote rendering, PNG and PDF bytes in offline mobile viewport');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
