
'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const {demo}=require('./ui.cjs');
const opts={viewport:{width:390,height:844},isMobile:true,hasTouch:true,locale:'zh-CN'};
const evidence=process.env.LIFELAB_CAPTURE_DIR;
const baseline=process.env.LIFELAB_BASELINE_ASSETS;
if(!evidence||!baseline)throw Error('Set LIFELAB_CAPTURE_DIR and LIFELAB_BASELINE_ASSETS');
const pageUrl=root=>pathToFileURL(path.join(root,'index.html')).href;
async function capture(){
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH,args:['--no-sandbox']});
 const context=await browser.newContext(opts);
 await context.setOffline(true);
 const before=await context.newPage();
 const initial=demo(),legacy=structuredClone(initial);
 legacy.version=2;delete legacy.taskLists;
 legacy.tasks=legacy.tasks.map(t=>({...t,list:t.list==='learning'?'fitness':t.list}));
 const shotDir=path.join(evidence,'before'),frames=path.join(evidence,'preview-frames');
 fs.mkdirSync(shotDir,{recursive:true});fs.mkdirSync(frames,{recursive:true});
 const trigger=(p,a,id)=>p.locator('[data-act='+JSON.stringify(a)+']'+(id?'[data-id='+JSON.stringify(id)+']':'')).first().click();
 const save=(p,name)=>p.screenshot({path:path.join(shotDir,name+'.png')});
 try{
  await before.goto(pageUrl(baseline));
  await before.evaluate(data=>localStorage.setItem('lifelab.v1',JSON.stringify(data)),legacy);
  await before.reload();
  await trigger(before,'nav','notes');await save(before,'notes-folders');
  await trigger(before,'folder','topic-fitness');await save(before,'notes-list');
  await trigger(before,'note','demo-note-0');await save(before,'note-reading');
  await trigger(before,'editNote','demo-note-0');await save(before,'note-editing-with-properties');
  await trigger(before,'close');
  await trigger(before,'nav','tasks');await save(before,'task-list');
  await trigger(before,'editTask','demo-task-0');await save(before,'task-details');
  console.log('Before screenshots from baseline APK assets, simulated viewport');
  await before.close();
  const p=await context.newPage();
  await p.goto(pageUrl(path.resolve(__dirname,'../app/src/main/assets')));
  fs.writeFileSync(path.join(evidence,'LifeLab-UI-synthetic-v0.3.json'),JSON.stringify(initial,null,2)+'\n');
  await p.evaluate(data=>localStorage.setItem('lifelab.v1',JSON.stringify(data)),initial);
  await p.reload();
  await trigger(p,'nav','notes');await trigger(p,'toggleDrawer');await trigger(p,'folder','topic-fitness');
  let frame=0;
  async function clip(count,action){
   const transition=action?new Promise((resolve,reject)=>setTimeout(()=>action().then(resolve,reject),90)):Promise.resolve();
   for(let i=0;i<count;i++){
    const t=Date.now();
    await p.screenshot({path:path.join(frames,String(++frame).padStart(5,'0')+'.png')});
    const elapsed=Date.now()-t;
    if(elapsed<125)await new Promise(resolve=>setTimeout(resolve,125-elapsed));
   }
   await transition;
  }
  await clip(9);
  await clip(10,()=>trigger(p,'toggleDrawer'));
  await clip(10,()=>p.mouse.click(373,395));
  await clip(9,async()=>{await trigger(p,'nav','tasks');await trigger(p,'toggleDrawer');await trigger(p,'selectTaskList','learning');});
  await clip(10);
  await clip(12,()=>trigger(p,'toggleDrawer'));
  assert.equal(await p.locator('.org-drawer [data-act=editTask]').count(),0);
  assert.equal(frame,60);
  console.log('PASS 60 real browser frames across notes and tasks drawer interactions');
 }finally{await browser.close()}
}
capture().catch(e=>{console.error(e);process.exitCode=1});
