'use strict';
// Executes the actual pinned Socket.IO handler bodies with fake persistence/transports only.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:sockets/namespaces/app.js`],{encoding:'utf8'});
function slice(start,end){const a=source.indexOf(start),b=source.indexOf(end,a+start.length);if(a<0||b<0)throw Error('Pinned handler markers changed');return source.slice(a,b);}
const handlers=slice("socket.on('cancel_call',",'// Check is both side call status')+'\n'+slice("socket.on('end_call',","socket.on('verify_end_call',");
async function run(event,role,usedFor,elapsed,cancelled,exotel,missing){
 const effects=[],replies=[],listeners={},actor=role==='consultant'?'C':'U';
 const row=missing?null:{_id:'R',user_id:'U',consultant_id:'C',used_for:usedFor,status:'progress',threadId:'THREAD',
  session_info:{sessionMeta:{sessionTimeInMinutes:15,isConsultantCancelled:cancelled},callModeCourier:exotel?'exotel':'app'}};
 const ctx=vm.createContext({Roles:{user:'user',consultant:'consultant'},ObjectId:class{constructor(value){this.value=value;}toString(){return this.value;}},
  socket:{userType:role,user:{_id:actor},on:(name,fn)=>listeners[name]=fn,emit:(name,payload)=>effects.push({kind:'emit',name,payload})},
  runWithCallContext:async(_context,fn)=>fn(),traceCallFlow(){},addLogToServer(){},console:{error(){throw Error('Unexpected source background error');}},
  redis:{hgetall:async()=>({status:'partially_accepted'}),hset:async(...args)=>effects.push({kind:'status',args})},
  models:{waitlist:{findOne:async query=>row&&Object.entries(query).every(([key,value])=>key==='_id'?String(value)===row._id:row[key]===value)?row:null}},CallManager:{
   handleCallTimeout:async input=>effects.push({kind:'settle',input}),cancelCall:async input=>effects.push({kind:'cancel',input}),
   initiateSessionCallToConsultant:async input=>effects.push({kind:'rejoin',input})}});
 vm.runInContext(handlers,ctx,{timeout:1000});
 await listeners[event](event==='cancel_call'?{roomId:'R',isCallSessionType:true}:{waitlistId:'R',elapsedTime:elapsed},payload=>replies.push(payload));
 // end_call deliberately dispatches completion asynchronously; flush that microtask work.
 await new Promise(resolve=>setImmediate(resolve));
 return {event,role,usedFor,elapsed,cancelled,exotel,missing,expected:{effects,replies}};
}
(async()=>{const cases=[];
 for(const event of ['cancel_call','end_call'])for(const role of ['user','consultant'])for(const usedFor of ['session','private_call'])
  for(const elapsed of [60,900,960])for(const cancelled of [false,true])for(const exotel of [false,true])for(const missing of [false,true])
   cases.push(await run(event,role,usedFor,elapsed,cancelled,exotel,missing));
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/scheduled-socket-node-735a12d.json'),JSON.stringify({sourceCommit:commit,
  scope:'Actual pinned cancel_call/end_call handlers, fake guard query and all downstream effects. Routing/replies only, no database, clocks, financial settlement or delivery executed.',cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} pinned Node socket-handler cases\n`);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
