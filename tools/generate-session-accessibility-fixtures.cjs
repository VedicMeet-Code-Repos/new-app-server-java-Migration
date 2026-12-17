'use strict';
// Evaluate only the audited PURE helper from an immutable commit, never app/config startup.
const {execFileSync}=require('node:child_process'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:utils/functions/session-accessibilities.js`],{encoding:'utf8'});
if(/\brequire\s*\(|\bfetch\s*\(/.test(source))throw new Error('Pure helper unexpectedly gained external dependencies');
const context=vm.createContext({module:{exports:{}}},{codeGeneration:{strings:false,wasm:false}});
vm.runInContext(source,context,{timeout:1000});const resolve=context.module.exports.resolveSessionAccessibilities;
const coupons=[null,{_id:'67d195c835f0c73d7a488f7d'},{_id:'680218a0e65f3c49bcc45cc2'},
 {couponId:'67d195c835f0c73d7a488f7d'},
 {pricingType:'FIXED',applicableModes:['CHAT']},{type:'FIXED',variantMode:'CHAT',applicableModes:[]},
 {pricingType:'FIXED',applicableModes:['CHAT','CALL']},{pricingType:'FIXED',applicableModes:['VIDEO']},
 {pricingType:'FIXED',bookMode:'CALL',applicableModes:['VIDEO']},{pricingType:'FIXED',applicableModes:[]},
 {pricingType:'FIXED',variantMode:'CHAT',applicableModes:['CALL']},{pricingType:'PER_MINUTE',applicableModes:['CHAT']},
 {pricingType:'',type:'FIXED',applicableModes:['CHAT']},{pricingType:'FIXED',applicableModes:'CHAT'},
 {pricingType:'PERCENT',applicableModes:['CALL']},{pricingType:'FIXED',_id:'67d195c835f0c73d7a488f7d',applicableModes:['CHAT']}];
const cases=[];
for(const mode of [null,'','chat','audio','call','video','CHAT','CALL','unknown',['audio']])
 for(const used_for of [null,'private_call','session','live_event'])for(const coupon of coupons){
  const entry={session_info:{mode},used_for,coupon};cases.push({entry,expected:resolve(entry)});
 }
cases.push({entry:null,expected:resolve(null)},{entry:{},expected:resolve({})});
fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/session-accessibilities-node-735a12d.json'),JSON.stringify({sourceCommit:commit,cases},null,2)+'\n');
process.stdout.write(`Generated ${cases.length} actual Node accessibility results\n`);
