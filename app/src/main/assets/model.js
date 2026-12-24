(function(root,factory){const m=factory();if(typeof module==='object')module.exports=m;else root.LifeModel=m})(typeof globalThis==='object'?globalThis:this,()=>{
 const categories=['body','mind','fitness','nutrition','sleep','medical'];
 const themes=['meadow','light','dark','blue','pink','yellow','system'];
 const fonts=['system','sans','serif','rounded','mono'];
 const uid=()=>globalThis.crypto?.randomUUID?.()||Date.now().toString(36)+Math.random().toString(36).slice(2);
 const now=()=>new Date().toISOString();
 const dateKey=(d=new Date())=>[d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
 const fresh=()=>({version:1,notes:[],folders:[],records:[],tasks:[],experiments:[],settings:{theme:'meadow',font:'system',size:'normal',lang:'system',name:''}});
 const isText=(x,max=100000)=>typeof x==='string'&&x.length<=max;
 const isObj=x=>x&&typeof x==='object'&&!Array.isArray(x);
 const validAttachment=a=>isObj(a)&&isText(a.name,256)&&isText(a.mime,80)&&/^(application\/pdf|image\/[a-zA-Z0-9.+-]+|text\/(plain|markdown))$/.test(a.mime)&&isText(a.data,12*1024*1024)&&/^[A-Za-z0-9+/]*={0,2}$/.test(a.data);
 const basic=x=>isObj(x)&&isText(x.id,128)&&isText(x.date,40);
 const finite=v=>typeof v==='number'&&Number.isFinite(v);
 function validate(d){
  if(!isObj(d)||d.version!==1||!isObj(d.settings))throw new Error('invalid-version');
  if(!('folders' in d))d.folders=[];for(const k of ['notes','folders','records','tasks','experiments'])if(!Array.isArray(d[k])||d[k].length>50000)throw new Error('invalid-collection');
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
 function parse(s){return validate(JSON.parse(s))}
 function stateWith(current,key,value){const n={...current,[key]:value};return validate(n)}
 function createNote(title,body,category,attachments=[],folder=null){return {id:uid(),date:now(),title,body,category,attachments,folder}}
 function createRecord(text,category,metrics={}){return {id:uid(),date:now(),text,category,metrics,source:'self'}}
 function createTask(title,category,due=dateKey()){return {id:uid(),date:now(),title,category,due,done:false}}
 function createExperiment(title,question,plan,metric,unit){return {id:uid(),date:now(),title,question,plan,metric,unit,status:'active',observations:[],history:[]}}
 function observation(value,note,source='self'){if(!finite(value))throw new Error('invalid-value');return {id:uid(),date:now(),value,note,source}}
 function updatePlan(e,plan,reason){return {...e,plan,history:[...e.history,{date:now(),plan:e.plan,reason}]}}
 function recentRecords(records,today=dateKey()){return records.filter(r=>dateKey(new Date(r.date))===today).sort((a,b)=>b.date.localeCompare(a.date))}
 return {categories,themes,fonts,uid,now,dateKey,fresh,validate,parse,stateWith,createNote,createRecord,createTask,createExperiment,observation,updatePlan,recentRecords,validAttachment};
});
