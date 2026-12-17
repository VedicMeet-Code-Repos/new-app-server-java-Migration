'use strict';
// Actual pinned Node admin routes/services/provider payloads and real Mongoose save hooks.
// Collection, population and axios are synthetic seams. No URI, account or external connection.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),os=require('node:os'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server'),time='2026-11-16T08:00:00.000Z';
const mongoose=new(require(path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules/mongoose')).Mongoose)();mongoose.set('bufferCommands',false);if(mongoose.version!=='8.9.3')throw Error('Mongoose version mismatch');
const read=f=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+f],{encoding:'utf8'}),clone=x=>JSON.parse(JSON.stringify(x)),id=n=>new mongoose.Types.ObjectId(n.toString(16).padStart(24,'0'));
class FrozenDate extends Date{constructor(...a){super(...(a.length?a:[time]));}static now(){return Date.parse(time);}}Object.defineProperty(FrozenDate,'name',{value:'Date'});mongoose.now=()=>new FrozenDate();
const blocked=new Proxy({},{get:()=>()=>{throw Error('Unexpected dependency/network');}});
let ctx={module:{exports:{}},Date:FrozenDate,require:k=>k==='mongoose'?mongoose:blocked};vm.runInNewContext(read('utils/models/ecommerce-order.js'),ctx,{timeout:1500});const Order=ctx.module.exports;
const User=mongoose.model('users',new mongoose.Schema({},{strict:false}));let state;
Order.collection.updateOne=async(query,update)=>{state.writes.push(clone({query,update}));return {acknowledged:true,matchedCount:1,modifiedCount:1};};
Order.collection.findOne=async query=>{state.writes.push({readOnlyExistenceCheck:clone(query)});return clone(state.before);};
const orders={findById:key=>{let populate=false;const chain={populate:()=>{populate=true;return chain;},then:(yes,no)=>Promise.resolve().then(()=>{if(state.missing)return null;Order.findById(key).cast(Order);const doc=Order.hydrate(state.before);if(populate){state.population=true;doc.populated('userId',doc.userId,{model:User});doc.userId=state.noUser?null:User.hydrate(state.user);doc.$__.activePaths.clear('modify');}const save=doc.save.bind(doc);doc.save=async()=>{await save();state.saved=clone(doc);return doc;};return doc;}).then(yes,no)};return chain;}};
const config={EMAIL:'qa@example.invalid',PASSWORD:'synthetic-test-only',PICKUP_LOCATION:'QA',BASE_URL:'https://shipping.example.invalid/v1/external',CHANNEL_ID:42,DEFAULT_EMAIL:'qa@example.invalid',DEFAULT_LENGTH:10,DEFAULT_BREADTH:12,DEFAULT_HEIGHT:3,DEFAULT_WEIGHT:0.25};
const axios={post:async()=>({data:{token:'synthetic-session'}}),request:async request=>{state.requests.push(clone(request));if(state.providerError)throw Error('synthetic provider failure');return {data:clone(state.response)};}};
ctx={module:{exports:{}},Date:FrozenDate,require:k=>k==='axios'?axios:k==='../_constant'?{SHIPROCKET:config}:blocked};vm.runInNewContext(read('utils/classes/shiprocket.js'),ctx,{timeout:1500});const gateway=ctx.module.exports;
ctx={module:{exports:{}},Date:FrozenDate,require:k=>k==='mongoose'?mongoose:k==='crypto'?require('node:crypto'):k==='./shiprocket'?gateway:k==='../models/ecommerce-order'?orders:blocked};vm.runInNewContext(read('utils/classes/ecommerce.js'),ctx,{timeout:1500});const service=ctx.module.exports;
const routes={};ctx={module:{exports:{}},require:k=>k==='express'?{Router:()=>new Proxy({},{get:(_t,m)=>['get','post','put','delete'].includes(m)?(u,...handlers)=>{routes[m+' '+u]=handlers.at(-1);}:undefined})}:k==='../../../utils/classes/ecommerce'?service:k==='../../../utils/validators'?{validateRequest:()=>()=>{}}:blocked};vm.runInNewContext(read('rest-apis/modules/admin/ecommerce.js'),ctx,{timeout:1500});
const paths={CREATE:'create',AWB:'assign-awb',PICKUP:'pickup',SYNC:'sync'};
function reply(op){return op==='CREATE'?{order_id:1001,shipment_id:2001,channel_order_id:'QA-STORE'}:op==='AWB'?{response:{data:{awb_code:'QA-AWB',courier_name:'QA',courier_company_id:9}}}:op==='PICKUP'?{pickup_status:1,message:'Pickup queued'}:{awb_code:'QA-AWB',shipment_id:2001,order_id:1001,current_status:'IN_TRANSIT',courier_name:'QA',courier_company_id:9,message:'Synthetic status',location:'Hub',activity:'scan',event_time:time};}
async function run(name,op,{raw={},input={},response=reply(op),missing=false,noUser=false,providerError=false,protectedDifference=''}={}){
 const existing=op==='CREATE'?{}:{shiprocketOrderId:'1001',shiprocketShipmentId:'2001',awbCode:'QA-AWB'};
 const doc=new Order({_id:id(90),userId:id(3),orderNo:'QA-STORE',orderStatus:'CONFIRMED',shippingStatus:'PENDING',paymentMethod:'COD',paymentStatus:'PENDING',total:100,items:[],statusHistory:[],...existing,...raw,createdAt:new FrozenDate(),updatedAt:new FrozenDate(),__v:0});await doc.validate();
 const before=clone(doc),user={_id:String(id(3)),name:'Synthetic User',details:{email:'qa@example.invalid'}};
 state={before,missing,noUser,user,response,providerError,requests:[],writes:[],population:false};let expected;
 const body={id:String(id(90)),...input};await routes['post /shiprocket/'+paths[op]]({body,user:{_id:id(7)}},{json:r=>{expected=r;}});
 return clone({name,operation:op,before,user: noUser?null:user,input:body,response,missing,providerError,protectedDifference,expected,requests:state.requests,writes:state.writes,population:state.population});
}
async function main(){const cases=[];const add=async(n,o,p)=>cases.push(await run(n,o,p));
 for(const op of Object.keys(paths)){await add(op+' ordinary',op);await add(op+' orderId alias',op,{input:{id:'',orderId:String(id(90))}});await add(op+' missing order',op,{missing:true});}
 await add('CREATE existing no force','CREATE',{raw:{shiprocketOrderId:'1000',shiprocketShipmentId:'2000'}});
 await add('CREATE existing explicit force','CREATE',{raw:{shiprocketOrderId:'1000',shiprocketShipmentId:'2000'},input:{force:true}});
 await add('CREATE source truthy string force','CREATE',{raw:{shiprocketOrderId:'1000',shiprocketShipmentId:'2000'},input:{force:'false'}});
 await add('CREATE missing populated user','CREATE',{noUser:true});
 await add('CREATE zero force no new request','CREATE',{raw:{shiprocketOrderId:'1000',shiprocketShipmentId:'2000'},input:{force:0}});
 await add('CREATE cancelled forced source resurrection','CREATE',{raw:{orderStatus:'CANCELLED'},input:{force:true},protectedDifference:'Do not resurrect a cancelled order or ship after refund.'});
 await add('AWB missing shipment','AWB',{raw:{shiprocketShipmentId:''}});
 await add('AWB explicit courier','AWB',{input:{courierId:9}});
 await add('AWB flat response','AWB',{response:{awb_code:'QA-AWB',courier_name:'QA',courier_company_id:9}});
 await add('AWB cancelled source mutation','AWB',{raw:{orderStatus:'CANCELLED'},protectedDifference:'Do not mutate a cancelled provider shipment.'});
 await add('PICKUP missing shipment','PICKUP',{raw:{shiprocketShipmentId:''}});
 await add('SYNC missing AWB','SYNC',{raw:{awbCode:''}});
 for(const status of ['DELIVERED','OUT_FOR_DELIVERY','PACKED','CANCELLED','RTO_INITIATED','RETURNED'])await add('SYNC '+status,'SYNC',{response:{...reply('SYNC'),current_status:status}});
 await add('SYNC cancelled cannot resurrect','SYNC',{raw:{orderStatus:'CANCELLED'}});
 await add('SYNC unknown source status','SYNC',{response:{...reply('SYNC'),current_status:'UNRECOGNIZED_STATE'},protectedDifference:'Unknown provider status cannot authorize financial completion.'});
 for(const name of ['CREATE ordinary','AWB ordinary','PICKUP ordinary','SYNC ordinary'])if(!cases.find(c=>c.name===name)?.expected.success)throw Error('Source positive control failed: '+name);
 if(!cases.find(c=>c.name==='CREATE ordinary').expected.result.statusHistory[0].createdAt)throw Error('Mongoose child timestamps were not executed');
 fs.writeFileSync('src/test/resources/ecommerce-shipping-node-735a12d.json',JSON.stringify({sourceCommit:ref,mongoose:mongoose.version,time,evidence:'Actual isolated Node admin routes/services/provider payloads and actual Mongoose save/child-timestamp/version middleware; synthetic collection/population/axios seams. Not live provider/DB parity.',cases},null,2)+'\n');console.log('Generated '+cases.length+' shipping cases with actual save hooks.');
}
main().catch(e=>{console.error('Shipping fixture generation failed '+e.name+': '+e.message);process.exitCode=1;});
