(function(root,factory){const m=factory();if(typeof module==='object')module.exports=m;else root.LifeModel=m})(typeof globalThis==='object'?globalThis:this,()=>{
 const categories=['body','mind','fitness','nutrition','sleep','medical'];
 const themes=['meadow','light','dark','blue','pink','yellow','system'];
 const fonts=['system','sans','serif','rounded','mono'];
 const uid=()=>globalThis.crypto?.randomUUID?.()||Date.now().toString(36)+Math.random().toString(36).slice(2);
 const now=()=>new Date().toISOString();
 const dateKey=(d=new Date())=>[d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
 const legacyFresh=()=>({version:1,notes:[],folders:[],records:[],tasks:[],experiments:[],settings:{theme:'meadow',font:'system',size:'normal',lang:'system',name:''}});
 const isText=(x,max=100000)=>typeof x==='string'&&x.length<=max;
 const isObj=x=>x&&typeof x==='object'&&!Array.isArray(x);
 const validAttachment=a=>isObj(a)&&isText(a.name,256)&&isText(a.mime,80)&&/^(application\/pdf|image\/[a-zA-Z0-9.+-]+|text\/(plain|markdown))$/.test(a.mime)&&isText(a.data,12*1024*1024)&&/^[A-Za-z0-9+/]*={0,2}$/.test(a.data);
 const basic=x=>isObj(x)&&isText(x.id,128)&&isText(x.date,40);
 const finite=v=>typeof v==='number'&&Number.isFinite(v);
 function validateLegacy(d){
  if(!isObj(d)||d.version!==1||!isObj(d.settings))throw new Error('invalid-version');
  if(!('folders' in d))d={...d,folders:[]};for(const k of ['notes','folders','records','tasks','experiments'])if(!Array.isArray(d[k])||d[k].length>50000)throw new Error('invalid-collection');
  const unique=a=>new Set(a.map(x=>x.id)).size===a.length;
  if(!d.folders.every(f=>basic(f)&&isText(f.name,100)&&categories.includes(f.category)&&(f.parent===null||isText(f.parent,128)))||!unique(d.folders))throw new Error('invalid-folders');
  const fm=new Map(d.folders.map(f=>[f.id,f]));for(const f of d.folders){let p=f.parent;const seen=new Set([f.id]);while(p!==null){const v=fm.get(p);if(!v||v.category!==f.category||seen.has(p))throw new Error('invalid-folder-tree');seen.add(p);p=v.parent;}}

  if(!d.notes.every(n=>basic(n)&&isText(n.title,300)&&isText(n.body)&&categories.includes(n.category)&&Array.isArray(n.attachments)&&n.attachments.every(validAttachment)&&(n.folder==null||fm.get(n.folder)?.category===n.category))||!unique(d.notes))throw new Error('invalid-notes');
  if(!d.records.every(r=>basic(r)&&isText(r.text)&&categories.includes(r.category)&&isObj(r.metrics)&&Object.values(r.metrics).every(v=>finite(v)&&v>=0&&v<=10)&&Object.keys(r.metrics).every(k=>['body','energy','mood'].includes(k)))||!unique(d.records))throw new Error('invalid-records');
  if(!d.tasks.every(t=>basic(t)&&isText(t.title,300)&&typeof t.done==='boolean'&&categories.includes(t.category)&&isText(t.due,20))||!unique(d.tasks))throw new Error('invalid-tasks');
  if(!d.experiments.every(e=>basic(e)&&isText(e.title,300)&&isText(e.question)&&isText(e.plan)&&isText(e.metric,100)&&isText(e.unit,30)&&['active','paused','done'].includes(e.status)&&Array.isArray(e.observations)&&e.observations.every(o=>basic(o)&&finite(o.value)&&isText(o.note)&&isText(o.source,50))&&Array.isArray(e.history)&&e.history.every(h=>isObj(h)&&isText(h.date,40)&&isText(h.plan)&&isText(h.reason)))||!unique(d.experiments))throw new Error('invalid-experiments');
  if(!themes.includes(d.settings.theme)||!fonts.includes(d.settings.font)||!['small','normal','large'].includes(d.settings.size)||!['system','zh','en'].includes(d.settings.lang)||!isText(d.settings.name,60))throw new Error('invalid-settings');
  return d;
 }

 const taskStatuses = ['todo', 'in-progress', 'review', 'done'];
 const scopes = ['mental', 'medical'];
 const sourceTypes = ['self', 'measured', 'ai-suggestion', 'ai-confirmed', 'unspecified'];
 const propertyTypes = ['text', 'number', 'date', 'select', 'multi', 'checkbox', 'tags', 'relation'];
 const folderIcons = ['folder', 'book', 'heart', 'lab', 'file', 'clock'];
 const folderColors = ['body', 'mind', 'fitness', 'nutrition', 'sleep', 'medical'];
 const topicScope = category => category === 'mind' ? ['mental'] : category === 'medical' ? ['medical'] : [];
 const unique = xs => new Set(xs).size === xs.length;
 const scopeList = xs => Array.isArray(xs) && unique(xs) && xs.every(s => scopes.includes(s));
 const mergeScopes = (...lists) => [...new Set(lists.flat())];
 const isId = id => isText(id,128) && id.length > 0;
 const validDate = value => isText(value,10) && /^\d{4}-\d{2}-\d{2}$/.test(value) &&
   !Number.isNaN(Date.parse(value)) && new Date(value).toISOString().slice(0,10) === value;
 const stringList = (xs,max=100) => Array.isArray(xs) && xs.length <= 100 && unique(xs) &&
   xs.every(x => isText(x,max) && x.trim().length > 0);

 function initialize(old = legacyFresh()) {
   const taken = new Set(old.folders.map(f => f.id));
   const topics = Object.fromEntries(categories.map(category => {
     let id = 'topic-' + category;
     while (taken.has(id)) id += '-';
     taken.add(id);
     return [category,id];
   }));
   return {
     ...old,
     version:2,
     folders:[...categories.map((category,order) => ({
       id:topics[category],date:'1970-01-01T00:00:00.000Z',name:'',category,parent:null,
       defaultTopic:category,color:category,icon:'folder',order,scopes:topicScope(category),
     })), ...old.folders.map((f,order) => ({
       ...f,parent:f.parent ?? topics[f.category],order,color:f.category,icon:'folder',scopes:topicScope(f.category),
     }))],
     notes:old.notes.map(n => ({
       ...n,folder:n.folder ?? topics[n.category],created:n.created ?? n.date,source:n.source ?? 'unspecified',
       tags:n.tags ?? [],properties:n.properties ?? {},favorite:n.favorite ?? false,scopes:topicScope(n.category),
     })),
     tasks:old.tasks.map(t => ({
       ...t,status:t.done ? 'done' : 'todo',summary:t.summary ?? '',body:t.body ?? '',
       important:t.important ?? false,subtasks:t.subtasks ?? [],list:t.list ?? t.category,scopes:topicScope(t.category),
     })),
     propertyDefinitions:[],
   };
 }

 const version = 3;
 const maxBytes = 48*1024*1024;
 const listColors = folderColors;
 const listIcons = ['folder','book','sun','code','fitness','coins','inbox','heart','clock','lab'];
 function migrateV2(old) {
   const ids = new Set(['inbox',...categories,...old.tasks.map(t=>t.list)]);
   const taskLists = [...ids].map((id,order)=>({
     id, name: id==='inbox'||categories.includes(id)?'':id.slice(0,100), color:categories.includes(id)?id:'body',
     icon:id==='inbox'?'inbox':'folder', order,
   }));
   return {...old,version,taskLists,tasks:old.tasks.map(t=>({...t,
     favorite:t.favorite??t.important, deadline:t.deadline??'', plannedTime:t.plannedTime??'', deadlineTime:t.deadlineTime??'',
   }))};
 }
 function fresh() { return migrateV2(initialize()); }

 function folderScopes(folders,id) {
   let current = folders.find(f => f.id === id);
   const found = [];
   while (current) {
     found.push(...current.scopes);
     current = folders.find(f => f.id === current.parent);
   }
   return mergeScopes(found);
 }

 function descendants(folders,id) {
   const ids = new Set([id]);
   for (;;) {
     const count = ids.size;
     for (const f of folders) if (ids.has(f.parent)) ids.add(f.id);
     if (ids.size === count) return ids;
   }
 }

 function validate(d) {
   if (!isObj(d) || ![2,version].includes(d.version)) throw new Error('invalid-version');
   validateLegacy({...d,version:1,notes:[],folders:[],tasks:[]});
   for (const key of ['folders','notes','tasks','propertyDefinitions']) {
     if (!Array.isArray(d[key]) || d[key].length > 50000) throw new Error('invalid-collection');
     const ids = d[key].map(item => item?.id);
     if (!ids.every(isId) || !unique(ids)) throw new Error('invalid-ids');
   }
   const fm = new Map(d.folders.map(f => [f.id,f]));
   for (const f of d.folders) {
     if (!basic(f) || !isText(f.name,100) ||
         (f.defaultTopic != null && !categories.includes(f.defaultTopic)) ||
         !categories.includes(f.category) || !scopeList(f.scopes) ||
         !folderColors.includes(f.color) || !folderIcons.includes(f.icon) || !Number.isSafeInteger(f.order) ||
         !(f.parent === null || fm.has(f.parent))) throw new Error('invalid-folder');
   }
   const checked = new Set();
   for (const f of d.folders) {
     const trail = new Set();
     for (let current=f; current && !checked.has(current.id); current=fm.get(current.parent)) {
       if (trail.has(current.id)) throw new Error('invalid-folder-tree');
       trail.add(current.id);
     }
     for (const id of trail) checked.add(id);
   }
   const definitions = new Map(d.propertyDefinitions.map(p => [p.id,p]));
   for (const p of d.propertyDefinitions) {
     if (!isText(p.name,100) || !p.name.trim() || !propertyTypes.includes(p.type) ||
         !isText(p.unit,30) || !stringList(p.options)) throw new Error('invalid-property-definition');
   }
   const noteIds = new Set(d.notes.map(n => n.id));
   for (const n of d.notes) {
     if (!basic(n) || !isText(n.title,300) || typeof n.body!=='string' || !isText(n.created,40) ||
         ![null,...categories].includes(n.category) || !(n.folder === null || fm.has(n.folder)) ||
         !Array.isArray(n.attachments) || !n.attachments.every(validAttachment) ||
         !sourceTypes.includes(n.source) || !stringList(n.tags) || !isObj(n.properties) ||
         typeof n.favorite !== 'boolean' || !scopeList(n.scopes) ||
         !topicScope(n.category).every(s => n.scopes.includes(s))) throw new Error('invalid-note');
     for (const [id,value] of Object.entries(n.properties)) {
       const p = definitions.get(id);
       if (!p || !validProperty(p,value,noteIds)) throw new Error('invalid-property-value');
     }
   }
   const taskLists=d.version===version?d.taskLists:null;
   if(d.version===version && (!Array.isArray(taskLists)||taskLists.length>50000||
      !taskLists.every(l=>isObj(l)&&isId(l.id)&&isText(l.name,100)&&listColors.includes(l.color)&&listIcons.includes(l.icon)&&Number.isSafeInteger(l.order))||
      !unique(taskLists.map(l=>l.id))||!taskLists.some(l=>l.id==='inbox')))throw new Error('invalid-task-lists');
   const listIds=new Set(taskLists?.map(l=>l.id));
   for (const t of d.tasks) {
     if (!basic(t) || !isText(t.title,300) || ![null,...categories].includes(t.category) ||
         !(t.due === '' || isText(t.due,20)) || !taskStatuses.includes(t.status) || t.done !== (t.status === 'done') ||
         (d.version===version ? typeof t.summary!=='string' || typeof t.body!=='string' || !listIds.has(t.list) || typeof t.favorite!=='boolean' || ![t.deadline].every(v=>v===''||validDate(v)) || ![t.plannedTime,t.deadlineTime].every(v=>v===''||/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(v)) : !isText(t.summary,300)||!isText(t.body)) ||
         typeof t.important !== 'boolean' || !isId(t.list) ||
         !scopeList(t.scopes) || !Array.isArray(t.subtasks) || t.subtasks.length > 1000 ||
         !t.subtasks.every(s => isObj(s) && isId(s.id) && isText(s.title,300) && s.title.trim() && typeof s.done === 'boolean') ||
         !unique(t.subtasks.map(s => s.id))) throw new Error('invalid-task');
   }
   return d;
 }

 function validProperty(p,value,noteIds) {
   switch (p.type) {
     case 'text': return isText(value,10000);
     case 'number': return finite(value);
     case 'date': return validDate(value);
     case 'select': return p.options.includes(value);
     case 'multi': return stringList(value) && value.every(x => p.options.includes(x));
     case 'checkbox': return typeof value === 'boolean';
     case 'tags': return stringList(value);
     case 'relation': return noteIds.has(value);
     default: return false;
   }
 }

 function parse(s) {
   const raw = JSON.parse(s.replace(/^\uFEFF/,''));
   if (raw?.version === 1) return validate(migrateV2(validate(initialize(validateLegacy(raw)))));
   if (raw?.version === 2) return validate(migrateV2(validate(raw)));
   return validate(raw);
 }
 function stateWith(current,key,value) { return validate({...current,[key]:value}); }
 function createNote(title,body,category=null,attachments=[],folder=null) {
   const date = now();
   return {id:uid(),date,created:date,title,body,category,attachments,folder,
     favorite:false,tags:[],properties:{},source:'self',scopes:topicScope(category)};
 }
 function createTask(title,category=null,due='',list='inbox') {
   return {id:uid(),date:now(),title,category,due,list,done:false,status:'todo',
     summary:'',body:'',important:false,favorite:false,deadline:'',plannedTime:'',deadlineTime:'',subtasks:[],scopes:topicScope(category)};
 }
 function withStatus(task,status) { return {...task,status,done:status === 'done'}; }

 function createRecord(text,category,metrics={}){return {id:uid(),date:now(),text,category,metrics,source:'self'}}
 function createExperiment(title,question,plan,metric,unit){return {id:uid(),date:now(),title,question,plan,metric,unit,status:'active',observations:[],history:[]}}
 function observation(value,note,source='self'){if(!finite(value))throw new Error('invalid-value');return {id:uid(),date:now(),value,note,source}}
 function updatePlan(e,plan,reason){return {...e,plan,history:[...e.history,{date:now(),plan:e.plan,reason}]}}
 function recentRecords(records,today=dateKey()){return records.filter(r=>dateKey(new Date(r.date))===today).sort((a,b)=>b.date.localeCompare(a.date))}
 return {version,maxBytes,listColors,listIcons,categories,themes,fonts,uid,now,dateKey,fresh,validate,parse,stateWith,createNote,createRecord,createTask,createExperiment,observation,updatePlan,recentRecords,validAttachment,taskStatuses,withStatus,scopes,topicScope,mergeScopes,folderScopes,descendants,folderIcons,folderColors,sourceTypes,propertyTypes,validProperty};
});
