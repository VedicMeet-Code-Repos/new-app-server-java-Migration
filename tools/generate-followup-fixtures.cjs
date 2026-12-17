'use strict';
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const source=execFileSync('git',['-C',path.resolve(process.argv[2]||'../Repos/new-app-server'),'show',`${commit}:rest-apis/modules/consultant/session.js`],{encoding:'utf8'});
const start=source.indexOf('const formattedCalls = calls.map('),end=source.indexOf('\n            return res.json(',start);
if(start<0||end<start)throw new Error('Pinned follow-up formatter not found');
const cases=[];
const user={_id:'000000000000000000000002',name:'Test Customer',details:{phone:'9000000002'},isDeleted:false};
const waitlist={_id:'000000000000000000000003',orderId:'TEST_ORDER',request_form:{firstName:'Test',lastName:'Customer'},session_info:{mode:'chat',price:10}};
for(const duration of [0,1,59,60,89,90,125.5])for(const status of ['initiated','completed','unanswered','failed'])
for(const hasUser of [true,false])for(const hasWaitlist of [true,false])for(const hasRecording of [true,false]){
 const call={_id:'000000000000000000000010',consultantId:'000000000000000000000001',userId:hasUser?user:null,
   waitlistId:hasWaitlist?waitlist:null,callSid:null,status,dayKey:'2026-11-12',duration,
   recordingUrl:hasRecording?'https://test.invalid/recording':null,createdAt:'2026-11-12T12:00:00.000Z',updatedAt:'2026-11-12T12:01:00.000Z'};
 const expected=vm.runInNewContext(source.slice(start,end)+'\nformattedCalls;',{calls:[call]})[0];
 const input={...call,_followUser:hasUser?[user]:[],_followWaitlist:hasWaitlist?[waitlist]:[]};
 cases.push({input,expected});
}
fs.writeFileSync('src/test/resources/followup-node-735a12d.json',JSON.stringify({sourceCommit:commit,cases},null,2)+'\n');
process.stdout.write(`Generated ${cases.length} Node follow-up formatter cases\n`);
