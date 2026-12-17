'use strict';
// Pinned source/protocol proof only. No app bootstrap, constants, HTTP or datastore connection.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const home=require('node:os').homedir(),root=path.join(home,'vedicmeet-build/node-reference-livekit-npm');
const protocol=require(path.join(root,'node_modules/@livekit/protocol'));
const {FileDescriptorSet}=require(path.join(root,'node_modules/@bufbuild/protobuf'));
const mongoose=new (require(path.join(home,'vedicmeet-build/node-reference/node_modules/mongoose')).Mongoose)();
mongoose.connect=mongoose.createConnection=()=>{throw new Error('Datastores forbidden');};
global.fetch=()=>{throw new Error('Network forbidden in source oracle');};
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=process.argv[2];
if(!repo||!path.isAbsolute(repo))throw new Error('Supply absolute cached Node repository');
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:${file}`],{encoding:'utf8'});
const source=read('rest-apis/modules/consultant/session.js'),sdkSource=read('utils/classes/livekit.js');
const sha=text=>crypto.createHash('sha256').update(text).digest('hex');
const json=value=>JSON.parse(JSON.stringify(value));
const versions=Object.fromEntries(['livekit-server-sdk','@livekit/protocol','@bufbuild/protobuf'].map(name=>
  [name,JSON.parse(fs.readFileSync(path.join(root,'node_modules',name,'package.json'),'utf8')).version]));
if(versions['livekit-server-sdk']!=='2.15.4'||versions['@livekit/protocol']!=='1.46.6'||versions['@bufbuild/protobuf']!=='1.10.1')throw new Error('Docker/npm reference dependency drift');
const sourceLock=JSON.parse(read('package-lock.json'));
const installedLock=JSON.parse(fs.readFileSync(path.join(root,'node_modules/.package-lock.json'),'utf8'));
for(const name of Object.keys(versions)){
  const key='node_modules/'+name,a=sourceLock.packages[key],b=installedLock.packages[key];
  if(!a?.integrity||a.version!==b?.version||a.integrity!==b?.integrity)throw new Error('Pinned public reference package integrity drift');
}
const schema={},messages=new Map(),paths=new Map(),enums=new Map();
const kind=f=>f.kind==='map'?`map:scalar:${f.K}:${kind(f.V)}`:`${f.kind}:${f.kind==='scalar'?f.T:f.T.typeName}`;
function visit(T,trail=[]){
  if(messages.has(T.typeName))return;messages.set(T.typeName,T);paths.set(T.typeName,trail);
  for(const f of T.fields.list()){
    if(f.localName!==f.jsonName)throw new Error('Source SDK getter alias needs explicit review');
    schema[`${T.typeName}#${f.no}`]=[f.name,f.jsonName,kind(f),String(f.kind==='map'||f.repeated),f.oneof?.name||''].join('|');
    const v=f.kind==='map'?f.V:f;
    if(v.kind==='message')visit(v.T,[...trail,f]);
    if(v.kind==='enum'){enums.set(v.T.typeName,v.T);for(const e of v.T.values)schema[`${v.T.typeName}#${e.no}`]=e.name;}
  }
}
visit(protocol.EgressInfo);
function descriptorSet(){
  const file={name:'vedicmeet_livekit_docker_1_46_6.proto',package:'livekit',syntax:'proto3',messageType:[],enumType:[]};
  const declarations=new Map();
  function message(full){
    if(!full.startsWith('livekit.'))throw new Error('Unexpected descriptor package');
    if(declarations.has(full))return declarations.get(full);
    const pieces=full.split('.'),name=pieces.pop(),parent=pieces.join('.');
    const node={name,field:[],nestedType:[],enumType:[],oneofDecl:[]};declarations.set(full,node);
    (parent==='livekit'?file.messageType:message(parent).nestedType).push(node);return node;
  }
  const typed=f=>f.kind==='scalar'?{type:f.T}:f.kind==='enum'?{type:14,typeName:'.'+f.T.typeName}:{type:11,typeName:'.'+f.T.typeName};
  for(const [full,T]of messages){
    const out=message(full),groups=new Map();
    for(const f of T.fields.list()){
      if(f.opt)throw new Error('Optional-presence descriptor requires review');
      const field={name:f.name,jsonName:f.jsonName,number:f.no,label:f.repeated?3:1};
      if(f.oneof){if(!groups.has(f.oneof.name)){groups.set(f.oneof.name,out.oneofDecl.length);out.oneofDecl.push({name:f.oneof.name});}field.oneofIndex=groups.get(f.oneof.name);}
      if(f.kind==='map'){
        const name=f.name.split('_').map(s=>s[0].toUpperCase()+s.slice(1)).join('')+'Entry';
        out.nestedType.push({name,options:{mapEntry:true},field:[{name:'key',number:1,label:1,type:f.K},{name:'value',number:2,label:1,...typed(f.V)}]});
        Object.assign(field,{label:3,type:11,typeName:'.'+full+'.'+name});
      }else Object.assign(field,typed(f));
      out.field.push(field);
    }
  }
  for(const [full,T]of enums){
    const pieces=full.split('.'),name=pieces.pop(),parent=pieces.join('.');
    const duplicate=new Set(T.values.map(v=>v.no)).size!==T.values.length;
    (parent==='livekit'?file.enumType:message(parent).enumType).push({name,value:T.values.map(v=>({name:v.name,number:v.no})),...(duplicate?{options:{allowAlias:true}}:{})});
  }
  return new FileDescriptorSet({file:[file]}).toJson();
}
// Deliberate security exception: callers need recording results/paths, not server transport credentials.
const removed={
  'livekit.S3Upload':['access_key','secret','session_token','assume_role_external_id','metadata','proxy'],
  'livekit.GCPUpload':['credentials','proxy'],
  'livekit.AzureBlobUpload':['account_key'],
  'livekit.AliOSSUpload':['access_key','secret'],
  'livekit.ProxyConfig':['url','username','password'],
  'livekit.WebhookConfig':['url','signing_key'],
  'livekit.StreamOutput':['urls'],
  'livekit.StreamInfo':['url']
};
function safeWire(T,value){
  const out=json(value);
  for(const f of T.fields.list()){
    const key=f.jsonName;if((removed[T.typeName]||[]).includes(f.name)){delete out[key];continue;}
    if(!(key in out))continue;
    if(f.kind==='message')out[key]=f.repeated?out[key].map(v=>safeWire(f.T,v)):safeWire(f.T,out[key]);
    if(f.kind==='map'&&f.V.kind==='message')for(const k of Object.keys(out[key]))out[key][k]=safeWire(f.V.T,out[key][k]);
  }
  return out;
}
function sample(f){
  if(f.kind==='map')return {probe:sample(f.V)};
  if(f.repeated)return [sample({...f,repeated:false})];
  if(f.kind==='message')return {};
  if(f.kind==='enum')return (f.T.values.find(v=>v.no!==0)||f.T.values[0]).name;
  if([3,4,6,16,18].includes(f.T))return '9007199254740993';
  if(f.T===9)return `synthetic-${f.name||'value'}`;
  if(f.T===8)return true;if(f.T===12)return 'AQID';
  return [1,2].includes(f.T)?1.25:7;
}
function wrap(f,value){return {[f.jsonName]:f.kind==='map'?{probe:value}:f.repeated?[value]:value};}
const specs=[['defaults',{}],['metadata-and-large-int64',{egressId:'EG_TEST',roomId:'RM_TEST',roomName:'room-test',
  status:'EGRESS_COMPLETE',startedAt:'9223372036854775806',endedAt:'9223372036854775807',updatedAt:'9007199254740993',
  error:'synthetic-provider-error',details:'synthetic-details',errorCode:9,retryCount:3,backupStorageUsed:true,
  manifestLocation:'recordings/manifest.json'}]];
for(const [name,T]of messages)for(const f of T.fields.list()){
  let input={[f.jsonName]:sample(f)};
  for(const edge of [...paths.get(name)].reverse())input=wrap(edge,input);
  specs.push([`field:${name}.${f.name}`,input]);
}
for(const f of protocol.EgressInfo.fields.list().filter(f=>f.kind==='enum'))for(const e of f.T.values)
  specs.push([`enum:${f.name}:${e.name}`,{[f.jsonName]:e.name}]);
specs.push(['unknown-status',{status:777}],['unknown-source',{sourceType:777}]);
for(const [name,key]of [['http','https://recordings.test.invalid/file.ogg'],['filename','recordings/file name.ogg'],
  ['percent','recordings/file%20name.ogg'],['unicode','recordings/नमस्ते🚀.ogg'],['space',' '],['s3-empty','s3://test-bucket/'],
  ['s3-newline','s3://test-bucket/a\nb.ogg'],['s3-nel','s3://test-bucket/a\u0085b.ogg'],['s3-line-separator','s3://test-bucket/a\u2028b.ogg']]){
  specs.push([`result:${name}`,{egressId:'EG_TEST',fileResults:[{filename:key}]}]);
}
for(const request of ['roomComposite','web','participant','trackComposite','track']){
  const fields=protocol.EgressInfo.fields.list().find(f=>f.jsonName===request).T.fields.list();
  if(fields.some(f=>f.jsonName==='file'))specs.push([`request:${request}:file`,{egressId:'EG_TEST',[request]:{file:{filepath:'recordings/request file.ogg'}}}]);
  if(fields.some(f=>f.jsonName==='fileOutputs'))specs.push([`request:${request}:fileOutputs`,{egressId:'EG_TEST',[request]:{fileOutputs:[{filepath:'recordings/request-array.ogg'}]}}]);
}
specs.push(['deprecated-file-result',{egressId:'EG_TEST',file:{filename:'recordings/legacy.ogg',location:'s3://test-bucket/recordings/legacy.ogg',duration:'9007199254740993',size:'9007199254740994'}}],
  ['first-result-only',{egressId:'EG_TEST',fileResults:[{}, {location:'https://ignored.test.invalid/second.ogg'}]}],
  ['result-precedes-request',{egressId:'EG_TEST',fileResults:[{location:'https://first.test.invalid/file.ogg'}],roomComposite:{file:{filepath:'ignored.ogg'}}}],
  ['credential-destination',{egressId:'EG_TEST',roomComposite:{file:{filepath:'recordings/safe.ogg',s3:{accessKey:'synthetic-access-not-a-key',secret:'synthetic-secret-not-a-key',sessionToken:'synthetic-session-not-a-token',assumeRoleExternalId:'synthetic-external-id',region:'ap-south-1',bucket:'test-bucket',metadata:{internal:'synthetic-private-metadata'},proxy:{url:'https://proxy.test.invalid',username:'synthetic-user',password:'synthetic-password'}}}}}]);
const start=source.indexOf('const normalizeRecordingUrl ='),stop=source.indexOf('module.exports = router;',start);
if(start<0||stop<start)throw new Error('Pinned recording route section absent');
const section=source.slice(start,stop), quiet={log(){},warn(){},error(){}};
const actor='000000000000000000000011',waitlist='000000000000000000000021';
const body={roomName:'room-test',waitlistId:waitlist,isVideo:false};
const normalizeUpdate=value=>{
  const out=json(value);if(out.$push?.recordings?.startedAt)out.$push.recordings.startedAt={$runtimeNow:true};return out;
};
async function route(name,info){
  const handlers={},updates=[],queries=[];let status=200,response;
  const context=vm.createContext({console:quiet,Date,traceCallFlow(){},mongoose,
    AWS_CREDS:{REGION:'ap-south-1',S3_BUCKET:'test-bucket',MEDIA_URL:'https://test-bucket.s3.ap-south-1.amazonaws.com/'},
    router:{post:(path,handler)=>{handlers[path]=handler;}},
    models:{waitlist:{updateOne:async(filter,update)=>{updates.push({filter:json(filter),update:normalizeUpdate(update)});},
      findOne:async(filter,projection)=>{queries.push({filter:json(filter),projection:json(projection)});return {egressId:'EG_TEST'};}}},
    livekit:{listActiveRecordings:async()=>[],startRecording:async()=>info,stopRecording:async()=>info}},
    {codeGeneration:{strings:false,wasm:false}});
  vm.runInContext(section,context,{timeout:1000});
  const input=name==='start'?body:{...body,egressId:'EG_TEST'};
  await handlers[`/${name}-recording`]({body:json(input),user:{_id:new mongoose.Types.ObjectId(actor)}},
    {status(code){status=code;return this;},json(value){response=json(value);return this;}},
    error=>{status=500;response={sourceNextError:error.message};});
  const safe=json(response);if(safe?.data)safe.data=safeWire(protocol.EgressInfo,safe.data);
  return {status,body:response,safeBody:safe,queries,updates};
}
async function main(){
  const cases=[];
  async function addCase(name,info,binary=info.toBinary(),flavor='docker-npm-1.46.6'){
    const sdkUrlGetters=json({
      fileLocation:info.fileResults?.[0]?.location,fileName:info.fileResults?.[0]?.filename,
      resultLocation:info.result?.value?.location,resultName:info.result?.value?.filename,
      requestFile:info.request?.value?.file?.filepath,requestFileOutputs:info.request?.value?.fileOutputs?.[0]?.filepath
    });
    cases.push({name,binary:Buffer.from(binary).toString('base64'),flavor,sdkUrlGetters,wire:json(info),
      safeWire:safeWire(protocol.EgressInfo,json(info)),start:await route('start',info),stop:await route('stop',info)});
  }
  for(const [name,input]of specs){
    // Actual provider wire round-trip: do not invent non-UTF8 JavaScript-only string states.
    await addCase(name,protocol.EgressInfo.fromBinary(protocol.EgressInfo.fromJson(input).toBinary()));
  }
  const older=require(path.join(home,'vedicmeet-build/node-reference-livekit/node_modules/@livekit/protocol'));
  for(const [name,input]of [
    ['older-server-audio-routes',{replay:{media:{audio:{routes:[{}]}}}}],
    ['older-server-removed-data',{replay:{media:{data:{selectors:[{trackId:'synthetic-track'}]}}}}]
  ]){
    const old=older.EgressInfo.fromJson(input),current=protocol.EgressInfo.fromJson(old.toJson(),{ignoreUnknownFields:true});
    await addCase(name,current,old.toBinary(),'older-server-protocol-1.45.8-json-through-current-node-sdk');
  }
  await addCase('generic-egress-with-new-audio',protocol.EgressInfo.fromJson({egress:{roomName:'room-test',media:{audio:{captureAll:true,routes:[{}]}}}}));
  const future=Buffer.concat([protocol.EgressInfo.fromJson({egressId:'EG_FUTURE'}).toBinary(),Buffer.from([0xba,0x3e,12]),Buffer.from('future-field')]);
  await addCase('unknown-future-field',protocol.EgressInfo.fromBinary(future),future);
  const output={sourceCommit:ref,versions,nodeRuntime:process.version,sourceHashes:{
    'rest-apis/modules/consultant/session.js':sha(source),'utils/classes/livekit.js':sha(sdkSource),
    recordingRoutes:sha(section),lock:sha(read('package-lock.json')),dockerfile:sha(read('Dockerfile'))},schema,removedFields:removed,actor,waitlist,body,cases,
    evidence:'Actual pinned protobuf classes and route functions with synthetic models/provider results; no app bootstrap, constants, provider, Mongo or Redis connection.'};
  const target=path.resolve(__dirname,'../src/test/resources/livekit-egress-node-735a12d.json');
  fs.writeFileSync(target,JSON.stringify(output,null,2)+'\n');
  const descriptor={sourceCommit:ref,versions,packageLockSha256:output.sourceHashes.lock,descriptorSet:descriptorSet()};
  fs.writeFileSync(path.resolve(__dirname,'../src/main/resources/livekit-egress-descriptor-node-735a12d.json'),JSON.stringify(descriptor,null,2)+'\n');
  console.log(`Generated ${cases.length} actual protocol/source route observations and ${Object.keys(schema).length} schema definitions. No provider or datastore execution.`);
}
main().catch(error=>{console.error(`Reference failed: ${error.name}: ${error.message}`);process.exitCode=1;});
