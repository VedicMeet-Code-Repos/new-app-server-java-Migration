'use strict';
// Execute only production's pure roundMoney. Exceptional doubles use textual tags, not JSON null.
const {execFileSync}=require('node:child_process'),path=require('node:path'),fs=require('node:fs'),vm=require('node:vm');
const sourceCommit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${sourceCommit}:utils/classes/call.js`],{encoding:'utf8'});
const match=source.match(/static roundMoney\(value\)\s*\{[\s\S]*?\n    \}/);if(!match)throw Error('Pinned roundMoney missing');
const sandbox=vm.createContext({});vm.runInContext('this.round='+match[0].replace(/^static roundMoney/,'function')+';',sandbox,{timeout:1000});
const tag=n=>Object.is(n,-0)?'-0':String(n);
const values=[NaN,0,-0,Infinity,-Infinity,-0.005,-0.0049,-0.000001,0.000001,0.0049,0.005,1.005,2.675,-2.675,9999.995,
 1e15,1e16,1e18,-1e18,1e100,-1e100,1e307,1e308,-1e308];
const cases=values.map(value=>({input:tag(value),expected:tag(sandbox.round(value))}));
fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/money-rounding-node-735a12d.json'),JSON.stringify({sourceCommit,scope:'Actual pure roundMoney including exceptional doubles; no DB/provider/server execution.',cases},null,2)+'\n');
process.stdout.write(`Generated ${cases.length} actual Node money-rounding cases\n`);
