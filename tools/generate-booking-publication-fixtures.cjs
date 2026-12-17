'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm'),crypto=require('crypto'),{execFileSync}=require('child_process');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const s=execFileSync('git',['--no-optional-locks','-C',path.resolve(__dirname,'../../Repos/new-app-server'),'show',ref+':rest-apis/modules/user/session.js'],{encoding:'utf8'});
const start=s.indexOf('// Respond to the client immediately'),json=s.indexOf('res.json({',start),end=s.indexOf('\n            });',json),iife=s.indexOf('(async () => {',end),body=s.indexOf('bookResult =',iife);
if([start,json,end,iife,body].some(x=>x<0)||!(json<end&&end<iife&&iife<body))throw Error('Pinned response/IIFE boundary changed');
const expression=s.slice(json,end+'\n            });'.length),opening=s.slice(iife,body);
const program=expression+'\n'+opening+'events.push("continuation");})();';const cases=[];
for(const fault of ['none','serialize','flush']){const events=[];let continued=false;
 try{vm.runInNewContext(program,{entry:{_id:'000000000000000000000004',status:'waiting'},_isConsultantJustReadyToConnect:true,events,res:{json:value=>{events.push('serialize');if(fault==='serialize')throw Error('synthetic serialization');JSON.stringify(value);events.push('flush');if(fault==='flush')throw Error('synthetic write');return value;}}},{timeout:1500});continued=true;}catch{}
 cases.push({fault,events,continued});
}
fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/booking-publication-node-735a12d.json'),JSON.stringify({sourceCommit:ref,evidence:'Actual res.json success statement and detached IIFE opening, with synthetic response writer and a continuation marker replacing the IIFE body. Not the actual lifecycle, Node server or network.',expressionSha256:crypto.createHash('sha256').update(program).digest('hex'),cases},null,2)+'\n');console.log('Generated '+cases.length+' isolated response/IIFE ordering observations.');
