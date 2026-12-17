'use strict';
// Run actual pinned Joi schemas/middleware with a fake decryptor. No Node boot or infra.
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm');
const {execFileSync}=require('node:child_process'),{createRequire}=require('node:module');
const runtime=process.env.VEDICMEET_NODE_ORACLE_RUNTIME||path.join(os.homedir(),'vedicmeet-build/node-oracles');
const Joi=createRequire(path.join(runtime,'package.json'))('joi');
if(Joi.version!=='17.13.3')throw Error('Use pinned joi@17.13.3');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const read=file=>execFileSync('git',['-C',repo,'show',`${commit}:${file}`],{encoding:'utf8'});
const schemaModule={exports:{}};
vm.runInNewContext(read('utils/validators/admin/notification-validators.js'),{module:schemaModule,require:name=>{
 if(name!=='joi')throw Error('Forbidden schema dependency');return Joi;
}},{timeout:1000});
const moduleObject={exports:{}};let decrypted;
vm.runInNewContext(read('utils/validators/index.js'),{module:moduleObject,console:{error(){}},require:name=>{
 if(name!=='../classes/cryptography')throw Error('Forbidden middleware dependency');
 return {dataDecryption:async value=>{if(value==='broken')throw Error('fake decryption failure');return typeof value==='string'?decrypted:'';}};
}},{timeout:1000});
const names=['SendNotificationSchema','AddScheduledNotificationSchema','CancelScheduledNotificationSchema'];
const schemas={},cases=[];
async function add(name,body,query={},decoded){decrypted=decoded;let next=false,status=200,response;
 const res={status(code){status=code;return this;},json(value){response=value;return this;}};
 await moduleObject.exports.validateRequest(schemaModule.exports[name])({body,query,params:{}},res,()=>{next=true;});
 cases.push({schema:name,body,query,...(decoded===undefined?{}:{decoded}),expected:{status,next,...(response?{body:response}:{})}});
}
(async()=>{
 for(const name of names){const schema=schemaModule.exports[name]();schemas[name]=schema.describe();
  const valid=name==='SendNotificationSchema'?{activeUserType:'all',userType:'user',message:'  Body  '}:
   name==='AddScheduledNotificationSchema'?{title:'  News  ',message:'  Body  ',scheduledAt:'2026-11-14T09:00:00Z',activeUserType:'active',userType:'all'}:{notificationId:'607f1f77bcf86cd799439012'};
  await add(name,valid);
  for(const key of Object.keys(schema.describe().keys)){
   const missing={...valid};delete missing[key];await add(name,missing);
   for(const value of [null,'',123,true,[],{},' ','unexpected'])await add(name,{...valid,[key]:value});
  }
  await add(name,{...valid,extra:'not allowed'});
  await add(name,valid,{userType:'invalid'});
  await add(name,{reqData:'encrypted'}, {},valid);
  await add(name,{reqData:'broken'}, {},valid);
  await add(name,{reqData:'encrypted'}, {},[]);
  await add(name,{reqData:'encrypted'}, {},null);
  await add(name,{reqData:123});
 }
 fs.writeFileSync(path.join(__dirname,'../src/main/resources/notification-joi-schema.json'),JSON.stringify({sourceCommit:commit,joi:Joi.version,schemas},null,2)+'\n');
 fs.writeFileSync(path.join(__dirname,'../src/test/resources/notification-validation-node-735a12d.json'),JSON.stringify({sourceCommit:commit,joi:Joi.version,
  scope:'Actual pinned validateRequest + Joi schemas. Fake decryptor; no full Node server or provider.',cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} source validation cases\n`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
