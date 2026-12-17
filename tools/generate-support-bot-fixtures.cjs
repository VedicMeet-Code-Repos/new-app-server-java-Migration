'use strict';
// Cached Node functions and Mongoose schema only; all DB/cache/HTTP/upload/tracking dependencies are synthetic.
process.env.TZ = 'UTC';
const {execFileSync} = require('node:child_process');
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm'), crypto = require('node:crypto'), os = require('node:os');
const ref = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repo = path.resolve(process.argv[2] || '../Repos/new-app-server');
const source = file => execFileSync('git', ['-C',repo,'show',`${ref}:${file}`], {encoding:'utf8'});
const mongoose = new (require(path.join(process.env.NODE_REFERENCE_MODULES || path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules'), 'mongoose')).Mongoose)();
if (mongoose.version !== '8.9.3') throw new Error('Expected cached production Mongoose 8.9.3');
const fixedNow = '2026-11-14T12:34:00.000Z';
class FixedDate extends Date {
 constructor(...args){super(...(args.length ? args : [fixedNow]));}
 static now(){return new Date(fixedNow).getTime();}
 // Omitted-locale Node formatting is process-dependent. Pin the synthetic environment explicitly,
 // not the business logic. Deployment locale/timezone still requires running TEST verification.
 toLocaleDateString(locale,options){return super.toLocaleDateString(locale || 'en-US',options);}
}
const uid = '000000000000000000000011', sid = '000000000000000000000021', cid = '000000000000000000000031';
const tid = '000000000000000000000041', ruleId = '000000000000000000000051', variantId = '000000000000000000000061';
const clean = value => JSON.parse(JSON.stringify(value));
const support = source('utils/classes/support.js');
const extract = name => {
 const start = support.indexOf(`    async ${name}(`), end = support.indexOf('\n    }', start);
 if(start < 0 || end < 0)throw new Error(`Missing cached method: ${name}`);
 return support.slice(start,end+6).trim().replace(`async ${name}(`,`async function ${name}(`);
};
let active, captured, cacheSet;
const chain = value => ({sort(){return this;},limit(){return this;},select(){return this;},lean:async()=>value,then:(ok,bad)=>Promise.resolve(value).then(ok,bad)});
const models = {
 waitlist:{find:()=>chain(active.sessions || []),findOne:()=>chain(active.session || null)},
 consultant:{findById:()=>chain(active.consultant || null)},
 transaction:{find:()=>chain(active.transactions || [])},
 walletTransaction:{find:()=>chain(active.wallets || []),findOne:()=>chain(active.refundTx || null)},
 consultantRequestModel:{findOne:()=>chain(active.form || null)},
 userOfferState:{find:f=>chain(f.isActive ? active.activeStates || [] : active.usedStates || [])},
 offerRule:{findById:()=>chain(active.rule || null)},offerVariant:{findById:()=>chain(active.variant || null)},
 supportQueryMaster:{find:()=>chain(active.catalogRows || []),findOne:()=>chain(active.query || null)}
};
const ctx = vm.createContext({Date:FixedDate,console:{log(){},error(){}},crypto,
 CacheService:{get:async()=>active.cache || null,set:async(...args)=>{cacheSet=args;}},
 withTimeout:async promise=>promise,
 require:name=>{if(name==='../models'||name==='../../models')return models;throw new Error('Unexpected source dependency');}
},{codeGeneration:{strings:false,wasm:false}});
function moduleFrom(file, customRequire){const module={exports:{}};ctx.module=module;ctx.require=customRequire;
 vm.runInContext(`(function(require,module,exports){${source(file)}\n})(require,module,module.exports)`,ctx,{timeout:1000});return module.exports;}
const handlerRequire = name => name === 'mongoose' ? mongoose : name === '../../models' ? models : name === '../../_constant' ? {AWS_CREDS:{MEDIA_URL:'https://test-bucket.s3.test-region.amazonaws.com/'}} : (()=>{throw new Error('Unexpected check dependency');})();
const duration = moduleFrom('utils/classes/support-checks/duration-mismatch.js',handlerRequire);
const history = moduleFrom('utils/classes/support-checks/history-status.js',handlerRequire);
const payments = moduleFrom('utils/classes/support-checks/payment-status.js',handlerRequire);
const refunds = moduleFrom('utils/classes/support-checks/refund-status.js',handlerRequire);
const offers = moduleFrom('utils/classes/support-checks/offer-status.js',handlerRequire);
const registry = moduleFrom('utils/classes/support-checks/index.js',name=>({
 './duration-mismatch':duration,'./history-status':history,'./payment-status':payments,'./refund-status':refunds,'./offer-status':offers
})[name]);
ctx.checkRegistry = registry;
ctx.renderTemplate = (template,data={}) => typeof template !== 'string' ? '' : template.replace(/\{\{\s*([a-zA-Z0-9_]+)\s*\}\}/g,(_,key)=>data[key] == null ? '' : String(data[key]));
ctx.require=name=>{if(name==='../models')return models;if(name==='../_constant')return {AWS_CREDS:{MEDIA_URL:'https://test-bucket.s3.test-region.amazonaws.com/'}};throw new Error('Unexpected service dependency');};
const engine=vm.runInContext('('+extract('runQueryCheck')+')',ctx),catalog=vm.runInContext('('+extract('getCatalog')+')',ctx);
const recentConsultations=vm.runInContext('('+extract('getUserRecentConsultations')+')',ctx),recentPayments=vm.runInContext('('+extract('getUserRecentPayments')+')',ctx);
const session=(seconds=61,amount=10,age=0)=>({_id:sid,user_id:uid,consultant_id:cid,createdAt:new Date(new Date(fixedNow)-age),requested_time:120,status:'completed',
 session_info:{mode:'chat',price:5},onCompletion:{callDurationInSeconds:seconds,amountToDeduct:amount}});
const cases=[];
async function add(name,key,records={},input={consultationId:sid},queryOverride={}){
 active={...clean(records),query:{queryCode:'Q',status:true,userType:'user',type:'system_check',checkKey:key,responses:{},...queryOverride}};
 const handler=registry[key];
 const expected=handler?await handler.run({userId:uid,input}):null;
 const checked=await engine('Q',input,{_id:uid},'user');
 cases.push({name,key,input,records:clean(active),expected:clean(expected),checked:clean(checked)});
}
(async()=>{
 for(const seconds of [0,1,59,60,61,119,120])for(const amount of [0,5,10,15])await add(`duration-${seconds}-${amount}`,'CHAT_CONSULTATION_RELATED',{session:session(seconds,amount)});
 for(const age of [7*86400000-1,7*86400000,7*86400000+1])await add(`dispute-boundary-${age}`,'CALL_DURATION_MISMATCH',{session:session(60,10,age)});
 for(const ended of ['user','cons','consultant','admin','system','Other'])await add(`disconnect-${ended}`,'BOTH_CONSULTATION_RELATED',{session:{...session(),logs:[{callEndedBy:'system'},{callEndedBy:ended}],coupon:{couponCode:'TEST',discount:10}}});
 for(const key of Object.keys(registry))await add(`registry-${key}`,key,{session:session(),consultant:{_id:cid,name:'Test Consultant'}});
 await add('invalid-selection','CHAT_CONSULTATION_RELATED',{}, {consultationId:'invalid'});
 await add('session-not-found','CHAT_CONSULTATION_RELATED',{});
 await add('history-with-lap','CHAT_HISTORY',{session:{...session(0,5),onCompletion:{amountToDeduct:5},timeLap:{startTime:'2026-11-14T10:00:00.000Z',endTime:'2026-11-14T10:01:01.000Z'}},consultant:{name:'Test'}});
 for(const month of ['01','08','09','12'])await add(`history-month-${month}`,'CHAT_HISTORY',{session:{...session(),createdAt:`2026-${month}-06T03:04:00.000Z`},consultant:{name:'Test'}});
 for(const status of ['COMPLETED','SUCCESS','INITIATED','PENDING','FAILED','FAILURE','paid','unknown','',null])await add(`payment-${status}`,'PAYMENT_STATUS',{transactions:[{_id:tid,status,paidAmount:100,coins:84.75,createdAt:fixedNow}]},{});
 await add('mixed-payments','PAYMENT_PENDING',{transactions:['FAILED','COMPLETED','PENDING'].map((status,i)=>({_id:tid,status,paidAmount:i?0:100,baseAmount:50,createdAt:fixedNow,paymentGateway:'PHONEPE'}))},{});
 for(const status of ['canceled','missed','completed'])await add(`refund-${status}`,'REFUND_STATUS',{session:{...session(),status}});
 await add('form-refund','REFUND_STATUS',{session:session(),form:{isAmountRefunded:true,refundDetail:{refundAmount:5,refundDate:fixedNow}}});
 await add('ledger-refund','REFUND_STATUS',{session:session(),refundTx:{coins:8,createdAt:fixedNow}});
 for(const type of ['PER_MINUTE','PERCENT','FIXED','OTHER'])for(const duration of [0,29,30,61])await add(`offer-${type}-${duration}`,'OFFER_STATUS',{
  activeStates:[{offerRuleId:ruleId,variantId,updatedAt:fixedNow}],usedStates:[{offerRuleId:ruleId,variantId,timesUsed:2,lastUsedAt:fixedNow,isExhausted:true}],
  rule:{_id:ruleId,name:'ONBOARDING_V1 — Friendly offer',description:''},variant:{_id:variantId,type,price:5,duration,name:'Test variant'}},{});
 await add('static-answer','UNKNOWN',{}, {}, {type:'static',checkKey:null,answer:'Static answer'});
 await add('unsupported','UNKNOWN',{},{});
 await add('template-override','CHAT_CONSULTATION_RELATED',{session:session()}, {consultationId:sid}, {responses:{ok:'Custom {{duration}} and {{missing}}'}});
 const catalogs=[];
 for(const rows of [[],[{mainCategory:'Help',subCategory:'Account',queryCode:'Q',question:'Question',answer:'Answer',actionType:'NONE'}],
 [{mainCategory:'Help',subCategory:'Money',queryCode:'P',question:'Recharge?',answer:'DO NOT EXPOSE',actionType:'PAYMENT'},
 {mainCategory:'Help',subCategory:'Chat',queryCode:'C',question:'Chat 😀?',answer:'Answer',type:'static',actionType:'WAITLIST'}]]){
  active={catalogRows:rows};cacheSet=null;const expected=await catalog('user','en','');
  catalogs.push({rows,expected:clean(expected),cache:clean(cacheSet)});
  catalogs.push({rows,clientEtag:'W/'+expected.etag,expected:clean(await catalog('user','en','W/'+expected.etag))});
 }
 const recents=[];
 for(const mode of ['chat','audio','voice','call','other'])for(const seconds of [0,29,30,59,60,89,90]){
  const records={sessions:[{...session(),requested_time:seconds,session_info:{mode:mode==='other'?'chat':mode,price:5,callModeCourier:mode==='other'?'livekit':''}}],consultant:{_id:cid,userName:'Test Name',profileImage:'profile/test.png'}};
  active=records;recents.push({kind:'consultation',records,mode,expected:clean(await recentConsultations(uid,mode))});
 }
 for(const reason of ['topup','wallet_add','refund','wallet_refund','consult','session_book','gift','other'])for(const transactionType of [0,1,'0','1']){
  const records={wallets:[{_id:tid,userId:uid,transactionFor:reason,transactionType,coins:0,totalAmountPayToPlateform:10,walletDeductReason:'Deduction reason',createdAt:fixedNow}]};
  active=records;recents.push({kind:'payment',records,expected:clean(await recentPayments(uid))});
 }
 const savedDate=ctx.Date;ctx.Date=Date;
 const TicketModel=moduleFrom('utils/models/customer-support-query-model.js',name=>name==='mongoose'?mongoose:
  name==='../functions/auto-tracking-helpers'?{trackSupportEntry:async()=>{}}:name==='./admin'?{findOne:async()=>null}:(()=>{throw new Error('Unexpected schema dependency');})());
 ctx.Date=savedDate;
 const ticketSchemas=[];
 for(const snapshot of [{},{outcome:'ok',data:{amount:100},ignored:'drop'},{outcome:true,data:null},{outcome:7},true,[],null]){
  const payload={_id:tid,userId:uid,userType:'user',mainCategory:'A',subCategory:'B',selectedQuery:'Question',selectedQueryCode:'Q',
   associatedWaitlistId:null,associatedPaymentId:null,meta:{},checkInput:{},checkSnapshot:snapshot||{},dedupeKey:`${uid}:Q:general`,
   comments:'',screenshotUrl:'',title:'Question',description:'Question',supportType:'QUERY',status:'open',isResolved:false,
   ticketNumber:'#QUERY_8',createdAt:fixedNow,updatedAt:fixedNow,__v:0};
  const doc=new TicketModel(payload),error=doc.validateSync();
  ticketSchemas.push({snapshot,expected:error?null:clean(doc.toObject({minimize:false})),invalid:Boolean(error)});
 }
 const Joi=require(path.join(process.env.NODE_REFERENCE_MODULES||path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules'),'joi'));
 if(Joi.version!=='17.13.3')throw new Error('Expected cached production Joi 17.13.3');
 const validators=moduleFrom('utils/validators/mobile/support-validation.js',name=>{if(name==='joi')return Joi;throw new Error('Unexpected validation dependency');});
 const validations=[];
 for(const kind of ['check','ticket']){
  const schema=kind==='check'?validators.QueryCheckSchema():validators.RaiseBotTicketSchema();
  const baseline=kind==='check'?{}:{mainCategory:'A',subCategory:'B',selectedQuery:'Question',selectedQueryCode:'Q'};
  validations.push({kind,input:{},error:schema.validate({}).error?.details[0].message||null});
  for(const field of Object.keys(schema.describe().keys))for(const value of [null,'',0,1,true,{},[],['x'],'text']){
   const input={...baseline,[field]:value};validations.push({kind,input,error:schema.validate(input).error?.details[0].message||null});
  }
  const input={...baseline,unknown:'x'};validations.push({kind,input,error:schema.validate(input).error?.details[0].message||null});
 }
 const file='src/test/resources/support-bot-node-735a12d.json';
 fs.writeFileSync(file,JSON.stringify({sourceCommit:ref,fixedNow,defaultLocale:'en-US',defaultTimezone:'UTC',userId:uid,consultantId:cid,sessionId:sid,cases,catalogs,recents,ticketSchemas,validations,
  evidence:'Actual cached source functions, stubbed Mongo/cache/check deadlines; no running Node server, real datastores or providers.'},null,2)+'\n');
 console.log(`Generated ${cases.length} check/engine, ${catalogs.length} catalog and ${recents.length} recent-record fixtures; no live dependencies.`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
