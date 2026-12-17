'use strict';
// Actual isolated Node method/template + Mongoose casts. No server, datastore or provider bootstrap.
process.env.TZ='UTC';
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),os=require('node:os'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:${file}`],{encoding:'utf8'});
const prefix=path.join(os.homedir(),'vedicmeet-build');
const words=require(path.join(prefix,'receipt-node-reference/node_modules/number-to-words'));
if(require(path.join(prefix,'receipt-node-reference/node_modules/number-to-words/package.json')).version!=='1.2.4')throw Error('Expected reference version 1.2.4');
const mongoose=new(require(path.join(prefix,'node-reference/node_modules/mongoose')).Mongoose)();
if(mongoose.version!=='8.9.3')throw Error('Expected cached Mongoose 8.9.3');
const modelContext=vm.createContext({module:{exports:{}},require:id=>{if(id!=='mongoose')throw Error('Unexpected model import');return mongoose;}},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(read('utils/models/transaction-model.js'),modelContext,{timeout:1000});const Tx=modelContext.module.exports;
const fixed=new Date('2026-11-14T12:00:00.000Z');
class FixedDate extends Date{constructor(...args){super(...(args.length?args:[fixed.getTime()]));}static now(){return fixed.getTime();}}
const source=read('utils/classes/transaction.js'),start=source.indexOf('    async confirmPaymentWithWebhook(requestData, razorpayOrderDetails) {'),end=source.indexOf('\n    async updateWaitlistOfUser(',start);
if(start<0||end<start)throw Error('Pinned receipt source missing');
const templateContext=vm.createContext({module:{exports:{}}},{codeGeneration:{strings:false,wasm:false}});vm.runInContext(read('utils/templates/invoice.js'),templateContext,{timeout:1000});const template=templateContext.module.exports.invoiceTemplate;
const fields=['NAME','EMAIL','ADDRESS','MOBILE','INVOICE','PAYMENT_DATE','PAYMENT_TYPE','GST','PAID_AMOUNT','COINS','PAID_AMOUNT_IN_WORD','CGST','SGST','IGST','STATE'];
const marker=Object.fromEntries(fields.map(k=>[k,`@@${k}@@`]));
const htmlIgst=template(marker),htmlDelhi=template({...marker,STATE:'@@STATE_delhi@@'}).replaceAll('@@STATE_delhi@@','@@STATE@@');
const eventMatch=read('utils/_constant.js').match(/^\s*WALLET_RECHARGE:\s*['"]([A-Za-z_ -]+)['"],?\s*$/m);
if(!eventMatch)throw Error('Nonsecret source event label missing');const eventName=eventMatch[1];
async function main(){
 const cases=[];
 for(const [state,address,paidAmount,coins,email] of [['Delhi','Example road',100,84.75,'buyer@example.invalid'],['Haryana','Example road','100.00','84.75','buyer@example.invalid'],
 [' hARYaNA ','Delhi address',100.75,85.38,'buyer@example.invalid'],['NEW DELHI','Example road',50,42.37,''],['Maharashtra','',9999,8473.73,'buyer@example.invalid'],['','',.01,.01,'buyer@example.invalid']]){
  const txDoc=new Tx({_id:'000000000000000000000021',userId:'000000000000000000000011',orderId:'order_TEST',paymentId:'pay_TEST',status:'COMPLETED',paidAmount,coins,paymentMethod:'razorpay',currency:'INR',updatedAt:fixed});
  if(txDoc.validateSync())throw Error('Invalid synthetic source document');
  const tx=txDoc.toObject();let event;
  const user={name:'Test Buyer',details:{phonePrefix:'91',phone:'7000000001',state,address,email}};
  const context=vm.createContext({Date:FixedDate,console:{log(){},error(){}},
    webhookModel:class{async save(){}},transactionModel:{findOne:f=>f.orderId?Promise.resolve({...tx,status:'INITIATED'}):{countDocuments:async()=>0},findOneAndUpdate:async()=>tx},
    userModel:{findOne:async()=>user},websitePaymentVerification:async()=>({success:false}),getInvoiceId:async()=>'VM-INV265001',numberToWords:words,
    cleverTap:{uploadEvent:(identity,name,data)=>{event={identity,name,data};}},CLEVER_TAP_EVENTS:{WALLET_RECHARGE:eventName}},{codeGeneration:{strings:false,wasm:false}});
  vm.runInContext(`var service=new class { ${source.slice(start,end)} };service._handleRechargeCouponRewards=async()=>{};service.creditAndDebitOnWallet=async()=>{};`,context,{timeout:1000});
  const entity={id:'pay_TEST',order_id:'order_TEST',status:'captured',method:'upi'};
  const result=await context.service.confirmPaymentWithWebhook({event:'payment.captured',payload:{payment:{entity}}},entity);
  const payload=result.invoicePayload;
  cases.push({transaction:JSON.parse(JSON.stringify(tx)),user,entity,expected:JSON.parse(JSON.stringify(result)),event:JSON.parse(JSON.stringify(event)),html:template(payload)});
 }
 const wordCases=[0,.01,1,12,19,20,21,99,100,100.75,101,110,999,1000,1001,1100,9999,1000000,1000001,9007199254740991].map(value=>({value,expected:words.toWords(value)}));
 fs.mkdirSync('src/main/resources/payment',{recursive:true});
 fs.writeFileSync('src/main/resources/payment/receipt-igst.html',htmlIgst);
 fs.writeFileSync('src/main/resources/payment/receipt-delhi.html',htmlDelhi);
 fs.writeFileSync('src/test/resources/payment-receipt-node-735a12d.json',JSON.stringify({sourceCommit:ref,evidence:'Actual isolated cached Node method, templates, Mongoose 8.9.3 and number-to-words 1.2.4; all synthetic data, no network/datastore.',eventName,cases,wordCases},null,2)+'\n');
 console.log(`Generated ${cases.length} source payload/HTML cases, ${wordCases.length} word cases and two source-derived templates.`);
}
main().catch(()=>{console.error('Offline payment receipt generation failed');process.exitCode=1;});
