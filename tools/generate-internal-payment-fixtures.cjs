'use strict';
// Executes ONLY the cached route-handler block with synthetic services, no bootstrap/providers/DB.
// The unused middleware/credential-bearing prelude is neither evaluated nor persisted.
const {execFileSync} = require('node:child_process');
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const commit = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository = path.resolve(process.argv[2] || '../Repos/new-app-server');
const source = execFileSync('git', ['-C', repository, 'show', `${commit}:rest-apis/modules/payment-internal.js`], {encoding:'utf8'});
const start = source.indexOf("router.post('/check-phonepe-status'");
const end = source.indexOf('module.exports = router');
if (start < 0 || end < start) throw new Error('Pinned route block not found');
const handlers = new Map(); let active, calls;
const context = vm.createContext({
  router: {post: (route, handler) => handlers.set(route, handler)},
  console: {log(){}, error(){}},
  checkStatusPhonePaymentOrder: async () => active.result,
  verifyPaytmTransaction: async () => active.result,
  transactionService: {confirmPayment: async input => {calls.push(input); return {success:true,message:'Payment confirmed successfully'};}}
}, {codeGeneration:{strings:false,wasm:false}});
vm.runInContext(source.slice(start, end), context, {timeout:1000});
const definitions = [];
for (const state of ['PENDING','FAILED','COMPLETED']) definitions.push({
  name:`phonepe-${state}`, route:'/check-phonepe-status', input:{merchantOrderId:'TEST-ORDER'},
  result:{success:state === 'COMPLETED', data:{state, amount:10000, orderId:'TEST-PROVIDER-ORDER', transactionId:''}}
});
for (const state of ['PENDING','TXN_FAILURE','TXN_SUCCESS']) definitions.push({
  name:`paytm-${state}`, route:'/check-paytm-status', input:{orderId:'TEST-ORDER'},
  result:{success:true,data:{resultInfo:{resultStatus:state},orderId:'TEST-ORDER',txnId:'TEST-PAY',txnAmount:'100.00'}}
});
definitions.push({name:'paytm-transport-error',route:'/check-paytm-status',input:{orderId:'TEST-ORDER'},result:{success:false,data:{message:'Status check failed'}}});
for (const route of ['/check-phonepe-status','/check-paytm-status','/confirm-payment']) {
  for (const input of [{}, {orderId:'',merchantOrderId:'',userId:''}]) definitions.push({name:`missing-${route}-${JSON.stringify(input)}`,route,input});
}
for (const paymentId of [null,'','TEST-PAY']) definitions.push({name:`confirm-${String(paymentId)}`,route:'/confirm-payment',
  input:{orderId:'TEST-ORDER',userId:'TEST-USER',paymentId,eventQueuedFired:true,coins:99999}});
(async () => {
  const cases = [];
  for (active of definitions) {
    calls = []; let status=200, response;
    const res = {status(value){status=value;return this;}, json(value){response=value;return this;}};
    await handlers.get(active.route)({body:active.input},res);
    cases.push({...active,expected:{status,body:response,calls}});
  }
  fs.writeFileSync('src/test/resources/internal-payment-node-735a12d.json', JSON.stringify({sourceCommit:commit,
    evidence:'Cached handlers only; synthetic gateway/core services, not a running server or money/DB test.',cases},null,2)+'\n');
  console.log(`Generated ${cases.length} synthetic cached-Node route cases; no credentials persisted or dependencies contacted.`);
})().catch(() => {console.error('Synthetic fixture generation failed');process.exitCode=1;});
