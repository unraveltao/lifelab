
'use strict';
const date='2026-12-24T00:00:00.000Z';
function fixture(){
 return {
  version:1,
  settings:{theme:'meadow',font:'system',size:'normal',lang:'zh',name:''},
  folders:[{id:'medical-folder',category:'medical',name:'模拟档案',date,parent:null}],
  notes:[
   {id:'legacy-medical',category:'medical',folder:'medical-folder',title:'模拟体检',body:'模拟原文\n第二行',date,
    attachments:[{name:'test.txt',mime:'text/plain',data:'YQ=='}],origin:'fixture'},
   {id:'legacy-free',category:'body',folder:null,title:'旧笔记',body:'示例',date,attachments:[]},
  ],
  records:[{id:'record-1',category:'mind',text:'模拟心理观察',date,metrics:{mood:0},source:'self'}],
  tasks:[{id:'task-1',category:'fitness',title:'模拟任务',due:'',date,done:true,noteId:'legacy-free'}],
  experiments:[{id:'lab-1',title:'模拟实验',question:'观察活动',plan:'示例计划',metric:'活动时长',unit:'分钟',date,status:'paused',
   observations:[{id:'obs-1',date,value:0,note:'模拟',source:'self'}],history:[{date,plan:'旧计划',reason:'调整'}]}],
 };
}
module.exports={fixture};
