import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const trials = JSON.parse(readFileSync(new URL('observations.json', import.meta.url), 'utf8'));

test('jump, airborne sample, removal and command rejection keep their own timing', () => {
  for (const [name, row] of Object.entries(trials)) {
    assert.ok(row.spawnMs < 0 && row.removalMs > 0 && row.removalMs < row.expiryMs, name);
    assert.ok(row.riseAtRemoval > 0 && row.riseAtRemoval <= 1.5, name);
    if (row.protocol === 'v3') {
      assert.ok(Number.isInteger(row.airborneTickOffset) && row.airborneTickOffset > 0, name);
      assert.ok(Number.isFinite(row.airborneMs) && row.airborneMs >= 0, name);
      const age = row.removalMs - row.airborneMs;
      assert.ok(age >= 0 && age <= 250, name);
    }
    if (row.rejectionMs !== null) {
      assert.equal(row.notGroundedRejection, true, name);
      assert.ok(row.removalMs <= row.rejectionMs && row.rejectionMs < row.expiryMs, name);
    }
  }
  assert.equal(trials.A.expiryMs - trials.A.rejectionMs, 25223);
});

test('the saved world balances even though the earlier carried count failed', () => {
  const { client, requiredCarried, savedWorld } = trials.B;
  assert.ok(client.carried < requiredCarried);
  assert.equal(savedWorld.carried + savedWorld.dropped, 24 + savedWorld.stoneMined);
  assert.equal(savedWorld.damage, savedWorld.stoneMined);
});

test('timely receipt observations by one reader leave the terminal balance unknown', () => {
  const row = trials.C;
  assert.equal(row.appliedCommands, 29 + 2);
  for (const delay of [row.spawnReceiptMs - row.spawnMs, row.removalReceiptMs - row.removalMs]) {
    assert.ok(delay >= 0 && delay <= 1000);
  }
  assert.equal(row.readerFailure, 'landing_mutation_receipt_late');
  assert.equal(row.resumedGrounded, true);
  assert.equal(row.notGroundedRejection, false);
  assert.equal(row.initialServer.carried, 24);
  assert.equal(row.terminalServer, null);
});
