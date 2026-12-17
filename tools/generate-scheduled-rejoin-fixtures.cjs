'use strict';
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:utils/classes/call.js`],{encoding:'utf8'});
const start=source.indexOf('    static async initiateSessionCallToConsultant('),end=source.indexOf('    static async callToNextUser(',start);
if(start<0||end<0)throw Error('Pinned method boundaries changed');const method=source.slice(start,end);
const now=1800000000000;class Clock extends Date{constructor(...v){super(...(v.length?v:[now]));}static now(){return now;}}
async function run(mode,name,image){
 const user={name,profileImage:image,userId:'PUBLIC-U'},consultant={device:{fcmToken:['fake-device-1','fake-device-2']}},effects=[];
 const ctx=vm.createContext({Date:Clock,ObjectId:class{constructor(value){this.value=value;}},traceCallFn:async(_name,fn)=>fn(),
  models:{user:{findById:async()=>user},consultant:{findById:async()=>consultant},waitlist:{findById:async()=>({status:'progress'}),updateOne:async(_f,u)=>effects.push({kind:'waitlist',update:u})},
   callInitated:{findOne:async()=>null,create:async record=>effects.push({kind:'pending',record})}},
  notification:{send:async input=>effects.push({kind:'push',input})},redis:{hset:async(room,fields)=>effects.push({kind:'redis',room,fields})},
  extendTimer:async(key,seconds)=>effects.push({kind:'extend',key,seconds}),scheduleTimer:async(key,seconds,payload)=>effects.push({kind:'timer',key,seconds,payload})});
 vm.runInContext(`class CallManager{${method}};CallManager.getTimerKey=room=>'timer:'+room;this.CallManager=CallManager;`,ctx,{timeout:1000});
 const result=await ctx.CallManager.initiateSessionCallToConsultant({userId:'U',consultantId:'C',waitlistID:'R',roomId:'THREAD',callMode:mode});
 return{mode,name,image,expected:{effects,result}};
}
(async()=>{const cases=[];for(const mode of ['chat','audio','video'])for(const name of ['Caller',''])for(const image of ['https://unit.invalid/profile.png',''])cases.push(await run(mode,name,image));
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/scheduled-rejoin-node-735a12d.json'),JSON.stringify({sourceCommit:commit,now,
  scope:'Actual pinned scheduled consultant rejoin with synthetic Mongo/Redis/push/timers. No provider, state persistence or clock execution.',cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} pinned Node scheduled-rejoin results\n`);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
