'use strict';
// Evaluate only production's pure webhook classifier; never import/start the legacy app.
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'), path=require('node:path'), vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository=path.resolve(process.argv[2]||'../Repos/new-app-server');
const source=execFileSync('git',['-C',repository,'show',`${commit}:rest-apis/modules/webhook.js`],{encoding:'utf8'});
const start=source.indexOf('function normalizeStatus('),end=source.indexOf('\nfunction getExotelPayloadLog(');
if(start<0||end<start)throw new Error('Pinned webhook helper boundaries changed');
const context=vm.createContext({});
vm.runInContext(source.slice(start,end),context);
const fixtures=[];
for(const event of ['','answered','terminal'])for(const consultant of ['','in-progress','completed','busy','no-answer','cancelled'])
for(const user of ['','in-progress','completed','busy','no-answer','cancelled'])for(const status of ['','ringing'])for(const duration of [0,5]){
  const payload={EventType:event,Status:status,ConversationDuration:duration,'Legs[0][Status]':consultant,'Legs[1][Status]':user};
  context.payload=payload;context.consultant={status:consultant};context.user={status:user};
  fixtures.push({payload,expected:vm.runInContext('getExotelCallStatus(payload,consultant,user)',context)});
}
const target=path.resolve('src/test/resources/exotel-node-735a12d.json');
fs.writeFileSync(target,JSON.stringify({sourceCommit:commit,cases:fixtures},null,2)+'\n');
process.stdout.write(`Generated ${fixtures.length} Node Exotel classifier cases\n`);
