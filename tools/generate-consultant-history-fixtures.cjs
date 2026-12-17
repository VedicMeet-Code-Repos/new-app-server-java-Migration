'use strict';
// Actual pinned method/helper/Joi/model/route transforms with synthetic seams. No legacy bootstrap.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),os=require('node:os'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server'),prefix=path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules');
const mongoose=new(require(path.join(prefix,'mongoose')).Mongoose)(),Joi=require(path.join(prefix,'joi'));
if(mongoose.version!=='8.9.3')throw Error('Expected Mongoose8.9.3');
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:${file}`],{encoding:'utf8'});
const media='https://media.example.invalid/',id=n=>new mongoose.Types.ObjectId(n.toString(16).padStart(24,'0')),when=new Date('2026-11-16T12:00:00.000Z');
const model=vm.createContext({module:{exports:{}},require:key=>{if(key!=='mongoose')throw Error('Unexpected model import');return mongoose;}},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(read('utils/models/request-model.js'),model,{timeout:1000});const Request=model.module.exports;
const helper=vm.createContext({module:{exports:{}},require:key=>key==='../models'?{bank:{},request:Request}:key==='../_constant'?{AWS_CREDS:{MEDIA_URL:media}}:(()=>{throw Error('Unexpected helper import');})()},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(read('utils/classes/bank-edit-access.js'),helper,{timeout:1000});const helpers=helper.module.exports;
const source=read('utils/classes/consultant-service.js');function method(name){const start=source.indexOf(`  async ${name}(`),end=source.indexOf('\n  }\n',start);if(start<0||end<0)throw Error('Method missing');return source.slice(start,end+5);}
const route=read('rest-apis/modules/consultant/consultant.js'),match=/router\.get\(\s*'\/order\/follow_ups',/.exec(route);if(!match)throw Error('Route missing');const end=route.indexOf('\nrouter.get(',match.index+match[0].length);if(end<0)throw Error('Route end missing');const block=route.slice(match.index,end);
const validatorSource=read('utils/validators/mobile/consultant-validators.js'),schema=/listSchema = \(\) => \{\s*return ([\s\S]*?);\s*\}/.exec(validatorSource);if(!schema)throw Error('Schema missing');
const listSchema=vm.runInNewContext(schema[1],{Joi},{timeout:1000});
function clone(v){return JSON.parse(JSON.stringify(v,(k,x)=>x&&Object.prototype.toString.call(x)==='[object RegExp]'?{$regex:x.source,$options:x.flags}:x));}
async function history(bank,raw,input={}){
 let query,sort,skip,limit;const data=Request.hydrate(raw);
 const chain={sort:q=>{sort=q;return chain;},skip:v=>{skip=v;return chain;},limit:v=>{limit=v;return chain;},then:resolve=>Promise.resolve([data]).then(resolve)};
 const context=vm.createContext({RequestModel:{find:q=>{query=q;return chain;},countDocuments:async()=>1},...helpers},{codeGeneration:{strings:false,wasm:false}});
 vm.runInContext(`var service=new class {${method(bank?'bankRequestHistory':'panRequestHistory')}};`,context,{timeout:1000});
 const result=await context.service[bank?'bankRequestHistory':'panRequestHistory'](input,{_id:id(1)});return {bank,raw:clone(raw),input,expected:clone(result),query:clone(query),sort:clone(sort),skip,limit};
}
async function follow(input,call,role='user'){
 let handler,query,sort,skip,limit;const populates=[],searches=[];
 const chain={sort:q=>{sort=q;return chain;},skip:v=>{skip=v;return chain;},limit:v=>{limit=v;return chain;},populate:(...args)=>{populates.push(args);return chain;},lean:async()=>[call]};
 const models={consultantDailyCalls:{countDocuments:async q=>{query=q;return 1;},find:()=>chain},consultant:{find:(q,p)=>{searches.push({kind:'consultant',query:q,projection:p});return {lean:async()=>[{_id:id(8)}]};}},user:{find:(q,p)=>{searches.push({kind:'user',query:q,projection:p});return {lean:async()=>[{_id:id(9)}]};}},waitlist:{modelName:'Waitlist'}};
 const ctx=vm.createContext({router:{get:(p,...args)=>{handler=args[args.length-1];}},authorization(){},models,mongoose,Roles:{consultant:'consultant'},AWS_CREDS:{MEDIA_URL:media}},{codeGeneration:{strings:false,wasm:false}});
 const actor=role==='consultant'?(call.consultantId?._id||id(1)):(call.userId?._id||id(1));
 vm.runInContext(block,ctx,{timeout:1000});let result;await handler({query:input,role,user:{_id:actor}},{json:v=>{result=v;return v;}});
 const raw={...call};for(const [field,alias]of [['consultantId','_historyConsultant'],['userId','_historyUser'],['waitlistId','_historyWaitlist']]){const v=call[field];raw[alias]=v?[v]:[];if(field in call)raw[field]=v?v._id:((field==='userId'&&role==='user')||(field==='consultantId'&&role==='consultant')?actor:id(99));}
 return {input,role,raw:clone(raw),expected:clone(result),query:clone(query),sort:clone(sort),skip,limit,populates:clone(populates),searches:clone(searches)};
}
async function main(){
 const histories=[];let seq=20;
 const payloads=[{}, {currentData:null,newData:JSON.stringify({accountNumber:'TEST-ACCOUNT',attachment:{uri:' /bank/test.jpg '}})},
 {currentData:'{}',newData:'{"attachment":"https://cdn.example.invalid/https://files.example.invalid/a.jpg"}',approveStatus:'2'},
 {currentData:'{bad',newData:'{"panNumber":"TEST-PAN","panImage":{"path":"/private/var/tmp/test.jpg"},"pancardImage":"pan/test.jpg"}',approveStatus:3},
 {currentData:'false',newData:'null',approveStatus:0}, {currentData:'[]',newData:'"text"',approveStatus:null},
 {currentData:{mustNotAppear:'not-a-string'},newData:42,review:{private:'not-a-string'},approveStatus:'bad'},
 {currentData:'0',newData:'{"attachment":"[object Object]","attachmentUrl":"file/test.jpg"}',approveStatus:true}];
 for(const bank of [true,false])for(let i=0;i<payloads.length;i++)histories.push(await history(bank,{_id:id(seq++),consultantId:id(1),requestType:i%3===0?(bank?'BANK_EDIT':'PAN_EDIT'):(bank?'BANK':'PANCARD'),createdAt:when,updatedAt:when,...payloads[i]},i%2?{page:'2tail',limit:'3'}:{}));
 const base={_id:id(70),consultantId:{_id:id(2),userName:'Test Consultant',image:'cons/test.jpg',sessionsStatus:{isVoiceLive:true}},userId:{_id:id(3),name:'Test Customer',details:{phone:'7000000001'},isDeleted:false},waitlistId:{_id:id(4),orderId:'TEST-ORDER',request_form:{firstName:'Test'},session_info:{mode:'call',price:0}},createdAt:when,updatedAt:when,dayKey:'2026-11-16',callSid:'TEST-CALL',status:'completed'};
 const followUps=[];
 for(const duration of [0,-1,29,30,59,60,89.5,90,90.5,3599])followUps.push(await follow({}, {...base,duration,recordingUrl:duration>60?'https://recording.example.invalid/test.wav':null}));
 followUps.push(await follow({page:'2tail',limit:'3',search:' Test.* ',listFor:'user'},{...base,duration:120,userId:null,waitlistId:null},'consultant'));
 followUps.push(await follow({search:'Consultant'},{...base,duration:'61',consultantId:null,userId:{_id:id(3),name:' Single',details:{}},waitlistId:{_id:id(4),request_form:{},session_info:{}}}));
 const absent={...base,duration:1};delete absent.waitlistId;delete absent.callSid;delete absent.updatedAt;followUps.push(await follow({page:'0x2',limit:'0'},absent));
 const validation=[];for(const input of [{},{page:'',limit:'1'},{page:null},{page:1},{limit:[]},{limit:' '},{page:'2abc',limit:'0'},{other:'x'},{page:['1','2']}]){const r=listSchema.validate(input);validation.push({input,expected:r.error?r.error.details[0].message:null});}
 const policyDifference=await follow({listFor:'cons'},{...base,duration:1},'user');
 fs.writeFileSync('src/test/resources/consultant-history-node-735a12d.json',JSON.stringify({sourceCommit:ref,mongoose:mongoose.version,joi:Joi.version,media,evidence:'Actual isolated cached methods/helper/Joi/Mongoose hydrate and follow-up route over already-populated synthetic rows; no Mongo population/server/provider execution.',requestCollection:Request.collection.name,histories,followUps,validation,policyDifference},null,2)+'\n');
 console.log(`Generated ${histories.length} request, ${followUps.length} follow-up and ${validation.length} validation cases plus explicit role-policy difference.`);
}
main().catch(e=>{console.error('Offline consultant-history fixture generation failed: '+e.name);process.exitCode=1;});
