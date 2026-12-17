'use strict';
// Actual cached consumeOffer + pinned Mongoose casting/defaults/timestamps. Synthetic collection transports only.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=process.argv[2];
if(!repo||!path.isAbsolute(repo))throw Error('Absolute cached Node repository required');
const cache=path.join(require('node:os').homedir(),'vedicmeet-build/node-reference-offer');
const mongoose=new(require(path.join(cache,'node_modules/mongoose')).Mongoose)();mongoose.set('bufferCommands',false);
const {ObjectId}=mongoose.Types;
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const files={consume:'rest-apis/modules/offer/services/offer-consume.service.js',offer:'rest-apis/modules/offer/models/user-offer-state.model.js',
 coupon:'rest-apis/modules/offer/models/user-coupon-state.model.js',window:'rest-apis/modules/offer/utils/offer-time-window.js'};
const sources=Object.fromEntries(Object.entries(files).map(([key,file])=>[key,read(file)]));
const locked=JSON.parse(read('package-lock.json')).packages['node_modules/mongoose'];
const installed=JSON.parse(fs.readFileSync(path.join(cache,'package-lock.json'),'utf8')).packages['node_modules/mongoose'];
if(mongoose.version!=='8.14.1'||locked.version!==mongoose.version||locked.integrity!==installed.integrity)throw Error('Pinned Mongoose version/integrity drift');
const RealDate=Date,when='2026-11-18T08:30:00.000Z';
class FrozenDate extends RealDate{constructor(...args){super(...(args.length?args:[when]));}static now(){return RealDate.parse(when);}}
mongoose.now=()=>new RealDate(when);
const actor='507f1f77bcf86cd799439011',rule='507f1f77bcf86cd799439012',variant='507f1f77bcf86cd799439013',oldVariant='507f1f77bcf86cd799439014',state='507f1f77bcf86cd799439015';
function load(code,imports={},bindings={}){const module={exports:{}};const ctx=vm.createContext({module,Date:FrozenDate,Intl,...bindings,
 console:{error(){},log(){},warn(){}},require(name){if(Object.hasOwn(imports,name))return imports[name];throw Error('Unexpected source dependency');}},{codeGeneration:{strings:false,wasm:false}});
 vm.runInContext(code,ctx,{timeout:1000});return module.exports;}
function encode(v){if(v instanceof RealDate)return {$date:v.toISOString()};if(v instanceof ObjectId)return {$oid:v.toHexString()};
 if(Array.isArray(v))return v.map(encode);if(v&&typeof v==='object')return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,encode(x)]));return v;}
function revive(v){if(Array.isArray(v))return v.map(revive);if(v&&typeof v==='object'){
 if(Object.keys(v).length===1&&v.$oid)return new ObjectId(v.$oid);if(Object.keys(v).length===1&&v.$date)return new RealDate(v.$date);
 return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,revive(x)]));}return v;}
const copy=v=>revive(encode(v)),equal=(a,b)=>JSON.stringify(encode(a))===JSON.stringify(encode(b));
const Offer=load(sources.offer,{mongoose},{Date:RealDate}),Coupon=load(sources.coupon,{mongoose},{Date:RealDate});
let spec,queries,offers,coupons;
function matches(row,filter){return row&&Object.entries(filter).every(([key,value])=>{
 if(value&&typeof value==='object'&&!(value instanceof ObjectId)&&Object.hasOwn(value,'$lt'))return row[key]<value.$lt;
 return equal(row[key],value);
});}
function apply(row,update,insert){
 const set=update.$set||{},defaults=update.$setOnInsert||{};
 if(Object.keys(set).some(key=>Object.hasOwn(defaults,key)))throw Error('Reference update unexpectedly has conflicting operators');
 if(insert)Object.assign(row,copy(defaults));Object.assign(row,copy(set));
 for(const[key,value]of Object.entries(update.$inc||{}))row[key]=(row[key]||0)+value;
}
for(const[model,collection,rows]of[[Offer,'user_offer_states',()=>offers],[Coupon,'user_coupon_states',()=>coupons]]){
 model.collection.updateMany=async(filter,update,options)=>{queries.push({compiled:true,collection,op:'updateMany',filter:encode(filter),update:encode(update),options:encode(options)});
  let count=0;for(const row of rows())if(matches(row,filter)){apply(row,update,false);count++;}return {acknowledged:true,matchedCount:count,modifiedCount:count};};
 model.collection.findOne=async(filter)=>{const returned=copy(rows().find(row=>matches(row,filter))||null);queries.push({compiled:true,collection,op:'findOne',filter:encode(filter),returned:encode(returned)});return returned;};
 model.collection.updateOne=async(filter,update,options)=>{queries.push({compiled:true,collection,op:'updateOne',filter:encode(filter),update:encode(update),options:encode(options)});
  const row=rows().find(row=>matches(row,filter));if(row)apply(row,update,false);return {acknowledged:true,matchedCount:row?1:0,modifiedCount:row?1:0};};
 model.collection.findOneAndUpdate=async(filter,update,options)=>{const captured={compiled:true,collection,op:'findOneAndUpdate',filter:encode(filter),update:encode(update),options:encode(options)};queries.push(captured);
  let row=rows().find(row=>matches(row,filter)),insert=false;
  if(!row&&options.upsert){row={_id:new ObjectId(state)};for(const[key,value]of Object.entries(filter))if(!(value&&typeof value==='object'&&!(value instanceof ObjectId)))row[key]=copy(value);rows().push(row);insert=true;}
  if(!row){captured.returned=null;return null;}apply(row,update,insert);captured.returned=encode(copy(row));return copy(row);
 };
}
const start=sources.consume.indexOf('const consumeOffer ='),end=sources.consume.indexOf('const getActiveOffer =');
if(start<0||end<=start)throw Error('Source extraction drift');
const source=sources.consume.slice(start,end),windows=load(sources.window);
async function observe(input){
 spec={count:0,extended:false,unlimited:false,...input};queries=[];
 const initialOffers=spec.existing?[{_id:new ObjectId(state),userId:new ObjectId(actor),offerRuleId:new ObjectId(rule),
  variantId:new ObjectId(spec.oldVariant?oldVariant:variant),isActive:false,...(spec.missing?{}:{timesUsed:spec.used??0,isExhausted:spec.exhausted??false})}]:[];
 const initialCoupons=[{_id:new ObjectId('507f1f77bcf86cd799439016'),userId:new ObjectId(actor),couponId:new ObjectId('507f1f77bcf86cd799439017'),couponCode:'SYNTHETIC',isActive:true,timesUsed:4,isExhausted:false}];
 offers=copy(initialOffers);coupons=copy(initialCoupons);
 const ruleDoc={_id:new ObjectId(rule),isActive:true,trigger:{min:0,max:100},frequency:{maxUseCount:3},timeWindow:{unlimitedUses:spec.unlimited},userSegments:[],targetUsers:[]};
 const models={user:{async findOne(filter){queries.push({collection:'users',op:'findOne',filter:encode(filter),synthetic:true});return {_id:new ObjectId(actor),details:{phone:'9000000001'}};}},
 waitlist:{async countDocuments(filter){queries.push({collection:'waitlists',op:'countDocuments',filter:encode(filter),synthetic:true});return spec.count;},
  findOne(filter){queries.push({collection:'waitlists',op:'findOne',filter:encode(filter),synthetic:true});return {lean:async()=>spec.extended?{_id:new ObjectId('507f1f77bcf86cd799439018')}:null};}}};
 const consume=load(source+'\nmodule.exports=consumeOffer;',{}, {LOCK_TTL:10,models,UserOfferState:Offer,UserCouponState:Coupon,
 OfferRule:{findOne(filter){queries.push({collection:'offer_rules',op:'findOne',filter:encode(filter),synthetic:true});return {lean:async()=>copy(ruleDoc)};}},
 ObjectId,...windows,async acquireLock(key,ttl){queries.push({op:'acquireLock',key,ttl,synthetic:true});return 'SYNTHETIC-LOCK';},
 async releaseLock(key,token){queries.push({op:'releaseLock',key,token,synthetic:true});return true;},async getUserSegments(){return [];}});
 const result=await consume({userId:actor,offerRuleId:rule,variantId:variant});
 return {...spec,when,rule:encode(ruleDoc),initialOffers:encode(initialOffers),initialCoupons:encode(initialCoupons),queries,
  expected:encode(result),finalOffers:encode(offers),finalCoupons:encode(coupons)};
}
async function main(){
 const cases=[{name:'fresh-limited'},{name:'fresh-unlimited',unlimited:true},{name:'existing-limited',existing:true,used:2},
  {name:'switch-limited-exhausted',existing:true,oldVariant:true,used:7,exhausted:true},
  {name:'switch-unlimited-exhausted',existing:true,oldVariant:true,used:7,exhausted:true,unlimited:true},
  {name:'switch-limited-missing',existing:true,oldVariant:true,missing:true},
  {name:'first-recharged',existing:true,count:1,extended:true},{name:'first-unextended',existing:true,count:1},
  {name:'later-recharged',existing:true,count:2,extended:true},{name:'exhausted-current',existing:true,used:3,exhausted:true}];
 const observations=[];for(const c of cases)observations.push(await observe(c));
 const out={sourceCommit:ref,nodeRuntime:process.version,mongooseVersion:mongoose.version,mongooseLockIntegrityMatched:true,actor,rule,variant,oldVariant,
  evidence:'Actual extracted cached consumeOffer and time-window helpers, source state schemas and pinned Mongoose driver casting/defaults/timestamps. Driver transports use synthetic in-memory operators. Native tests separately replay captured writes against owned MongoDB. No Node bootstrap, datastore, Redis or provider connection.',
  sourceHashes:Object.fromEntries(Object.entries(files).map(([key,file])=>[file,crypto.createHash('sha256').update(sources[key]).digest('hex')])),cases:observations};
 fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/offer-consume-node-735a12d.json'),JSON.stringify(out,null,2)+'\n');
 console.log(`Generated ${observations.length} cached-source consume observations; synthetic I/O only.`);
}
main().catch(error=>{console.error('Reference generation failed: '+error.name+': '+error.message);process.exitCode=1;});
