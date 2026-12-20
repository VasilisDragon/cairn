import assert from 'node:assert/strict';
import test from 'node:test';

import { simulateShaftStep } from './shaft-physics.js';

for (const version of ['1.21.4', '1.21.11']) {
  for (const direction of ['north', 'south', 'east', 'west']) {
    test(`${version} ${direction} descent distinguishes rim contact, landing and overshoot`, () => {
      const step = (forwardTicks) => simulateShaftStep({ version, direction, forwardTicks });

      for (const rim of [step(3), step(4)]) {
        assert.equal(rim.onGround, true);
        assert.deepEqual(rim.feet, rim.target.offset(0, 1, 0));
        assert.equal(rim.support, 'air');
        assert.equal(rim.landed, false);
      }
      for (const landing of [step(5), step(6)]) {
        assert.deepEqual(landing.feet, landing.target);
        assert.equal(landing.support, 'stone');
        assert.equal(landing.landed, true);
      }

      const overshoot = step(7);
      assert.equal(overshoot.onGround, true);
      assert.equal(overshoot.feet.y, overshoot.target.y);
      assert.notDeepEqual(overshoot.feet, overshoot.target);
      assert.equal(overshoot.support, 'air');
      assert.equal(overshoot.landed, false);

      const falling = step(8);
      assert.equal(falling.onGround, false);
      assert.ok(falling.feet.y < falling.target.y);
      assert.equal(falling.landed, false);
    });
  }
}

test('an extra support block cannot turn a grounded overshoot into the requested landing', () => {
  const result = simulateShaftStep({ forwardTicks: 7, extendLanding: true });
  assert.equal(result.onGround, true);
  assert.equal(result.support, 'stone');
  assert.notDeepEqual(result.feet, result.target);
  assert.equal(result.landed, false);
});
