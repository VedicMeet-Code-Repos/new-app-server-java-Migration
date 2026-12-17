'use strict';
// Execute the pinned Node handler with synthetic reads. STOP at computeCallSettlement: this
// oracle proves its gates + chosen duration, NOT provider delivery, DB writes or transactionality.
const {execFileSync} = require('node:child_process');
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const commit = '735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const repository = path.resolve(process.argv[2] || '../Repos/new-app-server');
const source = execFileSync('git', ['-C', repository, 'show', `${commit}:utils/classes/call.js`], {encoding:'utf8'});
const start = source.indexOf('    static async handleCallTimeout(');
const end = source.indexOf('\n    static async extendCallDuration(', start);
if (start < 0 || end < 0) throw new Error('Pinned completion handler boundaries changed');
const method = source.slice(start, end).trim().replace(/^static async handleCallTimeout/, 'async function handleCallTimeout');
const now = Date.parse('2026-11-12T10:00:00Z');
class FixedDate extends Date {
  constructor(...args) { super(...(args.length ? args : [now])); }
  static now() { return now; }
}

(async () => {
  const cases = [];
  for (const redisStatus of ['accepted', 'initiated', 'missing'])
  for (const status of ['progress', 'initiated', 'missed', 'canceled', 'completed', 'missing'])
  for (const forced of [0, 1, 61.25, 14400])
  for (const elapsedMillis of [null, -5000, 999, 1001, 61999]) {
    let selectedDuration = null, unexpectedFailure = null;
    const stop = new Error('oracle-stop-before-financial-effects');
    const waitlist = status === 'missing' ? null : {status,
      timeLap: elapsedMillis === null ? {} : {startTime:new FixedDate(now - elapsedMillis)}};
    const context = vm.createContext({Date:FixedDate,
      input:{roomId:'R', userId:'U', consultantId:'C', callEndedBy:'system', forcedDurationSeconds:forced},
      ObjectId:class {constructor(value){this.value=value;}},
      redis:{hgetall:async()=>redisStatus === 'missing' ? {} : {status:redisStatus}},
      models:{waitlist:{findOne:async()=>waitlist}, consultant:{findOne:async()=>({})}, user:{findOne:async()=>({})}},
      traceCallFn:(_name, operation)=>operation(), traceCallFlow:()=>{}, addLogToServer:()=>{},
      logSentryError:error=>{if(error!==stop)unexpectedFailure=error;},
      CallManager:{logCallCompletionEvent:()=>{}, computeCallSettlement:async input=>{
        selectedDuration=input.callDurationInSeconds; throw stop;
      }}
    });
    await vm.runInContext(`${method}; handleCallTimeout(input)`, context);
    if (unexpectedFailure) throw unexpectedFailure;
    cases.push({name:`${redisStatus}/${status}/forced=${forced}/elapsed=${elapsedMillis}`,
      redisStatus,status,forced,elapsedMillis,expectedDuration:selectedDuration});
  }
  const target = path.resolve(__dirname, '../src/test/resources/exotel-completion-node-735a12d.json');
  fs.writeFileSync(target, JSON.stringify({sourceCommit:commit, now,
    oracle:'Extracted handleCallTimeout; synthetic reads; stop at computeCallSettlement', cases}, null, 2)+'\n');
  process.stdout.write(`Generated ${cases.length} actual Node completion gate/duration cases\n`);
})().catch(error=>{console.error(error.message);process.exitCode=1;});
