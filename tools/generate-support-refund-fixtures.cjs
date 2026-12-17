'use strict';
// Selected actual Node methods + actual pinned models/crypto. Never supply the missing dataEncryption global.
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm');
const {execFileSync,spawnSync}=require('node:child_process'),{createRequire}=require('node:module');
const runtime=process.env.VEDICMEET_NODE_ORACLE_RUNTIME||path.join(os.homedir(),'vedicmeet-build/node-oracles');
const localRequire=createRequire(path.join(runtime,'package.json')),mongoose=localRequire('mongoose'),CryptoJS=localRequire('crypto-js'),Joi=localRequire('joi');
if(mongoose.version!=='8.9.3'||Joi.version!=='17.13.3')throw Error('Use pinned source runtime versions');
mongoose.set('autoCreate',false);mongoose.set('autoIndex',false);mongoose.set('bufferCommands',false);
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const read=file=>execFileSync('git',['-C',repo,'show',`${commit}:${file}`],{encoding:'utf8'});
const source=read('utils/classes/support.js'),key='support-refund-test-only-key-not-real';
const begin=source.indexOf('    async refundAmountToUser('),end=source.indexOf('    async getConsultantSupportQueries(',begin);
if(begin<0||end<0)throw Error('Source boundaries changed');
// Prove the imported module does not declare the bare helper or initialize a matching global.
if(/(?:const|let|var)\s+(?:\{[^}]*\bdataEncryption\b[^}]*\}|dataEncryption)\s*=|function\s+dataEncryption\s*\(/.test(source))throw Error('Re-audit: source now declares dataEncryption');
const globals=spawnSync('git',['-C',repo,'grep','-n','-E','(global|globalThis)\.dataEncryption[[:space:]]*=|^[[:space:]]*dataEncryption[[:space:]]*=',commit,'--','*.js'],{encoding:'utf8'});
if(![0,1].includes(globals.status))throw Error('Could not inspect named source globals');
if(globals.status===0)throw Error('Re-audit: a named source global assignment exists');
function load(text,allowed){const module={exports:{}};vm.runInNewContext(text,{module,require:name=>{
 if(!(name in allowed))throw Error('Forbidden oracle dependency');return allowed[name];
}},{timeout:1000});return module.exports;}
const Form=load(read('utils/models/consultantRequestModel.js'),{mongoose});
const Wallet=load(read('utils/models/wallet-model.js'),{mongoose,'../_constant':{AWS_CREDS:{}}});
const Cryptography=load(read('utils/classes/cryptography.js'),{'crypto-js':CryptoJS,'../_constant':{CRYPTO_SECRET_KEY:key}});
const F='507f1f77bcf86cd799439013',U='507f1f77bcf86cd799439011',C='507f1f77bcf86cd799439012';
const oid=id=>new mongoose.Types.ObjectId(id);
function encode(value){if(value instanceof mongoose.Types.ObjectId)return {$oid:value.toHexString()};
 if(value instanceof Date)return {$date:value.toISOString()};if(Array.isArray(value))return value.map(encode);
 if(value&&typeof value==='object')return Object.fromEntries(Object.entries(value).map(([k,v])=>[k,encode(v)]));return value;}
const cases=[];
async function run(name,input,options={}){
 const reads=[],writes=[];
 const row={_id:oid(F),userId:oid(U),consultantId:oid(C),totalAmountPayToConsultant:80,totalAmountPayToPlateform:20,
  ...(options.refunded?{isAmountRefunded:true}:{})};
 const cast=(model,filter)=>{const q=model.findOne(filter);q.cast(model);return q.getFilter();};
 const attempted=operation=>{writes.push(operation);throw Error('ORACLE_UNEXPECTED_WRITE');};
 const context=vm.createContext({Cryptography,console:{log(){}},
  CustomerSupportQueryModel:{findOne:async filter=>{reads.push({collection:'customerSupportQueries',filter:encode(filter)});return options.noSupport?null:{_id:oid(F)};}},
  ConsultantRequestFormModel:{findOne:async filter=>{reads.push({collection:'consultantformrequests',filter:encode(cast(Form,filter))});return options.noForm?null:Form.hydrate(row);},
   findByIdAndUpdate:async()=>attempted('form')},
  WalletModel:{findOne:async filter=>{
   const query=cast(Wallet,filter);reads.push({collection:'wallets',filter:encode(query)});
   const user=query.userId!=null;
   if((user&&options.noUserWallet)||(!user&&options.noConsWallet))return null;
   const balance=user?100:50;
   return Wallet.hydrate({_id:oid(user?'607f1f77bcf86cd799439011':'607f1f77bcf86cd799439012'),...query,coins:await Cryptography.dataEncryption(balance,true)});
  },findOneAndUpdate:async()=>attempted('wallet')},WalletTransactionModel:{create:async()=>attempted('ledger')}});
 vm.runInContext(`class PinnedSupport {${source.slice(begin,end)}};this.service=new PinnedSupport;`,context,{timeout:1000});
 let error;
 try{await context.service.refundAmountToUser(input);throw Error('Unexpected refund success');}
 catch(failure){error={name:failure.name,message:failure.message};}
 if(writes.length)throw Error('Pinned legacy support path now writes; re-audit rather than fabricate a failure');
 cases.push({name,input,options,form:encode(row),expected:{error,reads,writes}});
}
async function validationCases(){const output=[];
 for(const scope of ['mobile','admin']){
  const file=scope==='mobile'?'utils/validators/mobile/support-validation.js':'utils/validators/admin/support-validators.js';
  const validators=load(read(file),{joi:Joi});const schema=validators.refundAmountValidation();
  for(const from of ['consultant','admin']){
   const good={requestFrom:from,consultantformrequestId:F,refundReason:'duplicate',...(from==='admin'?{customerSupportId:F}:{})};
   const inputs=[good,{...good,extra:'unknown'}];
   for(const field of ['requestFrom','consultantformrequestId','refundReason','customerSupportId']){
    const absent={...good};delete absent[field];inputs.push(absent);
    for(const value of [null,'',123,true,{},[],' '])inputs.push({...good,[field]:value});
   }
   for(const input of inputs){const {error}=schema.validate(input);output.push({scope,input,
    expected:error?{valid:false,message:error.details[0].message}:{valid:true}});}
  }
 }
 return output;
}
(async()=>{
 const input={requestFrom:'consultant',consultantformrequestId:F,refundReason:'duplicate'};
 await run('consultant-valid-wallets',input);
 await run('admin-valid-wallets',{...input,requestFrom:'admin',customerSupportId:F});
 await run('already-refunded',input,{refunded:true});await run('missing-form',input,{noForm:true});
 await run('missing-support',{...input,requestFrom:'admin',customerSupportId:F},{noSupport:true});
 await run('user-source-method',{...input,requestFrom:'user'});
 await run('missing-user-wallet',input,{noUserWallet:true});await run('missing-cons-wallet',input,{noConsWallet:true});
 await run('both-wallets-missing',input,{noUserWallet:true,noConsWallet:true});
 await run('malformed-form-id',{...input,consultantformrequestId:'bad-id'});
 const validation=await validationCases();
 fs.writeFileSync(path.join(__dirname,'../src/test/resources/support-refund-node-735a12d.json'),JSON.stringify({sourceCommit:commit,
  scope:'Actual pinned refund/helper methods, Mongoose schemas/casting and CryptoJS with fake read models. Missing dataEncryption is NOT injected. No running Node or datastore proof.',
  helperMissing:true,cases,validation},null,2)+'\n');
 console.log(`Generated ${cases.length} source refund failure/no-write cases and ${validation.length} Joi cases`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
