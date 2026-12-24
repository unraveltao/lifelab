(function(){
'use strict';
const M=LifeModel,app=document.querySelector('#app'),modal=document.querySelector('#modal'),toastEl=document.querySelector('#toast');
const native=window.LifeNative;
const names={body:['身体健康','Physical health'],mind:['心理健康','Mental health'],fitness:['运动健身','Fitness'],nutrition:['饮食营养','Nutrition'],sleep:['睡眠恢复','Sleep & recovery'],medical:['医疗档案','Medical archive']};
const themeList={meadow:['青绿','Meadow','#e5f0e9','#f8fff9','#4f846b'],light:['浅色','Light','#f6f5f0','#ffffff','#444d48'],dark:['深色','Dark','#222b2b','#36433f','#9fc6b0'],blue:['雾蓝','Blue','#eaf1f8','#ffffff','#6485ae'],pink:['柔粉','Pink','#f8ebef','#fffafc','#be7891'],yellow:['暖黄','Yellow','#fbf2d9','#fffdf4','#b58a3b'],system:['跟随系统','System','#f4f2e8','#fffef8','#426b50']};
const palettes={
meadow:['#f4f2e8','#fffef8','#263c32','#64766a','#dfe4d6','#426b50','#284c39','#dde8d6','#fff'],
light:['#f7f7f3','#ffffff','#242925','#616962','#dedfd9','#52645a','#3b4c41','#e5ebe5','#fff'],
dark:['#222b2b','#303c37','#ecf2e9','#b3c1b8','#46574d','#a0cdb2','#405c4c','#42554b','#fff'],
blue:['#eaf1f8','#fafcff','#25394c','#5b7082','#d4e1ed','#50769b','#315675','#d8e6f3','#fff'],
pink:['#f8ebef','#fffafc','#4f3740','#82616e','#ead7df','#a45e79','#85475f','#f1dce5','#fff'],
yellow:['#fbf2d9','#fffdf4','#47391d','#7a6946','#e9ddba','#9b742e','#75591e','#f4e5bd','#fff']};
const iconPaths={home:'<path d="M3 10l9-7 9 7v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z"/>',book:'<path d="M12 6c-3-3-6-3-10-2v15c4-1 7-1 10 2 3-3 6-3 10-2V4c-4-1-7-1-10 2zM12 6v15"/>',task:'<rect x="4" y="4" width="16" height="16" rx="4"/><path d="m8 12 3 3 5-6"/>',lab:'<path d="M2 12h5l3-7 4 14 3-7h5"/>',gear:'<circle cx="12" cy="12" r="3"/><path d="M9 3h6l.7 3 2.5 1.4 2.9-.8 2 3.5-2.2 2.2v2.8l2.2 2.2-2 3.5-2.9-.8-2.5 1.4-.7 3H9l-.7-3-2.5-1.4-2.9.8-2-3.5 2.2-2.2v-2.8L.9 10.1l2-3.5 2.9.8L8.3 6z" transform="translate(1 0) scale(.91)"/>',folder:'<path d="M3 7h7l2 2h9v10H3z"/><path d="M3 7V5h7l2 2h7"/>',file:'<path d="M6 3h8l5 5v13H6zM14 3v6h5M9 13h7M9 16h7"/>',heart:'<path d="M12 21S2 15 2 8a5 5 0 0 1 10-1 5 5 0 0 1 10 1c0 7-10 13-10 13z"/>',search:'<circle cx="10" cy="10" r="6"/><path d="m14.5 14.5 5 5"/>',plus:'<path d="M12 5v14M5 12h14"/>',back:'<path d="m14 6-6 6 6 6"/>',clock:'<circle cx="12" cy="12" r="9"/><path d="M12 7v5l4 2"/>',spark:'<path d="m12 2 3 7 7 3-7 3-3 7-3-7-7-3 7-3z"/>'};
iconPaths.heart='<path d="M12 20S3 14 3 8.5a4.5 4.5 0 0 1 9-1 4.5 4.5 0 0 1 9 1C21 14 12 20 12 20z"/>';
const icon=(n)=>'<svg class="icon" viewBox="0 0 24 24" aria-hidden="true">'+(iconPaths[n]||iconPaths.file)+'</svg>';
let state,readFailure=false;
const storageKey='lifelab.v1';
function readRaw(){return native?native.load():localStorage.getItem(storageKey)||''}
function saveDatabase(next,operation='',expected=''){
 const data=JSON.stringify(next);
 if(native) {
  const success=operation?native.saveWithBackup(expected,data,operation):native.save(data);
  if(!success) throw Error('storage-write-failed');
 } else {
  if(operation){
   if(readRaw()!==expected) throw Error('storage-conflict');
   if(expected) localStorage.setItem(storageKey+'.before-'+operation,expected);
  }
  localStorage.setItem(storageKey,data);
 }
}
try {
 const raw=readRaw();
 state=raw?M.parse(raw):M.fresh();
 if(raw&&JSON.parse(raw).version===1) saveDatabase(state,'migration',raw);
} catch(e) {
 state=M.fresh();
 readFailure=true;
}
let ui={page:'home',category:null,folder:null,noteSmart:null,noteTag:'',propertyFilter:'',noteSort:'recent',noteLayout:'list',filtersOpen:false,drawer:false,expandedFolders:new Set(),view:'notes',search:'',taskFilter:'all',taskList:'all',taskStatus:'all',exp:null,settings:'main'},modalToken=0,importMode='backup';
const english=()=>state.settings.lang==='en'||state.settings.lang==='system'&&!navigator.language.toLowerCase().startsWith('zh');
const tr=(zh,en)=>english()?en:zh;
const cat=c=>(names[c]||names.body)[english()?1:0];
const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const dmy=x=>{try{return new Date(x).toLocaleDateString(english()?'en-US':'zh-CN',{month:'short',day:'numeric'})}catch{return ''}};
const sorted=a=>[...a].sort((x,y)=>y.date.localeCompare(x.date));
const get=(k,id)=>state[k].find(x=>x.id===id);
function notify(msg){toastEl.textContent=msg;toastEl.classList.add('show');clearTimeout(notify.t);notify.t=setTimeout(()=>toastEl.classList.remove('show'),2200)}
function commit(n,operation=''){try{if(readFailure)throw Error();M.validate(n);saveDatabase(n,operation,operation?readRaw():'');state=n;return true}catch(e){notify(tr('保存失败，原数据未修改','Save failed; previous data retained'));return false}}
function replace(k,id,val){return commit({...state,[k]:state[k].map(x=>x.id===id?val:x)})}
function insert(k,val){return commit({...state,[k]:[...state[k],val]})}
function del(k,id){if(!window.confirm(tr('确认删除？此操作无法撤销。','Delete permanently?')))return; if(commit({...state,[k]:state[k].filter(x=>x.id!==id)})){close();render()}}
function applyTheme(){let k=state.settings.theme;if(k==='system')k=matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light';const p=palettes[k]||palettes.meadow;['bg','paper','ink','muted','line','accent','deep','tint','on'].forEach((n,i)=>document.documentElement.style.setProperty('--'+n,p[i]));document.documentElement.style.colorScheme=k==='dark'?'dark':'light';const ff={system:'system-ui,-apple-system,sans-serif',sans:'Arial,"Noto Sans",sans-serif',serif:'Georgia,"Noto Serif",serif',rounded:'ui-rounded,"Trebuchet MS",system-ui,sans-serif',mono:'ui-monospace,monospace'};document.documentElement.style.setProperty('--font',ff[state.settings.font]);document.documentElement.style.setProperty('--scale',{small:.91,normal:1,large:1.12}[state.settings.size]);document.documentElement.lang=english()?'en':'zh-CN';try{native?.bars(p[0],k==='dark')}catch{}}
matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change',()=>{if(state.settings.theme==='system')applyTheme()});
const btn=(label,act,id='',cls='secondary',ico='')=>'<button type="button" class="'+cls+'" data-act="'+act+'" data-id="'+esc(id)+'">'+(ico?icon(ico)+' ':'')+esc(label)+'</button>';
const primary=(label,act,id='',ico='plus')=>btn(label,act,id,'primary',ico);
function heading(title,label='',act='',id=''){return '<div class="heading"><h2>'+esc(title)+'</h2>'+(label?(act?btn(label,act,id,'link'):'<span class="meta">'+esc(label)+'</span>'):'')+'</div>'}
function top(title,sub='',back=false,extra=''){return '<header class="top">'+(back?btn('','back','','back','back'):'')+'<div style="flex:1;min-width:0"><h1>'+esc(title)+'</h1>'+(sub?'<p>'+esc(sub)+'</p>':'')+'</div>'+extra+'</header>'}
function nav(){const items=[['home','home',tr('今日','Today')],['notes','book',tr('笔记','Notes')],['tasks','task',tr('待办','Tasks')],['lab','lab',tr('实验','Lab')]];return '<nav class="nav" aria-label="'+tr('主导航','Main navigation')+'">'+items.map(([p,i,t])=>'<button data-act="nav" data-id="'+p+'" class="'+(ui.page===p?'active':'')+'" aria-current="'+(ui.page===p?'page':'false')+'">'+icon(i)+'<span>'+esc(t)+'</span></button>').join('')+'</nav>'}
const blank=(text,i='file')=>'<div class="empty">'+icon(i)+'<div>'+esc(text)+'</div></div>';
function seg(k,label,v){return '<div class="metric"><div class="line"><span>'+esc(label)+'</span><span class="m">'+(v==null?'—':v+'/10')+'</span></div><div class="seg '+k+'">'+Array.from({length:10},(_,i)=>'<i class="'+(v!=null&&i<v?'on':'')+'"></i>').join('')+'</div></div>'}
function taskStatus(status){
 return {
  todo:tr('待开始','To do'),'in-progress':tr('进行中','In progress'),
  review:tr('待审核','Review'),done:tr('已完成','Done')
 }[status];
}
function taskListName(list){
 return list==='inbox'?tr('收件箱','Inbox'):cat(list);
}
function taskRing(subtasks){
 const total=subtasks.length;
 if(!total)return '';
 const done=subtasks.filter(s=>s.done).length;
 const label=done+'/'+total;
 const circle=(length,start,style)=>'<circle class="'+style+'" cx="20" cy="20" r="16" pathLength="100" stroke-dasharray="'+length+' 100" transform="rotate('+(-90+start*3.6)+' 20 20)"/>';
 let tracks;
 if(total>12){
  tracks=circle(100,0,'track')+(done?circle(100*done/total,0,'filled'):'');
 }else{
  const section=100/total,gap=total===1?0:Math.min(3,section/5);
  tracks=[...subtasks].sort((a,b)=>Number(b.done)-Number(a.done))
   .map((s,i)=>circle(section-gap,i*section,s.done?'filled':'track')).join('');
 }
 return '<span class="task-ring" role="img" aria-label="'+esc(tr('子任务 ','Subtasks ')+label)+'"><svg viewBox="0 0 40 40" aria-hidden="true">'+tracks+'</svg><span aria-hidden="true">'+label+'</span></span>';
}
function taskRow(t){
 return '<div class="row task-row"><input type="checkbox" class="check" aria-label="'+esc(tr('完成 ','Complete ')+t.title)+'" data-task="'+esc(t.id)+'" '+(t.done?'checked':'')+'>'+
  '<button class="text task-detail" data-act="editTask" data-id="'+esc(t.id)+'"><strong class="title">'+(t.important?'★ ':'')+esc(t.title)+'</strong>'+
  (t.summary?'<span class="task-summary meta">'+esc(t.summary)+'</span>':'')+
  '<span class="status-tag '+t.status+'">'+taskStatus(t.status)+'</span></button>'+taskRing(t.subtasks)+'</div>';
}
function recRow(r){return '<button class="row" data-act="recordDetail" data-id="'+esc(r.id)+'"><span class="lead">'+icon('clock')+'</span><div class="text"><div class="title">'+esc(r.text.slice(0,80)||tr('状态记录','Check-in'))+'</div><div class="meta">'+esc(cat(r.category))+' · '+esc(dmy(r.date))+'</div></div><span class="chev">›</span></button>'}
function expRow(e){return '<button class="row" data-act="experiment" data-id="'+esc(e.id)+'"><span class="lead">'+icon('lab')+'</span><div class="text"><div class="title">'+esc(e.title)+'</div><div class="meta">'+esc(statusName(e.status))+' · '+e.observations.length+' '+tr('条观察','observations')+'</div></div><span class="chev">›</span></button>'}
function statusName(s){return ({active:tr('观察中','Active'),paused:tr('已暂停','Paused'),done:tr('已结束','Completed')})[s]}
function home(){const today=M.dateKey(),todayRecords=M.recentRecords(state.records);let vals={};for(const r of [...todayRecords].reverse())Object.assign(vals,r.metrics);let tasks=state.tasks.filter(t=>!t.due||t.due===today),done=tasks.filter(t=>t.done).length,exp=state.experiments.find(e=>e.status==='active');const has=Object.keys(vals).length>0;const hello=state.settings.name?tr('你好，','Hi, ')+state.settings.name:tr('今天，照顾好自己','Take care today');
return top(hello,new Date().toLocaleDateString(english()?'en-US':'zh-CN',{month:'long',day:'numeric',weekday:'long'}),false,'<button class="gear" data-act="settings" aria-label="'+tr('设置','Settings')+'">'+icon('gear')+'</button>')+
'<section class="card hero"><div class="line"><h2>'+tr('今日状态','Today’s status')+'</h2><span class="pill">'+tr('主观自评','Self-reported')+'</span></div><div class="hero-head"><div class="heart">♥</div><div><h3>'+tr(has?'今日已记录':'尚未记录',has?'Checked in':'No check-in yet')+'</h3><span class="m">'+tr('状态不是医学评分','Not a medical score')+'</span></div></div>'+seg('',''+tr('身体感受','Body'),vals.body)+seg('gold',tr('精力','Energy'),vals.energy)+seg('green',tr('心情','Mood'),vals.mood)+'</section>'+
primary(tr('记一笔','Quick note'),'newNote')+' '+btn(tr('状态自评','Rate status'),'newRecord')+heading(tr('今日任务','Today’s tasks'),done+' / '+tasks.length,'nav','tasks')+'<div class="card">'+(tasks.length?tasks.slice(0,3).map(taskRow).join(''):blank(tr('今天还没有任务','No tasks today'),'task'))+'</div>'+
heading(tr('健康实验','Health experiments'),tr('全部','All'),'nav','lab')+'<div class="card">'+(exp?expRow(exp):blank(tr('建立一个观察实验，记录真实变化','Start a personal observation'),'lab'))+'</div>'+
heading(tr('近期记录','Recent records'),tr('全部','All'),'timeline')+'<div class="card">'+(state.records.length?sorted(state.records).slice(0,3).map(recRow).join(''):blank(tr('记录从今天开始','Your timeline starts here'),'clock'))+'</div>'}
function folderName(f){return f.name||(f.defaultTopic?cat(f.defaultTopic):tr('未命名目录','Unnamed folder'))}
function orderedFolders(parent){return state.folders.filter(f=>f.parent===parent).sort((a,b)=>a.order-b.order||folderName(a).localeCompare(folderName(b)))}
function noteTitle(n){return n.title||n.body.trim().split('\n')[0].slice(0,80)||tr('无标题','Untitled')}
function folderCount(id){return state.notes.filter(n=>n.folder===id).length}
function folderCard(f){
 return '<button class="folder b-'+f.color+'" data-act="folder" data-id="'+esc(f.id)+'">'+
  '<div class="folder-preview"><div class="paper1"></div><div class="paper2"><i></i><i></i><i></i></div><div class="folder-symbol">'+icon(f.icon)+'</div></div>'+
  '<strong>'+esc(folderName(f))+'</strong><div class="meta">'+folderCount(f.id)+' '+tr('个文件','files')+'</div></button>';
}
function propertyText(p,value){
 if(value===undefined)return '';
 if(p.type==='number')return String(value)+(p.unit?' '+p.unit:'');
 if(p.type==='checkbox')return value?tr('是','Yes'):tr('否','No');
 if(p.type==='relation')return noteTitle(get('notes',value)||{title:'',body:''});
 return Array.isArray(value)?value.join(', '):String(value);
}
function matchingNotes(notes){
 const query=ui.search.trim().toLocaleLowerCase();
 const definition=get('propertyDefinitions',ui.noteSort);
 const filtered=notes.filter(n=>
  (!ui.noteTag||n.tags.includes(ui.noteTag))&&(!ui.propertyFilter||Object.hasOwn(n.properties,ui.propertyFilter))&&
  (!query||[n.title,n.body,...n.tags,...state.propertyDefinitions.map(p=>propertyText(p,n.properties[p.id]))]
   .some(value=>value.toLocaleLowerCase().includes(query))));
 return filtered.sort((a,b)=>{
  if(ui.noteSort==='title')return noteTitle(a).localeCompare(noteTitle(b));
  if(ui.noteSort==='created')return b.created.localeCompare(a.created);
  if(definition){
   const x=a.properties[definition.id],y=b.properties[definition.id];
   if(x===undefined||y===undefined)return Number(x===undefined)-Number(y===undefined);
   return definition.type==='number'?x-y:propertyText(definition,x).localeCompare(propertyText(definition,y));
  }
  return b.date.localeCompare(a.date);
 });
}
function noteRow(n){
 return '<button class="row" data-act="note" data-id="'+esc(n.id)+'"><span class="lead">'+icon(n.attachments.length?'file':'book')+
  '</span><div class="text"><div class="title">'+esc(noteTitle(n))+'</div>'+
  (n.body?'<div class="note-preview meta">'+esc(n.body)+'</div>':'')+'<div class="meta">'+esc(dmy(n.date))+
  (n.tags.length?' · '+esc(n.tags.join(', ')):'')+
  (n.attachments.length?' · '+n.attachments.length+' '+tr('附件','files'):'')+'</div></div><span class="chev">›</span></button>';
}
function propertyTable(notes){
 return '<div class="property-table" role="region" aria-label="'+tr('笔记属性表','Note properties')+'" tabindex="0"><table><thead><tr><th>'+tr('标题','Title')+
  '</th>'+state.propertyDefinitions.map(p=>'<th>'+esc(p.name)+'</th>').join('')+'</tr></thead><tbody>'+
  notes.map(n=>'<tr><th scope="row">'+btn(noteTitle(n),'note',n.id,'link')+'</th>'+
   state.propertyDefinitions.map(p=>'<td>'+esc(propertyText(p,n.properties[p.id]))+'</td>').join('')+'</tr>').join('')+'</tbody></table></div>';
}
function folderDrawer(){
 const folderTree=parent=>orderedFolders(parent).map(f=>{
  const nested=orderedFolders(f.id).length>0;
  const open=ui.expandedFolders.has(f.id);
  return '<li><div class="drawer-row">'+(nested?'<button type="button" class="secondary tree-toggle" data-act="toggleFolder" data-id="'+esc(f.id)+'" aria-expanded="'+open+'" aria-label="'+esc(folderName(f))+'">'+(open?'−':'+')+'</button>':'')+
   btn(folderName(f)+' · '+folderCount(f.id),'folder',f.id,'link')+'</div>'+
   (nested&&open?'<ul>'+folderTree(f.id)+'</ul>':'')+'</li>';
 }).join('');
 return '<div class="drawer-shade" data-act="closeDrawer"></div><aside class="note-drawer" aria-label="'+tr('目录','Folders')+'"><div class="line"><h2>'+tr('目录','Folders')+'</h2>'+
  btn('×','closeDrawer','','close')+'</div><div class="drawer-actions">'+
  btn(tr('目录卡片','Folder cards'),'notesRoot')+
  [['all',tr('全部笔记','All notes')],['inbox',tr('未分类','Inbox')],['favorite',tr('收藏','Favorites')]]
   .map(([id,label])=>btn(label,'noteSmart',id)).join('')+
  '</div><ul>'+folderTree(null)+'</ul>'+btn(tr('新建文件夹','New folder'),'newFolder')+'</aside>';
}
function notesPage(){
 const folder=ui.folder?get('folders',ui.folder):null;
 const root=!folder&&!ui.noteSmart;
 const children=orderedFolders(folder?.id??null);
 const scope=state.notes.filter(n=>folder?n.folder===folder.id:ui.noteSmart==='inbox'?n.folder===null:ui.noteSmart==='favorite'?n.favorite:true);
 const notes=matchingNotes(scope);
 const title=folder?folderName(folder):({all:tr('全部笔记','All notes'),inbox:tr('未分类','Inbox'),favorite:tr('收藏','Favorites')})[ui.noteSmart]||tr('健康笔记','Health notes');
 const search='<div class="search">'+icon('search')+'<input id="search" aria-label="'+tr('搜索笔记','Search notes')+'" placeholder="'+tr('搜索笔记','Search notes')+'" value="'+esc(ui.search)+'"></div>';
 const controls='<details class="note-filters" '+(ui.filtersOpen?'open':'')+'><summary>'+tr('筛选、排序与视图','Filters, sort and view')+'</summary><div class="task-controls">'+
  choice(tr('排序','Sort'),'note-sort',[[ 'recent',tr('最近更新','Recently updated')],['created',tr('创建时间','Created date')],['title',tr('标题','Title')],...state.propertyDefinitions.map(p=>[p.id,p.name])],ui.noteSort)+
  choice(tr('标签','Tag'),'note-tag',[[ '',tr('全部标签','All tags')],...[...new Set(scope.flatMap(n=>n.tags))].sort().map(tag=>[tag,tag])],ui.noteTag)+
  choice(tr('有属性值','Has property value'),'property-filter',[[ '',tr('所有笔记','All notes')],...state.propertyDefinitions.map(p=>[p.id,p.name])],ui.propertyFilter)+
  choice(tr('视图','View'),'note-layout',[['list',tr('列表','List')],['properties',tr('属性','Properties')]],ui.noteLayout)+
  '</div>'+btn(tr('新建属性定义','New property'),'newProperty')+'</details>';
 const head='<header class="top">'+(root?'':btn('','back','','back','back'))+'<div class="note-heading"><h1>'+
  btn(title,'toggleDrawer','','heading-button')+'</h1><div class="meta">'+scope.length+' '+tr('个文件','files')+'</div></div>'+
  primary(tr('新建笔记','New note'),'newNote')+'</header>';
 const manage=folder?'<div class="actions">'+btn(tr('管理目录','Manage folder'),'renameFolder',folder.id)+btn(tr('新建子文件夹','New subfolder'),'newFolder')+'</div>':'';
 const topic=folder?.defaultTopic;
 const tabs=topic?'<div class="tabs">'+['notes','records','tasks'].map((view,i)=>btn(
  [tr('文件','Files'),tr('记录','Records'),tr('待办','Tasks')][i],'topicView',view,ui.view===view?'active':'')).join('')+'</div>':'';
 let content;
 if(topic&&ui.view==='records'){
  const records=sorted(state.records.filter(r=>r.category===topic));
  content='<div class="card">'+(records.length?records.map(recRow).join(''):blank(tr('还没有记录','No records')))+'</div>';
 }else if(topic&&ui.view==='tasks'){
  const tasks=state.tasks.filter(t=>t.category===topic);
  content='<div class="card">'+(tasks.length?tasks.map(taskRow).join(''):blank(tr('还没有待办','No tasks')))+'</div>';
 }else{
  const cards=(root||folder)&&children.length&&!ui.search?'<div class="folder-grid">'+children.map(folderCard).join('')+'</div>':'';
  const results=root&&!ui.search&&!ui.noteTag&&!ui.propertyFilter&&ui.noteLayout==='list'?notes.slice(0,3):notes;
  content=search+controls+cards+(root&&!ui.search?heading(tr('最近文件','Recent files')):'')+
   '<div id="searchResults" class="card">'+(results.length?(ui.noteLayout==='properties'?propertyTable(results):results.map(noteRow).join('')):
   blank(tr('没有符合条件的笔记','No matching notes')))+'</div>'+manage;
 }
 return head+tabs+content+(ui.drawer?folderDrawer():'');
}
function tasksPage(){
 const today=M.dateKey();
 const tasks=state.tasks.filter(t=>(ui.taskList==='all'||t.list===ui.taskList)&&
  (ui.taskFilter!=='today'||!t.due||t.due===today)&&
  (ui.taskStatus==='all'||t.status===ui.taskStatus));
 const listOptions=[['all',tr('全部列表','All lists')],...['inbox',...M.categories].map(k=>[k,taskListName(k)])];
 return top(tr('待办','Tasks'))+
  '<div class="task-controls">'+choice(tr('列表','List'),'task-list',listOptions,ui.taskList)+
  choice(tr('状态','Status'),'task-status',[['all',tr('全部状态','All statuses')],...M.taskStatuses.map(s=>[s,taskStatus(s)])],ui.taskStatus)+'</div>'+
  '<div class="tabs">'+[['all',tr('全部','All')],['today',tr('今天','Today')]].map(([k,l])=>btn(l,'taskFilter',k,ui.taskFilter===k?'active':'')).join('')+'</div>'+
  '<div class="card">'+(tasks.length?tasks.map(taskRow).join(''):blank(tr('暂无任务','No tasks'),'task'))+'</div>'+
  '<button class="primary task-add" data-act="newTask" aria-label="'+tr('新建待办','New task')+'" type="button">'+icon('plus')+'</button>';
}
function labPage(){return top(tr('健康实验室','Health Lab'),tr('记录、观察，再调整计划。','Observe, reflect, adjust.'))+primary(tr('新建实验','New experiment'),'newExperiment')+'<div class="card">'+(state.experiments.length?state.experiments.map(expRow).join(''):blank(tr('从一个低风险的日常观察开始','Start a low-risk daily observation'),'lab'))+'</div><div class="muted-note">'+tr('数据是观察，不是诊断；不要据此自行停药或进行危险干预。','Observations are not diagnoses. Avoid risky interventions or changing medication without professional guidance.')+'</div>'}
function experimentPage(e){const obs=sorted(e.observations).reverse(),last=obs.slice(-10),abs=Math.max(1,...last.map(x=>Math.abs(x.value)));let chart=last.length?'<div class="chart">'+last.map(o=>'<div class="point" title="'+esc(o.value+' '+e.unit)+'"><span>'+esc(o.value)+'</span><div class="bar '+(o.value<0?'negative':'')+'" style="height:'+Math.max(3,Math.abs(o.value)/abs*88)+'px"></div><span>'+esc(dmy(o.date))+'</span></div>').join('')+'</div>':blank(tr('还没有观察数据','No observations yet'),'lab');return top(e.title,statusName(e.status),true,btn(tr('编辑','Edit'),'editExperiment',e.id,'link'))+'<div class="card hero"><div class="line"><span class="pill">'+esc(statusName(e.status))+'</span><span class="m">'+obs.length+' '+tr('条记录','records')+'</span></div><h2 style="margin:10px 0">'+esc(e.question||tr('观察问题','Observation'))+'</h2><div class="m">'+tr('计划','Plan')+'</div><div class="note-text">'+esc(e.plan||tr('没有计划','No plan'))+'</div></div>'+primary(tr('添加观察','Add observation'),'newObs',e.id)+heading(tr('观测趋势','Observation trend'))+'<div class="card"><div class="line"><strong>'+esc(e.metric)+'</strong><span class="m">'+esc(e.unit)+'</span></div>'+chart+'<div class="meta">'+tr('仅显示已记录数值；未记录不视为零。','Only recorded values are shown; missing is not zero.')+'</div></div>'+heading(tr('原始观察','Observations'))+'<div class="card">'+(obs.length?[...obs].reverse().map(o=>'<div class="row"><div class="text"><div class="title">'+esc(o.value+' '+e.unit)+'</div><div class="meta">'+esc(dmy(o.date))+' · '+esc(o.source)+'</div><div class="wrap">'+esc(o.note)+'</div></div>'+btn(tr('删除','Delete'),'delObs',e.id+'|'+o.id,'link danger')+'</div>').join(''):blank(tr('暂无观察','No observations')))+'</div>'+heading(tr('计划版本','Plan history'),tr('调整','Revise'),'revisePlan',e.id)+'<div class="card">'+(e.history.length?[...e.history].reverse().map(h=>'<div class="row"><div class="text"><div class="title">'+esc(dmy(h.date))+'</div><div class="note-text">'+esc(h.plan)+'</div><div class="meta">'+esc(h.reason)+'</div></div></div>').join(''):blank(tr('暂无调整历史','No plan revisions')))+'</div>'+btn(tr('导出此实验给 AI','Export this experiment for AI'),'exportExp',e.id,'secondary')+' '+btn(tr('删除实验','Delete experiment'),'delExperiment',e.id,'secondary danger')}
function settingsPage(){if(ui.settings==='fonts'){let fs={system:tr('系统默认','System default'),sans:tr('无衬线','Sans-serif'),serif:tr('衬线','Serif'),rounded:tr('圆体风格','Rounded'),mono:tr('等宽','Monospace')};return top(tr('字体与字号','Fonts & size'),tr('按系统可用字体回退','Fallback to available device fonts'),true)+'<div class="card">'+Object.entries(fs).map(([k,v])=>'<button class="row" data-act="setFont" data-id="'+k+'"><div class="text" style="font-family:'+({system:'system-ui',sans:'Arial,sans-serif',serif:'Georgia,serif',rounded:'ui-rounded,system-ui',mono:'monospace'}[k])+'"><div class="title">'+esc(v)+'</div><div class="meta">LifeLab · '+tr('健康笔记','Health notes')+'</div></div><span>'+ (state.settings.font===k?'✓':'○')+'</span></button>').join('')+'</div>'+heading(tr('字号','Text size'))+'<div class="tabs">'+[['small',tr('小','Small')],['normal',tr('标准','Standard')],['large',tr('大','Large')]].map(([k,v])=>btn(v,'setSize',k,state.settings.size===k?'active':'')).join('')+'</div>'}
if(ui.settings==='language')return top(tr('语言','Language'),'',true)+'<div class="card">'+[['system',tr('跟随系统','System')],['zh','简体中文'],['en','English']].map(([k,v])=>'<button class="row" data-act="setLang" data-id="'+k+'"><span class="text title">'+esc(v)+'</span><span>'+(state.settings.lang===k?'✓':'○')+'</span></button>').join('')+'</div><div class="muted-note">'+tr('未来可扩展更多语言；目前支持简体中文和英语。','More languages can be added; currently Simplified Chinese and English.')+'</div>';
return top(tr('设置','Settings'),tr('你的健康笔记，由你掌控。','Your notes, your choices.'),true)+heading(tr('主题','Theme'))+'<div class="theme-grid">'+Object.entries(themeList).map(([k,t])=>'<button class="theme-choice '+(state.settings.theme===k?'active':'')+'" data-act="setTheme" data-id="'+k+'"><div class="mini" style="background:'+t[2]+'"><i style="background:'+t[4]+'"></i><b style="background:'+t[3]+'"></b></div><div class="theme-name"><span>'+esc(t[english()?1:0])+'</span><span>'+(state.settings.theme===k?'✓':'')+'</span></div></button>').join('')+'</div>'+heading(tr('外观与语言','Appearance & language'))+'<div class="card">'+settingRow(tr('字体与字号','Fonts & size'),'fonts',state.settings.size)+settingRow(tr('语言','Language'),'language',state.settings.lang==='system'?tr('跟随系统','System'):state.settings.lang==='zh'?'简体中文':'English')+settingRow(tr('称呼','Display name'),'profile',state.settings.name||tr('未填写','Not set'))+'</div>'+heading(tr('数据与隐私','Data & privacy'))+'<div class="card">'+settingRow(tr('导出完整备份','Export complete backup'),'backup','JSON')+settingRow(tr('恢复备份','Restore backup'),'restore','JSON')+settingRow(tr('AI 协作','AI handoff'),'ai',tr('手动分享','Manual'))+'</div><div class="muted-note">'+tr('本应用无需账号，不具有联网权限。数据在手机应用私有存储中，备份文件未额外加密。请自行妥善保管。','No account or internet permission. Data stays in app-private storage. Exported backups are not additionally encrypted; keep them safe.')+'</div><p class="meta">LifeLab v0.2.0 · '+tr('个人测试版','Personal test build')+'</p>'}
function settingRow(label,act,value){return '<button class="row settings-row" data-act="'+act+'"><span class="text title">'+esc(label)+'</span><span class="meta">'+esc(value)+'</span><span class="chev">›</span></button>'}
function render(){applyTheme();let content='',noNav=false;if(readFailure){content=top(tr('存储无法读取','Storage unreadable'))+'<div class="card">'+tr('为保护原始数据，已停止写入。请保留应用并联系开发者。','Writes are disabled to protect existing data. Keep the app installed and contact the developer.')+'</div>';noNav=true}else if(ui.page==='settings'){content=settingsPage();noNav=true}else if(ui.page==='home')content=home();else if(ui.page==='notes')content=notesPage();else if(ui.page==='tasks')content=tasksPage();else if(ui.page==='lab'){const e=ui.exp?get('experiments',ui.exp):null;content=e?experimentPage(e):labPage()}else if(ui.page==='timeline')content=top(tr('健康时间线','Health timeline'),'',true)+'<div class="card">'+(state.records.length?sorted(state.records).map(recRow).join(''):blank(tr('暂无记录','No records')))+'</div>'+primary(tr('新建记录','New record'),'newRecord');app.className=noNav?'no-nav':'';app.innerHTML=content+(noNav||ui.page==='timeline'?'':nav())}
function show(title,body,onSubmit=null){let token=++modalToken;modal.innerHTML='<div class="modal-wrap"><section class="sheet" role="dialog" aria-modal="true"><div class="line"><h2>'+esc(title)+'</h2><button class="close" type="button" data-act="close" aria-label="'+tr('关闭','Close')+'">×</button></div><form id="dialogForm">'+body+'<div class="error" id="dialogError" role="alert"></div>'+(onSubmit?'<button class="primary" type="submit">'+tr('保存','Save')+'</button>':'')+'</form></section></div>';if(onSubmit)modal.querySelector('form').addEventListener('submit',async e=>{e.preventDefault();let sb=e.target.querySelector('[type=submit]');sb.disabled=true;try{let success=await onSubmit(new FormData(e.target),e.target);if(success&&modalToken===token){close();render();notify(tr('已保存','Saved'))}}catch(err){let el=document.querySelector('#dialogError');if(el)el.textContent=err.message||tr('操作失败','Operation failed')}finally{sb.disabled=false}})}
function close(){modalToken++;modal.innerHTML=''}
const field=(label,name,value='',type='text',extra='')=>'<label class="field">'+esc(label)+'<input type="'+type+'" name="'+name+'" value="'+esc(value)+'" '+extra+'></label>';
const area=(label,name,value='',extra='')=>'<label class="field">'+esc(label)+'<textarea name="'+name+'" '+extra+'>'+esc(value)+'</textarea></label>';
const categoryField=c=>'<label class="field">'+tr('专题','Topic')+'<select name="category">'+M.categories.map(k=>'<option value="'+k+'" '+(c===k?'selected':'')+'>'+esc(cat(k))+'</option>').join('')+'</select></label>';
function sourceLabel(source){
 return {self:tr('自报','Self-reported'),measured:tr('实测','Measured'),'ai-suggestion':tr('AI 建议','AI suggestion'),
  'ai-confirmed':tr('已审核 AI 草稿','Reviewed AI draft'),unspecified:tr('旧版来源未标注','Legacy source unspecified')}[source]||source;
}
function commaList(value){return [...new Set(String(value??'').split(/[,，\n]/).map(x=>x.trim()).filter(Boolean))]}
function propertyField(p,value,note){
 const name='property-'+p.id,label=p.name+(p.type==='number'&&p.unit?' ('+p.unit+')':''),empty=['',tr('未填写','Not set')];
 switch(p.type){
  case 'number':return field(label,name,value??'','number','step="any"');
  case 'date':return field(label,name,value??'','date');
  case 'select':return choice(label,name,[empty,...p.options.map(o=>[o,o])],value??'');
  case 'multi':return choice(label,name,p.options.map(o=>[o,o]),value??[],true);
  case 'checkbox':return choice(label,name,[empty,['true',tr('已勾选','Checked')],['false',tr('未勾选','Unchecked')]],value===undefined?'':String(value));
  case 'relation':return choice(label,name,[empty,...state.notes.filter(x=>x.id!==note?.id).map(x=>[x.id,noteTitle(x)])],value??'');
  case 'tags':return field(label,name,value?.join(', ')??'','text','maxlength="10000"');
  default:return field(label,name,value??'','text','maxlength="10000"');
 }
}
function readProperties(fd){
 const properties=Object.create(null);
 for(const p of state.propertyDefinitions){
  const key='property-'+p.id,raw=String(fd.get(key)??'');
  if(!raw.trim())continue;
  const value=p.type==='multi'?fd.getAll(key):p.type==='tags'?commaList(raw):p.type==='number'?Number(raw):p.type==='checkbox'?raw==='true':raw;
  if(!M.validProperty(p,value,new Set(state.notes.map(n=>n.id))))throw Error(tr('无效属性值','Invalid property value')+': '+p.name);
  properties[p.id]=value;
 }
 return properties;
}
function editProperty(){
 const labels=[tr('文本','Text'),tr('数值','Number'),tr('日期','Date'),tr('单选','Single select'),tr('多选','Multi-select'),tr('复选','Checkbox'),tr('标签','Tags'),tr('关联笔记','Related note')];
 show(tr('新建属性定义','New property'),
  field(tr('属性名称','Property name'),'name','','text','required maxlength="100"')+
  choice(tr('类型','Type'),'type',M.propertyTypes.map((k,i)=>[k,labels[i]]),'text')+
  field(tr('单位','Unit'),'unit','','text','maxlength="30"')+
  area(tr('选项（逗号或换行分隔）','Options (comma or newline separated)'),'options','','maxlength="10000"'),
  fd=>{
   const name=String(fd.get('name')).trim(),type=String(fd.get('type'));
   if(!name)throw Error(tr('请输入名称','Enter a name'));
   const options=['select','multi'].includes(type)?commaList(fd.get('options')):[];
   if(['select','multi'].includes(type)&&!options.length)throw Error(tr('请添加至少一个选项','Add at least one option'));
   return insert('propertyDefinitions',{id:M.uid(),name,type,options,unit:type==='number'?String(fd.get('unit')).trim():''});
  });
 const form=modal.querySelector('form');
 function sync(){
  form.elements.unit.closest('label').hidden=form.elements.type.value!=='number';
  form.elements.options.closest('label').hidden=!['select','multi'].includes(form.elements.type.value);
 }
 form.elements.type.addEventListener('change',sync);
 sync();
}
function editNote(n=null){
 const attachments=[...(n?.attachments||[])],folder=n?n.folder:ui.folder;
 const properties='<details class="note-properties"><summary>'+tr('属性与整理','Properties and organization')+'</summary>'+
  field(tr('标题','Title'),'title',n?.title??'','text','maxlength="300"')+
  choice(tr('目录','Folder'),'folder',folderChoices(),folder??'')+
  field(tr('标签（逗号分隔）','Tags (comma separated)'),'tags',n?.tags.join(', ')??'','text','maxlength="10000"')+
  choice(tr('来源','Source'),'source',M.sourceTypes.map(source=>[source,sourceLabel(source)]),n?.source??'self')+
  checkbox(tr('收藏','Favorite'),'favorite',n?.favorite)+
  state.propertyDefinitions.map(p=>propertyField(p,n?.properties[p.id],n)).join('')+'</details>';
 show(n?tr('编辑笔记','Edit note'):tr('新建笔记','New note'),
  area(tr('正文 · 支持 Markdown','Body · Markdown supported'),'body',n?.body??'','maxlength="100000" rows="7"')+properties+
  '<label class="field">'+tr('添加附件（PDF、图片、文本）','Add files (PDF, images, text)')+
  '<input type="file" name="attachments" multiple accept="application/pdf,image/*,text/plain,text/markdown"></label><div id="attachList"></div>',
  async(fd,form)=>{
   const title=String(fd.get('title')).trim(),body=String(fd.get('body')),files=[...form.elements.attachments.files];
   if(!title&&!body.trim()&&!attachments.length&&!files.length)throw Error(tr('写点内容或添加附件','Write something or add an attachment'));
   const nextFiles=[...attachments];
   for(const file of files){
    if(file.size>8*1024*1024)throw Error(tr('单个附件上限 8 MB','File limit is 8 MB'));
    const mime=file.type||(/\.md$/i.test(file.name)?'text/markdown':/\.txt$/i.test(file.name)?'text/plain':'application/octet-stream');
    const data=await new Promise((resolve,reject)=>{
     const reader=new FileReader();
     reader.onload=()=>resolve(String(reader.result).split(',')[1]);
     reader.onerror=reject;
     reader.readAsDataURL(file);
    });
    const attachment={name:file.name,mime,data};
    if(!M.validAttachment(attachment))throw Error(tr('不支持此附件','Unsupported attachment'));
    nextFiles.push(attachment);
   }
   const nextFolder=String(fd.get('folder')||'')||null;
   const category=get('folders',nextFolder)?.category??n?.category??null;
   const next={...(n||M.createNote(title,body,category)),title,body,category,date:M.now(),folder:nextFolder,
    attachments:nextFiles,source:String(fd.get('source')),favorite:fd.has('favorite'),tags:commaList(fd.get('tags')),
    properties:readProperties(fd),scopes:M.mergeScopes(n?.scopes??[],M.folderScopes(state.folders,n?.folder),M.folderScopes(state.folders,nextFolder),M.topicScope(category))};
   return n?replace('notes',n.id,next):insert('notes',next);
  });
 const form=modal.querySelector('form'),list=form.querySelector('#attachList');
 const draw=()=>{list.innerHTML=attachments.map((a,i)=>'<div class="file">'+icon('file')+'<span>'+esc(a.name)+'</span><button type="button" data-remove-index="'+i+'">'+tr('移除','Remove')+'</button></div>').join('')};
 list.addEventListener('click',event=>{const button=event.target.closest('[data-remove-index]');if(button){attachments.splice(Number(button.dataset.removeIndex),1);draw()}});
 draw();
 if(!n)form.elements.body.focus();
}
function renderMarkdown(input){
 const inline=value=>esc(value).replace(/(?:\x60([^\x60]+)\x60)|(?:\*\*([^*]+)\*\*)|(?:\*([^*]+)\*)/g,
  (_,code,strong,em)=>code!==undefined?'<code>'+code+'</code>':strong!==undefined?'<strong>'+strong+'</strong>':'<em>'+em+'</em>');
 let code=null,list='',out='';
 for(const line of input.split(/\r?\n/)){
  if(line.startsWith('\x60\x60\x60')){
   if(list){out+='</'+list+'>';list='';}
   if(code===null)code=[];else{out+='<pre><code>'+esc(code.join('\n'))+'</code></pre>';code=null;}
   continue;
  }
  if(code!==null){code.push(line);continue;}
  const item=line.match(/^\s*(?:([-*])|(\d+\.))\s+(.+)$/),nextList=item?(item[1]?'ul':'ol'):'';
  if(list!==nextList){if(list)out+='</'+list+'>';list=nextList;if(list)out+='<'+list+'>';}
  if(item){out+='<li>'+inline(item[3])+'</li>';continue;}
  const heading=line.match(/^(#{1,4})\s+(.+)$/);
  if(heading){const level=Math.min(6,heading[1].length+2);out+='<h'+level+'>'+inline(heading[2])+'</h'+level+'>';}
  else if(line.startsWith('> '))out+='<blockquote>'+inline(line.slice(2))+'</blockquote>';
  else if(line.trim())out+='<div>'+inline(line)+'</div>';
  else out+='<br>';
 }
 if(list)out+='</'+list+'>';
 if(code!==null)out+='<pre><code>'+esc(code.join('\n'))+'</code></pre>';
 return out;
}
function noteDetail(n){
 if(!n)return;
 const sensitive=M.mergeScopes(n.scopes,M.folderScopes(state.folders,n.folder));
 const rows=state.propertyDefinitions.filter(p=>Object.hasOwn(n.properties,p.id)).map(p=>'<div class="line"><strong>'+esc(p.name)+'</strong>'+
  (p.type==='relation'?btn(propertyText(p,n.properties[p.id]),'note',n.properties[p.id],'link'):'<span>'+esc(propertyText(p,n.properties[p.id]))+'</span>')+'</div>').join('');
 show(noteTitle(n),'<div class="meta">'+esc(dmy(n.date))+' · '+esc(sourceLabel(n.source))+'</div>'+
  (sensitive.length?'<div class="meta">'+sensitive.map(s=>s==='mental'?tr('心理资料','Mental health'):tr('医疗资料','Medical')).join(' · ')+'</div>':'')+
  '<div class="note-text note-body markdown">'+(n.body?renderMarkdown(n.body):'')+'</div>'+
  '<details><summary>'+tr('属性','Properties')+'</summary>'+(n.tags.length?'<p>'+esc(n.tags.join(', '))+'</p>':'')+rows+'</details>'+
  n.attachments.map((a,i)=>'<button class="row" type="button" data-act="openAttachment" data-id="'+esc(n.id+'|'+i)+'">'+icon('file')+
   '<span class="text">'+esc(a.name)+'</span><span>›</span></button>').join('')+
  '<div class="actions">'+btn(tr('编辑','Edit'),'editNote',n.id)+btn(n.favorite?tr('取消收藏','Remove favorite'):tr('收藏','Favorite'),'favoriteNote',n.id)+
  btn(tr('删除','Delete'),'delNote',n.id,'secondary danger')+'</div>');
}
function removeNote(id){
 if(!confirm(tr('确认删除这篇笔记？','Delete this note?')))return;
 const links=state.propertyDefinitions.filter(p=>p.type==='relation');
 const notes=state.notes.filter(n=>n.id!==id).map(n=>{
  if(!links.some(p=>n.properties[p.id]===id))return n;
  const properties={...n.properties};
  for(const p of links)if(properties[p.id]===id)delete properties[p.id];
  return {...n,properties};
 });
 if(commit({...state,notes})){close();render();}
}
function openNoteFile(note,index){
 const file=note?.attachments[index];
 if(!file)return;
 if(M.mergeScopes(note.scopes,M.folderScopes(state.folders,note.folder)).length&&
    !confirm(tr('此附件含敏感资料。允许交给系统文件查看器打开？','This is a sensitive attachment. Allow the system viewer to open it?')))return;
 if(native){native.openAttachment(file.name,file.mime,file.data);return;}
 const link=document.createElement('a');
 link.href='data:'+file.mime+';base64,'+file.data;
 link.download=file.name;
 link.click();
}
function editRecord(r=null,c='body'){show(r?tr('编辑记录','Edit record'):tr('快速记录','Quick check-in'),categoryField(r?.category||c)+area(tr('今天的观察','Your observation'),'text',r?.text||'','maxlength="100000"')+['body','energy','mood'].map((k,i)=>field([tr('身体感受（选填 0–10）','Body (optional 0–10)'),tr('精力（选填 0–10）','Energy (optional 0–10)'),tr('心情（选填 0–10）','Mood (optional 0–10)')][i],k,r?.metrics[k]??'','number','min="0" max="10" step="1"')).join(''),fd=>{let metrics={};for(let k of ['body','energy','mood'])if(fd.get(k)!=='')metrics[k]=Number(fd.get(k));let text=String(fd.get('text')).trim();if(!text&&!Object.keys(metrics).length)throw Error(tr('请填写观察或至少一个状态','Add an observation or a rating'));let val=r?{...r,text,metrics,category:String(fd.get('category'))}:M.createRecord(text,String(fd.get('category')),metrics);return r?replace('records',r.id,val):insert('records',val)})}
function choice(label,name,options,selected,multiple=false){
 const selections=multiple?selected:[selected];
 return '<label class="field">'+esc(label)+'<select name="'+esc(name)+'"'+(multiple?' multiple':'')+'>'+
  options.map(([key,value])=>'<option value="'+esc(key)+'" '+(selections.includes(key)?'selected':'')+'>'+esc(value)+'</option>').join('')+'</select></label>';
}
function checkbox(label,name,checked){
 return '<label class="inline-check"><input type="checkbox" name="'+esc(name)+'" '+(checked?'checked':'')+'>'+esc(label)+'</label>';
}
function editTask(t=null,list='inbox'){
 const advanced=field(tr('日期','Date'),'due',t?.due??'','date')+
  checkbox(tr('标为重要','Mark important'),'important',t?.important)+
  area(tr('详细正文','Details'),'body',t?.body??'','maxlength="100000"');
 const subtasks='<section class="subtask-editor"><h3>'+tr('子任务','Subtasks')+'</h3><div id="subtaskRows"></div>'+
  '<button class="secondary" type="button" id="addSubtask">'+tr('添加子任务','Add subtask')+'</button></section>';
 show(t?tr('待办详情','Task details'):tr('新建待办','New task'),
  field(tr('标题','Title'),'title',t?.title??'','text','required maxlength="300"')+
  (t?field(tr('摘要','Summary'),'summary',t.summary,'text','maxlength="300"')+
   choice(tr('状态','Status'),'status',M.taskStatuses.map(s=>[s,taskStatus(s)]),t.status)+
   choice(tr('列表','List'),'list',['inbox',...M.categories].map(k=>[k,taskListName(k)]),t.list)+advanced+subtasks+
   btn(tr('删除待办','Delete task'),'delTask',t.id,'secondary danger'):
   '<details><summary>'+tr('日期、重要标记与备注','Date, importance and notes')+'</summary>'+advanced+'</details>'),
  (fd,form)=>{
   const title=String(fd.get('title')).trim();
   if(!title)throw Error(tr('请输入标题','Enter a title'));
   const target=t?String(fd.get('list')):list;
   const category=M.categories.includes(target)?target:null;
   const draft=t||M.createTask(title,category,'',target);
   const subitems=Array.from(form.querySelectorAll('[data-subtask]'),row=>({
    id:row.dataset.subtask,title:row.querySelector('input[type=text]').value.trim(),
    done:row.querySelector('input[type=checkbox]').checked
   }));
   if(subitems.some(s=>!s.title))throw Error(tr('请输入子任务标题','Enter each subtask title'));
   const result=M.withStatus({...draft,title,category,list:target,due:String(fd.get('due')??''),
    summary:t?String(fd.get('summary')):'',body:String(fd.get('body')??''),important:fd.has('important'),subtasks:subitems,
    scopes:M.mergeScopes(draft.scopes,M.topicScope(category))
   },t?String(fd.get('status')):'todo');
   return t?replace('tasks',t.id,result):insert('tasks',result);
  });
 const form=modal.querySelector('form');
 if(!t){form.elements.title.focus();return;}
 const rows=form.querySelector('#subtaskRows');
 function append(subtask){
  const row=document.createElement('div');
  row.dataset.subtask=subtask.id;
  row.className='subtask-row';
  row.innerHTML='<input type="checkbox" aria-label="'+tr('完成子任务','Complete subtask')+'" '+(subtask.done?'checked':'')+'>'+
   '<input type="text" maxlength="300" aria-label="'+tr('子任务标题','Subtask title')+'" value="'+esc(subtask.title)+'">'+
   [['up','↑',tr('上移','Move up')],['down','↓',tr('下移','Move down')],['remove','×',tr('删除子任务','Remove subtask')]]
    .map(([action,mark,hint])=>'<button type="button" data-sub-action="'+action+'" aria-label="'+hint+'">'+mark+'</button>').join('');
  rows.append(row);
  return row;
 }
 t.subtasks.forEach(append);
 form.querySelector('#addSubtask').addEventListener('click',()=>{
  if(rows.children.length<1000)append({id:M.uid(),title:'',done:false}).querySelector('input[type=text]').focus();
 });
 rows.addEventListener('click',event=>{
  const button=event.target.closest('[data-sub-action]');
  if(!button)return;
  const row=button.closest('[data-subtask]');
  if(button.dataset.subAction==='remove')row.remove();
  if(button.dataset.subAction==='up'&&row.previousElementSibling)rows.insertBefore(row,row.previousElementSibling);
  if(button.dataset.subAction==='down'&&row.nextElementSibling)rows.insertBefore(row.nextElementSibling,row);
 });
}
function editExperiment(e=null){show(e?tr('编辑实验','Edit experiment'):tr('新建实验','New experiment'),field(tr('名称','Name'),'title',e?.title||'','text','required maxlength="300"')+area(tr('观察问题 / 假设','Question / hypothesis'),'question',e?.question||'')+area(tr('行动计划','Plan'),'plan',e?.plan||'')+field(tr('观测指标','Metric'),'metric',e?.metric||'','text','required maxlength="100"')+field(tr('单位（如 分、分钟）','Unit (e.g. score, min)'),'unit',e?.unit||'','text','maxlength="30"')+(e?'<label class="field">'+tr('状态','Status')+'<select name="status">'+['active','paused','done'].map(k=>'<option value="'+k+'" '+(e.status===k?'selected':'')+'>'+esc(statusName(k))+'</option>').join('')+'</select></label>':''),fd=>{let title=String(fd.get('title')).trim(),metric=String(fd.get('metric')).trim(),unit=String(fd.get('unit')).trim(),plan=String(fd.get('plan')),question=String(fd.get('question'));if(!title||!metric)throw Error(tr('名称和指标必填','Name and metric required'));if(e&&e.observations.length&&(metric!==e.metric||unit!==e.unit))throw Error(tr('已有观察时不能更改指标和单位；请新建实验','Create a new experiment to change a recorded metric or unit'));let val=e?{...(e.plan!==plan?M.updatePlan(e,plan,tr('编辑计划','Edited plan')):e),title,question,metric,unit,status:String(fd.get('status'))}:M.createExperiment(title,question,plan,metric,unit);if(e)return replace('experiments',e.id,val);if(insert('experiments',val)){ui.exp=val.id;return true}return false})}
function newObs(e){show(tr('添加观察','Add observation'),field(e.metric+(e.unit?' ('+e.unit+')':''),'value','','number','required step="any"')+area(tr('原始观察','Observation note'),'note',''),fd=>{let value=Number(fd.get('value'));if(!Number.isFinite(value)||fd.get('value')==='')throw Error(tr('请输入有效数值','Enter a valid number'));return replace('experiments',e.id,{...e,observations:[...e.observations,M.observation(value,String(fd.get('note')))]})})}
function folderChoices(excluded=new Set(),rootLabel=tr('未分类','Inbox')){
 const listing=parent=>orderedFolders(parent).flatMap(f=>{
  if(excluded.has(f.id))return [];
  return [[f.id,folderPath(f)],...listing(f.id)];
 });
 return [['',rootLabel],...listing(null)];
}
function folderPath(folder){
 const names=[folderName(folder)];
 let parent=get('folders',folder.parent);
 while(parent){names.unshift(folderName(parent));parent=get('folders',parent.parent);}
 return names.join(' / ');
}
function editFolder(f=null){
 const parent=f?f.parent:ui.folder;
 const blocked=f?M.descendants(state.folders,f.id):new Set();
 const colorLabels=[tr('青绿','Green'),tr('淡紫','Lavender'),tr('暖黄','Yellow'),tr('粉色','Pink'),tr('雾蓝','Blue'),tr('米色','Sand')];
 const iconLabels=[tr('文件夹','Folder'),tr('图书','Book'),tr('心形','Heart'),tr('趋势','Trend'),tr('文件','File'),tr('时钟','Clock')];
 const order=f?.order??Math.max(-1,...orderedFolders(parent).map(x=>x.order))+1;
 show(f?tr('管理目录','Manage folder'):tr('新建文件夹','New folder'),
  field(tr('名称','Name'),'name',f?folderName(f):'','text','required maxlength="100"')+
  choice(tr('上级目录','Parent folder'),'parent',folderChoices(blocked,tr('根目录','Root')),parent??'')+
  field(tr('排序位置','Sort position'),'order',order,'number','required step="1"')+
  choice(tr('颜色','Color'),'color',M.folderColors.map((c,i)=>[c,colorLabels[i]]),f?.color??'body')+
  choice(tr('图标','Icon'),'icon',M.folderIcons.map((c,i)=>[c,iconLabels[i]]),f?.icon??'folder')+
  (f?btn(tr('删除目录','Delete folder'),'deleteFolder',f.id,'secondary danger'):''),
  fd=>{
   const name=String(fd.get('name')).trim(),parent=String(fd.get('parent')||'')||null;
   if(!name||blocked.has(parent))throw Error(tr('请输入有效名称与上级目录','Enter a valid name and parent folder'));
   const info={name,parent,order:Number(fd.get('order')),color:String(fd.get('color')),icon:String(fd.get('icon')),
    scopes:M.mergeScopes(f?M.folderScopes(state.folders,f.id):[],M.folderScopes(state.folders,parent))};
   return f?replace('folders',f.id,{...f,...info}):
    insert('folders',{id:M.uid(),date:M.now(),category:get('folders',parent)?.category??'body',...info});
  });
}
function deleteFolder(id){
 const f=get('folders',id);
 if(!f)return;
 const affected=folderCount(id)>0||orderedFolders(id).length>0;
 const prompt=affected?
  tr('删除这个目录，将文件和子目录移至上级？根目录中的文件会进入未分类。','Delete this folder and move its files and subfolders up? Files at the root move to Inbox.'):
  tr('删除这个空目录？','Delete this empty folder?');
 if(!confirm(prompt))return;
 const scopes=M.folderScopes(state.folders,id);
 const notes=state.notes.map(n=>n.folder===id?{...n,folder:f.parent,scopes:M.mergeScopes(n.scopes,scopes)}:n);
 const folders=state.folders.filter(x=>x.id!==id).map(x=>x.parent===id?{...x,parent:f.parent,scopes:M.mergeScopes(x.scopes,scopes)}:x);
 if(commit({...state,notes,folders})){close();ui.folder=f.parent;ui.category=get('folders',f.parent)?.category??null;render();}
}
function openFolder(id){
 const f=get('folders',id);
 if(!f)return;
 for(let x=f;x;x=get('folders',x.parent))ui.expandedFolders.add(x.id);
 Object.assign(ui,{page:'notes',folder:id,category:f.category,noteSmart:null,view:'notes',search:'',noteTag:'',propertyFilter:'',drawer:false});
 render();
 window.scrollTo(0,0);
}
function exportJSON(name,obj){let s=JSON.stringify(obj,null,2);if(native)native.exportFile(name,s);else{let a=document.createElement('a');a.href=URL.createObjectURL(new Blob([s],{type:'application/json'}));a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000)}}
function importFile(mode){importMode=mode;if(native)native.importFile();else{let input=document.createElement('input');input.type='file';input.accept='application/json,.json';input.onchange=async()=>{if(input.files[0])window.nativeResult('import',await input.files[0].text())};input.click()}}
window.nativeResult=(kind,payload)=>{if(kind==='error'){notify(payload);return}if(kind==='exported'){notify(tr('已导出','Exported'));return}if(kind!=='import')return;pendingImport=null;
if(importMode==='draft'){try{let d=JSON.parse(payload);if(!d||typeof d.text!=='string'||d.text.length>100000||!M.categories.includes(d.category))throw Error();show(tr('审核 AI 记录草稿','Review AI draft'),categoryField(d.category)+
   area(tr('请核实原始描述再保存','Verify the description before saving'),'text',d.text,'required maxlength="100000"')+
   checkbox(tr('仅批准此次心理记录写入','Approve this mental health entry only'),'approve-mental',false)+
   checkbox(tr('仅批准此次医疗记录写入','Approve this medical entry only'),'approve-medical',false),fd=>{
    const category=String(fd.get('category')),description=String(fd.get('text'));
    if(!description.trim())throw Error(tr('请输入观察内容','Enter an observation'));
    if(M.topicScope(category).some(scope=>!fd.has('approve-'+scope)))throw Error(tr('请单独批准本次敏感写入','Approve this sensitive write separately'));
    return insert('records',{...M.createRecord(description,category,{}),source:'ai-confirmed'});
   });
   const form=modal.querySelector('form');
   const syncConsent=()=>{
    const current=M.topicScope(form.elements.category.value);
    for(const scope of M.scopes){
     const check=form.elements['approve-'+scope];
     check.checked=false;
     check.closest('label').hidden=!current.includes(scope);
    }
   };
   form.elements.category.addEventListener('change',syncConsent);
   syncConsent()}catch{notify(tr('草稿格式无效','Invalid draft format'))}return}
try{const n=M.parse(payload);show(tr('恢复备份','Restore backup'),'<p>'+tr('将替换当前全部数据。请先导出现有备份。','This replaces all local data. Export your current backup first.')+'</p><div class="card">'+n.notes.length+' '+tr('笔记','notes')+' · '+n.records.length+' '+tr('记录','records')+' · '+n.tasks.length+' '+tr('任务','tasks')+'</div>'+btn(tr('确认恢复','Confirm restore'),'confirmImport','','primary'));pendingImport=n}catch{notify(tr('备份无效或版本不兼容','Invalid or incompatible backup'))}};
let pendingImport=null;
function aiPage(){show(tr('AI 协作','AI handoff'),'<div class="muted-note">'+tr('本版不连接在线 AI 或 MCP。你可以显式导出单个实验供其他 AI 分析，或导入 AI 生成的记录草稿。请只分享需要的数据；医疗与心理笔记默认不导出给 AI。','No live AI or MCP connection in this version. Export a selected experiment or import an AI draft explicitly. Share only what is necessary.')+'</div><p>'+tr('记录草稿格式','Draft format')+'</p><pre style="white-space:pre-wrap;overflow-wrap:anywhere">{ "category": "body", "text": "..." }</pre>'+primary(tr('导入 AI 记录草稿','Import AI record draft'),'importDraft'))}
function go(p){close();ui.page=p;ui.exp=null;ui.category=null;ui.folder=null;ui.noteSmart=null;ui.noteTag='';ui.propertyFilter='';ui.drawer=false;ui.view='notes';ui.search='';window.scrollTo(0,0);render()}
window.appBack=()=>{
 if(modal.innerHTML){close();return true;}
 if(ui.drawer){ui.drawer=false;render();return true;}
 if(ui.page==='settings'){
  if(ui.settings!=='main'){ui.settings='main';render();}else go('home');
 }else if(ui.page==='notes'&&(ui.folder||ui.noteSmart)){
  const parent=get('folders',ui.folder)?.parent;
  if(parent)openFolder(parent);else go('notes');
 }else if(ui.page==='lab'&&ui.exp){
  ui.exp=null;
  render();
 }else if(ui.page!=='home')go('home');
 else return false;
 return true;
};
document.addEventListener('click',e=>{const b=e.target.closest('[data-act]');if(!b)return;e.preventDefault();const a=b.dataset.act,id=b.dataset.id||'';switch(a){
case 'nav':go(id);break;case 'back':window.appBack();break;case 'close':close();break;case 'timeline':go('timeline');break;case 'settings':go('settings');ui.settings='main';render();break;case 'notesRoot':go('notes');break;case 'category':{const f=state.folders.find(x=>x.defaultTopic===id);if(f)openFolder(f.id);break}
 case 'folder':openFolder(id);break;
 case 'topicView':ui.view=id;render();break;
 case 'newFolder':editFolder();break;
 case 'renameFolder':editFolder(get('folders',id));break;
 case 'deleteFolder':deleteFolder(id);break;
 case 'toggleDrawer':ui.drawer=!ui.drawer;render();if(ui.drawer)document.querySelector('.note-drawer button')?.focus();break;
 case 'closeDrawer':ui.drawer=false;render();document.querySelector('.heading-button')?.focus();break;
 case 'toggleFolder':if(ui.expandedFolders.has(id))ui.expandedFolders.delete(id);else ui.expandedFolders.add(id);render();break;
 case 'noteSmart':Object.assign(ui,{noteSmart:id,folder:null,category:null,search:'',noteTag:'',propertyFilter:'',drawer:false,view:'notes'});render();break;
 case 'newProperty':editProperty();break;
 case 'newNote':editNote();break;case 'note':noteDetail(get('notes',id));break;case 'editNote':editNote(get('notes',id));break;case 'delNote':removeNote(id);break;case 'favoriteNote':{const n=get('notes',id);if(n&&replace('notes',id,{...n,favorite:!n.favorite})){render();noteDetail(get('notes',id))}break}
case 'openAttachment':{const split=id.lastIndexOf('|');openNoteFile(get('notes',id.slice(0,split)),Number(id.slice(split+1)));break}
case 'newRecord':editRecord(null,id||ui.category||'body');break;case 'recordDetail':{let r=get('records',id);show(tr('观察记录','Record'),'<div class="meta">'+esc(cat(r.category))+' · '+esc(dmy(r.date))+' · '+esc(sourceLabel(r.source||'unspecified'))+'</div><div class="note-text">'+esc(r.text)+'</div><div class="card">'+Object.entries(r.metrics).map(([k,v])=>'<div class="line"><span>'+esc({body:tr('身体感受','Body'),energy:tr('精力','Energy'),mood:tr('心情','Mood')}[k])+'</span><strong>'+v+'/10</strong></div>').join('')+'</div>'+btn(tr('编辑','Edit'),'editRecord',r.id)+' '+btn(tr('删除','Delete'),'delRecord',r.id,'secondary danger'));break}
case 'editRecord':editRecord(get('records',id));break;case 'delRecord':del('records',id);break;case 'taskFilter':ui.taskFilter=id;render();break;case 'newTask':editTask(null,id||(ui.taskList==='all'?'inbox':ui.taskList));break;case 'editTask':editTask(get('tasks',id));break;case 'delTask':del('tasks',id);break;
case 'newExperiment':editExperiment();break;case 'experiment':ui.exp=id;render();window.scrollTo(0,0);break;case 'editExperiment':editExperiment(get('experiments',id));break;case 'newObs':newObs(get('experiments',id));break;case 'delObs':{let [eid,oid]=id.split('|'),x=get('experiments',eid);if(confirm(tr('删除此观察？','Delete observation?'))&&replace('experiments',eid,{...x,observations:x.observations.filter(o=>o.id!==oid)}))render();break}
case 'revisePlan':{let x=get('experiments',id);show(tr('调整计划','Revise plan'),area(tr('新计划','New plan'),'plan',x.plan)+area(tr('调整原因','Reason'),'reason','','required'),fd=>replace('experiments',x.id,M.updatePlan(x,String(fd.get('plan')),String(fd.get('reason')))));break}
case 'delExperiment':if(confirm(tr('删除实验及其观察？','Delete experiment and observations?'))&&commit({...state,experiments:state.experiments.filter(x=>x.id!==id)})){ui.exp=null;render()}break;
case 'setTheme':case 'setFont':case 'setSize':case 'setLang':{let k={setTheme:'theme',setFont:'font',setSize:'size',setLang:'lang'}[a];if(commit({...state,settings:{...state.settings,[k]:id}}))render();break}
case 'fonts':case 'language':ui.settings=a;render();break;case 'profile':show(tr('称呼','Display name'),field(tr('名称','Name'),'name',state.settings.name,'text','maxlength="60"'),fd=>commit({...state,settings:{...state.settings,name:String(fd.get('name')).trim()}}));break;
case 'backup':if(confirm(tr('备份包含私人健康资料且未加密。确定导出？','Backup contains private health information and is not encrypted. Export?')))exportJSON('LifeLab-backup-'+M.dateKey()+'.json',state);break;case 'restore':pendingImport=null;importFile('backup');break;case 'confirmImport':if(pendingImport&&commit(pendingImport,'restore')){pendingImport=null;close();go('home');notify(tr('恢复完成','Restored'))}break;case 'ai':aiPage();break;case 'importDraft':close();importFile('draft');break;case 'exportExp':if(confirm(tr('只导出此实验的计划与观察；分享前请检查敏感信息。','Export only this experiment. Review sensitive information before sharing.')))exportJSON('LifeLab-experiment-'+M.dateKey()+'.json',{type:'lifelab-experiment',experiment:get('experiments',id)});break;}});
document.addEventListener('change',e=>{const noteControls={'note-sort':'noteSort','note-tag':'noteTag','property-filter':'propertyFilter','note-layout':'noteLayout'};if(Object.hasOwn(noteControls,e.target.name)){ui[noteControls[e.target.name]]=e.target.value;ui.filtersOpen=true;render();return}if(e.target.name==='task-list'){ui.taskList=e.target.value;render();return}if(e.target.name==='task-status'){ui.taskStatus=e.target.value;render();return}if(e.target.matches('[data-task]')){let t=get('tasks',e.target.dataset.task);if(t&&replace('tasks',t.id,M.withStatus(t,e.target.checked?'done':'todo')))render();else e.target.checked=!e.target.checked}});
document.addEventListener('input',e=>{if(e.target.id==='search'){ui.search=e.target.value;let cursor=e.target.selectionStart;render();let el=document.querySelector('#search');el.focus();try{el.setSelectionRange(cursor,cursor)}catch{}}});

let drawerGesture=null;
document.addEventListener('touchstart',event=>{
 const p=event.touches[0];
 drawerGesture=event.touches.length===1&&ui.page==='notes'&&!modal.innerHTML&&p.clientX>28&&p.clientX<innerWidth-28&&
  !event.target.closest?.('input, select, textarea, .property-table')?{x:p.clientX,y:p.clientY}:null;
},{passive:true});
document.addEventListener('touchcancel',()=>{drawerGesture=null},{passive:true});
document.addEventListener('touchend',event=>{
 if(!drawerGesture)return;
 const p=event.changedTouches[0],dx=p.clientX-drawerGesture.x,dy=p.clientY-drawerGesture.y;
 drawerGesture=null;
 if(Math.abs(dx)<65||Math.abs(dx)<1.6*Math.abs(dy))return;
 if((dx>0&&!ui.drawer)||(dx<0&&ui.drawer)){ui.drawer=dx>0;render();}
},{passive:true});

render();

})();
