'use strict';
// Execute the actual pinned method/schema only, over synthetic responses. Never bootstrap Node.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),os=require('node:os'),crypto=require('node:crypto'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const modules=path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules');
const mongoose=new(require(path.join(modules,'mongoose')).Mongoose)(),Joi=require(path.join(modules,'joi')),moment=require(path.join(modules,'moment-timezone'));
if(mongoose.version!=='8.9.3'||Joi.version!=='17.13.3')throw Error('Cached reference versions changed');
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:${file}`],{encoding:'utf8'});
const file='utils/classes/consultant-service.js',source=read(file),start=source.indexOf('  async wallet('),end=source.indexOf('\n  }\n',start);
if(start<0||end<0)throw Error('Wallet method missing');const method=source.slice(start,end+5);
const rawSchema=read('utils/validators/mobile/consultant-validators.js');
const schemaMatch=/walletSchema = \(\) => \{\s*return ([\s\S]*?);\s*\}/.exec(rawSchema);if(!schemaMatch)throw Error('Wallet schema missing');
const schema=vm.runInNewContext(schemaMatch[1],{Joi},{timeout:1000});
const actor='000000000000000000000001',other='000000000000000000000002',epoch='2026-11-17T12:34:56.789Z';
const clone=value=>JSON.parse(JSON.stringify(value));
const totals=(credits,debits)=>[{totalCredits:credits,totalDebits:debits}];
const defaults=[totals(500.125,5),totals(100.335,3),totals(42.675,0),totals(42.675,0),[],totals(42.675,0)];
async function observe(name,input={},changes={}){
 const when=changes.when||epoch;moment.now=()=>Date.parse(when);
 const results=changes.responses||clone(defaults),pipelines=[];
 const model={aggregate:async pipeline=>{const index=pipelines.length;pipelines.push(pipeline);if(index>=results.length)throw Error('Unexpected aggregate');return clone(results[index]);}};
 const master=Object.hasOwn(changes,'master')?changes.master:{payment:{PG:2.5,TDS:10}};
 const context=vm.createContext({ObjectId:mongoose.Types.ObjectId,momentTimezone:moment,walletTransactionModel:model,MasterModel:{findOne:async()=>master},console:{log(){}}},{codeGeneration:{strings:false,wasm:false}});
 vm.runInContext(`var service=new class {${method}};`,context,{timeout:1000});
 const userType=Object.hasOwn(input,'userType')?input.userType:undefined;
 const result=await context.service.wallet(input,{_id:new mongoose.Types.ObjectId(actor)},userType);
 return {name,when,input:clone(input),master:clone(master),responses:clone(results),expected:clone(result),pipelines:clone(pipelines)};
}
async function main(){
 const cases=[];
 const filters=['today','yesterday','week','jan','feb','mar','apr','may','jun','jul','aug','sep','sept','oct','nov','dec','weekly','TODAY','unknown',' ',''];
 for(const when of [epoch,'2026-01-01T00:00:00.000Z','2028-02-29T18:29:59.999Z','2028-02-29T18:30:00.000Z'])
   for(const filterBy of filters)cases.push(await observe(`calendar-${when}-${filterBy}`,{filterBy},{when}));
 cases.push(await observe('missing-filter'));
 for(const amount of [0,-1,-100.125,0.001,0.005,0.025,0.1+0.2,1.005,2.675,100.335,9999.9999]){
   const responses=[totals(amount*5,0),totals(amount*2,0),totals(amount,0),totals(amount,0),[],totals(amount,0)];
   cases.push(await observe('balance-'+amount,{filterBy:'today'},{responses}));
 }
 for(const rate of [undefined,null,0,false,'0',true,2.5,'2.5',10,-5,'0x10','bad',[],[2.5],{}]){
   const payment=rate===undefined?{}:{PG:rate,TDS:rate};cases.push(await observe('rates-'+JSON.stringify(payment),{filterBy:'today'},{master:{payment}}));
 }
 for(const master of [null,{}, {payment:null}])cases.push(await observe('master-'+JSON.stringify(master),{filterBy:'today'},{master}));
 for(const rows of [[],totals(0,0),totals(0,10),totals(100,2)]){
   const responses=clone(defaults);responses[5]=rows;cases.push(await observe('unranked-'+JSON.stringify(rows),{filterBy:'week'},{responses}));
 }
 for(const ranking of [[{_id:actor}],[{_id:other},{_id:actor}],[{_id:other}]]){
   const responses=clone(defaults);responses[4]=ranking;cases.push(await observe('ranking-'+JSON.stringify(ranking),{filterBy:'today'},{responses}));
 }
 cases.push(await observe('empty-ledger',{filterBy:'today'},{responses:[[],[],[],[],[],[]]}));
 cases.push(await observe('independent-filter-and-available-snapshots',{filterBy:'today'},{responses:[totals(100,0),totals(90,0),totals(20,0),totals(25,0),[],totals(25,0)]}));
 for(const userType of ['',null,'user',['cons'],{nested:'cons'}])cases.push(await observe('userType-'+JSON.stringify(userType),{filterBy:'today',userType}));
 const validation=[];
 for(const value of [{},{filterBy:''},{filterBy:null},{filterBy:1},{filterBy:false},{filterBy:[]},{filterBy:{}},{filterBy:'weekly'},{filterBy:'TODAY'},{filterBy:'today',userType:'cons'},{filterBy:'today',extra:1},...filters.filter(f=>f&&f!==' ').map(filterBy=>({filterBy}))]){
   const answer=schema.validate(value);validation.push({input:value,expected:answer.error?answer.error.details[0].message:null});
 }
 const canonical=cases.find(row=>row.name==='missing-filter');
 const periodStart=moment.tz(epoch,'Asia/Kolkata').startOf('day').toISOString(),periodEnd=moment.tz(epoch,'Asia/Kolkata').add(1,'day').startOf('day').toISOString(),weekStart=moment.tz(epoch,'Asia/Kolkata').subtract(7,'days').toISOString();
 function template(v,key,index){
   if(key==='consultantId'&&typeof v==='string'&&v===actor)return {$wallet:'actor'};
   if(key==='userType'&&index!==4)return {$wallet:'userType'};
   if(v===periodStart)return {$wallet:'start'};if(v===periodEnd)return {$wallet:'end'};if(v===weekStart)return {$wallet:'weekStart'};
   if(Array.isArray(v))return v.map(x=>template(x,'',index));
   if(v&&typeof v==='object')return Object.fromEntries(Object.entries(v).map(([k,x])=>[k,template(x,k,index)]));
   return v;
 }
 const pipelines=canonical.pipelines.map((pipeline,index)=>template(pipeline,'',index));
 const meta={sourceCommit:ref,source:file,methodSha256:crypto.createHash('sha256').update(method).digest('hex'),mongoose:mongoose.version,joi:Joi.version,moment:moment.version,momentTimezone:moment.tz.version,actor,evidence:'Actual pinned wallet method and Joi schema with synthetic ordered aggregate results and cached moment clock. No Mongo aggregation/server/provider execution.'};
 fs.writeFileSync('src/main/resources/consultant-wallet-overview-pipelines-735a12d.json',JSON.stringify({sourceCommit:ref,methodSha256:meta.methodSha256,pipelines},null,2)+'\n');
 fs.writeFileSync('src/test/resources/consultant-wallet-overview-node-735a12d.json',JSON.stringify({...meta,cases,validation},null,2)+'\n');
 console.log(JSON.stringify({observations:cases.length,validation:validation.length,pipelines:pipelines.length,methodSha256:meta.methodSha256}));
}
main().catch(error=>{console.error('Offline wallet fixture generation failed: '+error.name);process.exitCode=1;});
