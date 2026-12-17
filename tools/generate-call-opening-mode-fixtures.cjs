'use strict';
// Isolated source expressions only; never import Node configuration, SDKs or bootstraps.
const fs=require('fs'), path=require('path'), cp=require('child_process'), vm=require('vm'), crypto=require('crypto');
const repo=path.resolve(__dirname,'../../Repos/new-app-server');
const commit=cp.execFileSync('git',['--no-optional-locks','-C',repo,'rev-parse','origin/production'],{encoding:'utf8'}).trim();
if(commit!=='735a12d3fe1001453d4e97cc58448fa77a7cd2f1')throw Error('Re-review changed production snapshot');
const read=file=>cp.execFileSync('git',['--no-optional-locks','-C',repo,'show',commit+':'+file],{encoding:'utf8',maxBuffer:4000000});
const call=read('utils/classes/call.js'), booking=read('rest-apis/modules/user/session.js');
const entry=call.indexOf('static async initiateCall(');
const slice=(begin,end)=>{const a=call.indexOf(begin,entry),b=call.indexOf(end,a);if(a<0||b<a)throw Error('Source boundary missing');return call.slice(a,b);};
const normalization=slice('const _AudioCallCourier =','// Send notification to all user devices');
const timer=slice('const isExotelPstn =','const timerKey =');
const stored=booking.match(/const _callMode = ([^\n;]+);/);
const scheduled=call.match(/await CallManager\.initiateCall\(\{\s*userId: _sessionConsultation\.user_id,[\s\S]*?callMode: 'session',[\s\S]*?\}\);/);
if(!stored||!scheduled)throw Error('Booking or scheduled source expression missing');
function literal(name){const value=call.slice(entry).match(new RegExp('const '+name+' = (\\{[\\s\\S]*?\\n\\s*\\})\\s*;?'));if(!value)throw Error('Missing payload');return value[1];}
const userExpr=literal('_callUserData'),consExpr=literal('_callConsultantData');
const R='6a'+'0'.repeat(21)+'1',U='6a'+'0'.repeat(21)+'2',C='6a'+'0'.repeat(21)+'3';
const cases=[];
for(const mode of ['chat','audio','video','session'])for(const courier of (mode==='audio'?['livekit','exotel']:['livekit']))for(const by of ['user','cons','system']){
  let requested=mode,callBy=by;
  if(mode==='session'){
    const scheduledContext={_sessionConsultation:{user_id:U,consultant_id:C,_id:R},CallManager:{initiateCall:async value=>value}};
    const result=vm.runInNewContext('(async()=>{return '+scheduled[0].replace(/^await /,'').replace(/;$/,'')+'})()',scheduledContext,{timeout:1000});
    // This invocation has no I/O; await only the captured literal-returning stub.
    cases.push(Promise.resolve(result).then(value=>build(value.callMode,value.callBy,courier,mode,by)));
  }else cases.push(Promise.resolve(build(requested,callBy,courier,mode,by)));
}
function build(mode,callBy,courier,labelMode,labelBy){
 const user={name:'Test User',userId:'U-TEST',device:{fcmToken:['test-user']},details:{phone:'9000000001',phonePrefix:'91'}};
 const consultant={accountName:'Test Consultant',device:{fcmToken:['test-cons']},details:{phone:'9000000002',phonePrefix:'91'}};
 const context={process:{env:{SYSTEM_AUDIO_USAGE:courier}},callMode:mode,callBy,roomId:R,_user:user,_consultant:consultant,
  Date:{now:()=>1700000000000},exotel:{normalizeIndianPhone:phone=>phone}};
 vm.runInNewContext(normalization+timer+';this.result={wireMode:_callMode,timeout:initialTimeoutSeconds,user:'+userExpr+',consultant:'+consExpr+'}',context,{timeout:1000});
 const storedMode=vm.runInNewContext(stored[1],{sessionMeta:{mode:mode==='session'?'session-book':mode},_AudioCallCourier:courier},{timeout:1000});
 return {label:[labelMode,courier,labelBy].join('/'),mode,callBy,audioCourier:courier,storedMode,
  requestedMode:mode==='session'?'session-book':mode,usedFor:mode==='session'?'session':'private_call',
  storedCourier:mode==='audio'?courier:null,user,consultant,expected:JSON.parse(JSON.stringify(context.result))};
}
Promise.all(cases).then(values=>{
 const output={sourceCommit:commit,sources:['utils/classes/call.js','rest-apis/modules/user/session.js'],
  scope:'Extracted mode, timer and payload expressions. Phone normalization is a synthetic identity stub; not a provider or whole-service test.',
  expressionSha256:crypto.createHash('sha256').update(normalization+timer+stored[1]+scheduled[0]+userExpr+consExpr).digest('hex'),cases:values};
 const target=path.resolve(__dirname,'../src/test/resources/call-opening-modes.json');
 fs.writeFileSync(target,JSON.stringify(output,null,2)+'\n');process.stdout.write(JSON.stringify({cases:values.length,sourceCommit:commit,target})+'\n');
}).catch(error=>{process.stderr.write(error.message+'\n');process.exitCode=1;});
