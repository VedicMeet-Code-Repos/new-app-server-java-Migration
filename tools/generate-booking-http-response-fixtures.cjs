'use strict';
// Actual pinned handler expressions with an isolated Axios promise; no service boot or external I/O.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),crypto=require('node:crypto'),{execFileSync}=require('node:child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const source=execFileSync('git',['--no-optional-locks','-C',path.resolve(__dirname,'../../Repos/new-app-server'),'show',ref+':rest-apis/modules/user/session.js'],{encoding:'utf8'});
const a=source.indexOf('const { data: _firstMessageResponse } = await axios.post'),b=source.indexOf('// For instant call/chat',a);
const ready=source.indexOf('// Respond to the client immediately',b),sent=source.indexOf('res.json({',ready),sentEnd=source.indexOf('\n            });',sent);
const caught=source.indexOf('const _ERROR_CODE =',sentEnd),sw=source.indexOf('switch (_ERROR_CODE)',caught),def=source.indexOf('default:',sw),failEnd=source.indexOf('\n                    });',def);
if([a,b,ready,sent,sentEnd,caught,sw,def,failEnd].some(x=>x<0))throw Error('Review changed source expression boundaries');
const awaited=source.slice(a,b),success=source.slice(sent,sentEnd+'\n            });'.length),errorSetup=source.slice(caught,sw);
const errorResult=source.slice(def+'default:'.length,failEnd+'\n                    });'.length);
const offlineStart=source.indexOf("case 'CONSULTANT_NOT_AVAILABLE':",sw),offlineDetails=source.match(/throwError\('CONSULTANT_NOT_AVAILABLE', (\{[^\n]+\})\);/);
if(offlineStart<0||!offlineDetails)throw Error('Review unavailable-consultant source contract');
let offlineExpected;const unavailable=vm.runInNewContext('('+offlineDetails[1]+')',{}, {timeout:1000});
vm.runInNewContext('(()=>{'+errorSetup+source.slice(offlineStart+"case 'CONSULTANT_NOT_AVAILABLE':".length,def)+'})()',{
 error:{message:'CONSULTANT_NOT_AVAILABLE',details:unavailable},res:{json:value=>{offlineExpected=JSON.parse(JSON.stringify(value));return value;}}},{timeout:1000});
const code='(async()=>{try{'+awaited+success+'}catch(error){'+errorSetup+errorResult+'}})()';
const cases=[{name:'saved message',status:200,body:'{"success":true,"data":"000000000000000000000005"}'},{name:'false body',status:200,body:'{"success":false}'},{name:'no ack',status:200,body:'{}'},{name:'null',status:200,body:'null'},{name:'array',status:200,body:'[]'},{name:'malformed',status:200,body:'synthetic not JSON'},{name:'empty',status:200,body:''},{name:'no content',status:204,body:''},{name:'server error',status:503,body:'{"success":false}'},{name:'transport unknown',status:0,body:''}];
(async()=>{for(const c of cases){let release,started;const held=new Promise(r=>release=r),began=new Promise(r=>started=r),events=[];let response;
 const task=vm.runInNewContext(code,{axios:{post:async()=>{events.push('chat-request');started();await held;if(c.status===0||c.status>=300)throw Error('SYNTHETIC_DOWNSTREAM_DETAIL');let data=c.body;try{data=JSON.parse(c.body);}catch{}events.push('chat-return');return {data};}},https:{Agent:class{}},CHAT_NEW_SERVER_URL:'https://chat.example.invalid/api',_threadResponse:{data:'000000000000000000000003'},form:{firstName:'Synthetic'},entry:{_id:'000000000000000000000004',status:'waiting'},_isConsultantJustReadyToConnect:true,res:{json:value=>{response=JSON.parse(JSON.stringify(value));events.push('booking-response');return response;}}},{timeout:1500});
 await began;c.beforeRelease=[...events];c.respondedBeforeRelease=response!==undefined;release();await task;c.expected=response;c.afterRelease=events;
 }
 const target=path.resolve(__dirname,'../src/test/resources/booking-http-response-node-735a12d.json');fs.writeFileSync(target,JSON.stringify({sourceCommit:ref,evidence:'Verbatim Node await, success, generic catch and unavailable-consultant response expressions with a controlled synthetic Axios promise; no running Node/provider/native DB. Raw Node error detail is intentionally redacted in Java.',expressionSha256:crypto.createHash('sha256').update(code+offlineDetails[1]+source.slice(offlineStart,def)).digest('hex'),offlineExpected,cases},null,2)+'\n');console.log('Generated '+cases.length+' pinned Node response-boundary observations and unavailable-consultant contract.');
})().catch(error=>{console.error('Source fixture failure '+error.name+': '+error.message);process.exitCode=1;});
