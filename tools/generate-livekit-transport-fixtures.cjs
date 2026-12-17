'use strict';
// Actual pinned app wrapper + SDK HTTP serializers, intercepted entirely in memory.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');const home=require('node:os').homedir();
const base=path.join(home,'vedicmeet-build/node-reference-livekit-npm/node_modules');
const protocol=require(path.join(base,'@livekit/protocol')),sdk=require(path.join(base,'livekit-server-sdk'));
const repo=process.argv[2],ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
if(!repo||!path.isAbsolute(repo))throw new Error('Supply absolute cached Node repository');
const source=execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:utils/classes/livekit.js`],{encoding:'utf8'});
const sourceLock=JSON.parse(execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:package-lock.json`],{encoding:'utf8'}));
const installedLock=JSON.parse(fs.readFileSync(path.join(base,'.package-lock.json'),'utf8'));
for(const [name,version] of Object.entries({'livekit-server-sdk':'2.15.4','@livekit/protocol':'1.46.6','@bufbuild/protobuf':'1.10.1'})){
  const key='node_modules/'+name,a=sourceLock.packages[key],b=installedLock.packages[key];
  if(!a?.integrity||a.version!==version||b?.version!==version||a.integrity!==b.integrity)throw new Error('Docker/npm reference package integrity drift');
}
const start=source.indexOf('class LiveKit {'),end=source.indexOf('// Export singleton instance',start);
if(start<0||end<start)throw new Error('Pinned wrapper section missing');
const json=value=>JSON.parse(JSON.stringify(value));
const clock=1700000000000;class SourceDate extends Date{static now(){return clock;}}
const creds={apiKey:'synthetic-livekit-key',apiSecret:'synthetic-livekit-secret',access:'synthetic-storage-access',
  secret:'synthetic-storage-secret',region:'ap-south-1',bucket:'test-recordings'};
let current,requests,responseBinary;
global.fetch=async(url,options)=>{
  const target=new URL(url);if(target.origin!=='http://127.0.0.1:1')throw new Error('Non-test reference endpoint forbidden');
  const method=target.pathname.split('/').pop(),type=protocol[method==='StartRoomCompositeEgress'?'RoomCompositeEgressRequest':`${method}Request`];
  if(!type)throw new Error('Unexpected RPC operation');
  const auth=options.headers.Authorization||options.headers.authorization;
  const payload=auth?JSON.parse(Buffer.from(auth.split(' ').pop().split('.')[1],'base64url').toString('utf8')):{};
  // Never capture, persist or print the authorization header/JWT itself.
  requests.push({path:target.pathname,method:options.method,request:json(type.fromJson(JSON.parse(options.body))),
    authorizationPresent:!!auth,recordGrant:payload.video?.roomRecord===true});
  if(current.io)throw new Error(current.io);
  if(current.status)return new Response(current.raw??JSON.stringify(current.error),
    {status:current.status,headers:{'content-type':current.contentType||'application/json'}});
  const info=protocol.EgressInfo.fromJson({egressId:'EG_TEST',roomName:'room-test',status:'EGRESS_COMPLETE',
    fileResults:[{location:'https://recordings.test.invalid/final.ogg',duration:'9007199254740993'}]});
  responseBinary=Buffer.from(method==='ListEgress'?new protocol.ListEgressResponse({items:[info]}).toBinary():info.toBinary()).toString('base64');
  return new Response(JSON.stringify(method==='ListEgress'?{items:[info.toJson()]}:info.toJson()),
    {status:200,headers:{'content-type':'application/json'}});
};
const context=vm.createContext({console:{log(){},warn(){},error(){}},Date:SourceDate,
  process:{env:{AWS_ACCESS_KEY:creds.access,AWS_SECRET_KEY:creds.secret,AWS_REGION:creds.region,AWS_S3_BUCKET:creds.bucket}},
  LIVEKIT_CREDS:{LIVEKIT_SERVER_URL:'http://127.0.0.1:1'},AWS_CREDS:{},
  ...Object.fromEntries(['AccessToken','EgressClient','EncodedFileOutput','EncodedFileType','S3Upload'].map(name=>[name,sdk[name]]))},
  {codeGeneration:{strings:false,wasm:false}});
const Wrapper=vm.runInContext(`(${source.slice(start,end)})`,context,{timeout:1000});
const specs=[
  {name:'audio',op:'start',room:'room-test',session:'session-test',video:false},
  {name:'video',op:'start',room:'room-test',session:'session-test',video:true},
  {name:'room-prefix',op:'start',room:'room-test',video:false},
  {name:'empty-prefix',op:'start',room:'room-test',session:'',video:false},
  {name:'space-prefix',op:'start',room:'room-test',session:' ',video:false},
  {name:'room-whitespace',op:'start',room:' room-test ',video:false},
  {name:'list',op:'list',room:'room-test'},
  {name:'list-room-whitespace',op:'list',room:' room-test '},
  {name:'list-null',op:'list',room:null},
  {name:'stop-success',op:'stop',id:'EG_TEST'},
  {name:'stop-empty',op:'stop',id:''},
  {name:'stop-null',op:'stop',id:null},
  {name:'stop-412',op:'stop',id:'EG_TEST',status:412,error:{code:'unavailable',msg:'synthetic-other'}},
  {name:'stop-code',op:'stop',id:'EG_TEST',status:500,error:{code:'failed_precondition',msg:'synthetic-other'}},
  {name:'stop-complete-message',op:'stop',id:'EG_TEST',status:500,error:{code:'unavailable',msg:'EGRESS_COMPLETE'}},
  {name:'stop-cannot-message',op:'stop',id:'EG_TEST',status:500,error:{code:'unavailable',msg:'cannot be stopped'}},
  {name:'stop-no-response-plain',op:'stop',id:'EG_TEST',status:503,raw:'no response from servers',contentType:'text/plain'},
  {name:'stop-code-charset',op:'stop',id:'EG_TEST',status:500,error:{code:'failed_precondition',msg:'synthetic-other'},contentType:'application/json; charset=utf-8'},
  {name:'stop-malformed-json',op:'stop',id:'EG_TEST',status:500,raw:'{EGRESS_COMPLETE'},
  {name:'stop-ordinary-error',op:'stop',id:'EG_TEST',status:500,error:{code:'unavailable',msg:'synthetic-other'}},
  {name:'stop-case-sensitive',op:'stop',id:'EG_TEST',status:500,error:{msg:'Cannot be stopped'}},
  {name:'stop-object-message',op:'stop',id:'EG_TEST',status:500,error:{msg:{hint:'EGRESS_COMPLETE'}}},
  {name:'stop-array-message',op:'stop',id:'EG_TEST',status:500,error:{msg:['EGRESS_COMPLETE']}},
  {name:'stop-nested-array-message',op:'stop',id:'EG_TEST',status:500,error:{msg:[null,['EGRESS_COMPLETE']]}},
  {name:'stop-bom-json',op:'stop',id:'EG_TEST',status:500,raw:'\uFEFF{"code":"failed_precondition"}'},
  {name:'stop-trailing-json',op:'stop',id:'EG_TEST',status:500,raw:'{"msg":"EGRESS_COMPLETE"} {}'},
  {name:'stop-null-json',op:'stop',id:'EG_TEST',status:500,raw:'null'},
  {name:'stop-root-array',op:'stop',id:'EG_TEST',status:500,error:['EGRESS_COMPLETE']},
  {name:'stop-null-message',op:'stop',id:'EG_TEST',status:500,error:{msg:null}},
  {name:'stop-numeric-message',op:'stop',id:'EG_TEST',status:500,error:{msg:412}},
  {name:'stop-uppercase-code',op:'stop',id:'EG_TEST',status:500,error:{code:'FAILED_PRECONDITION'}},
  {name:'stop-whitespace-id',op:'stop',id:' '},
  {name:'stop-network-graceful',op:'stop',id:'EG_TEST',io:'no response from servers'},
  {name:'stop-network-failure',op:'stop',id:'EG_TEST',io:'synthetic-transport-error'}
];
async function main(){
  const cases=[],originalDebug=console.debug;console.debug=()=>{};
  try{for(const spec of specs){
    current=spec;requests=[];responseBinary=undefined;const wrapper=new Wrapper(creds.apiKey,creds.apiSecret);let result,threw=false,sourceError;
    try{
      result=spec.op==='start'?await wrapper.startRecording(spec.room,{sessionId:spec.session,isVideo:spec.video}):
        spec.op==='list'?await wrapper.listActiveRecordings(spec.room):await wrapper.stopRecording(spec.id);
    }catch(failure){threw=true;sourceError={name:failure.name,message:failure.message};}
    if(spec.op==='start'&&(threw||requests.length!==1))throw new Error(`Start reference did not reach SDK HTTP boundary: ${spec.name}`);
    cases.push({...spec,threw,...(!threw?{result:json(result)}:{sourceError}),requests,...(responseBinary?{responseBinary}:{})});
  }}finally{console.debug=originalDebug;}
  const output={sourceCommit:ref,sourceSha256:crypto.createHash('sha256').update(source).digest('hex'),clock,creds,cases,
    versions:{sdk:'2.15.4',protocol:'1.46.6'},evidence:'Actual Docker/npm-locked Node wrapper and SDK request/response/error serializers with global fetch intercepted in memory; no provider, datastore, constants/bootstrap or actual credentials.'};
  fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/livekit-transport-node-735a12d.json'),JSON.stringify(output,null,2)+'\n');
  console.log(`Generated ${cases.length} actual SDK HTTP-wrapper cases; authorization tokens deliberately not recorded. No network/provider execution.`);
}
main().catch(error=>{console.error(`Reference failed: ${error.name}: ${error.message}`);process.exitCode=1;});
