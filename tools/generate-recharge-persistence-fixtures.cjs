'use strict';
// Offline proof: pinned source in a deny-by-default VM, actual cached Mongoose, synthetic records only.
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const assert = require('node:assert/strict'), crypto = require('node:crypto');
const {execFileSync} = require('node:child_process');
const ref = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repo = process.argv[2];
if (!repo || !path.isAbsolute(repo)) throw new Error('Supply the absolute cached Node repository path');
const read = file => execFileSync('git', ['--no-optional-locks', '-C', repo, 'show', `${ref}:${file}`], {encoding:'utf8'});
const mongoose = new (require(path.join(require('node:os').homedir(), 'vedicmeet-build/node-reference/node_modules/mongoose')).Mongoose)();
assert.equal(mongoose.version, '8.9.3');
mongoose.set('bufferCommands', false);
mongoose.connect = mongoose.createConnection = () => {throw new Error('Datastores forbidden');};
const sourceHashes = {};
function source(file) { const text = read(file); sourceHashes[file] = crypto.createHash('sha256').update(text).digest('hex'); return text; }
function schema(file) {
  const module = {exports:{}};
  const context = vm.createContext({module, require:id => {
    if (id !== 'mongoose') throw new Error('Only the cached Mongoose schema dependency is allowed');
    return mongoose;
  }}, {codeGeneration:{strings:false, wasm:false}});
  vm.runInContext(source(file), context, {timeout:1000});
  return module.exports;
}
const Initial = schema('utils/models/save-initial-payment-model.js');
const Transaction = schema('utils/models/transaction-model.js');
const serviceSource = source('utils/classes/transaction.js');
const routeSource = source('rest-apis/modules/transaction.js');
const userId = '000000000000000000000011', initialId = '000000000000000000000021';
const transactionId = '000000000000000000000031', now = new Date('2026-11-17T12:00:00.000Z');
const json = value => JSON.parse(JSON.stringify(value));
const quiet = {log(){}, error(){}, warn(){}};
function method(name) {
  const start = serviceSource.indexOf(`    async ${name}(`);
  const closing = serviceSource.indexOf('\n    }', start);
  const end = closing < 0 ? -1 : closing + '\n    }'.length;
  if (start < 0 || end < start) throw new Error(`Pinned method missing: ${name}`);
  return serviceSource.slice(start, end).trim();
}
function stored(Model, input, id) {
  const row = new Model(input); row._id = id; row.createdAt = now; row.updatedAt = now; row.__v = 0;
  const invalid = row.validateSync(); if (invalid) throw invalid;
  return row;
}
async function main() {
  const initialCases = [];
  const specs = [
    ['rounded-bonus', {'118':20}, true, '0', true],
    ['array-bonus', [{'118':20}], true, '120', true],
    ['not-first', {'118':20}, false, '120', true],
    ['source-string-false-is-truthy', {'118':20}, 'false', '120', true],
    ['decimal-key', {'118.49':'15'}, true, '', true],
    ['invalid-coins-fall-back', [], true, 'invalid', true],
    ['exclusive-gst', {'118':20}, true, '120', false],
    ['exclusive-binary-half', {}, false, '50.25', false, '50.25'],
    ['numeric-zero-gst-defaults', {}, false, '118.49', true, '118.49', {GST:0}],
    ['string-zero-gst-is-truthy', {}, false, '118.49', true, '118.49', {GST:'0'}],
    ['missing-commission-keeps-independent-bonus', {'118':20}, true, '0', true, '118.49', {commission:undefined}],
    ['zero-commission-keeps-independent-bonus', {'118':20}, true, '0', true, '118.49', {commission:0}],
    ['string-false-inclusive-is-truthy', {}, false, '118.49', 'false'],
    ['numeric-zero-inclusive-is-falsy', {}, false, '118.49', 0],
    ['numeric-zero-maximum-defaults', {}, false, '118.49', true, '118.49', {}, {maximumPaymentAmount:0}],
    ['string-zero-minimum-is-truthy', {}, false, '49', true, '49', {}, {minimumPaymentAmount:'0'}]
  ];
  for (const [name, extra, first, coins, inclusive, paidAmount='118.49', paymentOverrides={}, settingOverrides={}] of specs) {
    const input = {paidAmount, coins, isFirstRecharge:first};
    const master = {payment:{commission:30, GST:18, SGST:9, IGST:18, Extra:extra, ...paymentOverrides}};
    const settings = {data:{isGstInclusive:inclusive, ...settingOverrides}};
    let persisted;
    const context = vm.createContext({console:quiet, ObjectId:mongoose.Types.ObjectId,
      masterModel:{findOne:async()=>master}, seedMasterModel:{findOne:async()=>settings},
      saveInitialPaymentModel:{deleteMany:async()=>{}, create:async value => (persisted = stored(Initial, value, initialId))},
      Cryptography:{dataEncryption:async value=>json(value)}}, {codeGeneration:{strings:false,wasm:false}});
    const service = vm.runInContext(`({${method('orderInitiate')}})`, context, {timeout:1000});
    const response = await service.orderInitiate({...input}, {_id:new mongoose.Types.ObjectId(userId)});
    assert.equal(typeof persisted.coins, 'string');
    assert.equal(typeof persisted.rechargeAmount, 'number');
    assert.equal(typeof persisted.finalGst, 'number');
    initialCases.push({name,input,master,settings,expected:response});
  }
  const initialErrorCases=[];
  for(const [name,paidAmount,overrides] of [
    ['numeric-zero-minimum-defaults','49',{minimumPaymentAmount:0}],
    ['string-zero-maximum-is-truthy','50',{maximumPaymentAmount:'0'}],
    ['just-under-default-minimum','49.99',{}],
    ['just-over-default-maximum','9999.01',{}],
    ['just-over-configured-maximum','100.01',{maximumPaymentAmount:100}]
  ]) {
    const input={paidAmount,coins:paidAmount},master={payment:{commission:30,GST:18}},settings={data:overrides};
    let wrote=false,deleted=false,error;
    const context=vm.createContext({console:quiet,ObjectId:mongoose.Types.ObjectId,
      masterModel:{findOne:async()=>master},seedMasterModel:{findOne:async()=>settings},
      saveInitialPaymentModel:{deleteMany:async()=>{deleted=true;},create:async()=>{wrote=true;throw new Error('Unexpected snapshot insert');}},
      Cryptography:{dataEncryption:async()=>{throw new Error('Unexpected encryption');}}},
      {codeGeneration:{strings:false,wasm:false}});
    const service=vm.runInContext(`({${method('orderInitiate')}})`,context,{timeout:1000});
    try {await service.orderInitiate({...input},{_id:new mongoose.Types.ObjectId(userId)});}catch(failed){error=failed.message;}
    assert.equal(wrote,false);assert.equal(deleted,true);assert.ok(error);
    initialErrorCases.push({name,input,master,settings,error,sourceDeletesPreviousSnapshotBeforeValidation:true});
  }
  const orderInput = {orderInitiateId:initialId, paidAmount:'118.49', gst:'18', sgst:'9', igst:'18',
    currency:'INR', coins:'138.49', baseAmount:'100.42', paymentMethod:'razorpay', platform:'android',
    extraCoins:[{name:'bonus',value:'5'}]};
  const gateway = {id:'order_TEST', amount:11849, currency:'INR', created_at:1794916800};
  let persistedTransaction;
  const context = vm.createContext({console:quiet, ObjectId:mongoose.Types.ObjectId,
    createOrder:async()=>gateway, saveInitialPaymentModel:{findOneAndDelete:async()=>{}},
    transactionModel:{create:async input=>(persistedTransaction=stored(Transaction,input,transactionId))},
    Cryptography:{dataDecryption:async value=>value, dataEncryption:async value=>json(value)}},
    {codeGeneration:{strings:false,wasm:false}});
  const service = vm.runInContext(`({${method('makePayment')}})`,context,{timeout:1000});
  service.checkInitialDataWithMakePaymetData = async()=>{}; // Valid authority is tested separately in Java; never a database call here.
  const response = await service.makePayment({reqData:json(orderInput)},{_id:new mongoose.Types.ObjectId(userId)});
  const bson = mongoose.mongo.BSON.deserialize(mongoose.mongo.BSON.serialize(persistedTransaction.toBSON()));
  assert.equal(typeof bson.paidAmount,'number'); assert.equal(typeof bson.coins,'number');
  assert.equal(bson.metaEventRetryCount,0); assert.ok(bson.orderCreatedDate instanceof Date);
  assert.equal(typeof response.paidAmount,'string'); assert.equal(typeof response.orderCreatedDate,'number');
  assert.equal(response._id,undefined);
  const transaction = {input:orderInput,gateway,expected:json(bson),response};
  const trackingCases = [];
  const routeStart = routeSource.indexOf("router.post('/phonepe-initiate'");
  const routeEnd = routeSource.indexOf("router.post('/phonepe-callback'",routeStart);
  if(routeStart<0||routeEnd<routeStart)throw new Error('Pinned PhonePe route missing');
  for(const mode of ['explicit','lookup','tracking-fails','lookup-fails','missing-data','no-provider-order','provider-fails','unicode-number','array-number','nul-prefix']) {
    const input = {merchantOrderId:'merchant_TEST',userId,amount:'118.49',coins:'138.49',orderId:transactionId};
    if(mode==='lookup'||mode==='lookup-fails'){delete input.orderId;delete input.userId;delete input.amount;delete input.coins;}
    if(mode==='missing-data')delete input.coins;
    if(mode==='unicode-number'){input.amount='\u2003118.49\u2003';input.coins='\ufeff138.49';}
    if(mode==='array-number'){input.amount=[118.49,'tail'];input.coins=['138.49'];}
    if(mode==='nul-prefix'){input.amount='\0 118.49';}
    const result = {success:true,data:mode==='no-provider-order'?{}:{orderId:'provider_TEST',token:'test-only-sdk-token'}};
    const posts=[], queries=[];let handler, status=200, body;
    const ctx=vm.createContext({console:quiet,MICRO_SERVICE_URL:'https://sidecar.test.invalid',httpsAgent:{synthetic:true},
      router:{post:(route,fn)=>{handler=fn;}},RazorpayService:{phonePeInitiatePayment:async()=>{
        if(mode==='provider-fails')throw new Error('synthetic initiation failure');return result;
      }},transactionModel:{findOne:async query=>{queries.push(json(query));if(mode==='lookup-fails')throw new Error('synthetic lookup failure');
        return {_id:new mongoose.Types.ObjectId(transactionId),userId:new mongoose.Types.ObjectId(userId),paidAmount:118.49,coins:138.49};}},
      axios:{post:async(url,payload,options)=>{posts.push({url,payload:json(payload),timeout:options.timeout});
        if(mode==='tracking-fails')throw new Error('synthetic sidecar failure');return {data:{success:true}};}}},
      {codeGeneration:{strings:false,wasm:false}});
    vm.runInContext(routeSource.slice(routeStart,routeEnd),ctx,{timeout:1000});
    await handler({body:json(input)}, {status(value){status=value;return this;},json(value){body=json(value);return this;}});
    assert.equal(status,200);if(mode==='tracking-fails'||mode==='lookup-fails')assert.equal(body.success,true);
    trackingCases.push({name:mode,input,result,queries,posts,expected:{status,body}});
  }
  const output={sourceCommit:ref, mongooseVersion:mongoose.version, sourceHashes,
    evidence:'Actual pinned methods/PhonePe handler and cached Mongoose schemas with synthetic models/HTTP only; no constants/bootstrap/datastore/provider imports.',
    userId,initialId,transactionId,initialCases,initialErrorCases,transaction,trackingCases};
  const target=path.resolve(__dirname,'../src/test/resources/recharge-persistence-node-735a12d.json');
  fs.writeFileSync(target,JSON.stringify(output,null,2)+'\n');
  console.log(`Generated ${initialCases.length} actual-Mongoose initial cases, ${initialErrorCases.length} source limit errors, one BSON/response case, ${trackingCases.length} pinned PhonePe cases. No network/datastore/provider execution.`);
}
main().catch(error=>{console.error(`Offline recharge proof failed: ${error.name}: ${error.message}`);process.exitCode=1;});
