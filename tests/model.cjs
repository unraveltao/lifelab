const assert=require('node:assert/strict'),M=require('../app/src/main/assets/model.js');
let count=0;function t(n,f){f();count++;console.log('PASS '+n)}
const d=M.fresh(),f={id:'a',date:M.now(),name:'健康',category:'body',parent:null},g={id:'b',date:M.now(),name:'子目录',category:'body',parent:'a'};
t('empty state validates; no fictional data',()=>{assert.equal(M.validate(d),d);assert.deepEqual(d.records,[])});
t('valid nested folders and notes round trip',()=>{d.folders.push(f,g);d.notes.push(M.createNote('笔记','测试','body',[],g.id));assert.deepEqual(M.parse(JSON.stringify(d)),d)});
t('reject cyclic, missing and cross-topic folder references',()=>{for(const parent of ['b','missing']){let bad=structuredClone(d);bad.folders[0].parent=parent;assert.throws(()=>M.validate(bad))}let bad=structuredClone(d);bad.folders[1].category='mind';assert.throws(()=>M.validate(bad))});
t('accept PDF and reject unsupported attachments',()=>{assert(M.validAttachment({name:'a.pdf',mime:'application/pdf',data:'YQ=='}));assert(!M.validAttachment({name:'a.exe',mime:'application/octet-stream',data:'YQ=='}))});
t('optional health ratings, missing not zero, invalid rating rejected',()=>{d.records.push(M.createRecord('观察','mind',{mood:0}));assert.equal(M.recentRecords(d.records)[0].metrics.mood,0);let bad=structuredClone(d);bad.records[0].metrics.mood=11;assert.throws(()=>M.validate(bad));assert(!('energy' in d.records[0].metrics))});
t('task completion persists',()=>{d.tasks.push({...M.createTask('走路','fitness'),done:true});assert(M.parse(JSON.stringify(d)).tasks[0].done)});
t('experiment observations and plan version history',()=>{let e=M.createExperiment('观察','问题','原计划','时长','分钟');e.observations.push(M.observation(5,'观察'));e=M.updatePlan(e,'新计划','更正');d.experiments.push(e);assert.equal(e.history[0].plan,'原计划');assert.equal(e.observations[0].value,5);assert.throws(()=>M.observation(NaN,''));assert.equal(M.validate(d),d)});
t('all supported themes, fonts, language validate',()=>{for(const theme of M.themes)for(const font of M.fonts)for(const lang of ['zh','en','system'])M.validate({...d,settings:{...d.settings,theme,font,lang}})});
t('reject malformed backup and duplicate IDs without modifying state',()=>{assert.throws(()=>M.parse('{wrong'));let bad=structuredClone(d);bad.notes.push(bad.notes[0]);assert.throws(()=>M.validate(bad));assert.equal(d.notes.length,1)});
console.log('ALL '+count+' MODEL CHECKS PASSED');
