'use strict';
// Pinned authenticated callbacks/method only. No app bootstrap, .env, Mongo client or provider.
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm'),crypto=require('node:crypto'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]);
const out=path.resolve(process.argv[3]||'src/test/resources/consultant-wallet-history-node-735a12d.json');
const modules=path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules');
const mongoose=new(require(path.join(modules,'mongoose')).Mongoose)(),moment=require(path.join(modules,'moment-timezone'));
if(mongoose.version!=='8.9.3')throw Error('Cached reference version changed');
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const source=read('utils/classes/consultant-service.js'),router=read('rest-apis/modules/consultant/consultant.js');
const start=source.indexOf('  async walletHistory('),end=source.indexOf('\n  }\n',start);
if(start<0||end<0)throw Error('Missing exact wallet history method');
const method=source.slice(start,end+5);
function callback(name){const start=router.indexOf("router.get('/"+name+"',");const end=router.indexOf('\n});',start);const begin=router.indexOf('async (req, res) => {',start);if(start<0||begin<0||end<begin)throw Error('Missing route '+name);return router.slice(begin,end+2);}
const callbacks={wallet:callback('wallet-history'),payout:callback('payout-history')};
const sha=value=>crypto.createHash('sha256').update(value).digest('hex');
const actor='000000000000000000000001',epoch='2026-11-17T12:34:56.789Z',RealDate=Date;
const models=['utils/models/master-model.js','utils/models/wallet-transaction-model.js','utils/models/constltant-payout.js'].map(file=>{
 const text=read(file),context=vm.createContext({module:{exports:{}},require(name){if(name==='mongoose')return mongoose;throw Error('Unexpected model dependency');}});
 vm.runInContext(text,context,{timeout:1000});const model=context.module.exports;return {source:file,sha256:sha(text),model:model.modelName,collection:model.collection.name};
});
const d=value=>({$date:value});
function revive(value){if(Array.isArray(value))return value.map(revive);if(value&&typeof value==='object'){
 if(Object.keys(value).length===1&&Object.hasOwn(value,'$date'))return new RealDate(value.$date);
 if(Object.keys(value).length===1&&Object.hasOwn(value,'$oid'))return new mongoose.Types.ObjectId(value.$oid);
 if(Object.keys(value).length===1&&Object.hasOwn(value,'$number'))return Number(value.$number);
 return Object.fromEntries(Object.entries(value).map(([key,item])=>[key,revive(item)]));}return value;}
function encode(value){if(value instanceof RealDate)return {$date:value.toISOString()};if(value instanceof mongoose.Types.ObjectId)return {$oid:value.toHexString()};
 if(typeof value==='number'&&!Number.isFinite(value))return {$number:String(value)};
 if(Array.isArray(value))return value.map(encode);if(value&&typeof value==='object')return Object.fromEntries(Object.entries(value).map(([k,v])=>[k,encode(v)]));return value;}
function tx(coins=10,transactionType=0,transactionFor='consult',mode='chat',orderId='A',createdAt=d('2026-11-10T10:00:00.000Z')){
 return {coins,transactionType,transactionFor,meta:{mode,orderId},createdAt};}
const normalRows=[tx(42.675),tx(10.005,0,'consult','audio','B'),tx(20,0,'session_book','','C'),tx(7.335,0,'live','',false),tx(5,0,'wallet_refund','',null),tx(2.675,1,'manual','',null),tx(999,1,'payout','',null)];
async function observe(name,scope='wallet',input={},changes={}){
 const when=changes.when||epoch,tz=changes.tz||'UTC',previousTZ=process.env.TZ,previousNow=moment.now;
 process.env.TZ=tz;moment.now=()=>RealDate.parse(when);moment.suppressDeprecationWarnings=true;
 try{
  const rows=revive(changes.rows||normalRows),master=revive(Object.hasOwn(changes,'master')?changes.master:{payment:{PG:2.5,TDS:10}}),queries=[];
  class FrozenDate extends RealDate{constructor(...args){super(...(args.length?args:[RealDate.parse(when)]));}static now(){return RealDate.parse(when);}}
  const context=vm.createContext({Date:FrozenDate,ObjectId:mongoose.Types.ObjectId,momentTimezone:moment,
   MasterModel:{findOne:async()=>{queries.push({collection:'masters',operation:'findOne',filter:{}});return master;}},
   WalletTransactionModel:{find:filter=>{queries.push({collection:'wallet_transactions',operation:'find',filter:encode(filter)});return {lean:async()=>rows};}},
   ConsultantPayout:{find:filter=>{queries.push({collection:models[2].collection,operation:'find',filter:encode(filter)});return {lean:async()=>rows};}},
   console:{log(){},error(){}}},{codeGeneration:{strings:false,wasm:false}});
  vm.runInContext(`var ConsultantMobileService=new class {${method}};var route=${callbacks[scope]};`,context,{timeout:1000});
  let body,status=200;const req={user:{_id:new mongoose.Types.ObjectId(actor)},query:revive(input),body:{ignored:'does not become query'}};
  const res={json:value=>{body=JSON.parse(JSON.stringify(value));return res;},status:value=>{status=value;return res;}};
  await context.route(req,res);if(!body)throw Error('Callback did not respond');
  return {name,scope,when,tz,input:encode(input),rows:encode(rows),master:encode(master),queries,status,expected:body};
 }finally{moment.now=previousNow;if(previousTZ===undefined)delete process.env.TZ;else process.env.TZ=previousTZ;}
}
async function main(){const cases=[];
 for(const when of [epoch,'2026-01-01T00:00:00.000Z','2028-02-29T18:29:59.999Z','2028-02-29T18:30:00.000Z'])
  for(const month of [undefined,null,'',false,0,'2026-11','2026-1','2026-00','2026-13','2026-11-extra','bad','2026-0xB',true,123,[],['2026-11'],{}]){
   cases.push(await observe('month-'+when+'-'+JSON.stringify(month),'wallet',month===undefined?{}:{month},{when}));}
 for(const coins of [0,-1,0.005,-0.005,1.005,2.675,100.335,9999.9999,true,false,'','0x10','0b11','1e2','bad',null,[],[2.675],{},Infinity,NaN])
  cases.push(await observe('coins-'+JSON.stringify(encode(coins)),'wallet',{}, {rows:[tx(coins)]}));
 for(const rate of [undefined,null,0,false,'0',true,2.5,'2.5',-5,'bad',[],[2.5],{}])
  cases.push(await observe('rates-'+JSON.stringify(rate),'wallet',{}, {master:{payment:rate===undefined?{}:{PG:rate,TDS:rate}}}));
 for(const type of [0,1,0.5,1.5,'0','1',null,false])for(const kind of ['consult','wallet_refund','WALLET_REFUND','payout','PAYOUT'])
  cases.push(await observe('classify-'+JSON.stringify(type)+'-'+kind,'wallet',{}, {rows:[tx(100,type,kind)]}));
 for(const orderId of [0,false,'',null,'0',1,1.0,[],[1],[null],{},[{},{}],{$oid:actor}])
  cases.push(await observe('order-'+JSON.stringify(orderId),'wallet',{}, {rows:[tx(5,0,'consult','chat',orderId),tx(5,0,'consult','chat',String(revive(orderId)))]}));
 for(const kind of [5,true,{},[],null,'',false])cases.push(await observe('bad-kind-'+JSON.stringify(kind),'wallet',{}, {rows:[tx(5,0,kind)]}));
 for(const meta of [null,false,'',{},[],{mode:false,orderId:'A'},{mode:['chat'],orderId:'A'}])cases.push(await observe('meta-'+JSON.stringify(meta),'wallet',{}, {rows:[{...tx(),meta}]}));
 cases.push(await observe('missing-date','wallet',{month:'2026-11'},{rows:[{coins:5,transactionType:0,transactionFor:'consult',meta:{mode:'chat',orderId:'A'}}]}));
 cases.push(await observe('null-date','wallet',{month:'2026-11'},{rows:[tx(5,0,'consult','chat','A',null)]}));
 cases.push(await observe('exact-ist-month-boundaries','wallet',{month:'2026-11'},{rows:[tx(2,0,'consult','chat','before',d('2026-10-31T18:29:59.999Z')),tx(3,0,'consult','chat','start',d('2026-10-31T18:30:00.000Z')),tx(4,0,'consult','chat','end',d('2026-11-30T18:29:59.999Z')),tx(5,0,'consult','chat','next',d('2026-11-30T18:30:00.000Z'))]}));
 cases.push(await observe('empty-ledger','wallet',{month:'2026-11'},{rows:[]}));
 cases.push(await observe('unknown-query-ignored','wallet',{month:'2026-11',userType:'user',consultantId:'injected'}));
 const ecmaWhitespace=[9,10,11,12,13,32,160,5760,...Array.from({length:11},(_,i)=>8192+i),8232,8233,8239,8287,12288,65279];
 for(const code of [...ecmaWhitespace,133,6158,8203,28]){
  const pad=String.fromCodePoint(code),label='unicode-'+code;
  cases.push(await observe(label+'-rate','wallet',{}, {rows:[tx(100)],master:{payment:{PG:pad+'2.5'+pad,TDS:10}}}));
  cases.push(await observe(label+'-coins','wallet',{}, {rows:[tx(pad+'100.335'+pad)]}));
  cases.push(await observe(label+'-month','wallet',{month:pad+'2026-11'},{rows:[tx(100)]}));
 }
 const payoutRows=[{_id:'early',payOutDate:d('2026-11-17T01:00:00.000Z')},{_id:'late',payOutDate:d('2026-11-17T12:00:00.000Z'),__sortableDate:'temporary-must-not-leak'},
  {_id:'fallback',payOutDate:'',settlementPeriod:{endDate:d('2026-11-10T00:00:00.000Z')}},{_id:'cutoff-before',payOutDate:d('2026-05-31T23:59:59.999Z')},
  {_id:'cutoff-after',payOutDate:d('2026-06-01T00:00:00.000Z')},{_id:'future',payOutDate:d('2027-01-01T00:00:00.000Z')},{_id:'bad',payOutDate:'not-a-date'}];
 for(const tz of ['UTC','Asia/Kolkata'])for(const when of [epoch,'2026-11-30T18:30:00.000Z','2026-01-01T00:00:00.000Z'])
  cases.push(await observe('payout-window-'+tz+'-'+when,'payout',{}, {when,tz,rows:payoutRows}));
 for(const raw of [null,'',false,0,1,'2026-11-17','2026-11-17T10:00:00','2026-11-17T10:00:00Z','2026-11-17T10:00:00+05:30','2026-11-31','2026-11-32','invalid',[],{},RealDate.parse(epoch)])
  for(const tz of ['UTC','Asia/Kolkata'])cases.push(await observe('payout-date-'+tz+'-'+JSON.stringify(raw),'payout',{}, {tz,rows:[{_id:'value',payOutDate:raw,settlementPeriod:{endDate:d('2026-11-10T00:00:00.000Z'),startDate:d('2026-11-09T00:00:00.000Z')}}]}));
 cases.push(await observe('payout-no-date','payout',{}, {rows:[{_id:'missing'}, {_id:'null',payOutDate:null},{_id:'only-start',settlementPeriod:{startDate:d('2026-11-09T00:00:00.000Z')}}]}));
 const fixture={sourceCommit:ref,sourceMethod:'utils/classes/consultant-service.js walletHistory:3468',methodSha256:sha(method),walletCallbackSha256:sha(callbacks.wallet),payoutCallbackSha256:sha(callbacks.payout),mongoose:mongoose.version,moment:moment.version,momentTimezone:moment.tz.version,actor,
  evidence:'Actual pinned wallet method and authenticated route callbacks over synthetic typed rows; no real Express/auth/Mongo/provider execution. Timezone is explicit per case.',models,cases};
 fs.mkdirSync(path.dirname(out),{recursive:true});fs.writeFileSync(out,JSON.stringify(fixture,null,2)+'\n');
 console.log(JSON.stringify({cases:cases.length,wallet:cases.filter(c=>c.scope==='wallet').length,payout:cases.filter(c=>c.scope==='payout').length,methodSha256:fixture.methodSha256,walletCallbackSha256:fixture.walletCallbackSha256,payoutCallbackSha256:fixture.payoutCallbackSha256}));
}
main().catch(error=>{console.error('Offline history fixture generation failed: '+error.name+' '+error.message);process.exitCode=1;});
