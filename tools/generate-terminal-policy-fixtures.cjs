'use strict';
// Actual missed dispatcher + actual userMissedCall helper against synthetic effects only.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
function read(file){return execFileSync('git',['-C',repository,'show',`${commit}:${file}`],{encoding:'utf8'});}
function method(source,startMarker,endMarker){const start=source.indexOf(startMarker),end=source.indexOf(endMarker,start+startMarker.length);
 if(start<0||end<0)throw Error('Pinned method boundaries changed');return source.slice(start,end).trim();}
const missed=method(read('utils/classes/call.js'),'    static async handleMissedCall(','    static async cancelCall(');
const userMissed=method(read('utils/classes/business-logics.js'),'    static async userMissedCall(','    static async consultantIsJustLive(')
 .replace(/^static async userMissedCall/,'async function userMissedCall');
const fixed=Date.parse('2026-11-12T10:00:00Z');class Clock extends Date{constructor(...a){super(...(a.length?a:[fixed]));}static now(){return fixed;}}
class Id{constructor(value){this.value=value;}toString(){return String(this.value);}}
async function run(phase,first,callType,priorMisses,available,oldFirst){
 const row={status:callType==='session'?'progress':phase==='accepted'?'progress':phase==='missed'?'missed':'initiated',used_for:callType==='session'?'session':'private_call',user_id:'U',consultant_id:'C',
  session_info:{callOwner:'java',callAttemptId:'A'},logs:Array.from({length:priorMisses},()=>({actionBy:'U',callStatus:'missed'}))};
 if(oldFirst)row.session_info.firstMissedAt=new Clock(fixed-86400000);
 const original=JSON.parse(JSON.stringify(row)),call=phase==null?null:{owner:'java',attemptId:'A',userId:'U',consultantId:'C',status:phase,firstAcceptedBy:first};
 const calls={flags:[],userMissed:[],settlements:[],queueSelect:0,initiations:[],errors:[],interakt:0};
 const consultant={_id:'C',sessionsStatus:{isChatLive:available,isVoiceLive:false,isVideoLive:false}};
 const set=(obj,key,value)=>{const pieces=key.split('.');let at=obj;for(const p of pieces.slice(0,-1))at=at[p]||(at[p]={});at[pieces.at(-1)]=value;};
 const user={_id:'U',device:{fcmToken:['fake-unit-token']},details:{}};
 const context=vm.createContext({Date:Clock,ObjectId:Id,console:{log(){},error(){}},MISSED_RETRY_FIRST_MINUTES:30,
  traceCallFn:async(_name,fn)=>fn(),traceCallFlow(){},logSentryError:e=>calls.errors.push(e.name),emitToRoom:async()=>{},
  redis:{hgetall:async()=>call,hset:async(_r,key,value)=>{call[key]=value;},exists:async()=>call?1:0},
  notification:{send:async()=>true},saveNotification:async()=>{},queueInteraktEvent:async()=>{calls.interakt++;},
  INTERAKT_EVENTS:{MISSED_CONSULTATION_BY_USER:'missed'},cancelOfferFromWaitlist:async()=>({success:true}),
  userNotificationTemplates:{USER_MISSED_CALL:()=>({title:'fake-title',body:'fake-body'}),USER_MISSED_CALL_CONSULTANT:()=>({title:'fake-title',body:'fake-body'})},
  models:{user:{findOne:async()=>user},consultant:{findById:async()=>consultant},temporaryLogs:{create:async()=>{}},
   waitlist:{findById:async()=>row,findOne:async query=>query.$expr?(row.logs.filter(l=>l.callStatus==='missed'&&String(l.actionBy)==='U').length>=2?row:null):row,
    updateOne:async(_f,u)=>{for(const [k,v] of Object.entries(u.$set||{}))set(row,k,v);if(u.$push?.logs)row.logs.push(u.$push.logs);return{};}}}});
 vm.runInContext(`${userMissed};class CallManager {${missed}};this.CallManager=CallManager;this.userMissedCall=userMissedCall;`,context,{timeout:1000});
 context.CallManager.BusinessLogic={consultantMissedCall:async(c,u)=>{calls.flags.push({consultant:c,user:u});consultant.sessionsStatus.isChatLive=false;},
  userMissedCall:async(...args)=>{calls.userMissed.push(args);return context.userMissedCall(...args);},
  sendCallNotificationToNextUser:async()=>{calls.queueSelect++;return{userId:'next-U',consultantId:'C',roomId:'next-R',callMode:'chat'};}};
 context.CallManager.handleCallTimeout=async input=>{calls.settlements.push(input);row.status='completed';};
 context.CallManager.initiateCall=async input=>calls.initiations.push(input);
 await context.CallManager.handleMissedCall('R','U','C',callType);
 if(calls.errors.length)throw Error('Unexpected source harness error: '+calls.errors.join(','));
 return{phase,first,callType,priorMisses,available,oldFirst,row:original,
  expected:{valid:calls.flags.length>0||calls.userMissed.length>0||calls.settlements.length>0,status:row.status,flagConsultant:calls.flags.length>0,
   userMissedHelper:calls.userMissed.length>0,nextUser:calls.queueSelect>0,sessionSettlement:calls.settlements.length>0,
   consultantHelperHasUser:calls.flags.length>0&&calls.flags[0].user!=null,initiatedAs:calls.initiations.map(v=>v.callBy),interakt:calls.interakt}};
}
(async()=>{const cases=[];
 for(const [phase,first]of [['initiated',null],['partially_accepted','U'],['partially_accepted','C'],['accepted',null],['missed',null],[null,null]])
  for(const count of [0,1,2])for(const available of [false,true])for(const oldFirst of [false,true])cases.push(await run(phase,first,'call',count,available,oldFirst));
 for(const first of ['U','C'])for(const available of [false,true])cases.push(await run('partially_accepted',first,'session',0,available,false));
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/terminal-policy-node-735a12d.json'),JSON.stringify({sourceCommit:commit,
  scope:'Actual missed dispatcher and user-missed helper; synthetic Mongo/Redis/notification/flag effects; financial settlement is dispatch-only, not executed.',cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} actual Node terminal dispatch/helper results\n`);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
