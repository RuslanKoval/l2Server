// Animation letters are from the Interlude patch's SkillGrp.dat. Phase overrides
// follow the SkillVisualEffect actions in skill.usk where those emitters are baked.
import { skillCastAnimations } from './skill-cast-animations.js';
import client from './native-skill-data.json';

export const skillKey = (name) => String(name || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');

const flameCast = ['flame_strike.ca'];
const auraCast = ['aura_burn.ca'];
const auraImpact = ['aura_flare.ta'];
const auraFlare = { prep: auraCast, impact: auraImpact };
const prominence = {
  prep: ['prominence.ca'], release: ['prominence.cs'],
  flight: 'prominence.fl', flightMs: 400, impact: ['prominence.ta'],
};
const blaze = {
  prep: [...flameCast, 'flame_strike.pr'], flight: 'flame_strike.fl',
  flightMs: 400, impact: ['flame_strike.ta'],
};
const symphony = { prep: auraCast, impact: [...auraImpact, ['aura_flare.ta', 200]] };
const sleep = { prep: ['empower.ca'], impact: ['sleep.ta'] };
const heal = { prep: ['heal.ca'], impact: ['greater_heal.ta'] };
const revive = { prep: ['heal.ca'], impact: ['resurrection.ta'] };


// This client's SkillGrp.dat names no visual for many mage spells up to the 2nd class, and skill.usk
// has no action for them. Borrow the closest original visual of the same school instead of a generic glow.
const borrow = {
  // Orc chants and Pa'agrio buffs: Chant of Battle.
  ...Object.fromEntries(['flame_chant', 'pa_agrian_gift', 'the_wisdom_of_pa_agrio', 'blessings_of_pa_agrio', 'chant_of_fire',
    'the_glory_of_pa_agrio', 'chant_of_shielding', 'the_vision_of_pa_agrio', 'under_the_protection_of_pa_agrio',
    'chant_of_fury', 'chant_of_evasion', 'chant_of_rage', 'the_tact_of_pa_agrio', 'the_rage_of_pa_agrio',
    'pa_agrian_haste', 'chant_of_revenge', 'chant_of_life'].map((key) => [key, 'sa.1007'])),
  // Servitors and cubics: Summon Kat the Cat.
  ...Object.fromEntries(['summon_shadow', 'summon_reanimated_man', 'summon_corrupted_man', 'summon_mew_the_cat',
    'summon_boxer_the_unicorn', 'summon_mirage_the_unicorn', 'summon_silhouette', 'summon_kai_the_cat',
    'summon_merrow_the_unicorn', 'summon_soulless', 'summon_storm_cubic', 'summon_phantom_cubic', 'summon_life_cubic',
    'summon_binding_cubic', 'summon_aqua_cubic', 'summon_spark_cubic'].map((key) => [key, 'sm.1111'])),
  // Dark magic: Decay.
  ...Object.fromEntries(['vampiric_touch', 'vampiric_claw', 'life_drain', 'steal_essence', 'corpse_life_drain',
    'shadow_spark', 'shadow_flare'].map((key) => [key, 'sp.1233'])),
  chill_flame: 'el.1184', frost_flame: 'el.1184', freezing_flame: 'el.1237',
  blaze_quake: 'el.1296', aura_sink: 'el.1231', corpse_burst: 'bl.1167', seed_of_wind: 'sp.1286',
  // Single-target curses: Curse Poison. Area seals: Poisonous Cloud.
  ...Object.fromEntries(['curse_weakness', 'curse_chaos', 'curse_gloom', 'curse_discord', 'curse_disease', 'curse_fear',
    'venom', 'madness', 'fear', 'word_of_fear', 'silence', 'surrender_to_water', 'surrender_to_earth',
    'surrender_to_poison'].map((key) => [key, 'bl.1168'])),
  ...Object.fromEntries(['seal_of_chaos', 'seal_of_poison', 'seal_of_gloom', 'seal_of_scourge', 'seal_of_flame',
    'seal_of_winter', 'seal_of_mirage', 'seal_of_silence'].map((key) => [key, 'bl.1167'])),
  // Holds: Wind Shackle. Sleeps and calming: Sleep.
  ...Object.fromEntries(['slow', 'seal_of_slow', 'seal_of_binding', 'anchor'].map((key) => [key, 'sp.1206'])),
  ...Object.fromEntries(['repose', 'peace', 'dreaming_spirit', 'forget', 'seal_of_suspension', 'serenade_of_eva',
    'sleeping_cloud'].map((key) => [key, 'su.1069'])),
  // Buffs.
  servitor_magic_shield: 'white.1036', resist_aqua: 'white.1036', resist_wind: 'white.1036', resist_fire: 'white.1036',
  servitor_physical_shield: 'wh.1040', advanced_block: 'wh.1040', blazing_skin: 'wh.1040', freezing_skin: 'wh.1040',
  servitor_haste: 'su.1086', bright_servitor: 'su.1085', mighty_servitor: 'su.1068', decrease_weight: 'sp.1087',
  kiss_of_eva: 'wh.1044', vampiric_rage: 'bl.1062',
  // Fighters up to the 2nd class.
  ...Object.fromEntries(['triple_slash', 'double_sonic_slash', 'triple_sonic_slash', 'wild_sweep', 'power_smash',
    'whirlwind', 'fatal_counter'].map((key) => [key, 'at.190'])),
  ...Object.fromEntries(['iron_punch', 'stunning_fist', 'hurricane_assault', 'soul_breaker', 'cripple'].map((key) => [key, 'oa.81'])),
  backstab: 'at.263', poison_blade_dance: 'at.223', holy_strike: 'white.1031', spirit_barrier: 'white.1036',
  ...Object.fromEntries(['song_of_water', 'song_of_vitality', 'song_of_vengeance', 'song_of_flame_guard',
    'song_of_storm_guard'].map((key) => [key, 'phenomenon.264'])),
  ...Object.fromEntries(['dance_of_aqua_guard', 'dance_of_earth_guard', 'dance_of_the_vampire',
    'dance_of_protection'].map((key) => [key, 'phenomenon.271'])),
  ...Object.fromEntries(['summon_siege_golem', 'summon_mechanic_golem', 'summon_vampiric_cubic', 'summon_viper_cubic',
    'summon_dark_panther', 'summon_wild_hog_cannon', 'summon_big_boom'].map((key) => [key, 'sm.1111'])),
  ...Object.fromEntries(['hex', 'power_break', 'poison', 'horror', 'confusion'].map((key) => [key, 'bl.1168'])),
  drain_health: 'sp.1233', life_leech: 'sp.1233', corpse_plague: 'bl.1167', charm: 'su.1069',
  // 3rd class.
  ...Object.fromEntries(['chant_of_spirit', 'chant_of_victory', 'the_eye_of_pa_agrio', 'the_soul_of_pa_agrio'].map((key) => [key, 'sa.1007'])),
  ...Object.fromEntries(['seal_of_despair', 'seal_of_disease', 'day_of_doom'].map((key) => [key, 'bl.1167'])),
  armor_crush: 'at.100', anti_summoning_field: 'su.1056',
};
const sonic = { flight: 'sonic_blast.fl', flightMs: 300, impact: ['sonic_blast.ta'] };
// Bow skills have no visual in this client: a charged shot with an energy arrow and a hit flash.
const bowShot = { prep: ['rapid_shot.ca'], flight: 'frintessa_arrow.fl', flightMs: 260 };
const windWalk = { prep: ['agility.ca'], impact: ['wind_walk.ta'] };

const skills = {
  power_shot: { ...bowShot, impact: ['fatal_strike.ta'] },
  double_shot: { ...bowShot, impact: ['fatal_strike.ta', ['fatal_strike.ta', 160]] },
  burst_shot: { ...bowShot, impact: ['shock_blast.ta', 'shock_blast.ra'] },
  stunning_shot: { ...bowShot, impact: ['stun_attack.ta'] },
  lethal_shot: { ...bowShot, impact: ['fatal_strike.ta', ['shock_blast.ta', 120]] },
  hamstring_shot: { ...bowShot, impact: ['dryad_root.ta'] },
  evade_shot: { ...bowShot, impact: ['shock_blast.ta'] },
  ...Object.fromEntries(['sonic_blaster', 'sonic_storm', 'sonic_buster', 'force_blaster', 'force_storm', 'force_burst',
    'sword_symphony'].map((key) => [key, sonic])),
  wind_walk: windWalk,
  servitor_wind_walk: windWalk,
  bless_shield: { prep: ['agility.ca'], impact: ['bless_shield.ta'] },
  return: { prep: ['scroll_of_escape.ca'], impact: ['scroll_of_escape.ta'], self: true },
  party_recall: { prep: ['scroll_of_escape.ca'], impact: ['scroll_of_escape.ta'], self: true },
  prominence: { anim: 'E', ...prominence },
  blaze: { anim: 'F', ...blaze },
  flame_strike: { anim: 'E', ...blaze, impact: ['flame_strike.ta', 'flame_strike.ra'] },
  blazing_circle: { anim: 'F', prep: flameCast, release: ['flame_strike.ra'], impact: ['flame_strike.ta'], self: true },
  rain_of_fire: { anim: 'E', prep: flameCast, release: ['eruption.cs'], impact: ['eruption.ta', 'eruption.ra'] },
  inferno: { anim: 'H', ...prominence },
  aura_burn: { anim: 'K', prep: auraCast, impact: ['aura_burn.ta'] },
  energy_bolt: { anim: 'F', prep: auraCast, impact: ['aura_burn.ta'] },
  aura_flare: { anim: 'K', ...auraFlare },
  aura_bolt: { anim: 'L', ...auraFlare },
  aura_flash: { anim: 'K', ...auraFlare, self: true },
  aura_symphony: { anim: 'H', ...symphony },
  elemental_assault: { anim: 'H', ...symphony },
  ice_bolt: { anim: 'F', prep: ['ice_bolt.ca'], impact: ['sleep.ta'] },
  decay: { anim: 'F' },
  sleep: { anim: 'C', ...sleep },
  sleeping_cloud: { anim: 'F', ...sleep },
  arcane_chaos: { anim: 'F', ...sleep },
  fire_vortex: { anim: 'I', prep: ['agility.ca'], impact: ['dryad_root.ta'] },
  body_to_mind: { anim: 'F' },
  // Use a nearby baked effect when the client action is absent from the web pack.
  blazing_skin: { anim: 'D', prep: flameCast, impact: ['flame_strike.ra'] },
  seed_of_fire: { anim: 'E', prep: flameCast, impact: ['flame_strike.ra'] },
  surrender_to_fire: { anim: 'L', prep: flameCast, impact: ['flame_strike.ta'] },
  surrender_to_wind: { anim: 'L', prep: ['wind_strike.ca'], impact: ['wind_strike.ta'] },
  volcano: { anim: 'G', prep: flameCast, impact: ['eruption.ta', 'eruption.ra'] },
  slow: { anim: 'F' },
  cancellation: { anim: 'G' },
  curse_fear: { anim: 'F' },
  curse_weakness: { anim: 'L' },
  curse_chaos: { anim: 'L' },
  battle_heal: heal,
  greater_battle_heal: heal,
  major_heal: heal,
  group_heal: heal,
  greater_group_heal: heal,
  major_group_heal: heal,
  restore_life: heal,
  benediction: heal,
  purify: heal,
  cleanse: heal,
  resurrection: revive,
  mass_resurrection: revive,
  salvation: revive,
  mass_recharge: { prep: ['heal.ca'], impact: ['recharge.ta'] },
};

const nativeOverrides = {
  hydro_blast: {
    prep: [{ skill: 'hydro_blast', phase: 'ca', category: 'el', attach: 5, offset: [0, 0, -0.7], relative: true }],
    release: [],
    impact: [{ skill: 'hydro_blast', phase: 'ta', category: 'el', target: true, attach: 5 }],
  },
  aqua_splash: {
    prep: [{ skill: 'hydro_blast', phase: 'ca', category: 'el', attach: 5, offset: [0, 0, -0.7], relative: true }],
    release: [],
    impact: [{ skill: 'hydro_blast', phase: 'ta', category: 'el', target: true, attach: 5 }],
  },
  frost_bolt: {
    prep: [{ skill: 'ice_bolt', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true }],
    release: [],
    flight: { skill: 'aqua_swirl', phase: 'fl', category: 'el' },
    flightMs: 360,
    impact: [
      { skill: 'hydro_blast', phase: 'ta', category: 'el', target: true, attach: 5 },
      { skill: 'aqua_swirl', phase: 'ta', category: 'el', target: true, attach: 5 },
    ],
  },
  frost_wall: {
    prep: [{ skill: 'ice_bolt', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true }],
    release: [],
    impact: [{ skill: 'hydro_blast', phase: 'ta', category: 'el', target: true, attach: 5 }],
  },
  freezing_shackle: {
    prep: [
      { skill: 'ice_bolt', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'hydro_blast', phase: 'ca', category: 'el', attach: 5, offset: [0, 0, -0.7], relative: true },
    ],
    release: [],
    impact: [{ skill: 'hydro_blast', phase: 'ta', category: 'el', target: true, attach: 5 }],
  },
  solar_flare: {
    prep: [{ skill: 'aura_burn', phase: 'ca', category: 'el', attach: 5, offset: [0, 0, -1], relative: true }],
    release: [],
    impact: [
      { skill: 'lightening_strike', phase: 'ta', category: 'pm', target: true, attach: 5 },
      { skill: 'aura_flare', phase: 'ta', category: 'el', target: true, attach: 5 },
    ],
  },
  hurricane: client.visuals['el.1239'],
  prominence: {
    prep: [
      { skill: 'flame_strike', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'prominence', phase: 'ca', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true },
    ],
    release: [{ skill: 'prominence', phase: 'cs', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true }],
    flight: { skill: 'prominence', phase: 'fl', category: 'el', offset: [1, 0, 0.15], relative: true },
    flightMs: 380,
    impact: [{ skill: 'prominence', phase: 'ta', category: 'el', target: true, attach: 5 }],
  },
  inferno: {
    prep: [
      { skill: 'flame_strike', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'prominence', phase: 'ca', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true },
    ],
    release: [{ skill: 'prominence', phase: 'cs', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true }],
    flight: { skill: 'prominence', phase: 'fl', category: 'el', offset: [1, 0, 0.15], relative: true },
    flightMs: 380,
    impact: [
      { skill: 'prominence', phase: 'ta', category: 'el', target: true, attach: 5 },
      { skill: 'eruption', phase: 'ra', category: 'el', target: true, attach: 5 },
    ],
  },
  fire_vortex: {
    prep: [
      { skill: 'flame_strike', phase: 'ca', category: 'el', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'prominence', phase: 'ca', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true },
    ],
    release: [{ skill: 'prominence', phase: 'cs', category: 'el', attach: 5, offset: [1, 0, 0.15], relative: true }],
    flight: { skill: 'prominence', phase: 'fl', category: 'el', offset: [1, 0, 0.15], relative: true },
    flightMs: 380,
    impact: [
      { skill: 'prominence', phase: 'ta', category: 'el', target: true, attach: 5 },
      { skill: 'eruption', phase: 'ra', category: 'el', target: true, attach: 5 },
    ],
  },
  death_spike: {
    prep: [
      { skill: 'berserker_spirit', phase: 'ca', category: 'bl', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'decay', phase: 'ca', category: 'sp', attach: 5, offset: [0, 0, -1], relative: true },
    ],
    release: [],
    flight: { skill: 'force_rage', phase: 'fl', category: 'oa', offset: [1, 0, 0], relative: true },
    flightMs: 360,
    impact: [{ skill: 'curse_poison', phase: 'ta', category: 'bl', target: true, attach: 5 }],
  },
  curse_death_link: {
    prep: [
      { skill: 'berserker_spirit', phase: 'ca', category: 'bl', attach: 5, sizeScale: true, offset: [0, 0, -1], relative: true },
      { skill: 'decay', phase: 'ca', category: 'sp', attach: 5, offset: [0, 0, -1], relative: true },
    ],
    release: [],
    flight: { skill: 'force_rage', phase: 'fl', category: 'oa', offset: [1, 0, 0], relative: true },
    flightMs: 360,
    impact: [{ skill: 'curse_poison', phase: 'ta', category: 'bl', target: true, attach: 5 }],
  },
};

export function skillVisual(name, id, level) {
  const key = skillKey(name);
  const rows = client.skills[id] || client.skills[client.names[key]];
  const row = rows?.findLast(([from]) => from <= (level || 1)) ?? rows?.[0];
  const original = (Object.hasOwn(nativeOverrides, key) && nativeOverrides[key])
    || (row && client.visuals[row[2]])
    || (Object.hasOwn(borrow, key) && client.visuals[borrow[key]]);
  const fallback = Object.hasOwn(skills, key) ? skills[key] : {};
  const anim = row?.[1] || (Object.hasOwn(skillCastAnimations, key) ? skillCastAnimations[key] : fallback.anim);
  if (original) return { ...original, anim, windup: row?.[3], magic: row?.[4], native: true };
  return { ...fallback, anim, windup: row?.[3], magic: row?.[4] };
}
