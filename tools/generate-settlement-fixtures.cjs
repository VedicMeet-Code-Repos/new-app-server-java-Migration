/* Execute ONLY the pinned, pure Node settlement method against synthetic dependencies.
 * No application imports, credentials, HTTP, sockets, MongoDB or Redis connections.
 * Generated expected values come from the legacy implementation, not a copied Java formula.
 */
'use strict';
const {execFileSync} = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const repository = path.resolve(process.argv[2] || '../Repos/new-app-server');
const ref = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const source = execFileSync('git', ['-C', repository, 'show', `${ref}:utils/classes/call.js`], {encoding:'utf8'});
const start = source.indexOf('    static async computeCallSettlement(');
const end = source.indexOf('\n    /**', start + 1);
if (start < 0 || end < 0) throw new Error('Cannot locate the pinned Node settlement method');
const method = source.slice(start, end).trim().replace(/^static async computeCallSettlement/, 'async function computeCallSettlement');
const round = source.match(/static roundMoney\(value\)\s*\{[\s\S]*?\n    \}/);
if (!round) throw new Error('Cannot locate Node roundMoney');

const fixtures = [];
async function calculate(input, snapshot) {
  const variant = input.hasVariant && !snapshot ? {duration: input.offerDuration, price: input.offerPrice} : null;
  const coupon = snapshot
    ? {couponId:'000000000000000000000003', pricingType:input.couponType,
       discountWindowSeconds:input.offerDuration, discountPercent:input.offerPrice, price:input.offerPrice}
    : input.hasVariant ? {variantId:'variant-test', type:input.couponType} : null;
  const context = vm.createContext({
    offerVariantModel:{findOne:()=>({lean:async()=>variant})},
    models:{v2Coupon:{findOne:()=>({lean:async()=>input.consultantShareOverride == null ? null : {
      type:'CONSULTANT', appliesOn:'CONSULTATION', consultantId:'000000000000000000000002',
      consultantShare:input.consultantShareOverride}})}},
    ObjectId: class {constructor(value){this.value=value;} toString(){return this.value;}},
    input:{waitlist:{used_for:input.isSession?'session':'private_call',coupon,
      offerOnConsultant:input.offerOnConsultant,
      session_info:{price:input.sessionPrice,basePrice:input.basePrice,isBoosted:input.isBoosted,
        sessionMeta:{sessionTimeInMinutes:input.sessionMinutes}}},
      consultant:{_id:'000000000000000000000002', price:{platformShare:input.platformShare,default:input.consultantDefaultPrice}},
      user:{_id:'000000000000000000000001'},callEndedBy:input.callEndedBy,
      callDurationInSeconds:input.callDurationInSeconds}
  });
  const result = await vm.runInContext(`const CallManager = {roundMoney:${round[0].replace(/^static roundMoney/, 'function')}}; ${method}; computeCallSettlement(input)`, context);
  return {baseAmount:result._baseAmount,platformAmount:result._platformAmount,
    consultantWallet:result._consultantWallet,userWallet:result._userWallet,
    typeOfSession:result._typeOfSession,platformFeeRate:result._platformFeeRate,
    extraDuration:result._extraDuration,extraDurationAmount:result._extraDurationAmount};
}

(async()=>{
  for (const type of ['NORMAL','PER_MINUTE','FIXED','PERCENT','SESSION','V2_PERCENT','V2_PER_MINUTE']) {
    for (const seconds of [-1,0,1,59,60,120,299,300,301,900,960]) {
      for (const fee of ['default','boosted','consultant-offer']) {
        for (const endedBy of ['user','cons','system']) {
          const snapshot = type.startsWith('V2_');
          const pricingType = type.replace('V2_', '');
          const input = {callDurationInSeconds:seconds,sessionPrice:10,basePrice:20,
            platformShare:60,isBoosted:fee==='boosted',offerOnConsultant:fee==='consultant-offer',
            isSession:type==='SESSION',hasVariant:!['NORMAL','SESSION'].includes(type),
            couponType:pricingType,offerDuration:300,offerPrice:pricingType==='PERCENT'?25:5,
            sessionMinutes:15,consultantDefaultPrice:20,callEndedBy:endedBy};
          fixtures.push({name:`${type}/${seconds}s/${fee}/${endedBy}`,input,
            expected:await calculate(input,snapshot)});
        }
      }
    }
  }
  const output = path.resolve(__dirname,'../src/test/resources/settlement-node-735a12d.json');
  fs.mkdirSync(path.dirname(output),{recursive:true});
  fs.writeFileSync(output,JSON.stringify({sourceCommit:ref,oracle:'Unmodified extracted Node computeCallSettlement + roundMoney',fixtures},null,2)+'\n');
  console.log(`Generated ${fixtures.length} expected settlements from Node ${ref}`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
