// All balance numbers live here. Distances are in tiles.
//
// Numbers marked (o) are the original's own, taken from its published patch notes. The rest never appeared anywhere
// I could find, so they are set to fit around those. See RESEARCH.md.

export const TPS = 20;            // simulation steps per second
export const ACTION = 5;          // seconds of action per turn, unless the match says otherwise
export const START_ENERGY = 500;
export const BASE_INCOME = 100;
export const NODE_INCOME = 100;   // per power station held
export const CAPTURE_TICKS = 40;
export const DODGE = 0.35;        // chance that a direct shot at a ground unit in low cover misses
export const BURN = 4;            // damage per second for burning units and tiles
export const SIEGE_TURN = 25;     // optional extra rule, off by default
export const VERSION = 3;         // players must match to play together

// cls: s = structure, g = walks, a = flies. low: skims the ground, so every weapon can hit it.
// arm: heavy "A.R.M." class, needs a Fabricator, one per player. speed is in tiles per 5 seconds.
// w: dmg, range, min, cd (seconds between shots), kind, area (tiles around the target that are hit too),
//    hi/lo (can hit high flyers / everything else), ind (fires over cliffs)
export const T = {
  hq:      { name: 'Headquarters', cls: 's', cost: 0, hp: 500, armor: 3, sight: 5, desc: 'Lose it and you are out.' },
  laser:   { name: 'Laser Cannon', cls: 's', cost: 250, hp: 150, armor: 3 /* (o) */, sight: 5,
             w: { kind: 'laser', dmg: 14, range: 4, cd: 1, hi: 1, lo: 1 }, desc: 'Steady defence against ground and air.' },
  rocket:  { name: 'Rocket Battery', cls: 's', cost: 300 /* (o) */, hp: 150 /* (o) */, armor: 2 /* (o) */, sight: 5,
             w: { kind: 'rocket', dmg: 30 /* (o) */, n: 3 /* (o) */, range: 5, cd: 99, area: 1, hi: 1, lo: 1, ind: 1 }, desc: 'One volley of three rockets per turn, with splash.' },
  incend:  { name: 'Incendiary Launcher', cls: 's', cost: 400 /* (o) */, hp: 150, armor: 3 /* (o) */, sight: 4,
             w: { kind: 'fire', dmg: 14, range: 4, cd: 2.5, lo: 1, ind: 1, area: 0 }, desc: 'Sets units and the ground on fire.' },
  repair:  { name: 'Repair Station', cls: 's', cost: 300 /* (o) */, hp: 150 /* (o) */, armor: 2 /* (o) */, sight: 4, heal: 6, healR: 2, desc: 'Repairs friends nearby, and itself twice as fast.' },
  silo:    { name: 'Missile Silo', cls: 's', cost: 500 /* (o) */, hp: 150, armor: 3 /* (o) */, sight: 4,
             w: { kind: 'missile', dmg: 80, range: 10, min: 3, cd: 99, area: 1, lo: 1, ind: 1 }, desc: 'One heavy missile per turn across the map.' },
  factory: { name: 'Vehicle Factory', cls: 's', cost: 300, hp: 200, armor: 2, sight: 4, desc: 'Builds one vehicle per turn.' },

  tank:    { name: 'Walker Tank', cls: 'g', cost: 100, hp: 100, armor: 2 /* (o) */, speed: 4, sight: 5,
             w: { kind: 'shell', dmg: 15, range: 3, cd: 1, hi: 1, lo: 1 }, desc: 'Solid all-rounder.' },
  hover:   { name: 'Hover Tank', cls: 'a', low: 1, cost: 125, hp: 25 /* (o) */, shield: 75 /* (o) */, armor: 1, speed: 6, sight: 5,
             w: { kind: 'flame', dmg: 15 /* (o) */, range: 2, cd: 1, cone: 0.7, lo: 1 }, desc: 'Fast flamethrower that crosses water.' },
  spider:  { name: 'Mobile Artillery', cls: 'g', cost: 200, hp: 75, armor: 1, speed: 3, sight: 4, still: 1,
             w: { kind: 'arty', dmg: 34, range: 6, min: 2, cd: 2.4, area: 1, lo: 1, ind: 1 }, desc: 'Six legs, long range. Stands still to fire.' },
  drone:   { name: 'Drone', cls: 'a', cost: 100, hp: 50, armor: 0, speed: 8, sight: 6, heal: 4, healR: 1, desc: 'Scouts, repairs, and calls the orbital strike.' },
  striker: { name: 'Striker', cls: 'a', cost: 150 /* (o) */, hp: 80 /* (o) */, shield: 25 /* (o) */, armor: 1, speed: 7, sight: 5,
             w: { kind: 'bolt', dmg: 15 /* (o) */, range: 3 /* (o) */, cd: 1, hi: 1, lo: 1 }, desc: 'Fast gunship.' },
  mech:    { name: 'Giant Mech', cls: 'g', arm: 1, cost: 400, hp: 200 /* (o) */, shield: 100, armor: 3 /* (o) */, speed: 3, sight: 5, big: 1,
             w: { kind: 'fist', dmg: 45, range: 1, cd: 1.2, lo: 1 }, desc: 'A.R.M. assault vehicle. Shielded, armored, all fists.' },
  plasma:  { name: 'Plasmoid', cls: 'g', arm: 1, cost: 450, hp: 175, shield: 50, armor: 2, speed: 2.5, sight: 4, big: 1, still: 1,
             w: { kind: 'plasma', dmg: 38, range: 7, min: 2, cd: 2.5, area: 2, lo: 1, ind: 1 }, desc: 'A.R.M. siege vehicle. Very long range, huge blast.' },
};
export const VEHICLES = ['tank', 'hover', 'spider', 'drone', 'striker', 'mech', 'plasma'];
export const STRUCTURES = ['factory', 'laser', 'rocket', 'incend', 'repair', 'silo'];
export const VEHICLE_NEEDS = { striker: 'hangar', mech: 'arm', plasma: 'arm' }; // factory upgrade each one needs
export const ORBITAL = { cost: 300, range: 5, radius: 2, dmg: 150, at: 0.65 };

// Specials: one use, then `cd` turns until the next. `need` is the upgrade that unlocks it.
export const SPECIALS = {
  tank:    { id: 'over',  name: 'Overshield', cd: 2, need: 'over', desc: '+50 shield points for this turn' },
  hover:   { id: 'turbo', name: 'Turbo',      cd: 1, need: 'turbo', desc: 'Much faster this turn. Works every other turn' },
  striker: { id: 'caut',  name: 'Caution',    cd: 0, desc: 'Falls back to a safe distance when attacked' },
  spider:  { id: 'barr',  name: 'Barrage',    cd: 2, need: 'barr', desc: 'Fires twice as fast this turn' },
  mech:    { id: 'shock', name: 'Shockwave',  cd: 2, desc: 'Hits everything within 1 tile, friends too, and slows enemies within 2' },
  plasma:  { id: 'surge', name: 'Overcharge', cd: 2, desc: 'Next shot does double damage' },
  drone:   { id: 'orbital', name: 'Orbital Strike', cd: 1, aim: 1, desc: 'Marks a tile within 5. The drone must survive until it lands' },
};

// Upgrades. req = needed first, ex = rules that one out. hp, shield, armor, sight, range, area, heal, healR, n, speed and
// flat add up; dmg and cd multiply. f sets a flag the rules check.
const U = (id, name, cost, desc, fx, req, ex) => ({ id, name, cost, desc, fx, req, ex });
const SH = n => U('shield', 'Shield', 75 /* (o) */, `+${n} shield points`, { shield: n });
export const UP = {
  hq: [ SH(100),
    U('react', 'Reactor', 250, '+75 energy per turn', { f: 'react' }),
    U('veil', 'Stealth Field', 200, 'Your units near the HQ are cloaked', { f: 'veil' }),
    U('veil2', 'Wide Stealth Field', 150, 'Reaches 5 tiles instead of 3', { f: 'veil2' }, 'veil') ],
  factory: [ SH(75),
    U('react', 'Reactor', 200, '+50 energy per turn', { f: 'react' }),
    U('hangar', 'Hangar', 150, 'Builds Strikers', { f: 'hangar' }, null, 'arm'),
    U('arm', 'A.R.M. Fabricator', 250, 'Builds the Giant Mech and the Plasmoid', { f: 'arm' }, null, 'hangar') ],
  laser: [ SH(50),
    U('lens', 'Long Lens', 100, '+1 range', { range: 1 }),
    U('focus', 'Focus', 100, '+40% damage', { dmg: 1.4 }, null, 'inter'),
    U('cutter', 'Cutter', 125, 'The beam burns through every unit in its path', { f: 'cutter' }, 'focus'),
    U('inter', 'Interceptor', 100, 'Shoots down rockets', { f: 'inter' }, null, 'focus') ],
  rocket: [ SH(50),
    U('n1', 'Extra Rocket', 75, '4 rockets per volley', { n: 1 }, 'shield'),
    U('n2', 'Extra Rocket II', 75, '5 rockets per volley', { n: 1 }, 'n1'),
    U('aa', 'Anti-Air Rockets', 100, 'Double damage to flyers, 2 less base damage', { f: 'aa', flat: -2 }, null, 'conc'),
    U('conc', 'Concussion Rockets', 100, 'Slows what it hits', { f: 'conc' }, null, 'aa') ],
  incend: [ SH(50),
    U('clust', 'Cluster', 125, 'Hits and ignites the tiles around the target too', { area: 1 }),
    U('reach', 'Long Fuse', 100, '+1 range', { range: 1 }),
    U('nap', 'Napalm', 100, 'Fires burn twice as hot', { f: 'nap' }) ],
  repair: [ SH(50),
    U('boost', 'Nanites', 100, '+50% repair', { heal: 3 }),
    U('reach', 'Wide Field', 100, '+1 reach', { healR: 1 }) ],
  silo: [ SH(50),
    U('boost', 'Boosters', 100, '+4 range', { range: 4 }),
    U('heavy', 'Heavy Warhead', 150, '+40% damage', { dmg: 1.4 }, null, 'emp'),
    U('emp', 'EMP Warhead', 150, 'Shuts down what it hits for 2 seconds', { f: 'emp' }, null, 'heavy') ],
  tank: [
    U('gun', 'Heavy Shells', 50, '+30% damage', { dmg: 1.3 }),
    U('gun2', 'Long Barrel', 75, '+1 range', { range: 1 }, 'gun'),
    U('plate', 'Plating', 50, '+2 armor', { armor: 2 }),
    U('servo', 'Servo Legs', 50, '+1 speed', { speed: 1 }),
    U('over', 'Overshield', 75, 'Unlocks the Overshield special', { f: 'over' }) ],
  hover: [ SH(40),
    U('wide', 'Wide Nozzle', 75, 'Much wider flame', { f: 'wide' }, null, 'nap'),
    U('nap', 'Napalm', 75, 'Targets keep burning', { f: 'nap' }, null, 'wide'),
    U('turbo', 'Turbo', 50, 'Unlocks the Turbo special', { f: 'turbo' }) ],
  spider: [
    U('barrel', 'Long Barrel', 100, '+1 range', { range: 1 }),
    U('he', 'High Explosive', 100, '+35% damage', { dmg: 1.35 }, null, 'clust'),
    U('clust', 'Cluster', 125, 'Ignites units and tiles where it lands', { f: 'ignite' }, null, 'he'),
    U('plate', 'Plating', 75, '+2 armor', { armor: 2 }),
    U('barr', 'Barrage', 100, 'Unlocks the Barrage special', { f: 'barr' }) ],
  drone: [
    U('detect', 'Detector', 75, 'Sees everything in range, cloaked or behind cliffs', { f: 'detect' }),
    U('mend', 'Repair Beam', 75, 'Twice the repair', { heal: 4 }),
    U('cloak', 'Cloak', 100, 'Unseen until an enemy is next to it', { f: 'cloak' }),
    U('link', 'Uplink', 100, 'Orbital strikes cost 100 less', { f: 'link' }) ],
  striker: [ SH(40),
    U('twin', 'Twin Guns', 100, '+35% damage', { dmg: 1.35 }),
    U('plate', 'Plating', 75, '+1 armor', { armor: 1 }),
    U('hunt', 'Interceptor', 75, '+60% damage to flyers', { f: 'hunt' }) ],
  mech: [ SH(75),
    U('fist', 'Power Fists', 125, '+50% damage', { dmg: 1.5 }),
    U('chest', 'Chest Cannons', 125, 'Adds cannons with range 3', { f: 'chest' }),
    U('servo', 'Hydraulics', 100, '+1 speed', { speed: 1 }),
    U('coil', 'Shock Coil', 100, 'Shockwave does double damage', { f: 'coil' }) ],
  plasma: [ SH(50),
    U('lens', 'Focus Ring', 125, '+1 range', { range: 1 }),
    U('hot', 'Hot Plasma', 125, 'Leaves the ground burning', { f: 'ignite' }),
    U('servo', 'Servo Legs', 75, '+1 speed', { speed: 1 }) ],
};
export const upById = (type, id) => UP[type].find(u => u.id === id);

export const COLORS = [
  { name: 'Blue', hex: 0x2f9bff }, { name: 'Red', hex: 0xff3b30 }, { name: 'Green', hex: 0x3ddc6a },
  { name: 'Amber', hex: 0xffb020 }, { name: 'Violet', hex: 0xb06bff }, { name: 'White', hex: 0xe6eef5 },
];
