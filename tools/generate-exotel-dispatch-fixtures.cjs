'use strict';
// Real pinned dispatcher, synthetic stores/effect recorders; no provider, DB or app startup.
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:utils/classes/call.js`],{encoding:'utf8'});
const start=source.indexOf('    static async handleExotelWebhook('),end=source.indexOf('\n    static async callMissedCallingNextConsultant(',start);
if(start<0||end<start)throw new Error('Pinned dispatcher boundaries changed');
const method=source.slice(start,end).trim().replace(/^static async handleExotelWebhook/,'async function handleExotelWebhook');
async function run(state,redisStatus,waitlistStatus,seconds){
  const actions=[],call={status:redisStatus,userId:'U',consultantId:'C',exotelCallSid:'sid-test',firstAcceptedBy:'C'};
  const context=vm.createContext({payload:{callStatus:state,CallSid:'sid-test',ConversationDuration:seconds},
    ObjectId:class{constructor(value){this.value=value;}static isValid(){return false;}},
    redis:{get:async()=>null,hgetall:async()=>call,hset:async(_room,key,value)=>{if(typeof key==='object')Object.assign(call,key);else call[key]=value;}},
    models:{waitlist:{findById:async()=>({_id:'R',status:waitlistStatus,user_id:'U',consultant_id:'C',session_info:{exotelCallSid:'sid-test'}}),updateOne:async()=>{}}},
    traceCallFlow:()=>{},cancelTimer:async()=>{},scheduleTimer:async()=>{},
    CallManager:{getExotelSid:()=> 'sid-test',resolveExotelRoomId:async()=> 'R',getTimerKey:()=> 'timer:R',
      acceptCall:async input=>actions.push('accept:'+(input.userId?'user':'consultant')),
      handleCallTimeout:async input=>actions.push('complete:'+input.forcedDurationSeconds),
      handleMissedCall:async()=>actions.push('missed'),
      cancelCall:async input=>actions.push('cancel:'+(input.userId&&input.consultantId?'both':input.userId?'user':'consultant'))}
  });
  await vm.runInContext(`${method};handleExotelWebhook(payload)`,context);
  return {state,redisStatus,waitlistStatus,seconds,expectedActions:actions};
}
(async()=>{
  const cases=[];
  const states=['consultant_answered','user_answered','call_completed','user_missed','consultant_missed','user_declined','consultant_declined','terminal_failed','user_ringing','consultant_ringing','unknown'];
  for(const state of states)for(const redisStatus of ['initiated','partially_accepted'])cases.push(await run(state,redisStatus,'initiated',0));
  for(const state of ['user_missed','consultant_missed','user_declined','consultant_declined','terminal_failed'])cases.push(await run(state,'accepted','progress',0));
  for(const redisStatus of ['initiated','accepted'])cases.push(await run('call_completed',redisStatus,redisStatus==='accepted'?'progress':'initiated',120));
  const target=path.resolve(__dirname,'../src/test/resources/exotel-dispatch-node-735a12d.json');
  fs.writeFileSync(target,JSON.stringify({sourceCommit:commit,oracle:'Extracted handleExotelWebhook, synthetic state/effect recorders; not downstream side-effect execution',cases},null,2)+'\n');
  process.stdout.write(`Generated ${cases.length} real Node dispatcher action plans\n`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
