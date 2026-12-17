'use strict';
// Cached source functions, real Joi and Mongoose population, synthetic I/O only.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=process.argv[2];
if(!repo||!path.isAbsolute(repo))throw Error('Supply absolute cached Node repository');
const refRoot=path.join(require('node:os').homedir(),'vedicmeet-build/node-reference/node_modules');
const offerRef=path.join(require('node:os').homedir(),'vedicmeet-build/node-reference-offer');
const mongoose=new(require(path.join(offerRef,'node_modules/mongoose')).Mongoose)();
mongoose.set('bufferCommands',false);
const {ObjectId}=mongoose.Types,Joi=require(path.join(refRoot,'joi'));
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const files={consume:'rest-apis/modules/offer/services/offer-consume.service.js',window:'rest-apis/modules/offer/utils/offer-time-window.js',
 validator:'rest-apis/modules/offer/validators/offer.validator.js',controller:'rest-apis/modules/offer/controllers/offer.controller.js',
 common:'utils/common-functions.js',rule:'rest-apis/modules/offer/models/offer-rule.model.js'};
const sources=Object.fromEntries(Object.entries(files).map(([key,file])=>[key,read(file)]));
const npmLock=JSON.parse(read('package-lock.json')),localLock=JSON.parse(fs.readFileSync(path.join(offerRef,'package-lock.json'),'utf8'));
if(Joi.version!=='17.13.3'||npmLock.packages['node_modules/joi']?.version!==Joi.version)throw Error('Joi version drift');
if(mongoose.version!=='8.14.1'||npmLock.packages['node_modules/mongoose']?.version!==mongoose.version
 ||npmLock.packages['node_modules/mongoose']?.integrity!==localLock.packages['node_modules/mongoose']?.integrity)throw Error('Mongoose pinned source version/integrity drift');
const RealDate=Date,when='2026-11-18T06:30:00.000Z',actor='507f1f77bcf86cd799439011',ruleId='507f1f77bcf86cd799439012';
const va='507f1f77bcf86cd799439013',vb='507f1f77bcf86cd799439014',vc='507f1f77bcf86cd799439015',dangling='507f1f77bcf86cd799439016';
class FrozenDate extends RealDate{constructor(...args){super(...(args.length?args:[when]));}static now(){return RealDate.parse(when);}}
function load(code,imports,bindings={}){const module={exports:{}};const context=vm.createContext({module,Date:FrozenDate,Intl,...bindings,console:{error(){},log(){},warn(){}},require(name){if(Object.hasOwn(imports,name))return imports[name];throw Error('Unexpected source dependency');}},{codeGeneration:{strings:false,wasm:false}});vm.runInContext(code,context,{timeout:1000});return module.exports;}
const Rule=load(sources.rule,{mongoose},{Date:RealDate});const Variant=mongoose.model('offer_variant',new mongoose.Schema({},{strict:false}));
const realFind=Variant.find;let variants=[],queries=[],spec;
Variant.find=function(filter,fields,options){
 queries.push({collection:'offer_variants',op:'populateFind',filter:encode(filter)});
 const query=realFind.call(this,filter,fields,options);query.exec=async()=>{fail('populate');return variants;};return query;
};
const oid=value=>({$oid:value});
function revive(v){if(Array.isArray(v))return v.map(revive);if(v&&typeof v==='object'){if(Object.keys(v).length===1&&v.$oid)return new ObjectId(v.$oid);return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,revive(x)]));}return v;}
function encode(v){if(v instanceof RealDate)return {$date:v.toISOString()};if(v instanceof ObjectId)return {$oid:v.toHexString()};if(Array.isArray(v))return v.map(encode);if(v&&typeof v==='object')return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,encode(x)]));return v;}
function fail(stage){if(spec.fail===stage)throw Error('synthetic-'+stage+'-read');}
const defaults=()=>({user:{_id:oid(actor),details:{phone:'9000000001'}},eligible:[],active:[],coupons:[],alreadyActive:null,fullRule:null,variants:[]});
const best=()=>({_id:oid(ruleId),name:'projected',variants:[{_id:oid(va),isActive:true,price:5}],display:{priority:1}});
const full=()=>({_id:oid(ruleId),name:'complete',description:'full-rule-field',variants:[oid(vc),oid(va),oid(vb),oid(va),oid(dangling)],applicableModes:['CHAT','CALL'],frequency:{maxUseCount:3}});
const choices=()=>[{_id:oid(va),isActive:true,price:5},{_id:oid(vb),isActive:false,price:3},{_id:oid(vc),isActive:true,price:7}];
const getSource=sources.consume.slice(sources.consume.indexOf('const getActiveOffer ='),sources.consume.indexOf('/**\n * Cancel / deactivate'));
if(!getSource.startsWith('const getActiveOffer =')||!getSource.trimEnd().endsWith('};'))throw Error('Source extraction boundary drift');
const throwSource=sources.common.slice(sources.common.indexOf('const throwError ='),sources.common.indexOf('module.exports',sources.common.indexOf('const throwError =')));
if(!throwSource.trimEnd().endsWith('};'))throw Error('throwError extraction boundary drift');
const throwError=load(throwSource+'\nmodule.exports=throwError;',{}),window=load(sources.window,{}),validators=load(sources.validator,{joi:Joi});
async function observe(input){
 spec={...defaults(),...input};queries=[];variants=revive(spec.variants);
 const record=(collection,op,filter)=>queries.push({collection,op,filter:encode(filter)});
 const models={user:{findOne(filter){record('users','findOne',filter);return {lean:async()=>{fail('user');return revive(spec.user);}};}},waitlist:{async countDocuments(filter){record('waitlists','countDocuments',filter);fail('count');return spec.count||0;}}};
 const state={find(filter){record('user_offer_states','find',filter);return {lean:async()=>{fail('stale');return [];}};},
  findOne(filter){record('user_offer_states','findOne',filter);return {lean:async()=>{fail('alreadyActive');return revive(spec.alreadyActive);}};},
  async aggregate(pipeline){queries.push({collection:'user_offer_states',op:'aggregate',pipeline:encode(pipeline)});fail('active');return revive(spec.active);}};
 const coupon={async aggregate(pipeline){queries.push({collection:'user_coupon_states',op:'aggregate',pipeline:encode(pipeline)});fail('coupon');return revive(spec.coupons);}};
 const rules={async aggregate(pipeline){queries.push({collection:'offer_rules',op:'aggregate',pipeline:encode(pipeline)});fail('eligible');return revive(spec.eligible);},
  findById(id){record('offer_rules','findById', {_id:id});let populated=false;return {populate(field){if(field!=='variants')throw Error('Unexpected population');populated=true;return this;},async lean(){fail('fullRule');const row=revive(spec.fullRule);return row&&populated?Rule.populate(row,{path:'variants',options:{lean:true}}):row;}};}};
 const active=load(getSource+'\nmodule.exports=getActiveOffer;',{}, {models,UserOfferState:state,UserCouponState:coupon,OfferRule:rules,ObjectId,
  ...window,throwError,async getUserSegments(id){queries.push({op:'segments',userId:id});fail('segments');return spec.segments||[];},
  async consumeOffer(input){queries.push({op:'consume',input:encode(input)});if(spec.fail==='consumeThrow')throw Error('synthetic-consume');return Object.hasOwn(spec,'consumeResult')?spec.consumeResult:{success:true,code:200};}});
 let expected,error,threw=false;
 try{
  if(spec.op==='http'){
   const controller=load(sources.controller,{'../services/offer-engine.service':{},'../services/offer-consume.service':{getActiveOffer:active},'../models/user-offer-state.model':state,'../models/offer-rule.model':rules,'../validators/offer.validator':validators});
   let status=200,body;const res={status(value){status=value;return res;},json(value){body=JSON.parse(JSON.stringify(value));return res;}};
   await controller.getActiveOffer({body:spec.input??{userId:spec.userId??actor}},res);expected={status,body};
  }else expected=await active({userId:spec.userId??actor});
 }catch(failure){threw=true;error=failure.message;}
 return {...spec,when,queries,threw,...(threw?{error}:{expected:encode(expected)})};
}
async function main(){
 const cases=[{name:'no-user',user:null},{name:'no-offers'},{name:'active-coupon',coupons:[{_id:oid(vb),type:'COUPON',offer:{code:'SYNTHETIC',pricingType:'FIXED',fixedPrice:3,applicableModes:['CHAT'],duration:60}}]},
  {name:'active-system',active:[{_id:oid(vb),type:'ACTIVE',offer:best()}]},
  {name:'best-full-rule',eligible:[best()],fullRule:full(),variants:choices()},
  {name:'already-active-full-rule',eligible:[best()],alreadyActive:{_id:oid(vc)},fullRule:full(),variants:choices()},
  {name:'best-rule-deleted',eligible:[best()]},
  {name:'best-null-variants',eligible:[best()],fullRule:{...full(),variants:null}},
  {name:'best-no-variant-property',eligible:[best()],fullRule:{_id:oid(ruleId),description:'no variants'}},
  {name:'all-variants-disabled',eligible:[best()],fullRule:full(),variants:choices().map(v=>({...v,isActive:false}))},
  {name:'all-windows-closed',eligible:[{...best(),timeWindow:{enabled:true,start:'22:00',end:'02:00'}}]},
  {name:'fallback-source-first-outside-window',eligible:[{...best(),name:'closed first',timeWindow:{enabled:true,start:'22:00',end:'02:00'}},{...best(),name:'selected second'}]},
  {name:'invalid-user-id',userId:'bad'}];
 for(const code of [409,410,500])cases.push({name:'consume-failed-'+code,eligible:[best()],consumeResult:{success:false,code,message:'synthetic-declined'}});
 for(const consumeResult of [{},{success:null},{success:false},null])cases.push({name:'consume-no-success-'+JSON.stringify(consumeResult),eligible:[best()],consumeResult});
 for(const fail of ['user','count','stale','coupon','active','segments','eligible','alreadyActive','fullRule','populate','consumeThrow'])cases.push({name:'error-'+fail,eligible:[best()],fullRule:full(),variants:choices(),fail});
 for(const name of ['active-coupon','active-system','best-full-rule','already-active-full-rule','no-user','no-offers','consume-failed-409','invalid-user-id','error-user','error-fullRule','fallback-source-first-outside-window']){
  cases.push({...cases.find(c=>c.name===name),name:'http-'+name,op:'http'});
 }
 for(const input of [{},{userId:''},{userId:null},{userId:0},{userId:[]},{userId:{}},{userId:' '},{userId:actor,extra:true},{extra:true},{userId:'',extra:true},{userId:actor,device_info:null,device_id:{anything:true}}])cases.push({name:'http-input-'+JSON.stringify(input),op:'http',input});
 const observations=[];for(const c of cases)observations.push(await observe(c));
 const out={sourceCommit:ref,nodeRuntime:process.version,joiVersion:Joi.version,mongooseVersion:mongoose.version,mongooseNpmLockIntegrityMatched:true,
 evidence:'Actual extracted getActiveOffer and throwError plus source controller/Joi and Mongoose populate; synthetic models and consume/segment adapters, captured query shapes; no native aggregation, lock, counter or datastore/provider execution.',
 actor,sourceHashes:Object.fromEntries(Object.entries(files).map(([key,file])=>[file,crypto.createHash('sha256').update(sources[key]).digest('hex')])),cases:observations};
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/active-offer-node-735a12d.json'),JSON.stringify(out,null,2)+'\n');
 console.log(`Generated ${observations.length} cached-source active-offer observations; no datastore/provider.`);
}
main().catch(error=>{console.error('Reference failed: '+error.name+': '+error.message);process.exitCode=1;});
