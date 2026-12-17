'use strict';
// Actual pinned Node history routes/share helpers and Mongoose schemas. No live database/provider.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),os=require('node:os'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const wallet=JSON.parse(fs.readFileSync('src/test/resources/ecommerce-wallet-node-735a12d.json','utf8')),time=wallet.time;
const mongoose=new(require(path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules/mongoose')).Mongoose)();mongoose.set('bufferCommands',false);if(mongoose.version!=='8.9.3')throw Error('Wrong reference Mongoose');
const clone=v=>JSON.parse(JSON.stringify(v)),id=n=>new mongoose.Types.ObjectId(n.toString(16).padStart(24,'0')),read=f=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+f],{encoding:'utf8'});
class FrozenDate extends Date{constructor(...a){super(...(a.length?a:[time]));}static now(){return Date.parse(time);}}Object.defineProperty(FrozenDate,'name',{value:'Date'});
function schema(file){const c={module:{exports:{}},Date:FrozenDate,require:k=>{if(k==='mongoose')return mongoose;throw Error('Unexpected schema dependency');}};vm.runInNewContext(read(file),c,{timeout:1500});return c.module.exports;}
const Order=schema('utils/models/ecommerce-order.js'),Wallet=schema('utils/models/wallet-transaction-model.js'),Notification=schema('utils/models/notification.js');
let state;const blocked=new Proxy({},{get:()=>()=>{throw Error('Unexpected live dependency');}});
const eq=(a,b)=>String(a??'')===String(b??'');
function matches(row,q){return Object.entries(q).every(([k,v])=>v&&v.$ne!==undefined?!eq(row[k],v.$ne):v&&v.$gt!==undefined?Number(row[k])>v.$gt:eq(row[k],v));}
function doc(raw){const d=Order.hydrate(clone(raw));d.save=async()=>{await d.validate();d.updatedAt=new FrozenDate();state.rows[state.rows.findIndex(x=>eq(x._id,d._id))]=clone(d.toObject());state.trace.push({kind:'order-save',id:String(d._id)});return d;};return d;}
const orders={
 find(q){state.trace.push({kind:'orders-find',query:clone(q)});let skip=0,limit=20;const chain={sort(){return chain;},skip(v){if(!Number.isFinite(v))throw Error('INVALID_SKIP');skip=v;return chain;},limit(v){if(!Number.isFinite(v))throw Error('INVALID_LIMIT');limit=v;return chain;},then(resolve,reject){return Promise.resolve(state.rows.filter(r=>matches(r,q)).sort((a,b)=>Date.parse(b.createdAt)-Date.parse(a.createdAt)).slice(skip,skip+limit).map(doc)).then(resolve,reject);}};return chain;},
 countDocuments:async q=>state.rows.filter(r=>matches(r,q)).length,
 findOne:async q=>{Order.findOne(q).cast(Order);state.trace.push({kind:'order-find',query:clone(q)});const row=state.rows.find(r=>matches(r,q));return row?doc(row):null;},
 findOneAndUpdate:async(q,u)=>{state.trace.push({kind:'order-claim',query:clone(q),update:clone(u)});const row=state.rows.find(r=>matches(r,q));if(!row)return null;Object.assign(row,clone(u.$set));return doc(row);},
 updateOne:async(q,u)=>{const row=state.rows.find(r=>matches(r,q));if(row)Object.assign(row,clone(u.$set));state.trace.push({kind:'compensation',query:clone(q),update:clone(u)});return {modifiedCount:row?1:0};}
};
const ledgers={create:async raw=>{state.trace.push({kind:'ledger',input:clone(raw)});if(state.failLedger)throw Error('synthetic ledger failure');const d=new Wallet({...raw,_id:id(100+state.created.length),createdAt:new FrozenDate(),updatedAt:new FrozenDate(),__v:0});await d.validate();state.created.push(clone(d.toObject()));return d;}};
const consultant={findByIdAndUpdate:async(key,u)=>{state.trace.push({kind:'consultant',id:String(key),update:clone(u)});state.consultantDelta+=u.$inc.wallet;return {};},findById:()=>({select:async()=>({device:{fcmToken:['synthetic-consultant-token']}})})};
const firebase={saveNotification:async raw=>{try{await new Notification(raw).validate();state.trace.push({kind:'notification',input:clone(raw)});}catch(error){state.trace.push({kind:'notification-schema-rejected',fields:Object.keys(error.errors)});}},sendNotificationAndCons:async(...args)=>{state.trace.push({kind:'push',args:clone(args)});return true;}};
const ports={'ecommerce-order':orders,'wallet-transaction-model':ledgers,consultant};
const c={module:{exports:{}},Date:FrozenDate,require:k=>k==='mongoose'?mongoose:k==='crypto'?require('node:crypto'):k==='../functions/firebase'?firebase:k.startsWith('../models/')?(ports[k.split('/').pop()]||blocked):blocked};vm.runInNewContext(read('utils/classes/ecommerce.js'),c,{timeout:1500});const service=c.module.exports;
const routes={};vm.runInNewContext(read('rest-apis/modules/ecommerce.js'),{module:{exports:{}},require:k=>k==='express'?{Router:()=>new Proxy({},{get:(_t,m)=>['get','post'].includes(m)?(u,f)=>routes[m+' '+u]=f:undefined})}:k==='../../utils/classes/ecommerce'?service:blocked},{timeout:1500});
const base=wallet.cases[0].expected.result;
async function native(raw,n=90){const d=new Order({...base,...raw,_id:id(n),createdAt:new FrozenDate(),updatedAt:new FrozenDate(),__v:0});await d.validate();return clone(d.toObject());}
function opening(row){const coins=Math.round(Number(row.consultantShareAmount||0));if(!row.consultantShareCredited||!row.consultantId||coins<=0)return [];const raw={...wallet.cases.find(x=>x.name==='paid consultant coupon credit').ledgers.find(x=>x.userType==='cons'),_id:String(id(99)),coins:String(coins),consultantId:row.consultantId,meta:{source:'ecommerce_coupon',orderId:row._id,orderNo:row.orderNo,couponId:row.couponId,couponCode:row.couponCode,userId:row.userId}};return [raw];}
async function run(name,{raw={},action='detail',query={},missing=false,foreign=false,guest=false,failLedger=false,multiple=false}={}){
 const row=await native({consultantId:id(70),couponId:id(60),couponCode:'SAVE',consultantShareAmount:12,consultantShareCredited:false,consultantShareHeld:true,...raw});
 const rows=[row];if(multiple){rows.push(await native({consultantId:null,orderNo:'OLDER'},91));rows[1].createdAt=new Date(Date.parse(time)-1000).toISOString();rows.push(await native({userId:id(4),consultantId:id(70),consultantShareAmount:99,orderNo:'FOREIGN'},92));}
 const before=clone(rows),initial=rows.flatMap(opening);state={rows,created:[],trace:[],consultantDelta:0,failLedger};let response;
 const input={...query,...(guest?{userId:String(id(3))}:{})};const request={query:input,params:{id:String(missing?id(999):id(90))},user:guest?null:{_id:id(3)}};
 if(foreign)state.rows[0].userId=String(id(4));const actualBefore=clone(state.rows);
 await routes['get '+(action==='list'?'/orders':'/orders/:id')](request,{json:r=>response=r});
 return clone({name,action,query:input,id:request.params.id,guest,failLedger,before:actualBefore,openingLedgers:initial,expected:response,created:state.created,consultantDelta:state.consultantDelta,trace:state.trace});
}
async function main(){const cases=[],add=async(n,o)=>cases.push(await run(n,o));
 for(const status of ['CANCELLED','RETURNED','RTO'])for(const credited of [false,true])for(const held of [false,true])await add(`${status} credited ${credited} held ${held}`,{raw:{orderStatus:status,consultantShareCredited:credited,consultantShareHeld:held}});
 for(const paymentStatus of ['PENDING','PAID'])for(const credited of [false,true])for(const held of [false,true])await add(`${paymentStatus} credited ${credited} held ${held}`,{raw:{paymentStatus,consultantShareCredited:credited,consultantShareHeld:held}});
 await add('no consultant',{raw:{consultantId:null}});for(const share of [0,0.49,0.5,12.5])await add('share rounds '+share,{raw:{consultantShareAmount:share}});
 await add('missing order',{missing:true});await add('foreign order',{foreign:true});await add('owned list defaults',{action:'list',multiple:true});await add('owned list second page',{action:'list',multiple:true,query:{page:'2',limit:'1'}});await add('owned list numeric prefixes',{action:'list',multiple:true,query:{page:'1tail',limit:'1tail'}});await add('owned list zero floor',{action:'list',multiple:true,query:{page:'0',limit:'0'}});await add('authenticated owner ignores query owner',{action:'list',multiple:true,query:{userId:String(id(4))}});await add('source settlement failure remains readable',{failLedger:true});await add('source guest owner bypass',{guest:true,action:'list'});
 const credit=cases.find(c=>c.name==='PAID credited false held true'),reverse=cases.find(c=>c.name==='CANCELLED credited true held true');if(credit.created.length!==1||credit.consultantDelta!==12||reverse.created.length!==1||reverse.consultantDelta!==-12||cases.find(c=>c.guest).expected.success!==true)throw Error('Reference money/guest seam failed positive/negative control');
 fs.writeFileSync('src/test/resources/ecommerce-history-node-735a12d.json',JSON.stringify({sourceCommit:ref,mongoose:mongoose.version,time,evidence:'Actual isolated Node routes/orderList/orderDetail/share helpers and schemas; synthetic Mongo,opening-ledger,wallet and notification seams. NOT live integration.',cases},null,2)+'\n');console.log('Generated '+cases.length+' history cases.');
}
main().catch(e=>{console.error('History fixture failure '+e.name+': '+e.message);process.exitCode=1;});
