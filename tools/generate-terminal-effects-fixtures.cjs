'use strict';
// Pure source functions ONLY: no Node application, DB, redis, credentials or provider initialization.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const sourceCommit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const read=file=>execFileSync('git',['-C',repository,'show',`${sourceCommit}:${file}`],{encoding:'utf8'});
function templates(file){const sandbox=vm.createContext({module:{exports:{}}});vm.runInContext(read(file),sandbox,{timeout:1000});return sandbox.module.exports;}
const user=templates('utils/templates/userNotifcationTemplate.js'),cons=templates('utils/templates/consultantNotificationTemplates.js');
const templatesCases=[];
// Branch selection is declared test input, not claimed to execute the whole call dispatcher.
for(const name of ['Caller','अर्जुन','User'])for(const scenario of ['both-missed','consultant-missed','user-missed','consultant-cancel','user-cancel','both-id-cancel','repeated-user-miss']){
 const expected=[];
 if(scenario==='both-missed')expected.push(cons.ANY_CALL_MISSED({userName:'User'}),user.USER_MISSED_CALL_CONSULTANT({}));
 if(scenario==='consultant-missed')expected.push(cons.ANY_CALL_MISSED({userName:name}),user.USER_MISSED_CALL_CONSULTANT({}));
 if(scenario==='user-missed')expected.push(user.USER_MISSED_CALL({}));
 if(scenario==='consultant-cancel')expected.push(cons.CANCELLED_CALL({userName:null}));
 if(scenario==='user-cancel')expected.push(cons.USER_MISSED_CALL({userName:name}));
 templatesCases.push({name,scenario,expected});
}
const source=read('utils/classes/consultant-online-time.js'),start=source.indexOf('function toMinutes(ms)'),end=source.indexOf('\nfunction roundMinutes',start);
if(start<0||end<0)throw Error('Pinned duration-function boundaries changed');
const sandbox=vm.createContext({});vm.runInContext(source.slice(start,end)+';this.convert=toMinutes;',sandbox,{timeout:1000});
const roundingCases=[-100000,-1,0,1,299,300,301,599,600,1000,59000,59999,60000,60001,90000,123456,3600000,86399999,86400000]
 .map(milliseconds=>({milliseconds,expected:sandbox.convert(milliseconds)}));
const output={sourceCommit,scope:'Actual pure notification template functions and toMinutes; declared terminal branch inputs. No whole-helper, Mongo/Redis, network or financial execution.',templatesCases,roundingCases};
fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/terminal-effects-node-735a12d.json'),JSON.stringify(output,null,2)+'\n');
process.stdout.write(`Generated ${templatesCases.length} template plans and ${roundingCases.length} source rounding cases\n`);
