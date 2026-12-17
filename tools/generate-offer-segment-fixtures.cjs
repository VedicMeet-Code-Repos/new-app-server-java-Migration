'use strict';
// Actual cached source functions, synthetic model results only. No app bootstrap or datastore.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=process.argv[2];
if(!repo||!path.isAbsolute(repo))throw Error('Supply absolute cached Node repository');
const ObjectId=require(path.join(require('node:os').homedir(),'vedicmeet-build/node-reference/node_modules/mongodb')).ObjectId;
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const files={segments:'rest-apis/modules/offer/services/user-segment.service.js',engine:'rest-apis/modules/offer/services/offer-engine.service.js',window:'rest-apis/modules/offer/utils/offer-time-window.js',validator:'rest-apis/modules/offer/validators/offer.validator.js',controller:'rest-apis/modules/offer/controllers/offer.controller.js'};
const sources=Object.fromEntries(Object.entries(files).map(([key,file])=>[key,read(file)]));
const referenceRoot=path.join(require('node:os').homedir(),'vedicmeet-build/node-reference/node_modules');
const Joi=require(path.join(referenceRoot,'joi'));
const lock=JSON.parse(read('package-lock.json'));
if(Joi.version!=='17.13.3'||lock.packages['node_modules/joi']?.version!==Joi.version)throw Error('Pinned Joi reference drift');
global.fetch=()=>{throw Error('Network forbidden');};
const RealDate=Date,actor='507f1f77bcf86cd799439011',instant='2026-11-18T06:30:00.000Z';
const date=value=>({$date:value}),oid=value=>({$oid:value});
const baseUser=()=>({_id:oid(actor),details:{phone:'9000000001'},wallet:0,device:{uuid:['synthetic-old-uuid','synthetic-last-uuid']}});
const normalFacet=()=>({completedByPhone:[{totalConsultations:0,todayConsultations:0,last7dConsultations:0,last14dConsultations:0,last21dConsultations:0,last30dConsultations:0}],completedByPhonePrivateCall:[{count:0}],completedByDevice:[{count:0}],failedIn24h:[{count:0}]});
function encode(value){
 if(value instanceof RealDate)return Number.isNaN(value.getTime())?{$invalidDate:true}:{$date:value.toISOString()};
 if(value instanceof ObjectId)return {$oid:value.toHexString()};
 if(typeof value==='number'&&!Number.isFinite(value))return {$number:String(value)};
 if(Array.isArray(value))return value.map(encode);
 if(value&&typeof value==='object'){
  const entries=Object.fromEntries(Object.entries(value).map(([key,item])=>[key,encode(item)]));
  return Object.keys(value).length===1&&['$date','$oid','$number','$literal'].includes(Object.keys(value)[0])?{$literal:entries}:entries;
 }
 return value;
}
async function observe(spec){
 const now=spec.when||instant,tz=spec.tz||'UTC',prior=process.env.TZ;process.env.TZ=tz;
 try{
  class FrozenDate extends RealDate{constructor(...args){super(...(args.length?args:[RealDate.parse(now)]));}static now(){return RealDate.parse(now);}}
  function revive(value){
   if(Array.isArray(value))return value.map(revive);
   if(value&&typeof value==='object'){
    if(Object.keys(value).length===1){if(Object.hasOwn(value,'$date'))return new FrozenDate(value.$date);if(Object.hasOwn(value,'$oid'))return new ObjectId(value.$oid);if(Object.hasOwn(value,'$number'))return Number(value.$number);if(Object.hasOwn(value,'$literal'))return value.$literal;}
    return Object.fromEntries(Object.entries(value).map(([key,item])=>[key,revive(item)]));
   }return value;
  }
  const user=revive(Object.hasOwn(spec,'user')?spec.user:baseUser()),recharge=revive(spec.recharge??null);
  const facet=revive(Object.hasOwn(spec,'facet')?spec.facet:normalFacet()),offers=revive(spec.offers||[]),queries=[];
  const models={
   user:{findOne(filter){queries.push({collection:'users',op:'findOne',filter:encode(filter)});return {lean:async()=>{if(spec.fail==='user')throw Error('synthetic-user-read');return user;}};}},
   walletTransaction:{findOne(filter,projection,options){queries.push({collection:'wallet_transactions',op:'findOne',filter:encode(filter),sort:encode(options?.sort||{})});return {lean:async()=>{if(spec.fail==='wallet')throw Error('synthetic-wallet-read');return recharge;}};}},
   waitlist:{aggregate(pipeline){queries.push({collection:'waitlists',op:'aggregate',pipeline:encode(pipeline)});return spec.fail==='stats'?Promise.reject(Error('synthetic-stats-read')):Promise.resolve(facet===null?[]:[facet]);}}
  };
  const rule={aggregate:async pipeline=>{queries.push({collection:'offer_rules',op:'aggregate',pipeline:encode(pipeline)});if(spec.fail==='rules')throw Error('synthetic-rules-read');return offers;}};
  function load(source,imports){const module={exports:{}};const context=vm.createContext({module,Date:FrozenDate,Intl,console:{log(){},warn(){},error(){}},require(name){if(Object.hasOwn(imports,name))return imports[name];throw Error('Unexpected source dependency');}},{codeGeneration:{strings:false,wasm:false}});vm.runInContext(source,context,{timeout:1000});return module.exports;}
  const segment=load(sources.segments,{'../../../../utils/models/index':models,mongodb:{ObjectId}});
  let result,threw=false,error;
  try{
   if(spec.op==='stats')result=await segment.getWaitlistConsultationStats(user,new FrozenDate());
   else if(spec.op==='segments')result=await segment.getUserSegments(spec.userId??actor,
      spec.preloaded?{userObj:user,...(Object.hasOwn(spec,'stats')?{waitlistStats:revive(spec.stats)}:{})}:{});
   else{
    const window=load(sources.window,{}),engine=load(sources.engine,{'../../../../utils/models/index':models,
      '../models/offer-rule.model':rule,'../models/user-offer-state.model':{},'../models/offer-variant.model':{},
      mongoose:{Types:{ObjectId}},'./user-segment.service':segment,'../utils/offer-time-window':window});
    if(spec.op==='eligibleHttp'){
      const validator=load(sources.validator,{joi:Joi});
      const controller=load(sources.controller,{'../services/offer-engine.service':engine,'../services/offer-consume.service':{},
        '../models/user-offer-state.model':{},'../models/offer-rule.model':rule,'../validators/offer.validator':validator});
      let status=200,body;const res={status(value){status=value;return res;},json(value){body=JSON.parse(JSON.stringify(value));return res;}};
      await controller.getEligibleOffers({body:revive(spec.input)},res);result={status,body};
    }else result=await engine.getEligibleOffers({userId:actor,mode:'CHAT',consultantId:'ignored-source-field',consultantStatus:'OFFLINE'});
   }
  }catch(failure){threw=true;error=failure.message;}
  return {...spec,when:now,tz,user:encode(user),recharge:encode(recharge),facet:encode(facet),offers:encode(offers),queries,
    threw,...(threw?{error}:{expected:encode(result)})};
 }finally{if(prior===undefined)delete process.env.TZ;else process.env.TZ=prior;}
}
async function main(){const specs=[];
 for(const phone of [undefined,null,'',false,0,' ','9000000001',9000000001,[],{}]){
  const user=baseUser();user.details=phone===undefined?{}:{phone};specs.push({name:'stats-phone-'+JSON.stringify(phone),op:'stats',user});
 }
 for(const uuid of [undefined,null,[],['first'],['first','last'],['first',null],['first',''],['first',0],['first',false],['first',' '],['first',{}],'not-array']){
  const user=baseUser();user.device=uuid===undefined?{}:{uuid};specs.push({name:'stats-uuid-'+JSON.stringify(uuid),op:'stats',user});
 }
 for(const tz of ['UTC','Asia/Kolkata','America/New_York'])for(const when of [instant,'2026-11-17T18:29:59.999Z','2026-11-17T18:30:00.000Z','2026-03-08T08:30:00.000Z','2026-11-01T08:30:00.000Z'])specs.push({name:'stats-time-'+tz+'-'+when,op:'stats',tz,when});
 specs.push({name:'stats-null-user',op:'stats',user:null},{name:'stats-no-id',op:'stats',user:{details:{phone:'9000000001'}}},
  {name:'stats-string-id',op:'stats',user:{...baseUser(),_id:actor}},{name:'stats-no-result',op:'stats',facet:null},
  {name:'stats-missing-branches',op:'stats',facet:{}},{name:'stats-populated',op:'stats',facet:{completedByPhone:[{totalConsultations:12,todayConsultations:1,last7dConsultations:3,last14dConsultations:4,last21dConsultations:7,last30dConsultations:9}],completedByPhonePrivateCall:[{count:4}],completedByDevice:[{count:6}],failedIn24h:[{count:2}]}});
 specs.push({name:'segments-default',op:'segments'},{name:'segments-null-user',op:'segments',user:null});
 for(const fail of ['user','wallet','stats'])specs.push({name:'segments-error-'+fail,op:'segments',fail,user:{...baseUser(),wallet:250}});
 for(const age of [0,24*3600000-1,24*3600000,24*3600000+1,48*3600000,48*3600000+1,-3600000])specs.push({name:'signup-'+age,op:'segments',user:{...baseUser(),createdAt:date(new RealDate(RealDate.parse(instant)-age).toISOString())}});
 for(const wallet of [0,200,200.00001,201,'201',true,false,'','0x100','0b100000000','\u00a0201\u00a0','\u0085201\u0085',[],[201],{},null])specs.push({name:'wallet-'+JSON.stringify(wallet),op:'segments',user:{...baseUser(),wallet}});
 for(const hours of [71.999,72,72.001,96])for(const wallet of [50,50.001,100])specs.push({name:'remaining-'+hours+'-'+wallet,op:'segments',user:{...baseUser(),wallet},recharge:{createdAt:date(new RealDate(RealDate.parse(instant)-hours*3600000).toISOString()),coins:100}});
 for(const coins of [0,null,'',100,100.001,'0x100',true,[],[101],{},'bad'])specs.push({name:'same-day-'+JSON.stringify(coins),op:'segments',recharge:{createdAt:date(instant),coins,value:200}});
 for(const count of [0,1,2,3]){const facet=normalFacet();facet.failedIn24h=[{count}];specs.push({name:'failed-'+count,op:'segments',facet});}
 for(const days of [6.999,7,13.999,14,20.999,21,29.999,30,31])specs.push({name:'offline-'+days,op:'segments',user:{...baseUser(),createdAt:date('2026-01-01T00:00:00.000Z'),logs:[{status:'offline',timestamp:date(new RealDate(RealDate.parse(instant)-days*86400000).toISOString())}]}});
 for(const invalid of [undefined,null,'not-a-date',{},{$literal:{$date:'2026-11-18T06:30:00.000Z'}}])specs.push({name:'invalid-recharge-'+JSON.stringify(invalid),op:'segments',user:{...baseUser(),wallet:100},recharge:{...(invalid===undefined?{}:{createdAt:invalid}),coins:100}});
 for(const logs of [[null],[{status:'offline',timestamp:'invalid'}],[{status:'offline',timestamp:{$literal:{$date:'2026-10-18T06:30:00.000Z'}}}],[{status:'offline',timestamp:date('2026-10-18T06:30:00.000Z')},null],{}])specs.push({name:'logs-'+JSON.stringify(logs),op:'segments',user:{...baseUser(),wallet:250,createdAt:date(instant),logs}});
 for(const stats of [{totalConsultations:1,todayConsultations:0,last7dConsultations:0,last14dConsultations:0,last21dConsultations:0,last30dConsultations:0,failedIn24h:2},{}])specs.push({name:'preloaded-'+JSON.stringify(stats),op:'segments',preloaded:true,stats,user:{...baseUser(),wallet:250}});
 for(const tz of ['UTC','Asia/Kolkata'])for(const when of ['2026-11-17T18:29:59.999Z','2026-11-17T18:30:00.000Z'])specs.push({name:'recharge-midnight-'+tz+'-'+when,op:'segments',tz,when,recharge:{createdAt:date('2026-11-17T18:29:59.999Z'),coins:101}});
 for(const fail of [undefined,'user','stats','wallet','rules'])specs.push({name:'eligible-'+String(fail),op:'eligible',...(fail?{fail}:{}),user:{...baseUser(),wallet:250},offers:[{name:'always'},{name:'morning',timeWindow:{enabled:true,start:'10:00',end:'14:00'}},{name:'night',timeWindow:{enabled:true,start:'22:00',end:'02:00'}}]});
 specs.push({name:'eligible-no-user',op:'eligible',user:null},{name:'eligible-no-phone',op:'eligible',user:{_id:oid(actor)}});
 for(const start of ['10:00','10.0:00','1e1:00','0xA:00','0b1010:00','\u00a010\u00a0:00','10.5:00','bad','10:','10:00:ignored'])
   for(const when of [instant,'2026-11-18T15:30:00.000Z'])specs.push({name:'window-'+JSON.stringify(start)+'-'+when,op:'eligible',when,offers:[{name:'window',timeWindow:{enabled:true,start,end:'14:00'}}]});
 for(const [key,values]of Object.entries({userId:[null,'',false,0,[],{},' ', 'bad'],mode:['CHAT','CALL','AUDIO','chat','',null,3,['CHAT']],consultantId:['',' ',null,0],consultationCount:[0,1,-1,1.5,'0','01','1e2','0x10','1.0','',null,true,[],{},9007199254740991,9007199254740992],consultantStatus:['ONLINE','OFFLINE','online','ALL','',null,true],extra:['unknown']}))
   for(const value of values)specs.push({name:'http-'+key+'-'+JSON.stringify(value),op:'eligibleHttp',input:{userId:actor,[key]:value}});
 specs.push({name:'http-missing-user-id',op:'eligibleHttp',input:{}},{name:'http-source-valid-options',op:'eligibleHttp',input:{userId:actor,mode:'CHAT',consultantId:'ignored',consultationCount:'10',consultantStatus:'OFFLINE',device_info:null,device_id:{anything:true}}});
 for(const value of ['1.0000000000000001','1e-999','0e-999','+0','-0','0.000','-.0','.0','+.0','.000','0.','-0.','+0.00','0.1','0.10000000000000001','0.10000000000000001e1','1.00e2','+001e2','NaN','Infinity','\u00a01\u00a0','\u00851\u0085','1_000','1e1000','1e-324',-1.5])
   specs.push({name:'http-extra-count-'+JSON.stringify(value),op:'eligibleHttp',input:{userId:actor,consultationCount:value}});
 specs.push({name:'http-mode-before-unknown',op:'eligibleHttp',input:{extra:true,userId:actor,mode:'AUDIO'}},
   {name:'http-required-before-unknown',op:'eligibleHttp',input:{extra:true}},
   {name:'http-count-before-status',op:'eligibleHttp',input:{userId:actor,consultationCount:-1,consultantStatus:'invalid'}});
 const cases=[];for(const spec of specs)cases.push(await observe(spec));
 const out={sourceCommit:ref,nodeRuntime:process.version,actor,sourceHashes:Object.fromEntries(Object.entries(files).map(([key,file])=>[file,crypto.createHash('sha256').update(sources[key]).digest('hex')])),
  evidence:'Actual Node stats/segment/eligible functions with synthetic model results and captured query BSON types; no bootstrap/constants, datastore, Redis or provider. Does not execute Mongo aggregation.',cases};
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/offer-segment-node-735a12d.json'),JSON.stringify(out,null,2)+'\n');
 console.log(`Generated ${cases.length} actual source observations; synthetic models only, no Mongo/provider connection.`);
}
main().catch(error=>{console.error(`Reference failed: ${error.name}`);process.exitCode=1;});
