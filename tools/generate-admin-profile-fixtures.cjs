'use strict';
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),os=require('node:os');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=file=>execFileSync('git',['-C',repository,'show',`${commit}:${file}`],{encoding:'utf8'});
const implementation=source('utils/classes/consultant-service.js');
const fixed='2026-11-12T10:20:30.000Z';
class FixedDate extends Date {constructor(...args){super(...(args.length?args:[fixed]));} static now(){return new Date(fixed).getTime();}}
const clean=value=>JSON.parse(JSON.stringify(value));
function extract(name){const start=implementation.indexOf(`  async ${name}(`),end=implementation.indexOf('\n  /**',start+1);if(start<0||end<start)throw new Error(`Method missing ${name}`);return implementation.slice(start,end).trim().replace(`async ${name}(`,`async function ${name}(`);}
const cases=[];
async function add(mode,input,withFile){
 const existing={_id:'000000000000000000000001',details:{phone:'9000000001',email:'old@example.com',phonePrefix:'44',state:'State'},price:{default:10,platformShare:60,privateCallOnLive:29},wallet:123,device:{fcmToken:['test-token'],uuid:['test-uuid'],lastDevice:'android'}};
 let captured,uploads=0;
 const context=vm.createContext({Date:FixedDate,console:{log(){}},MESSAGE:{},CONSULTANT_REFER_POINTS:50,
  ConsultantModel:{findOne:async query=>query.referId?{_id:'referrer'}:query._id===existing._id?clean(existing):null,
   create:async document=>{captured=clean(document);return{...captured,_id:'new-id'};},
   findOneAndUpdate:async(filter,update)=>{captured=clean(update.$set);return{...clean(existing),...captured};}},
  ReferModel:{findOne:async()=>null,create:async()=>{}},WalletModel:{create:async()=>{}},BoostModel:{create:async()=>{}},
  generateReferCode:()=> 'FAKE01',generateUserId:async()=> '26NOV7',sendNotificationAndCons:async()=>{},
  awsUpload:async()=>`Vedic_Meet/general/test-${++uploads}.png`});
 const method=vm.runInContext('('+extract(mode==='CREATE'?'consultantCreate':'updateConsultant')+')',context);
 const files=withFile?{profileImage:{name:'test.png',data:Buffer.from('synthetic')}}:undefined;
 await (mode==='CREATE'?method(clean(input),files):method(clean(input),clean(existing),files));
 cases.push({mode,input,existing,withFile,expected:captured});
}
(async()=>{
 for(const score of ['', '0','17px','-2','1.7','2147483648','bad'])for(const array of ['one',['one','two'],[]])
 for(const price of [0,'0',20,'20'])for(const platform of ['Yes','No'])for(const qualification of ['','Degree']){
  const input={email:'test@example.com',mobile:'9000000002',userName:'TestProfile',countryCode:'44',gender:'female',
   dateOfBirth:'1990-01-02',score,language:array,primarySkills:array,otherSkills:array,expertise:array,price,
   otherOnlinePlatformWork:platform,onlinePlatformWork:'Other',onlinePlatformName:'Platform',highestQualification:qualification,qualification:'Others'};
  await add('CREATE',input,false);
  await add('UPDATE',{...input,consultantId:'000000000000000000000001'},false);
 }
 await add('CREATE',{email:'test@example.com',userName:'TestProfile',dateOfBirth:'1990-01-02'},true);
 await add('UPDATE',{consultantId:'000000000000000000000001',userName:'TestProfile',dateOfBirth:'1990-01-02'},true);
 fs.writeFileSync('src/test/resources/admin-profile-node-735a12d.json',JSON.stringify({sourceCommit:commit,fixedNow:fixed,cases},null,2)+'\n');
 const reference=process.env.NODE_REFERENCE_MODULES||path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules');
 const Joi=require(path.join(reference,'joi'));
 if(Joi.version!=='17.13.3'||require(path.join(reference,'@sideway/address/package.json')).version!=='4.1.5')throw new Error('Reference Joi/address must match pinned production pnpm lock: 17.13.3 / 4.1.5');
 // Joi's RegExp instanceof checks require the same realm as the Joi module. These two
 // immutable modules only declare validation schemas; the application never imports.
 const load=file=>{const module={exports:{}};new Function('require','module',source(file))(name=>{if(name!=='joi')throw new Error('Unexpected validator dependency');return Joi;},module);return module.exports;};
 const admin=load('utils/validators/admin/consultant-validators.js'),mobile=load('utils/validators/mobile/consultant-validators.js');
 const schemas={CREATE:admin.createSchema(),UPDATE:mobile.updateSchema()};
 const validations=[];
 for(const [mode,schema] of Object.entries(schemas)){
  const baseline=mode==='CREATE'?{email:'test@example.com'}:{consultantId:'000000000000000000000001'};
  validations.push({mode,input:{},expected:schema.validate({}).error?.details[0].message||null});
  for(const key of Object.keys(schema.describe().keys))for(const value of [null,'',false,true,0,1.5,'0','2',[],['one'],[1],[''],[null],['one',1],{bad:1}]){
   const input={...baseline,[key]:value};validations.push({mode,input,expected:schema.validate(input).error?.details[0].message||null});
  }
  for(const email of ['test@example.com','TEST@EXAMPLE.COM','test@example.invalid','a+b@example.com','bad','a@b.com','a@b.c','a@localhost']){
   const input={...baseline,email};validations.push({mode,input,expected:schema.validate(input).error?.details[0].message||null});
  }
  for(const key of ['wallet','status','details','device','price.default']){
   const input={...baseline,[key]:1};validations.push({mode,input,expected:schema.validate(input).error?.details[0].message||null});
  }
  for(const input of [{name:1},{email:'bad',name:1},{...baseline,name:'a',wallet:1},{...baseline,price:1.5,name:'a'},
        {...baseline,language:[1],otherSkills:['']},{...baseline,userName:'',name:1}])validations.push({mode,input,expected:schema.validate(input).error?.details[0].message||null});
 }
 fs.writeFileSync('src/test/resources/admin-profile-validation-node.json',JSON.stringify({sourceCommit:commit,joiVersion:Joi.version,cases:validations},null,2)+'\n');
 const tlds=require(path.join(reference,'@sideway/address/lib/tlds'));
 fs.writeFileSync('src/main/resources/legacy-joi-tlds.txt',Array.from(tlds).sort().join('\n')+'\n');
 fs.writeFileSync('src/main/resources/admin-profile-joi-schema.json',JSON.stringify({CREATE:schemas.CREATE.describe(),UPDATE:schemas.UPDATE.describe()},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} Node admin mappings and ${validations.length} actual Joi ${Joi.version} validation cases\n`);
})().catch(error=>{process.stderr.write(error.stack+'\n');process.exitCode=1;});
