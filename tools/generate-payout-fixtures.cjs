'use strict';
// Execute the pinned class without its module-level mkdir/imports. Never start the app or a DB.
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm');
const {execFileSync}=require('node:child_process');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=name=>execFileSync('git',['-C',repo,'show',`${commit}:${name}`],{encoding:'utf8'});
const reference=process.env.NODE_REFERENCE_MODULES||path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules');
const moment=require(path.join(reference,'moment-timezone')),xl=require(path.join(reference,'excel4node'));
if(moment.version!=='2.30.1'||moment.tz.version!=='0.6.0'||require(path.join(reference,'excel4node/package.json')).version!=='1.8.2')throw Error('Use pinned production moment 2.30.1/timezone 0.6.0/excel4node 1.8.2');
process.env.TZ='UTC';moment.tz.setDefault('UTC');let now='2026-11-12T10:20:30.000Z';moment.now=()=>Date.parse(now);
moment.suppressDeprecationWarnings=true;
class FixedDate extends Date {constructor(...args){super(...(args.length?args:[now]));}static now(){return Date.parse(now);}}
const moduleStub={exports:{}};new Function('require','module',source('utils/functions/utc-date-helper.js'))(name=>{if(name!=='moment-timezone')throw Error('Unexpected dependency');return moment;},moduleStub);
const code=source('utils/classes/payout-service.js'),start=code.indexOf('class PayoutService {'),end=code.lastIndexOf('module.exports');
let master=null,rows=[],workbook,pipeline;
const context=vm.createContext({Date:FixedDate,Buffer,console:{log(){},warn(){},error(){}},moment,
 MasterModel:{findOne:async()=>master},ConsultantModel:{aggregate:async value=>{pipeline=value;return rows;}},
 xl:{Workbook:function(){const wb=new xl.Workbook();wb.write=async()=>{workbook=await wb.writeToBuffer();};return wb;}},
 path,uploadsDir:'synthetic-uploads',delay:async()=>{},getWalletDateRangeExclusiveIst:moduleStub.exports.getWalletDateRangeExclusiveIst});
const service=vm.runInContext(code.slice(start,end)+'\nnew PayoutService()',context);
(async()=>{
 const amounts=[];
 for(const value of [null,0,-0,-.004,.004,.005,1.005,2.675,-1.005,10.015,99.995,100,800,1000.005,99999.995,1000000,'100.00','',true,'bad'])
 for(const payment of [null,{}, {PG:0,TDS:0},{PG:'0',TDS:'0'},{PG:2.5,TDS:10},{PG:1.5,TDS:7.5},{PG:100,TDS:100},{PG:-2,TDS:110}]){
  master=payment===null?null:{payment};amounts.push({value,payment,expected:await service.getThePayableAmount(value)});
 }
 const periods=[];
 for(now of ['2026-11-12T10:20:30.000Z','2026-01-01T00:00:00.000Z','2024-02-29T23:00:00.000Z','2026-11-11T18:29:59.999Z','2026-11-11T18:30:00.000Z'])
 for(const filter of ['today','yesterday','week','weekly','currentmonth','thismonth','month','monthly','lastmonth','last3months','last6months','lastyear','last_year',' Last 3 months ','jan','feb','mar','apr','may','jun','jul','aug','sep','sept','oct','nov','dec','unknown','custom']){
  const from='2024-02-29',to='2024-03-01';periods.push({now,filter,from,to,expected:service.calculateDateRange(filter,from,to)});
 }
 now='2026-11-12T10:20:30.000Z';
 for(const [from,to] of [['bad','bad'],['2024-02-30','2024-03-02'],['2026-12-01','2026-11-01'],['',''],[' 2024-02-29 ','2024-03-01']])periods.push({now,filter:'custom',from,to,expected:service.calculateDateRange('custom',from,to)});
 const exports=[];master={payment:{PG:2.5,TDS:10}};
 for(const withPeriod of [false,true])for(const empty of [false,true]){
  rows=empty?[]:[{_id:'000000000000000000000001',name:'Synthetic Consultant',email:'test@example.com',createdAt:'2024-01-01T00:00:00.000Z',countryCode:'91',mobile:'9000000001',panNumber:'TESTPAN',accountNumber:'00000123',bankName:'Test Bank',ifsc:'TEST0001',bankHolderName:'Test Holder',consWallet:{totalCredits:1000.005,totalDebits:200}}];
  const input={filter:'lastmonth',page:'1',limit:'1000',search:'ignored'};
  await(withPeriod?service.downloadExcelWithPeriod(input):service.downloadExel(input));
  exports.push({withPeriod,input,rows,expectedPipeline:pipeline,workbookBase64:workbook.toString('base64')});
 }
 const dates=[null,'','-','12/11/2026','11/12/2026','31/12/2026','02/29/2024','29/02/2024','2026-11-12','2026-11-12T10:30:00Z','bad','31/02/2026','1/1/26',12345678].map(value=>({value,expected:service.formatDate(value)}));
 const mongoose=require(path.join(reference,'mongoose'));
 if(mongoose.version!=='8.9.3')throw Error('Use source-locked mongoose 8.9.3');
 mongoose.set('autoCreate',false);mongoose.set('autoIndex',false);mongoose.set('bufferCommands',false);
 const loadModel=name=>{const module={exports:{}};new Function('require','module',source(name))(name=>{if(name!=='mongoose')throw Error('Unexpected model dependency');return mongoose;},module);return module.exports;};
 const Payout=loadModel('utils/models/constltant-payout.js'),Ledger=loadModel('utils/models/wallet-transaction-model.js');
 let sheetRows=[],operations,available;
 const clean=value=>JSON.parse(JSON.stringify(value));
 const collector=kind=>({findOne:async()=>null,bulkWrite:async ops=>{operations[kind]=clean(ops);return{insertedCount:ops.length};}});
 Object.assign(context,{mongoose:{startSession:async()=>({startTransaction(){},abortTransaction:async()=>{},endSession(){}})},
  awsUpload:async()=> 'Vedic_Meet/payout/test.xlsx',AWS_CREDS:{MEDIA_URL:'https://invalid.test/'},
  axios:async()=>({data:require('node:stream').Readable.from([Buffer.from('synthetic')])}),
  XLSX:{read:()=>({SheetNames:['Payout Sheet'],Sheets:{'Payout Sheet':{}}}),utils:{sheet_to_json:()=>sheetRows}},
  consultantPayoutModel:collector('payouts'),walletTransactionModel:collector('ledgers'),
  consultantPayoutTracks:{findOneAndUpdate:async()=>{}},
  ConsultantModel:{findOne:()=>({select:async()=>({wallet:available})}),bulkWrite:async ops=>{operations.wallets=clean(ops);return{modifiedCount:ops.length};}}});
 const settlements=[],headers=['UserId','Name','Email','DateOfJoining','WithdrawAmount','PAN','PhoneNumber','BankName','BankAccountNumber','BankIFSCCode','BankHolderName','PayoutMonth','TransactionId','PayoutDate','Status','01/11/2026 - 07/11/2026'];
 for(available of [0,50,100,100.005])for(const amount of [0,.5,10,'10.01'])for(const status of ['Paid','-']){
  const row=['000000000000000000000001','Test Consultant','test@example.com','01/01/2024',amount,'TESTPAN','91 9000000001','Test Bank','00000123','TEST0001','Test Holder','November 2026','TEST-TX','12/11/2026',status,'01/11/2026 - 07/11/2026'];
  sheetRows=[headers,row];operations={payouts:[],ledgers:[],wallets:[]};
  const expected=await service.uploadExcelWithSettlement({}, {payOut:{name:'test.xlsx'}});
  const cast=(Model,raw)=>{const doc=new Model(raw).toObject({versionKey:false});delete doc._id;return clean(doc);};
  settlements.push({wallet:available,row:Object.fromEntries(headers.map((key,index)=>[key,row[index]])),period:headers.at(-1),expected,
    payout:cast(Payout,operations.payouts[0].insertOne.document),ledger:operations.ledgers.length?cast(Ledger,operations.ledgers[0].insertOne.document):null,
    walletAfter:operations.wallets[0]?.updateOne.update.$set.wallet??available});
 }
 fs.writeFileSync('src/test/resources/payout-node-735a12d.json',JSON.stringify({sourceCommit:commit,now,versions:{moment:moment.version,timezone:moment.tz.version,excel4node:'1.8.2',mongoose:mongoose.version},amounts,periods,exports,dates,settlements},null,2)+'\n');
 process.stdout.write(`Generated ${amounts.length} payable, ${periods.length} date-range, ${exports.length} actual Node XLSX and ${settlements.length} Node/Mongoose settlement reference cases\n`);
})().catch(error=>{process.stderr.write(error.stack+'\n');process.exitCode=1;});
