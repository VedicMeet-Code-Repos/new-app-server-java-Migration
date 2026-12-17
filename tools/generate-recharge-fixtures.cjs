'use strict';
// Execute only the pinned pure helper with fake models/timer. Never bootstrap Node or load secrets.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:utils/functions/business-logics.js`],{encoding:'utf8'});
const start=source.indexOf('async function extendOngoingSessionTime('),end=source.indexOf('\nmodule.exports',start);
if(start<0||end<start)throw new Error('Pinned helper missing');
async function main(){
 const cases=[];
 for(const [coins,price] of [[100,20],[84.75,13],[0.01,7],[5,60],[1,3],[12.5,17],[0.1,99],[9999,1]]) {
  let update,timer,error=false;
  const row={_id:'000000000000000000000031',consultant_id:'000000000000000000000021',requested_time:300,session_info:{holdAmount:100}};
  const context=vm.createContext({models:{waitlist:{findOne:async()=>row,findOneAndUpdate:async(f,u)=>{update=u;}},
    consultant:{findOne:async()=>({price:{default:price}})}},ObjectId:function(v){return {id:v};},
    extendTimer:async(key,seconds)=>{timer={key,seconds};},addLogToServer:()=>{error=true;}},{codeGeneration:{strings:false,wasm:false}});
  vm.runInContext(source.slice(start,end),context,{timeout:1000});
  await context.extendOngoingSessionTime('000000000000000000000011',coins);
  if(error||!timer||!update)throw new Error('Synthetic source execution failed');
  delete update.$push.logs.timestamp;
  cases.push({coins,price,requested:300,hold:100,expected:{update,timer}});
 }
 fs.writeFileSync('src/test/resources/recharge-node-735a12d.json',JSON.stringify({sourceCommit:ref,
   evidence:'Actual isolated Node helper; synthetic numeric records and timer recorder, no DB/HTTP/provider.',cases},null,2)+'\n');
 console.log(`Generated ${cases.length} offline source recharge cases.`);
}
main().catch(()=>{console.error('Offline recharge fixture generation failed');process.exitCode=1;});
