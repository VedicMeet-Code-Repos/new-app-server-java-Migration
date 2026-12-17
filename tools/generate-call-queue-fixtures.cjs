'use strict';
// Actual source queue selector with a synthetic aggregate result. No Mongo/app initialization.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:utils/classes/business-logics.js`],{encoding:'utf8'});
const start=source.indexOf('    static async sendCallNotificationToNextUser('),end=source.indexOf('\n    static async extendOngoingSessionTime(',start);
if(start<0||end<start)throw new Error('Pinned queue selector boundaries changed');
const method=source.slice(start,end).trim().replace(/^static async sendCallNotificationToNextUser/,'async function sendCallNotificationToNextUser');
async function run(consultant,mode,courier){
  let activeModes=null;
  const context=vm.createContext({consultant,models:{waitlist:{aggregate:async pipeline=>{
    activeModes=pipeline[0].$match['session_info.mode'].$in;
    return[{entries:[{_id:'R',user_id:'U',session_info:{mode,callModeCourier:courier}}]}];
  }}}});
  const next=await vm.runInContext(`${method};sendCallNotificationToNextUser(consultant)`,context);
  return{consultant,mode,courier,activeModes,next};
}
(async()=>{
  const cases=[];
  for(let flags=0;flags<8;flags++)for(const mode of ['chat','audio','video'])for(const courier of [null,'exotel','livekit']){
    cases.push(await run({_id:'C',sessionsStatus:{isChatLive:!!(flags&1),isVoiceLive:!!(flags&2),isVideoLive:!!(flags&4)}},mode,courier));
  }
  cases.push(await run(null,'chat',null),await run({},'chat',null));
  fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/call-queue-node-735a12d.json'),JSON.stringify({sourceCommit:commit,cases},null,2)+'\n');
  process.stdout.write(`Generated ${cases.length} actual Node queue results\n`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
