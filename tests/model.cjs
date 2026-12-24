
'use strict';
const assert=require('node:assert/strict');
const {test}=require('node:test');
const M=require('../app/src/main/assets/model.js');
const {fixture}=require('./fixture.cjs');
const migrated=()=>M.parse(JSON.stringify(fixture()));
test('fresh uses a versioned schema, six default folders and no synthetic user data',()=>{
 const db=M.fresh();
 assert.equal(db.version,3);
 assert.equal(db.folders.length,6);
 assert.deepEqual([...db.notes,...db.records,...db.tasks,...db.experiments],[]);
 assert.deepEqual(M.validate(db),db);
});
test('v1 migration preserves content, dates, identifiers, files, links, sources and experiments',()=>{
 const v1=fixture(),d=M.parse(JSON.stringify(v1));
 assert.deepEqual(d.records,v1.records);
 assert.deepEqual(d.experiments,v1.experiments);
 for(const original of v1.notes){
  const next=d.notes.find(n=>n.id===original.id);
  for(const field of ['title','body','date','attachments','origin'])assert.deepEqual(next[field],original[field]);
  assert.equal(next.created,original.date);
 }
 assert.equal(d.folders.find(f=>f.id==='medical-folder').parent,'topic-medical');
 assert.deepEqual(d.notes[0].scopes,['medical']);
 assert.equal(d.notes[1].folder,'topic-body');
 assert.equal(d.tasks[0].id,'task-1');
 assert.equal(d.tasks[0].status,'done');
 assert.equal(d.tasks[0].list,'fitness');
 assert.equal(d.tasks[0].noteId,'legacy-free');
 assert.deepEqual(M.parse(JSON.stringify(d)),d);
 assert.equal(v1.version,1);
});
test('rejects malformed JSON, unsupported version, duplicate IDs and cycles',()=>{
 for(const raw of ['{bad','null','{"version":99}'])assert.throws(()=>M.parse(raw));
 const legacy=fixture();
 legacy.folders[0].parent=legacy.folders[0].id;
 assert.throws(()=>M.parse(JSON.stringify(legacy)),/folder-tree/);
 const d=migrated();
 d.notes.push(d.notes[0]);
 assert.throws(()=>M.validate(d),/invalid-ids/);
 d.notes.pop();
 d.folders[0].parent=d.folders[0].id;
 assert.throws(()=>M.validate(d),/folder-tree/);
});
test('body-only notes, typed properties, false and zero values, no synthetic missing value',()=>{
 const d=migrated(),n=M.createNote('','  Original text  ');
 d.notes.push(n);
 const types=[['text','hello'],['number',0],['date','2026-02-28'],['select','a'],['multi',['a','b']],['checkbox',false],['tags',['new']],['relation','legacy-free']];
 for(const [type,value] of types){
  d.propertyDefinitions.push({id:type,name:type,type,unit:type==='number'?'min':'',options:['a','b']});
  n.properties[type]=value;
 }
 assert.deepEqual(M.parse(JSON.stringify(d)).notes.at(-1),n);
 assert.equal(n.folder,null);
 assert.equal(n.body,'  Original text  ');
 assert.equal(n.properties.number,0);
 assert.equal(n.properties.checkbox,false);
 n.properties.date='2026-02-31';
 assert.throws(()=>M.validate(d),/property-value/);
 delete n.properties.date;
 assert.equal(M.validate(d).notes.at(-1).properties.date,undefined);
 n.properties.relation='missing';
 assert.throws(()=>M.validate(d),/property-value/);
});
test('separate medical and mental folder scopes survive hierarchy operations',()=>{
 const d=migrated(),folder=d.folders.find(f=>f.id==='medical-folder');
 folder.name='Renamed';
 folder.parent='topic-mind';
 assert.deepEqual(M.folderScopes(d.folders,folder.id),['medical','mental']);
 assert(M.descendants(d.folders,'topic-mind').has(folder.id));
 assert.deepEqual(M.validate(d).notes[0].scopes,['medical']);
 d.notes[0].scopes=[];
 assert.throws(()=>M.validate(d),/invalid-note/);
});
test('subtask completion does not mutate any of the four task states',()=>{
 const d=M.fresh(),t=M.createTask('Example');
 assert.equal(t.due,'');
 t.subtasks.push({id:'sub',title:'Example step',done:true});
 for(const status of M.taskStatuses){
  const task=M.withStatus(t,status);
  assert.equal(task.done,status==='done');
  assert.equal(M.validate({...d,tasks:[task]}).tasks[0].status,status);
 }
 assert.equal(t.status,'todo');
});
test('safe attachment types, ratings, theme families and experimental history remain usable',()=>{
 const d=migrated();
 assert.equal(M.validAttachment({name:'test.exe',mime:'application/octet-stream',data:'YQ=='}),false);
 assert.equal(M.validAttachment({name:'test.pdf',mime:'application/pdf',data:'YQ=='}),true);
 assert.equal(M.recentRecords(d.records,'2026-12-24')[0].metrics.mood,0);
 assert(!('energy' in d.records[0].metrics));
 const lab=M.updatePlan(d.experiments[0],'new','reason');
 assert.equal(lab.history.at(-1).plan,'示例计划');
 for(const theme of M.themes)for(const font of M.fonts)for(const lang of ['zh','en','system'])M.validate({...d,settings:{...d.settings,theme,font,lang}});
});


test('v2 migration preserves arbitrary list IDs, scopes, dates, links and maps old importance to star',()=>{
 const d=migrated();
 const previous={...d,version:2,tasks:d.tasks.map(t=>({...t,list:'all',important:true,scopes:['medical']}))};
 delete previous.taskLists;
 for(const task of previous.tasks){delete task.favorite;delete task.deadline;delete task.plannedTime;delete task.deadlineTime}
 const v3=M.parse('\uFEFF'+JSON.stringify(previous));
 assert.equal(v3.version,3);
 assert(v3.taskLists.some(l=>l.id==='all'));
 assert.equal(v3.tasks[0].list,'all');
 assert.equal(v3.tasks[0].favorite,true);
 assert.deepEqual(v3.tasks[0].scopes,['medical']);
 assert.equal(v3.tasks[0].noteId,previous.tasks[0].noteId);
 assert.deepEqual(v3.notes,previous.notes);
 assert.deepEqual(v3.experiments,previous.experiments);
});
test('v3 allows long docs and separate task schedule and deadline with valid references',()=>{
 const d=migrated(),t=d.tasks[0];
 const body='长文'.repeat(75000);
 d.notes[0].body=body;t.body=body;
 Object.assign(t,{due:'2026-12-24',plannedTime:'10:15',deadline:'2026-12-27',deadlineTime:'21:05'});
 assert.equal(M.parse(JSON.stringify(d)).notes[0].body,body);
 const saved=M.parse(JSON.stringify(d)).tasks[0];
 assert.equal(saved.body,body);assert.equal(saved.deadline,'2026-12-27');assert.equal(saved.plannedTime,'10:15');
 for(const patch of [{deadline:'2026-02-30'},{plannedTime:'24:30'},{list:'missing'}]){
  const invalid={...d,tasks:[{...t,...patch}]};
  assert.throws(()=>M.validate(invalid),/invalid-task/);
 }
 assert.throws(()=>M.validate({...d,taskLists:[...d.taskLists,d.taskLists[0]]}),/invalid-task-lists/);
});
