import { pathToFileURL } from 'node:url';
import minecraftData from 'minecraft-data';
import prismarineBlock from 'prismarine-block';
import { Physics, PlayerState } from 'prismarine-physics';
import { Vec3 } from 'vec3';

const directions = {
  north: { dx: 0, dz: -1, yaw: 0 },
  south: { dx: 0, dz: 1, yaw: Math.PI },
  east: { dx: 1, dz: 0, yaw: -Math.PI / 2 },
  west: { dx: -1, dz: 0, yaw: Math.PI / 2 },
};

// One starting block, one lower tread and otherwise empty space.
export function simulateShaftStep({
  forwardTicks = 6, direction = 'north', version = '1.21.4', extendLanding = false,
} = {}) {
  if (!Object.hasOwn(directions, direction)) throw new Error(`Unknown direction "${direction}"`);
  if (!Number.isInteger(forwardTicks) || forwardTicks < 0 || forwardTicks > 80) {
    throw new RangeError('forwardTicks must be an integer from 0 to 80');
  }
  const { dx, dz, yaw } = directions[direction];
  const start = new Vec3(0, 64, 0);
  const target = start.offset(dx, -1, dz);
  const floor = [start.offset(0, -1, 0), target.offset(0, -1, 0)];
  if (extendLanding) floor.push(target.offset(dx, -1, dz));

  const data = minecraftData(version);
  const Block = prismarineBlock(version);
  const world = {
    getBlock(position) {
      const cell = position.floored();
      const name = floor.some((pos) => pos.equals(cell)) ? 'stone' : 'air';
      const block = Block.fromStateId(data.blocksByName[name].defaultState);
      block.position = cell;
      return block;
    },
  };
  const physics = Physics(data, world);
  const controls = {
    forward: false, back: false, left: false, right: false,
    jump: false, sneak: false, sprint: false,
  };
  const state = new PlayerState({
    version,
    entity: {
      position: start.offset(0.5, 0, 0.5), velocity: new Vec3(0, 0, 0),
      yaw, pitch: 0, onGround: true, effects: {}, attributes: {},
      isInWater: false, isInLava: false, isInWeb: false, elytraFlying: false,
      isCollidedHorizontally: false, isCollidedVertically: false,
    },
    inventory: { slots: [] },
    jumpTicks: 0, jumpQueued: false, fireworkRocketDuration: 0,
  }, controls);
  for (let tick = 0; tick < 80; tick++) {
    controls.forward = tick < forwardTicks;
    physics.simulatePlayer(state, world);
  }

  // Ground contact can come from the edge of the player's collision box.
  const feet = state.pos.floored();
  const support = world.getBlock(state.pos.offset(0, -0.01, 0)).name;
  const landed = state.onGround && feet.equals(target) && support === 'stone';
  return { target, feet, onGround: state.onGround, support, landed };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const version = process.argv[2] ?? '1.21.4';
  console.log(`Northbound shaft step, Minecraft ${version}, after 80 simulated ticks`);
  console.table([3, 4, 5, 6, 7, 8].map((forwardTicks) => {
    const { target, feet, onGround, support, landed } = simulateShaftStep({ version, forwardTicks });
    return { forwardTicks, target: target.toString(), feet: feet.toString(), onGround, support, landed };
  }));
}
