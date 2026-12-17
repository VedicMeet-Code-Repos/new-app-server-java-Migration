'use strict';
// Offline schemas + isolated verification-only handler. No app bootstrap, secrets or provider/DB IO.
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm'), os = require('node:os');
const crypto = require('node:crypto'), {execFileSync} = require('node:child_process');
const ref = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repo = path.resolve(process.argv[2] || '../Repos/new-app-server');
const read = file => execFileSync('git', ['-C',repo,'show',`${ref}:${file}`], {encoding:'utf8'});
const mongoose = new (require(path.join(process.env.NODE_REFERENCE_MODULES || path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules'),'mongoose')).Mongoose)();
if(mongoose.version !== '8.9.3') throw new Error('Expected cached production Mongoose 8.9.3');
function schema(file) {
 const module={exports:{}};
 const context=vm.createContext({module,require:id=>{if(id !== 'mongoose')throw new Error('Unexpected schema dependency');return mongoose;}}, {codeGeneration:{strings:false,wasm:false}});
 vm.runInContext(read(file),context,{timeout:1000});return module.exports;
}
const Ledger = schema('utils/models/wallet-transaction-model.js');
const input = {userId:'000000000000000000000011',consultantId:null,transactionId:'000000000000000000000021',walletDeductReason:'',
 transactionFor:'topup',userType:'user',coins:84.75,totalAmountPayToPlateform:0,startDate:'2026-11-14T12:00:00.000Z',endDate:'2026-11-14T12:00:00.000Z',
 planDuration:1,discountPercentage:0,transactionType:0,isConsTransfer:false,invoiceURI:null,meta:null};
const ledger = new Ledger(input);if(ledger.validateSync())throw new Error('Synthetic source ledger invalid');
const expected=JSON.parse(JSON.stringify(ledger.toObject()));delete expected._id;
const webhookSource=read('rest-apis/modules/webhook.js'), start=webhookSource.indexOf("router.post('/razorpay/confirm'"),end=webhookSource.indexOf("router.all('/exotel/call-status'",start);
if(start<0||end<start)throw new Error('Pinned verification-only handler not found');
const verifySource=read('utils/classes/razorpay.js'); const methodStart=verifySource.indexOf('    verifyPayment(requestData, signature) {'),methodEnd=verifySource.indexOf('\n    getPaymentDetails(',methodStart);
if(methodStart<0||methodEnd<methodStart)throw new Error('Pinned signature function not found');
const method=verifySource.slice(methodStart,methodEnd).trim();
const fakeSecret='test-only-webhook-secret'; let handler;
const context=vm.createContext({crypto,RAZORPAY:{RAZORPAY_WEBHOOK_SECRET:fakeSecret},console:{error(){}},router:{post:(route,fn)=>{handler=fn;}}},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(`var RazorpayService={${method}};`,context,{timeout:1000});
vm.runInContext(webhookSource.slice(start,end),context,{timeout:1000});
const cases=[];
for(const event of ['payment.captured','payment.failed','payment.authorized','something.unknown']) {
 const body={event,payload:{payment:{entity:{id:'pay_TEST',order_id:'order_TEST',status:'captured',amount:10000,currency:'INR'}}}};
 for(const valid of [true,false]) {
  const raw=JSON.stringify(body), signature=valid?crypto.createHmac('sha256',fakeSecret).update(raw).digest('hex'):'wrong';
  let status=200,response;const res={status(v){status=v;return this;},json(v){response=v;return this;}};
  handler({body,headers:{'x-razorpay-signature':signature}},res);
  cases.push({name:`${event}-${valid}`,raw,signature,expected:{status,body:response}});
 }
}
const callbacksSource=read('rest-apis/modules/transaction.js'),callbackHandlers=new Map();
const callbackContext=vm.createContext({console:{warn(){},error(){}},DISABLE_LEGACY_PAYMENT_WEBHOOKS:false,
 router:{post:(route,fn)=>callbackHandlers.set(route,fn),use:(route,fn)=>callbackHandlers.set(route,fn)}},
 {codeGeneration:{strings:false,wasm:false}});
const helperStart=callbacksSource.indexOf('function respondLegacyWebhookDisabled('),helperEnd=callbacksSource.indexOf("router.get('/active-gateways'",helperStart);
if(helperStart<0||helperEnd<helperStart)throw new Error('Pinned ownership helper missing');
vm.runInContext(callbacksSource.slice(helperStart,helperEnd),callbackContext,{timeout:1000});
for(const [first,last] of [["router.post('/confirm/webhook'","router.post('/phonepe-initiate'"],
 ["router.post('/phonepe-callback'","router.use('/phonepe-callback-status'"],
 ["router.use('/paytm-callback'","router.get('/Guide_purchase'"]]) {
 const a=callbacksSource.indexOf(first),b=callbacksSource.indexOf(last,a);
 if(a<0||b<a)throw new Error('Pinned callback block missing');
 vm.runInContext(callbacksSource.slice(a,b),callbackContext,{timeout:1000});
}
async function finish() {
 const callbackCases=[];
 for(const route of ['/confirm/webhook','/phonepe-callback','/paytm-callback']) {
  callbackContext.DISABLE_LEGACY_PAYMENT_WEBHOOKS=true;
  let status=200,response;const res={status(v){status=v;return this;},json(v){response=v;return this;}};
  await callbackHandlers.get(route)({method:'POST',originalUrl:'/api/v1/payment'+route,body:{}},res);
  callbackCases.push({name:`disabled-${route}`,route,method:'POST',disabledSetting:'true',input:{},expected:{status,body:response}});
 }
 for(const disabled of [false,true]) {
  callbackContext.DISABLE_LEGACY_PAYMENT_WEBHOOKS=disabled;
  let status=200,response;const res={status(v){status=v;return this;},json(v){response=v;return this;}};
  await callbackHandlers.get('/paytm-callback')({method:'GET',originalUrl:'/api/v1/payment/paytm-callback',body:{}},res);
  callbackCases.push({name:`get-paytm-${disabled}`,route:'/paytm-callback',method:'GET',disabledSetting:String(disabled),expected:{status,body:response}});
 }
 fs.writeFileSync('src/test/resources/webhook-node-735a12d.json',JSON.stringify({sourceCommit:ref,
 evidence:'Actual cached Mongoose schema and verification-only Node handler; synthetic dependencies, no HTTP/DB/provider process.',
 ledger:{input,expected},cases,callbackCases},null,2)+'\n');
 console.log(`Generated one Mongoose ledger shape, ${cases.length} verification-only and ${callbackCases.length} ownership/GET cases; no external connections.`);
}
finish().catch(()=>{console.error('Offline webhook fixture generation failed');process.exitCode=1;});
