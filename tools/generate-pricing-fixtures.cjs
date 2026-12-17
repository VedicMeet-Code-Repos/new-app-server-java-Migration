'use strict';
// Only pure pricing builders run. The legacy application and its infrastructure never start.
const {execFileSync}=require('node:child_process');
const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const read=file=>execFileSync('git',['-C',repo,'show',`${commit}:${file}`],{encoding:'utf8'});
const couponSource=read('utils/classes/coupon-v2.service.js');
const discount=couponSource.match(/const applyConsultationDiscount = ([\s\S]*?\n};)/);
if(!discount)throw new Error('Pinned Node discount function not found');
const context=vm.createContext({module:{exports:{}},require:name=>{
  if(name!=='./coupon-v2.service')throw new Error('Unexpected dependency');
  return {applyConsultationDiscount:vm.runInNewContext('('+discount[1].replace(/;\s*$/,'')+')')};
}});
vm.runInContext(read('utils/classes/pricing.service.js'),context);
const fixtures=[];
function add(kind,input,params,builder){
  const expected=vm.runInContext(`${builder}(${JSON.stringify(params)})`,context);
  fixtures.push({name:`${kind}/${fixtures.length}`,kind,input,expected});
}
const user=wallet=>({_id:'fake-user',wallet});
const consultant={_id:'fake-consultant',price:{default:10},sessionsStatus:{isChatLive:true,isVoiceLive:true}};
for(const wallet of [0,49.99,50,55,100])add('BASE',{user:user(wallet),consultant,mode:'chat'},
  {basePrice:10,wallet},'buildBasePricing');
for(const type of ['PER_MINUTE','FIXED','PERCENT'])for(const duration of [0,60,300])
for(const price of [0,20,100])for(const wallet of [0,24.99,25,100]){
  const coupon={_id:'fake-coupon',code:'FAKE',pricingType:type,discountPercent:price,
    fixedPrice:price,duration,applicableModes:[]};
  add('COUPON',{user:user(wallet),consultant,mode:'chat',coupon},
    {coupon,basePrice:10,wallet,mode:'CHAT'},'buildCouponPricing');
}
for(const type of ['PER_MINUTE','FIXED','PERCENT'])for(const duration of [0,60,300])
for(const price of [0,5,20])for(const wallet of [0,24.99,25,100]){
  const rule={_id:'fake-rule',applicableModes:['CHAT'],consultants:{type:'ALL'},consultantStatus:'ALL'};
  const variant={_id:'fake-variant',type,price,duration,isActive:true};
  add('OFFER',{user:user(wallet),consultant,mode:'chat',rule,variant},
    {selectedOffer:rule,variant,basePrice:10,wallet,mode:'CHAT'},'buildOfferPricing');
}
const output=path.resolve(__dirname,'../src/test/resources/pricing-node-735a12d.json');
fs.writeFileSync(output,JSON.stringify({sourceCommit:commit,oracle:'Unmodified Node pricing builders',fixtures},null,2)+'\n');
console.log(`Generated ${fixtures.length} pricing cases from Node ${commit}`);
