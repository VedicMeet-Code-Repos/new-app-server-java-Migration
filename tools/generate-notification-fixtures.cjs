'use strict';
// Disconnected Mongoose casting + selected pinned methods ONLY. Never boot Node or load creds.
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm');
const {execFileSync}=require('node:child_process'),{createRequire}=require('node:module'),crypto=require('node:crypto');
const runtime=process.env.VEDICMEET_NODE_ORACLE_RUNTIME||path.join(os.homedir(),'vedicmeet-build/node-oracles');
const mongoose=createRequire(path.join(runtime,'package.json'))('mongoose');
if(mongoose.version!=='8.9.3')throw Error('Use the pinned disconnected mongoose@8.9.3 runtime');
mongoose.set('autoCreate',false);mongoose.set('autoIndex',false);mongoose.set('bufferCommands',false);
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(process.argv[2]||'../Repos/new-app-server');
const read=file=>execFileSync('git',['-C',repo,'show',`${commit}:${file}`],{encoding:'utf8'});
const source=read('utils/classes/notification.js'),modelSource=read('utils/models/notification.js');
function loadModel(text){const module={exports:{}};vm.runInNewContext(text,{module,require:name=>{
 if(name!=='mongoose')throw Error('Forbidden model dependency');return mongoose;
}},{timeout:1000});return module.exports;}
const Notification=loadModel(modelSource);
const Scheduled=loadModel(read('utils/models/sheduled-notification-model.js'));
const userSource=read('utils/models/user.js');
// Stop before example account data, which must never be executed or copied into fixtures.
const userExportEnd=userSource.indexOf(';',userSource.indexOf('module.exports'))+1;
const User=loadModel(userSource.slice(0,userExportEnd));
const uid=new mongoose.Types.ObjectId('507f1f77bcf86cd799439011'),nid=new mongoose.Types.ObjectId('607f1f77bcf86cd799439012');
const defaultNow='2026-11-13T12:00:00.000Z';let now=defaultNow;process.env.TZ='UTC';
// Return NATIVE Date objects: a subclass changes Mongoose's type/error rendering.
class FixedDate extends Date{constructor(...args){return new Date(...(args.length?args:[now]));}static now(){return Date.parse(now);}}
function encode(value){if(value instanceof mongoose.Types.ObjectId)return {$oid:value.toHexString()};
 if(value instanceof Date)return Number.isNaN(+value)?{$invalidDate:true}:{$date:value.toISOString()};
 if(Array.isArray(value))return value.map(encode);if(value&&typeof value==='object')return Object.fromEntries(Object.entries(value).map(([k,v])=>[k,encode(v)]));return value;}
function method(name,next){const start=source.indexOf(`  async ${name}(`),end=next?source.indexOf(`  async ${next}(`,start):source.lastIndexOf('\n}');
 if(start<0||end<=start)throw Error('Pinned method boundary changed');return source.slice(start,end);}
const methods=method('markAllAsRead','count')+method('listUser','countUser')+method('countUser','markRead')+
 method('markRead','scheduledNotification')+method('addScheduledNotification','cancelScheduledNotification')+
 method('cancelScheduledNotification','sendNotification')+method('sendNotification');
async function capture(operation,user,input={}){const effects=[];
 const cast=(op,query)=>{const q=Notification[op](query);q.cast(Notification);return q.getFilter();};
 const notification={countDocuments:async q=>{effects.push({kind:'count',query:encode(cast('countDocuments',q))});return 3;},
  aggregate:async pipeline=>{effects.push({kind:'list',pipeline:encode(pipeline)});return [{list:[],count:[{total:3}]}];},
  findOne:async q=>{effects.push({kind:'findOne',query:encode(cast('findOne',q))});return {_id:nid,readByReceiver:[]};},
  findOneAndUpdate:async(q,u)=>{effects.push({kind:'updateOne',query:encode(cast('findOne',q)),update:encode(u)});},
  updateMany:async(q,u)=>{effects.push({kind:'updateMany',query:encode(cast('find',q)),update:encode(u)});return {acknowledged:true,matchedCount:2,modifiedCount:2};}};
 const ctx=vm.createContext({notification,scheduledNotification:{create:async payload=>{
  const saved=new Scheduled(payload);saved._id=nid;const invalid=saved.validateSync();if(invalid)throw invalid;
  effects.push({kind:'insert',payload});return saved;}},
  ObjectId:mongoose.Types.ObjectId,Date:FixedDate,console:{log(){}},MICRO_SERVICE_URL:'https://notification.test.invalid',
  https:{Agent:class{}},axios:{post:async(url,body)=>{effects.push({kind:'POST',url,body:encode(body)});return {data:{success:true,result:{queued:true}}};},
   delete:async(url,options)=>{effects.push({kind:'DELETE',url,body:encode(options.data)});return {data:{success:false,message:'not found'}};}}});
 vm.runInContext(`class PinnedNotification{${methods}};this.service=new PinnedNotification;`,ctx,{timeout:1000});
 try{const result=await (operation==='listUser'?ctx.service.listUser(input,user):operation==='markRead'?ctx.service.markRead(input,user):
  ['sendNotification','addScheduledNotification','cancelScheduledNotification'].includes(operation)?ctx.service[operation](input):ctx.service[operation](user));
  return {effects,result:encode(result)};
 }catch(error){return {effects,error:{name:error.name,path:error.path||null,message:error.message}};}}
(async()=>{const cases=[];
 for(const storage of ['createdAt','created_at'])for(const hydration of ['cold','cached']){
  const raw={_id:uid,[storage]:new Date('2026-10-01T09:12:30.000Z'),status:true,isDeleted:false};
  let user=User.hydrate(raw);if(hydration==='cached')user=User.hydrate(JSON.parse(JSON.stringify(user.toObject())));
  if(user.id!==uid.toHexString())throw Error('Unexpected missing Mongoose id virtual');
  for(const operation of ['countUser','listUser','markRead','markAllAsRead'])cases.push({name:`${operation}-${storage}-${hydration}`,operation,
   actor:encode(user.toObject()),virtualId:user.id,input:{notificationId:nid.toHexString()},expected:await capture(operation,user,{notificationId:nid.toHexString()})});
 }
 for(const operation of ['countUser','listUser']){const user=User.hydrate({_id:uid});cases.push({name:`${operation}-missing-date`,operation,actor:encode(user.toObject()),expected:await capture(operation,user)});}
 for(const operation of ['sendNotification','addScheduledNotification','cancelScheduledNotification']){
  const input={title:'  News  ',message:'  Body  ',userType:'all',activeUserType:'active',scheduledAt:'2026-11-14T09:00:00Z',notificationId:nid.toHexString()};
  cases.push({name:operation,operation,input,expected:await capture(operation,null,input)});
 }
 for(const input of [{message:'Body'}, {userType:'bad'}, {userType:'all',activeUserType:'bad'},
  {userType:'all',notificationType:'bad'}, {userType:'all',title:null,message:null}]) {
  cases.push({name:'sendNotification-raw-model-'+cases.length,operation:'sendNotification',input,
   expected:await capture('sendNotification',null,input)});
 }
 for(const time of ['2026-03-07T07:30:00Z','2026-03-09T06:30:00Z','2026-10-31T05:30:00Z','2026-11-02T06:30:00Z']) {
  now=time;process.env.TZ='America/New_York';const user=User.hydrate({_id:uid});
  cases.push({name:`listUser-calendar-day-${time}`,operation:'listUser',actor:encode(user.toObject()),now,timeZone:'America/New_York',
   expected:await capture('listUser',user)});
 }
 const output=path.join(__dirname,'../src/test/resources/notification-node-735a12d.json');
 fs.writeFileSync(output,JSON.stringify({sourceCommit:commit,mongoose:mongoose.version,now:defaultNow,sourceSha256:crypto.createHash('sha256').update(source).digest('hex'),
  scope:'Pinned methods, actual pinned schema and disconnected Mongoose casting/hydration. Fake persistence and HTTP. No running Node, Mongo or provider test.',cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} notification source cases without opening connections\n`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
