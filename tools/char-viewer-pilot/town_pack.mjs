// Town outlines and building textures for the 3D battle view.
//   towns.json: [[minZ, maxZ, [x0, y0, x1, y1, ...], style], ...] from the server's peace / town zones (NPoly)
//   town/<style>_{wall,roof,pave,fence}.webp: each town's own textures from the client's village packages (UE Viewer)
// usage: node town_pack.mjs <server dist/game/data/zones> <town texture export dir> <out l2m/terrain>
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';

const [zones, tex, out] = process.argv.slice(2);
const SKIP = /gm_prison|space_of_dimension|primeval|rainbow|border_of_nightmare|deathsdoor|undying|kserth|gludio_platform|colosseum/i;
const towns = [];
for (const f of ['peace.xml', 'custom_town.xml']) {
  const xml = fs.readFileSync(path.join(zones, f), 'utf8');
  for (const m of xml.matchAll(/<zone\s+([^>]*)>([\s\S]*?)<\/zone>/g)) {
    const a = m[1]; const name = (/name="([^"]*)"/.exec(a) || [])[1] || '';
    if (!/shape="NPoly"/.test(a) || SKIP.test(name)) continue;
    const minZ = +(/minZ="(-?\d+)"/.exec(a) || [])[1], maxZ = +(/maxZ="(-?\d+)"/.exec(a) || [])[1];
    const pts = [...m[2].matchAll(/<node X="(-?\d+)" Y="(-?\d+)"/g)].flatMap((n) => [+n[1], +n[2]]);
    if (pts.length >= 6) { const t = [minZ, maxZ, pts]; t.name = name; towns.push(t); }
  }
}
// Each town gets the walls, roofs and paving of its own client village package.
const STYLES = {
  ti: ['si_v_t/Texture/sp_v_wall07b', 'si_v_t/Texture/sp_v_roof01', 'si_v_t/Texture/sp_v_wall05', 'si_v_t/Texture/sp_v_wall12'],
  gludio: ['gl_v_t/Texture/Gl_C_wall01a_win', 'gl_v_t/Texture/Gl_C_roof01', 'gl_v_t/Texture/Gl_C_floor', 'gl_v_t/Texture/Gl_C_wall06'],
  dion: ['dion_v_tx/Texture/di_s_wall07', 'dion_v_tx/Texture/di_roof08', 'dion_v_tx/Texture/di_s_wall05', 'dion_v_tx/Texture/di_ch_wall'],
  giran: ['giran_village_t/Texture/Giran_wall10a', 'giran_village_t/Texture/Giran_roof03', 'giran_village_t/Texture/Giran_floor02', 'giran_village_t/Texture/Giran_wall02'],
  oren: ['oren_v_t/Texture/Oren_V_wall01', 'dion_v_tx/Texture/di_s_roof07', 'oren_v_t/Texture/Oren_V_floor01', 'oren_v_t/Texture/Oren_V_wall'],
  hunter: ['hunter_village_t/Texture/Ht_vi_wall005', 'hunter_village_t/Texture/Ht_vi_roof001', 'dion_v_tx/Texture/di_floor', 'hunter_village_t/Texture/Ht_vi_wall003'],
  aden: ['aden_village_t/Texture/Aden_V_wall05', 'aden_village_t/Texture/Aden_V_roof', 'aden_village_t/Texture/Aden_V_floor01', 'aden_village_t/Texture/Aden_V_side_wall'],
  heine: ['innadrill_v_t/Texture/Innadrile_wall07', 'innadrill_v_t/Texture/Innadrile_roofi', 'innadrill_v_t/Texture/Innadrile_floor01', 'innadrill_v_t/Texture/Innadrile_wall10'],
  goddard: ['godard_village_t/Texture/godard_nwall03', 'godard_village_t/Texture/godard_nroof', 'godard_village_t/Texture/godard_floor', 'godard_village_t/Texture/godard_wall03'],
  rune: ['rune_village_01_t/Texture/rune_wall09a', 'rune_village_01_t/Texture/rune_roof', 'rune_village_01_t/Texture/rune_floor02', 'rune_village_01_t/Texture/rune_wall03'],
  schuttgart: ['schtgart_village_t/Texture/schtgart_nwall03', 'schtgart_village_t/Texture/schtgart_nroof', 'schtgart_village_t/Texture/schtgart_floor', 'schtgart_village_t/Texture/schtgart_nwall04'],
  dwarf: ['schtgart_dwarf_village_t/Texture/DW_stwall02', 'schtgart_dwarf_village_t/Texture/DW_roof03', 'schtgart_dwarf_village_t/Texture/DW_stwall01b', 'schtgart_dwarf_village_t/Texture/DW_wall02'],
  orc: ['rion_orc_village_t/Texture/rion_wall14', 'rion_orc_village_t/Texture/rion_wall05', 'rion_orc_village_t/Texture/rion_floor03', 'rion_orc_village_t/Texture/rion_wall02'],
  delf: ['darkelf_tent_t/Texture/DE_tent01', 'darkelf_tent_t/Texture/DE_tent05', 'giran_village_t/Texture/Giran_floor01', 'darkelf_tent_t/Texture/DE_tent06'],
};
const STYLE_OF = [[/talking|speaking/i, 'ti'], [/gludin/i, 'ti'], [/dion|floran/i, 'dion'], [/giran|hardin|hadin/i, 'giran'], [/oren|ivory/i, 'oren'], [/hunter/i, 'hunter'],
  [/aden/i, 'aden'], [/heine|innadril/i, 'heine'], [/godad|goddard/i, 'goddard'], [/rune/i, 'rune'], [/schuttgart/i, 'schuttgart'], [/dwarf/i, 'dwarf'], [/orc/i, 'orc'], [/darkelf|dark elven/i, 'delf']];
for (const t of towns) t.push((STYLE_OF.find(([re]) => re.test(t.name)) || [0, 'gludio'])[1]);
const outTowns = towns.map(({ 0: a, 1: b, 2: c, 3: st }) => [a, b, c, st]);
fs.writeFileSync(path.join(out, 'towns.json'), JSON.stringify(outTowns));
fs.mkdirSync(path.join(out, 'town'), { recursive: true });
for (const [st, files] of Object.entries(STYLES)) for (const [n, f] of ['wall', 'roof', 'pave', 'fence'].map((k, i) => [k, files[i] + '.png'])) {
  // take the colour channels as they are: the client keeps a gloss mask in alpha, and resizing with it would blacken the masked parts
  const { data, info } = await sharp(path.join(tex, f)).ensureAlpha().raw().toBuffer({ resolveWithObject: true });
  const rgb = Buffer.alloc(info.width * info.height * 3);
  for (let q = 0; q < info.width * info.height; q++) { rgb[q * 3] = data[q * 4]; rgb[q * 3 + 1] = data[q * 4 + 1]; rgb[q * 3 + 2] = data[q * 4 + 2]; }
  await sharp(rgb, { raw: { width: info.width, height: info.height, channels: 3 } }).resize(256, 256).webp({ quality: 82 }).toFile(path.join(out, 'town', `${st}_${n}.webp`));
}
console.log(towns.length, 'town zones');
