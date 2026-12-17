'use strict';
// Cached source/Joi/Mongoose queries only. Every collection transport is synthetic.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=process.argv[2];
if(!repo||!path.isAbsolute(repo))throw Error('Supply absolute cached Node repository');
const home=require('node:os').homedir(),offerRef=path.join(home,'vedicmeet-build/node-reference-offer');
const mongoose=new(require(path.join(offerRef,'node_modules/mongoose')).Mongoose)();mongoose.set('bufferCommands',false);
const Joi=require(path.join(home,'vedicmeet-build/node-reference/node_modules/joi')),{ObjectId}=mongoose.Types;
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const files={consume:'rest-apis/modules/offer/services/offer-consume.service.js',controller:'rest-apis/modules/offer/controllers/offer.controller.js',
 validator:'rest-apis/modules/offer/validators/offer.validator.js',offer:'rest-apis/modules/offer/models/user-offer-state.model.js',coupon:'rest-apis/modules/offer/models/user-coupon-state.model.js'};
const sources=Object.fromEntries(Object.entries(files).map(([key,file])=>[key,read(file)])),npmLock=JSON.parse(read('package-lock.json'));
if(Joi.version!=='17.13.3'||npmLock.packages['node_modules/joi']?.version!==Joi.version||mongoose.version!=='8.14.1'
 ||npmLock.packages['node_modules/mongoose']?.integrity!==JSON.parse(fs.readFileSync(path.join(offerRef,'package-lock.json'),'utf8')).packages['node_modules/mongoose']?.integrity)throw Error('Reference version/integrity drift');
const when='2026-11-18T08:30:00.000Z',actor='507f1f77bcf86cd799439011',rule='507f1f77bcf86cd799439012',variant='507f1f77bcf86cd799439013';
mongoose.now=()=>new Date(when);
function load(source,imports,bindings={}){const module={exports:{}};const context=vm.createContext({module,Date,...bindings,console:{error(){},log(){},warn(){}},require(name){if(Object.hasOwn(imports,name))return imports[name];throw Error('Unexpected source import');}},{codeGeneration:{strings:false,wasm:false}});vm.runInContext(source,context,{timeout:1000});return module.exports;}
const Offer=load(sources.offer,{mongoose}),Coupon=load(sources.coupon,{mongoose});
let spec,queries;
function encode(v){if(v instanceof Date)return {$date:v.toISOString()};if(v instanceof ObjectId)return {$oid:v.toHexString()};if(Array.isArray(v))return v.map(encode);if(v&&typeof v==='object')return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,encode(x)]));return v;}
for(const [model,key]of[[Offer,'offers'],[Coupon,'coupons']])model.collection.updateMany=async(filter,update)=>{
 queries.push({collection:key==='offers'?'user_offer_states':'user_coupon_states',filter:encode(filter),update:encode(update)});
 if(spec.fail===key)throw Error('synthetic-'+key+'-write');return {acknowledged:true,modifiedCount:spec[key]||0};
};
const start=sources.consume.indexOf('const cancelActiveOffer ='),end=sources.consume.indexOf('const cancelOfferFromWaitlist =');
const releaseEnd=sources.consume.indexOf('const couponAppliedCoupon =',end);
if(start<0||end<=start||releaseEnd<=end)throw Error('Source extraction boundary drift');
const cancel=load(sources.consume.slice(start,end)+'\nmodule.exports=cancelActiveOffer;',{}, {UserOfferState:Offer,UserCouponState:Coupon});
const validator=load(sources.validator,{joi:Joi});
const controller=load(sources.controller,{'../services/offer-engine.service':{},'../services/offer-consume.service':{cancelActiveOffer:cancel},'../models/user-offer-state.model':Offer,'../models/offer-rule.model':{},'../validators/offer.validator':validator});
async function observe(input){
 spec={offers:0,coupons:0,input:{userId:actor},...input};queries=[];let expected,threw=false,error;
 try{
  if(spec.op==='release'){
   const models={waitlist:{async findOne(filter){queries.push({collection:'waitlists',filter:encode(filter)});return spec.waitlist;}}};
   const release=load(sources.consume.slice(end,releaseEnd)+'\nmodule.exports=cancelOfferFromWaitlist;',{}, {models,mongoose,ObjectId});
   expected=await release(actor);
  }else if(spec.op==='service')expected=await cancel(spec.input.userId,spec.input.offerRuleId,spec.input.variantId);
  else{let status=200,body;const res={status(value){status=value;return res;},json(value){body=JSON.parse(JSON.stringify(value));return res;}};
   await controller.removeOffer({body:spec.input},res);expected={status,body};}
 }catch(failure){threw=true;error=failure.message;}
 // Promise.all can reject before the other thenable settles; flush both synthetic writes.
 await new Promise(resolve=>setImmediate(resolve));
 return {...spec,when,queries,threw,...(threw?{error}:{expected:encode(expected)})};
}
async function main(){
 const cases=[];
 for(const offers of [0,1,2])for(const coupons of [0,1,2])cases.push({name:`counts-${offers}-${coupons}`,offers,coupons});
 for(const extra of [{offerRuleId:rule},{variantId:variant},{offerRuleId:rule,variantId:variant},{device_info:null,device_id:{anything:true}}])cases.push({name:'options-'+JSON.stringify(extra),offers:1,coupons:1,input:{userId:actor,...extra}});
 for(const key of ['userId','offerRuleId','variantId'])for(const value of ['',null,0,false,[],{},'bad',' '])cases.push({name:'input-'+key+'-'+JSON.stringify(value),input:{userId:actor,[key]:value}});
 cases.push({name:'missing-user',input:{}},{name:'unknown',input:{userId:actor,extra:true}},
  {name:'required-before-unknown',input:{extra:true}}, {name:'optional-before-unknown',input:{userId:actor,offerRuleId:'',extra:true}},
  {name:'two-invalid-cast-priority',input:{userId:actor,offerRuleId:'bad-rule',variantId:'bad-variant'}},
  {name:'bad-user-plus-rule',input:{userId:'bad-user',offerRuleId:'bad-rule'}});
 for(const fail of ['offers','coupons'])cases.push({name:'failure-'+fail,offers:1,coupons:1,fail});
 for(const [offers,coupons]of[[0,0],[0,1],[1,0],[1,1]])cases.push({name:`service-${offers}-${coupons}`,op:'service',offers,coupons});
 for(const waitlist of [null,{}, {coupon:{}},{coupon:{offerId:rule,variantId:variant}},{coupon:{couponId:variant,code:'SYNTHETIC'}}])cases.push({name:'release-'+JSON.stringify(waitlist),op:'release',waitlist});
 const observations=[];for(const c of cases)observations.push(await observe(c));
 const out={sourceCommit:ref,nodeRuntime:process.version,joiVersion:Joi.version,mongooseVersion:mongoose.version,actor,
 evidence:'Actual cached cancel/release/controller/Joi and Mongoose update casting/timestamps; synthetic driver methods only. Java deliberately uses an atomic transaction instead of source Promise.all partial writes; no native DB/Redis/provider execution.',
 sourceHashes:Object.fromEntries(Object.entries(files).map(([key,file])=>[file,crypto.createHash('sha256').update(sources[key]).digest('hex')])),cases:observations};
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/discount-cancel-node-735a12d.json'),JSON.stringify(out,null,2)+'\n');
 console.log(`Generated ${observations.length} source cancellation observations; synthetic transport only.`);
}
main().catch(error=>{console.error('Reference failed: '+error.name+': '+error.message);process.exitCode=1;});
