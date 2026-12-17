'use strict';

/**
 * Record golden responses from the CURRENT Node service (the source of truth).
 * Run this against the TEST server before migrating an endpoint.
 *
 *   NODE_BASE_URL=https://<test-node-host> USER_JWT=<test-token> node record.js
 *
 * Saves golden/<case name>.json for each fixture case.
 */

const fs = require('fs');
const { loadFixtures, send, goldenPath, ensureGoldenDir } = require('./lib');

async function main() {
  const nodeBase = process.env.NODE_BASE_URL;
  if (!nodeBase) {
    console.error('Set NODE_BASE_URL to the (TEST) Node service base url.');
    process.exit(2);
  }
  ensureGoldenDir();
  const runWrites = process.env.RUN_WRITES === '1';
  const cases = loadFixtures();
  for (const c of cases) {
    // Write-gating: never fire a {"write": true} case at Node during recording
    // unless RUN_WRITES=1 — these create/refund/notify and some send real SMS/FCM.
    if (c.write && !runWrites) {
      console.log(`write-skip ${c.name} (set RUN_WRITES=1 to record on TEST)`);
      continue;
    }
    try {
      const { status, body } = await send(nodeBase, c, c.nodePath);
      fs.writeFileSync(goldenPath(c.name), JSON.stringify({ status, body }, null, 2));
      console.log(`recorded  ${c.name}  (HTTP ${status})`);
    } catch (e) {
      console.error(`FAILED    ${c.name}: ${e.message}`);
    }
  }
  console.log(`\nGolden files written to contract-tests/golden/`);
}

main();
