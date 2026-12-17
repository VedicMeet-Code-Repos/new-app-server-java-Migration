'use strict';
// Cached source with an in-memory model seam/frozen clock. Never bootstrap Node or connect anywhere.
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),os=require('node:os'),{execFileSync}=require('node:child_process');
const repo=path.resolve(process.argv[2]||'../Repos/new-app-server'),ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const prefix=path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules'),moment=require(path.join(prefix,'moment-timezone')),{ObjectId}=require(path.join(prefix,'mongodb'));
const read=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',`${ref}:${file}`],{encoding:'utf8'});
const helper=read('utils/classes/consultant-online-time.js'),router=read('rest-apis/modules/consultant/availability.js');
const begin=router.indexOf("router.get('/online-time'"),finish=router.indexOf("router.put('/boost-status'",begin);if(begin<0||finish<0)throw Error('Route boundary missing');
const clone=v=>JSON.parse(JSON.stringify(v)),id=n=>new ObjectId(n.toString(16).padStart(24,'0')),actor=id(1),other=id(2),D=value=>new Date(value);
const baseTime='2026-11-16T12:00:00.000Z';
function eq(a,b){return String(a)===String(b);}function queryMatch(row,q){return Object.entries(q).every(([key,value])=>{
 if(key==='$or')return value.some(v=>queryMatch(row,v));const raw=row[key];if(value===null)return raw==null;if(value&&typeof value==='object'&&!(value instanceof Date)&&!(value instanceof ObjectId)){if('$lte'in value)return raw!=null&&raw<=value.$lte;if('$gte'in value)return raw!=null&&raw>=value.$gte;}return eq(raw,value);});}
async function run(name,{time=baseTime,status,rows=[],progress=[],query={}}={}){
 const fixed=D(time).getTime();class FrozenDate extends Date{constructor(...args){super(...(args.length?args:[fixed]));}static now(){return fixed;}}
 const oldNow=moment.now;moment.now=()=>fixed;let next=1000;const mutations=[],queries=[];let selectedOnline=[],selectedProgress=[];
 const online=rows.map((r,i)=>({_id:id(i+10),consultantId:actor,...r}));const sourceRows=clone(online),active=progress.map(r=>({consultant_id:String(actor),status:'progress',...r}));
 const chain=load=>{let sort={};return {sort(s){sort=s;return this;},select(){return this;},lean:async()=>load(sort),then(resolve,reject){return Promise.resolve(load(sort)).then(resolve,reject);}};};
 const models={consultant:{findById:()=>({lean:async()=>status===undefined?{_id:actor}:{_id:actor,sessionsStatus:status}})},online:{
  findOne:q=>chain(sort=>online.filter(r=>queryMatch(r,q)).sort((a,b)=>String(b._id).localeCompare(String(a._id)))[0]||null),
  find:q=>{queries.push({kind:'online',query:q});return chain(()=>selectedOnline=online.filter(r=>queryMatch(r,q)).sort((a,b)=>new Date(b.startTime)-new Date(a.startTime)));},
  create:async raw=>{const row={_id:id(next++),...raw};online.push(row);mutations.push({kind:'start',...raw});return row;},
  updateOne:async(q,u)=>{const row=online.find(r=>queryMatch(r,q));if(!row)throw Error('Missing synthetic row');Object.assign(row,u.$set);mutations.push({kind:'stop',type:row.type,set:u.$set});return {matchedCount:1};}
 },consultantOnlineDaily:{findOneAndUpdate:async(q,u,options)=>{mutations.push({kind:'daily',query:q,update:u,options});return {}; }},waitlist:{find:(q,projection)=>{queries.push({kind:'progress',query:q,projection});return {lean:async()=>selectedProgress=active.filter(r=>queryMatch(r,q))};}}};
 const context=vm.createContext({module:{exports:{}},Date:FrozenDate,console:{error(){}},require:key=>key==='moment-timezone'?moment:key==='mongodb'?{ObjectId}:key==='../models'?models:(()=>{throw Error('Unexpected helper import');})()},{codeGeneration:{strings:false,wasm:false}});
 try{vm.runInContext(helper,context,{timeout:1500});const service=context.module.exports;let handler;
  vm.runInNewContext(router.slice(begin,finish),{router:{get:(_path,fn)=>{handler=fn;}},consultantOnlineTime:service},{timeout:1000});let response;
  await handler({query,user:{_id:actor}},{json:value=>{response=value;return value;}});
  return clone({name,time,status:status===undefined?null:status,query,sessionsBefore:sourceRows,sessionsAfter:online,selectedOnline,selectedProgress,progress:active,mutations,queries,expected:response});
 }finally{moment.now=oldNow;}
}
const row=(type,start,end,extra={})=>({type,startTime:D(start),endTime:end==null?null:D(end),...extra});
async function main(){const cases=[];cases.push(await run('absent toggles, empty database'));cases.push(await run('all modes off',{status:{}}));
 for(let mask=0;mask<8;mask++)cases.push(await run('persisted toggle mask '+mask,{status:{isChatLive:!!(mask&1),isVoiceLive:!!(mask&2),isVideoLive:!!(mask&4)}}));
 const types=['CHAT','CALL','VIDEO','BOTH','ANY','APP','BUSY_CHAT','BUSY_CALL','BUSY_VIDEO'];
 const complete=types.map((t,i)=>row(t,'2026-11-16T08:00:00Z','2026-11-16T09:00:00Z',{lastFlushedAt:D('2026-11-16T08:00:00Z')}));
 cases.push(await run('all nine closed types',{rows:complete}));
 cases.push(await run('carry-in opens, full live elapsed not range clipped',{rows:types.slice(0,6).map(t=>row(t,'2026-11-15T15:00:00Z',null))}));
 cases.push(await run('close latest open and flush IST midnight',{status:{},rows:types.slice(0,5).map(t=>row(t,'2026-11-15T17:30:00Z',null,{lastFlushedAt:D('2026-11-15T18:00:00Z')}))}));
 cases.push(await run('reuse live and leave APP busy alone',{status:{isChatLive:true,isVoiceLive:true,isVideoLive:true},rows:types.map(t=>row(t,'2026-11-16T08:00:00Z',null))}));
 cases.push(await run('only latest duplicate open is closed',{status:{},rows:[row('CHAT','2026-11-16T07:00:00Z',null),row('CHAT','2026-11-16T08:00:00Z',null)]}));
 cases.push(await run('future flush clamps to now',{status:{},rows:[row('CHAT','2026-11-16T11:00:00Z',null,{lastFlushedAt:D('2026-11-17T08:00:00Z')})]}));
 for(const range of ['7d','30d','1m','bad','TODAY',''])cases.push(await run('range '+range,{query:{range},rows:complete}));
 for(const time of ['2024-03-31T17:00:00Z','2025-03-31T17:00:00Z','2026-01-01T00:00:00Z','2026-11-15T18:30:00Z'])cases.push(await run('calendar 1m '+time,{time,query:{range:'1m'}}));
 cases.push(await run('goal at 480 and separate BOTH',{rows:[row('ANY','2026-11-16T00:00:00Z','2026-11-16T08:00:00Z'),row('CHAT','2026-11-16T00:00:00Z','2026-11-16T08:00:00Z'),row('BOTH','2026-11-16T01:00:00Z','2026-11-16T03:00:00Z')]}));
 cases.push(await run('goal just below threshold',{rows:[row('ANY','2026-11-16T00:00:00Z','2026-11-16T07:59:59Z')]}));
 cases.push(await run('hour ties and linear mean',{query:{range:'7d'},rows:[row('ANY','2026-11-15T17:30:00Z','2026-11-15T17:31:00Z'),row('ANY','2026-11-15T19:30:00Z','2026-11-15T19:31:00Z')]}));
 cases.push(await run('round each interval independently',{rows:[row('ANY','2026-11-16T08:00:00Z','2026-11-16T08:00:00.301Z'),row('ANY','2026-11-16T09:00:00Z','2026-11-16T09:00:00.301Z')]}));
 cases.push(await run('known timeline first forty only',{rows:Array.from({length:44},(_,i)=>row(types[i%9],`2026-11-16T08:${String(i).padStart(2,'0')}:00Z`,`2026-11-16T08:${String(i).padStart(2,'0')}:30Z`))}));
 cases.push(await run('missing start and unknown type',{rows:[{type:'CHAT',startTime:null,endTime:null},row('UNKNOWN','2026-11-16T08:00:00Z',null)]}));
 cases.push(await run('busy modes, future start, other actor/status excluded',{progress:[...['chat','audio','call','voice','video','UNKNOWN'].map(mode=>({session_info:{mode},timeLap:{startTime:D('2026-11-16T11:45:00Z')}})),{session_info:{mode:'video'},timeLap:{startTime:D('2026-11-16T13:00:00Z')}},{session_info:{}},{consultant_id:String(other),session_info:{mode:'chat'}},{status:'completed',session_info:{mode:'chat'}}]}));
 cases.push(await run('multiple open rows source last assignment',{rows:[row('APP','2026-11-16T10:00:00Z',null),row('APP','2026-11-16T11:00:00Z',null)]}));
 cases.push(await run('truthy legacy toggles',{status:{isChatLive:'false',isVoiceLive:[],isVideoLive:0}}));
 cases.push(await run('range query arrays',{query:{range:['7d','today']}}));
 fs.writeFileSync('src/test/resources/online-time-node-735a12d.json',JSON.stringify({sourceCommit:ref,momentVersion:moment.version,timezoneVersion:moment.tz.version,evidence:'Actual cached helper + HTTP handler, frozen clock, in-memory models only; not Node HTTP/Mongo/mobile parity.',cases},null,2)+'\n');console.log('Generated '+cases.length+' online-time source cases.');
}
main().catch(error=>{console.error('Isolated online-time generation failed: '+error.name);process.exitCode=1;});
