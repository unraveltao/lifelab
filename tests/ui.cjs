
'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const {fixture}=require('./fixture.cjs');
const M=require('../app/src/main/assets/model.js');
const url=pathToFileURL(path.join(__dirname,'../app/src/main/assets/index.html')).href;
const evidence=process.env.LIFELAB_SCREENSHOTS;
const contextOptions={viewport:{width:390,height:844},locale:'zh-CN',isMobile:true,hasTouch:true,acceptDownloads:true};
const v1=JSON.stringify(fixture());
const legacyV2=M.parse(v1);
legacyV2.version=2;delete legacyV2.taskLists;
for(const t of legacyV2.tasks)for(const key of ['favorite','deadline','plannedTime','deadlineTime'])delete t[key];
const v2=JSON.stringify(legacyV2);
const done=name=>console.log('PASS '+name);
function demo(){
 const d=M.fresh();d.settings.lang='zh';
 const topics={body:'健康',mind:'心理',fitness:'健身笔记',nutrition:'日记',sleep:'学习',medical:'医疗档案'};
 d.folders=d.folders.map(f=>({...f,name:topics[f.defaultTopic]??f.name}));
 const extra={...d.folders.find(f=>f.defaultTopic==='mind'),id:'mind-child',name:'心理维护',parent:'topic-mind'};
 delete extra.defaultTopic;d.folders.push(extra);
 const notes=[
 ['本周体能计划','上肢训练两次，每次结束后记录恢复感。'],
 ['深蹲动作记录','集中注意动作节奏，保留每组的原始观察。'],
 ['饮食与感受','记录了三顿饭与饭后的主观感受。'],
 ['训练量回顾','这一周比上一周增加了一组。'],
 ['测试记录与计划','先走路热身，然后按自己的节奏完成内容。'],
 ['跑步训练日志','今天轻松跑，按舒适速度完成。'],
 ['季度训练回顾','记录目标和训练习惯，方便后续比较。']
 ];
 d.notes=notes.map(([title,body],i)=>({...M.createNote(title,body,'fitness',[],'topic-fitness'),id:'demo-note-'+i,
  date:'2026-01-'+(26-i*2)+'T12:00:00Z',favorite:i%2===0}));
 d.notes.push({...M.createNote('合成日记','今天记录一件小事。',null,[],'topic-nutrition'),id:'demo-journal'});
 d.notes.push({...M.createNote('合成心理笔记','这里是占位文本。','mind',[],'mind-child'),id:'demo-mind'});
 d.taskLists=[
  {id:'learning',name:'Learning',color:'body',icon:'book',order:0},
  {id:'daily',name:'Daily',color:'fitness',icon:'sun',order:1},
  {id:'engineering',name:'Engineering',color:'sleep',icon:'code',order:2},
  {id:'movement',name:'Fitness',color:'nutrition',icon:'fitness',order:3},
  {id:'planning',name:'Planning',color:'medical',icon:'coins',order:4},
  {id:'inbox',name:'Inbox',color:'body',icon:'inbox',order:5},
 ];
 const sample=[
  ['阅读一本设计书','已读两章，下次继续第三章。','in-progress'],
  ['整理读书笔记','汇总本周的例子和关键概念。','todo'],
  ['研究文件系统','核对文件系统术语和命令。','review'],
  ['复盘学习计划','保存近期观察。','todo'],
  ['备份合成资料','', 'done'],
  ['归档上周清单','', 'done'],
 ];
 d.tasks=sample.map(([title,summary,status],i)=>M.withStatus({...M.createTask(title,null,'','learning'),id:'demo-task-'+i,
  summary,favorite:i%2===0,subtasks:i===0?[0,1,2].map(j=>({id:'step-'+j,title:'合成步骤 '+(j+1),done:j===0})):[]},status));
 d.tasks.push(M.createTask('检查闹钟',null,M.dateKey(),'daily'));
 d.tasks.push(M.createTask('整理项目文件',null,'','engineering'));
 d.tasks.push(M.createTask('记录散步',null,'','movement'));
 d.tasks.push(M.createTask('回顾计划',null,'','planning'));
 d.tasks.push(M.createTask('收集想法',null,'','inbox'));
 return M.validate(d);
}
async function run(){
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH,args:['--no-sandbox']});
 const context=await browser.newContext(contextOptions);
 await context.setOffline(true);
 const p=await context.newPage();
 const errors=[];p.on('pageerror',e=>errors.push(e.message));
 const confirms=[];let rejectDialog=false;
 p.on('dialog',d=>{confirms.push(d.message());return rejectDialog?d.dismiss():d.accept()});
 p.setDefaultTimeout(6000);
 const action=(name,id)=>p.locator('[data-act='+JSON.stringify(name)+']'+(id?'[data-id='+JSON.stringify(id)+']':'' )).first();
 const click=(name,id)=>action(name,id).click();
 const field=name=>p.locator('#dialogForm [name='+JSON.stringify(name)+']');
 const editor=key=>p.locator('[data-editor='+JSON.stringify(key)+']');
 const submit=async()=>{await p.locator('#dialogForm [type=submit]').click();await p.locator('#dialogForm').waitFor({state:'detached'});};
 const get=()=>p.evaluate(()=>JSON.parse(localStorage.getItem('lifelab.v1')));
 const saveAt=async(name)=>{if(evidence){fs.mkdirSync(evidence,{recursive:true});await p.screenshot({path:path.join(evidence,name+'.png'),animations:'disabled'});}};
 const dbIs=async(fn,arg)=>p.waitForFunction(fn,arg);
 const back=()=>p.evaluate(()=>window.appBack());
 async function selectFile(actionName,name,buffer){
  const select=p.waitForEvent('filechooser');await click(actionName);
  await (await select).setFiles({name,mimeType:'application/json',buffer:Buffer.from(buffer)});
 }
 async function gesture(dx,dy){
  const cdp=await context.newCDPSession(p);
  const start={x:123,y:315};
  await cdp.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[start]});
  await cdp.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x:start.x+dx*.5,y:start.y+dy*.5}]});
  await cdp.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x:start.x+dx,y:start.y+dy}]});
  await cdp.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
  await cdp.detach();
 }
 try{
  await p.goto(url);
  await p.evaluate(raw=>localStorage.setItem('lifelab.v1',raw),v2);await p.reload();
  assert.equal((await get()).version,3);
  assert.equal(await p.evaluate(()=>localStorage.getItem('lifelab.v1.before-migration')),v2);
  assert.equal((await get()).notes[0].attachments[0].data,'YQ==');
  const failing=await context.newPage();
  await failing.addInitScript(raw=>{window.LifeNative={load:()=>raw,saveWithBackup:()=>false,bars:()=>{}}},v1);
  await failing.goto(url);await failing.getByText('存储无法读取').waitFor();await failing.close();
  done('v2 startup migrates to v3 with original backup; native bridge failure disables writes');
  await click('newNote');assert.equal(await editor('body').evaluate(e=>document.activeElement===e),true);
  const one='练'.repeat(9996)+'**粗**';
  const long='练'.repeat(49996)+'**粗**';
  await editor('body').fill(one);await back();await click('nav','notes');await click('note',(await get()).notes.at(-1).id);
  assert.equal(await p.locator('#writing-count').textContent(),'10001 字符');
  assert.equal(await p.locator('.writing-tools,.note-properties,[data-editor=body]').count(),0);
  assert.equal(await p.locator('.star-button').count(),1);
  await click('editorStar');await back();
  await click('toggleDrawer');await click('noteSmart','favorite');
  const id=(await get()).notes.at(-1).id;
  await click('note',id);await click('startNoteEdit');await editor('body').fill(long);
  assert.equal(await p.locator('#writing-count').textContent(),'50001 字符');
  await p.evaluate(()=>document.dispatchEvent(new Event('pagehide')));
  await dbIs(({id,length})=>JSON.parse(localStorage.getItem('lifelab.v1')).notes.find(n=>n.id===id).body.length===length,{id,length:long.length});
  await click('formatNote','h1');assert.match(await editor('body').inputValue(),/^# /);
  await click('formatNote','undo');assert.equal(await editor('body').inputValue(),long);
  await click('formatNote','redo');assert.match(await editor('body').inputValue(),/^# /);
  await click('formatNote','undo');
  await editor('body').fill(long+'\n> 合成引用\n- 合成列表\n<script>alert(1)</script>');
  await back();await click('note',id);
  assert.equal(await p.locator('.writing-reading script').count(),0);
  await p.getByText('合成引用').waitFor();
  await click('editorStar');await back();await p.getByText('没有符合条件的笔记').waitFor();
  await click('toggleDrawer');await click('noteSmart','inbox');await click('note',id);await p.getByText('合成列表').waitFor();await saveAt('07-note-reader');
  await click('startNoteEdit');await saveAt('08-note-editor');await back();
  await click('showSearch');await p.locator('#search').fill('合成引用');await action('note',id).waitFor();
  assert.equal((await get()).notes.filter(n=>n.id===id).length,1);
  done('body-only notes, 10k and 50k text, autosave, offline Markdown, undo/redo, safe rendering, search and same-ID favorites');
  await click('noteManage');await click('newProperty');await field('name').fill('时长');await field('type').selectOption('number');await field('unit').fill('分钟');await submit();
  await click('noteManage');await click('manageNote',id);
  const prop=(await get()).propertyDefinitions[0].id;
  await field('title').fill('长文测试');await field('tags').fill('练习,学习');await field('property-'+prop).fill('0');
  await field('source').selectOption('measured');await field('folder').selectOption('topic-nutrition');await saveAt('09-external-note-management');await submit();
  const organized=(await get()).notes.find(n=>n.id===id);
  assert.equal(organized.properties[prop],0);assert.equal(organized.folder,'topic-nutrition');assert.equal(organized.body.length>50000,true);
  await p.reload();
  await click('nav','notes');await click('toggleDrawer');await click('folder','topic-medical');
  await click('noteManage');await click('newFolder');await field('name').fill('模拟子目录');await submit();
  await click('toggleDrawer');await click('folder','medical-folder');await click('noteManage');await click('renameFolder','medical-folder');
  await field('name').fill('迁移后的档案');await field('parent').selectOption('topic-mind');await submit();
  await click('note','legacy-medical');
  rejectDialog=true;await click('openAttachment','legacy-medical|0');
  assert(confirms.at(-1).includes('敏感资料'));rejectDialog=false;
  const download=p.waitForEvent('download');await click('openAttachment','legacy-medical|0');assert.equal((await download).suggestedFilename(),'test.txt');
  await back();await click('noteManage');await click('renameFolder','medical-folder');await click('deleteFolder','medical-folder');
  const moved=(await get()).notes.find(n=>n.id==='legacy-medical');
  assert.equal(moved.folder,'topic-mind');assert.deepEqual(moved.scopes.sort(),['medical','mental']);
  done('external typed properties and tags; folder CRUD, sensitive attachment deny/allow, rename/reparent/delete keeps scopes');
  await click('nav','tasks');assert.equal(await p.locator('[data-act=newTask]').count(),1);
  assert.equal(await p.locator('.org-complete').evaluate(el=>el.open),false);
  await click('toggleDrawer');assert.equal(await p.locator('.org-drawer [data-act=editTask]').count(),0);
  await click('newTaskList');await field('name').fill('学习测试');await field('order').fill('-1');await submit();
  const list=(await get()).taskLists.find(l=>l.name==='学习测试');assert(list);
  await click('newTask');await click('close');assert.equal((await get()).tasks.length,1);
  await click('newTask');await field('title').fill('只写标题');await submit();
  const task=(await get()).tasks.at(-1);
  assert.equal(task.list,list.id);assert.equal(task.due,'');assert.equal(task.summary,'');
  await click('editTask',task.id);assert.equal(await p.locator('#task-subtasks').evaluate(el=>el.open),false);
  await editor('summary').fill('一段'.repeat(500));await editor('body').fill('测试任务的详细正文\n第二行');
  await editor('status').selectOption('review');await click('editorStar');
  await p.locator('#task-details-options summary').click();
  await editor('due').fill('2026-12-24');await editor('plannedTime').fill('09:30');await editor('deadline').fill('2026-12-27');await editor('deadlineTime').fill('20:00');
  await p.locator('#task-subtasks summary').click();
  for(let i=1;i<=4;i++){
   await p.locator('#new-subtask-title').fill('子任务 '+i);await click('addSubtask');
  }
  await p.locator('[data-subtask] [data-act=changeSubtask]').last().evaluate(el=>el.parentElement.querySelector('[data-id^="up|"]').click());
  await saveAt('06-task-details');await back();
  await p.getByRole('img',{name:'子任务 0/4'}).waitFor();
  await click('editTask',task.id);await p.locator('#task-subtasks summary').click();
  await p.locator('[data-id^="remove|"]').last().click();
  await p.locator('[data-sub-field=done]').first().check();
  await back();await p.getByRole('img',{name:'子任务 1/3'}).waitFor();
  await click('editTask',task.id);await p.locator('#task-subtasks summary').click();
  for(const cb of await p.locator('[data-sub-field=done]').all())await cb.check();
  await p.locator('#new-subtask-title').fill('子任务 4');await click('addSubtask');await back();
  await p.getByRole('img',{name:'子任务 3/4'}).waitFor();
  await click('editTask',task.id);
  await p.locator('#task-subtasks summary').click();await p.locator('[data-sub-field=done]').last().check();
  await p.locator('#task-details-options summary').click();
  await editor('deadline').fill('');await editor('deadlineTime').fill('');
  await editor('list').selectOption('inbox');await back();await p.getByText('暂无任务',{exact:true}).waitFor();
  await click('toggleDrawer');await click('selectTaskView','starred');
  await p.getByRole('img',{name:'子任务 4/4'}).waitFor();
  let t=(await get()).tasks.find(n=>n.id===task.id);
  assert.equal(t.status,'review');assert.equal(t.favorite,true);assert.equal(t.due,'2026-12-24');assert.equal(t.deadline,'');
  assert.equal(t.plannedTime,'09:30');assert.equal(t.body,'测试任务的详细正文\n第二行');assert.equal(t.summary.length,1000);assert.equal(t.list,'inbox');
  await click('taskManage');await field('task-status').selectOption('done');await click('close');await p.getByText('暂无任务',{exact:true}).waitFor();
  await click('taskManage');await field('task-status').selectOption('all');await click('close');
  await click('taskManage');await click('editTaskList',list.id);await field('name').fill('清单更名');await field('order').fill('20');await submit();
  await click('taskManage');await click('editTaskList',list.id);await click('deleteTaskList',list.id);
  assert.equal((await get()).taskLists.some(l=>l.id===list.id),false);
  await click('toggleDrawer');await click('selectTaskList','inbox');
  await click('newTask');await field('title').fill('顺序校验');await submit();
  const orderTask=(await get()).tasks.at(-1);
  await click('editTask',orderTask.id);await p.locator('#task-details-options summary').click();
  await click('moveTask','up');await back();
  assert.deepEqual((await get()).tasks.filter(t=>t.list==='inbox').map(t=>t.id),[orderTask.id,task.id]);
  await click('editTask',orderTask.id);await p.locator('#task-details-options summary').click();
  await click('moveTask','down');await back();
  assert.deepEqual((await get()).tasks.filter(t=>t.list==='inbox').map(t=>t.id),[task.id,orderTask.id]);
  await p.reload();assert.equal((await get()).tasks.find(x=>x.id===task.id).subtasks.filter(s=>s.done).length,4);
  done('task lists, one add, title-only, cancel, all four progress ratios, Review independence, optional time/deadline, star/filter, ordering and restart');
  await click('nav','tasks');
  await gesture(122,6);await p.locator('.org-drawer').waitFor();
  const box=await p.locator('.org-drawer').boundingBox();
  assert(Math.abs(box.width/390-.8)<.02);
  await gesture(-90,5);await p.locator('.org-drawer').waitFor({state:'detached'});
  await gesture(9,120);assert.equal(await p.locator('.org-drawer').count(),0);await p.waitForTimeout(260);
  await click('toggleDrawer');await back();assert.equal(await p.locator('.org-drawer').count(),0);
  await click('toggleDrawer');await click('selectTaskList','inbox');
  assert.equal(await p.locator('.org-drawer').count(),0);
  assert.equal(await p.locator('.org-list').count(),1);
  assert.equal(await p.locator('.tabs').count(),0);
  done('horizontal touch, reverse swipe, vertical scroll, back, select-close, 80% drawer, single task list');
  await click('nav','lab');await click('experiment','lab-1');await p.getByText('旧计划').waitFor();
  await click('editExperiment','lab-1');await field('status').selectOption('active');await submit();
  await click('newObs','lab-1');await field('value').fill('5');await field('note').fill('合成观察');await submit();
  await click('revisePlan','lab-1');await field('plan').fill('新方案');await field('reason').fill('模拟调整');await submit();
  assert.equal((await get()).experiments[0].history.length,2);
  await click('nav','home');await click('newRecord');await field('text').fill('自评合成观察');await field('energy').fill('7');await submit();
  assert.equal((await get()).records.at(-1).metrics.energy,7);
  await click('settings');
  for(const theme of M.themes){await click('setTheme',theme);assert.equal((await get()).settings.theme,theme);}
  await click('fonts');await click('setFont','serif');await click('setSize','large');await back();
  await click('language');await click('setLang','en');await p.getByRole('heading',{name:'Language'}).waitFor();await back();
  const exportEvent=p.waitForEvent('download');await click('backup');const backup=await exportEvent;
  const exported=JSON.parse(fs.readFileSync(await backup.path(),'utf8'));assert.deepEqual(exported,await get());
  await selectFile('restore','invalid.json','{bad');await p.getByText('Invalid or incompatible backup').waitFor();
  assert.deepEqual(await get(),exported);
  await selectFile('restore','v1.json',v1);await p.getByText('Backup format 1').waitFor();await click('confirmImport');
  assert.deepEqual(await get(),M.parse(v1));
  await p.reload();assert.deepEqual(await get(),M.parse(v1));
  await click('settings');await selectFile('restore','v3.json',JSON.stringify(exported));await click('confirmImport');assert.deepEqual(await get(),exported);
  done('existing home and experiments, fonts/themes/languages, whole backup round trip, invalid data preserved and v1 restored');
  const retry=await context.newPage();
  await retry.addInitScript(raw=>{
   window.failWrites=true;window.LifeNative={load:()=>raw,bars:()=>{},save:next=>{if(window.failWrites)return false;window.lastWrite=next;return true;}};
  },JSON.stringify(M.parse(v1)));
  await retry.goto(url);
  await retry.locator('[data-act=newNote]').click();await retry.locator('[data-editor=body]').fill('保留未保存的合成正文');
  await retry.evaluate(()=>window.appBack());await retry.getByText('修改仍在编辑器中',{exact:false}).waitFor();
  assert.equal(await retry.locator('[data-editor=body]').inputValue(),'保留未保存的合成正文');
  await retry.evaluate(()=>window.failWrites=false);await retry.locator('[data-act=retryEditor]').click();
  assert.equal(await retry.evaluate(()=>JSON.parse(window.lastWrite).notes.at(-1).body),'保留未保存的合成正文');
  await retry.close();done('failed Android bridge save stays editable and explicit retry writes exact content');
  await p.evaluate(value=>localStorage.setItem('lifelab.v1',JSON.stringify(value)),demo());await p.reload();
  await click('nav','notes');await click('toggleDrawer');await click('folder','topic-fitness');await saveAt('01-notes-list');
  await click('toggleDrawer');await p.waitForTimeout(190);await saveAt('02-notes-drawer');
  assert(!await p.locator('.org-drawer [data-act=note]').count());await click('closeDrawer');
  await click('nav','tasks');await click('toggleDrawer');await click('selectTaskList','learning');await saveAt('03-tasks-list');
  await click('toggleDrawer');await p.waitForTimeout(190);await saveAt('04-tasks-drawer');
  assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
  assert.deepEqual(errors,[]);
  done('four reference view screenshots from synthetic phone viewport, no JS errors or horizontal overflow');
 }finally{await browser.close()}
}
module.exports={demo};
if(require.main===module)run().catch(error=>{console.error(error);process.exitCode=1});
