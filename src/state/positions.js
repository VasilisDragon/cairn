import { Vec3 } from 'vec3';

export function toVec3(position) {
  if (!isPositionLike(position)) {
    throw new TypeError('position must contain finite x, y, and z coordinates');
  }
  return new Vec3(Number(position.x), Number(position.y), Number(position.z));
}

export function clonePositionPlain(position) {
  if (!isPositionLike(position)) return null;
  return {
    x: Number(position.x),
    y: Number(position.y),
    z: Number(position.z),
  };
}

// Task protections can be sets of block keys or arrays of positions.
export function mergePositionKeys(...sources) {
  const keys = new Set();
  for (const source of sources) {
    if (!Array.isArray(source) && !(source instanceof Set)) continue;
    for (const p of source) {
      if (typeof p === 'string') keys.add(p);
      else if (isPositionLike(p)) keys.add(`${Math.floor(p.x)},${Math.floor(p.y)},${Math.floor(p.z)}`);
    }
  }
  return keys;
}

function isPositionLike(position) {
  return Boolean(position) && ['x', 'y', 'z'].every((axis) => Number.isFinite(Number(position[axis])));
}
