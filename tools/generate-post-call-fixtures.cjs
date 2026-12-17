'use strict';
// Execute only pinned pure templates and the post-call helper with synthetic dependencies.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:utils/classes/business-logics.js`],{encoding:'utf8'});
const templatesSource=execFileSync('git',['-C',repository,'show',`${commit}:utils/templates/userNotifcationTemplate.js`],{encoding:'utf8'});
const start=source.indexOf('    static async atCallEndSendNotificationAndSendCoins('),end=source.indexOf('    static async calculateSessionPriceAndDuration(',start);
if(start<0||end<0)throw Error('Pinned reward method boundaries changed');const method=source.slice(start,end);
async function run(sessionType,bookType,seconds){
 const effects=[],ctx=vm.createContext({models:{user:{updateOne:async(filter,update)=>effects.push({kind:'wallet',filter,update})}},
  console:{log(){throw Error('Pinned reward helper caught an unexpected error');}}});
 vm.runInContext(`class BusinessLogic{${method}};this.BusinessLogic=BusinessLogic;`,ctx,{timeout:1000});
 ctx.BusinessLogic.transactionService={createWalletTransaction:async row=>effects.push({kind:'ledger',row}),sendAddWalletNotification:async(...args)=>effects.push({kind:'notification',args})};
 await ctx.BusinessLogic.atCallEndSendNotificationAndSendCoins({bookType,sessionType,user:{_id:'U'},callDuration:seconds,sessionID:'R'});
 if(effects.length!==3)throw Error('Pinned reward effects changed');
 return{sessionType,bookType,seconds,expected:{reward:effects[0].update.$inc.wallet,effects}};
}
(async()=>{
 const cases=[];for(const type of ['NORMAL','CHAT_AUDIO_LIMITLESS','5COINSPERMIN_99AUDIOENDLESS','SESSION','FIXED','QUERY','UNKNOWN'])
  for(const book of [null,'99FORINFINITE','OTHER'])for(const seconds of [0,0.5,1,59,59.999,60,60.001,119.999,120,179,600,3600])cases.push(await run(type,book,seconds));
 const scope=vm.createContext({module:{exports:{}},exports:{}});vm.runInContext(templatesSource,scope,{timeout:1000});const t=scope.module.exports;
 const names=['WALLET_COINS_ADDED','WALLET_COINS_DEDUCTED','WELCOME_FIRST_COUPON_ADDED','WELCOME_FIRST_COUPON_ADDED2','WELCOME_SECOND_THIRD_COUPON_ADDED'];
 const templates={};for(const name of names){if(typeof t[name]!=='function')throw Error('Pinned template export changed');templates[name]=t[name]({coins:12.5});}
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/post-call-node-735a12d.json'),JSON.stringify({sourceCommit:commit,
  sourceSha256:crypto.createHash('sha256').update(source).digest('hex'),scope:'Actual pinned reward helper and pure templates with fake wallet/ledger/notification dependencies. Not a running-server or datastore test.',cases,templates},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} actual Node reward cases and ${names.length} source templates\n`);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
