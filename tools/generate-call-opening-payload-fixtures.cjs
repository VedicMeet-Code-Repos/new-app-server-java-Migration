'use strict';
// Extract ONLY two source object literals. Never boot Node or load configuration/providers.
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const cp = require('child_process');
const crypto = require('crypto');
const repo = path.resolve(__dirname, '../../Repos/new-app-server');
const commit = cp.execFileSync('git', ['-C', repo, 'rev-parse', 'origin/production'], {encoding:'utf8'}).trim();
if (commit !== '735a12d3fe1001453d4e97cc58448fa77a7cd2f1') throw new Error('Production snapshot changed: re-review before regeneration');
const source = cp.execFileSync('git', ['-C', repo, 'show', commit + ':utils/classes/call.js'], {encoding:'utf8',maxBuffer:4000000});
const begin = source.indexOf('static async initiateCall(');
const stop = source.indexOf('// First, delete any existing key', begin);
if (begin < 0 || stop < begin) throw new Error('Source boundary not found');
const selected = source.slice(begin,stop);
function literal(name) {
  const match = selected.match(new RegExp('const ' + name + ' = (\\{[\\s\\S]*?\\n\\s*\\})\\s*;?'));
  if (!match) throw new Error('Missing source payload: ' + name);
  return match[1];
}
const userExpr = literal('_callUserData'), consExpr = literal('_callConsultantData');
const profiles = [
  {label:'minimal',user:{},consultant:{}},
  {label:'named',user:{name:'Test User',profileImage:'user.png',userId:'U-TEST'},consultant:{accountName:'Test Consultant',profileImage:'cons.png'}},
  {label:'explicit-null-id',user:{name:'Test User',userId:null},consultant:{accountName:'Test Consultant'}},
  {label:'empty-names-images',user:{name:'',profileImage:'',userId:'U-TEST'},consultant:{accountName:'',profileImage:''}},
  {label:'null-names-images',user:{name:null,profileImage:null},consultant:{accountName:null,profileImage:null}}
];
const cases=[];
for (const callBy of ['user','cons','system']) for (const [mode,pstn] of [['chat',false],['audio',false],['video',false],['audio',true],['session',false]]) for (const profile of profiles) {
  const context = {roomId:'6a'+'0'.repeat(21)+'1',callBy,_callMode:pstn?'chat':mode,
    _user:JSON.parse(JSON.stringify(profile.user)),_consultant:JSON.parse(JSON.stringify(profile.consultant)),Date:{now:()=>1700000000000}};
  const user=vm.runInNewContext('('+userExpr+')',context,{timeout:1000});
  const consultant=vm.runInNewContext('('+consExpr+')',context,{timeout:1000});
  cases.push({label:[callBy,mode,pstn?'exotel':'app',profile.label].join('/'),callBy,mode,pstn,user:profile.user,consultant:profile.consultant,
    expectedUser:JSON.parse(JSON.stringify(user)),expectedConsultant:JSON.parse(JSON.stringify(consultant))});
}
const output={sourceCommit:commit,source:'utils/classes/call.js:initiateCall payload literals',sentAt:1700000000000,
  expressionSha256:crypto.createHash('sha256').update(userExpr+'\n'+consExpr).digest('hex'),cases};
const target=path.resolve(__dirname,'../src/test/resources/call-opening-payloads.json');
fs.writeFileSync(target,JSON.stringify(output,null,2)+'\n');
process.stdout.write(JSON.stringify({sourceCommit:commit,cases:cases.length,target})+'\n');
