'use strict';
// Pinned source execution with synthetic seams; never require the Node app or credentials.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:utils/functions/pending-meta-purchase-worker.js`],{encoding:'utf8'});
function setup(options={}){
 const calls=[];let query,sort,limit;
 const txModel={find:q=>{query=q;const chain={sort:s=>{sort=s;return chain;},limit:l=>{limit=l;return chain;},lean:async()=>[]};return chain;},
  updateOne:async(q,u)=>{calls.push(u.$inc?'claimPoll':'markFailed');},
  findById:()=>({select:()=>({lean:async()=>{calls.push('isMetaFired');return {metaEventFired:!!options.alreadyFired};}})}),
  findOneAndUpdate:async()=>{calls.push('claimMeta');return options.claim===false?null:{_id:'T1'};}};
 const deps={'../models':{transaction:txModel,user:{findById:()=>({select:()=>({lean:async()=>({_id:'U1',details:{phone:'7000000001'}})})})}},
  '../classes/transaction':{confirmPayment:async args=>{calls.push('confirm:'+args.paymentId);if(options.confirmError)throw Error('synthetic-confirm-error');}},
  '../classes/meta-analytics':{logPurchase:async()=>{calls.push('fireMeta');return {success:true};}},
  '../classes/phonepay':{checkStatusPhonePaymentOrder:async()=>{calls.push('phonepe');return options.phone??null;}},
  '../classes/paytm':{verifyPaytmTransaction:async()=>{calls.push('paytm');return options.paytm??null;}},'./logger':{info(){},warn(){},error(){}}};
 const context=vm.createContext({module:{exports:{}},require:id=>{if(!(id in deps))throw Error('Unexpected import');return deps[id];}},{codeGeneration:{strings:false,wasm:false}});
 vm.runInContext(source+'\nmodule.exports.processOneForAudit=processOne;',context,{timeout:1000});
 return {api:context.module.exports,calls,query:()=>({filter:query,sort,limit})};
}
const phone=(success,state)=>({success,data:{state}}),paytm=(success,resultStatus,resultCode)=>({success,data:{resultInfo:{resultStatus,resultCode}}});
async function main(){
 const parsers=setup(),phoneCases=[];
 for(const input of [null,{},phone(true,'COMPLETED'),phone(false,'COMPLETED'),phone(false,'paid'),phone(true,'FAILED'),phone(true,'PENDING'),phone(true,'CREATED')]){
  const s=setup({phone:input});phoneCases.push({input,expected:(await s.api.checkPhonePeStatus('ORDER')).status});
 }
 const paytmCases=[null,{},paytm(false,'TXN_SUCCESS','01'),paytm(true,'TXN_SUCCESS',''),paytm(true,'txn_success',''),paytm(true,'','01'),paytm(true,'PENDING',''),paytm(true,'','402'),paytm(true,'TXN_FAILURE','227'),paytm(true,'','')].map(input=>({input,expected:parsers.api.parsePaytmStatus(input).status}));
 const flows=[];
 for(const [gateway,options] of [['phonepe',{phone:phone(true,'PENDING')}],['phonepe',{phone:phone(true,'FAILED')}],['phonepe',{phone:phone(true,'COMPLETED')}],['phonepe',{phone:phone(true,'COMPLETED'),alreadyFired:true}],['phonepe',{phone:phone(true,'COMPLETED'),claim:false}],['phonepe',{phone:phone(true,'COMPLETED'),confirmError:true}],['paytm',{paytm:paytm(true,'TXN_SUCCESS','01')}],[null,{phone:phone(true,'PENDING'),paytm:paytm(true,'TXN_SUCCESS','01')}],[null,{phone:phone(true,'FAILED')}],[null,{}]]){
  const s=setup(options),tx={_id:'T1',orderId:'ORDER',userId:'U1',paidAmount:100,coins:84.75,currency:'INR',createdAt:'2026-11-14T12:00:00.000Z'};if(gateway!==null)tx.paymentGateway=gateway;
  await s.api.processOneForAudit(tx);flows.push({gateway,options,calls:s.calls});
 }
 const query=setup();await query.api.getPendingPayments();
 const corpus={sourceCommit:ref,evidence:'Actual isolated cached source with synthetic model/provider/analytics seams; no Node server or live dependencies.',phoneCases,paytmCases,flows,query:query.query()};
 const json=JSON.stringify(corpus,(k,v)=>v&&Object.prototype.toString.call(v)==='[object RegExp]'?{$regex:v.source}:v,2)+'\n';
 fs.writeFileSync('src/test/resources/payment-reconciliation-node-735a12d.json',json);
 console.log(`Generated ${phoneCases.length} PhonePe, ${paytmCases.length} Paytm, ${flows.length} dispatch cases and source batch query.`);
}
main().catch(()=>{console.error('Offline reconciliation fixture generation failed');process.exitCode=1;});
