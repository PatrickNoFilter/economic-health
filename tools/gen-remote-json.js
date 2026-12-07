#!/usr/bin/env node
/* Generates macro.json + version.json at the repo root from www/index.html,
   so the bundled data stays the single source of truth.
   Usage: VER_NAME=2.10.0 VER_CODE=21000 RELEASE_NOTES="..." node tools/gen-remote-json.js */
const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const html = fs.readFileSync(path.join(root, 'www/index.html'), 'utf8');

const macroM = html.match(/let MACRO = (\[[\s\S]*?\n\]);/);
if (!macroM) { console.error('MACRO array not found'); process.exit(1); }
const MACRO = eval(macroM[1]);

const symM = html.match(/const SYMBOLS = (\[[\s\S]*?\n\]);/);
if (!symM) { console.error('SYMBOLS array not found'); process.exit(1); }
const SYMBOLS = eval(symM[1]);
const bi = SYMBOLS.find(s => s.id === 'birate');
if (!bi) { console.error('birate entry not found'); process.exit(1); }

const today = new Date().toISOString().slice(0, 10);
const macroJson = {
  version: 1,
  updated: today,
  birate: {
    rate: bi.rate,
    ratePrev: bi.ratePrev,
    ratePrevLabel: bi.ratePrevLabel,
    rateAsOf: bi.rateAsOf,
  },
  macro: MACRO,
};
fs.writeFileSync(path.join(root, 'macro.json'), JSON.stringify(macroJson, null, 1) + '\n');

const ver = process.env.VER_NAME;
const code = Number(process.env.VER_CODE || 0);
if (!ver) { console.error('VER_NAME env required'); process.exit(1); }
const versionJson = {
  version: ver,
  code: code,
  apk: `https://github.com/PatrickNoFilter/economic-health/releases/download/v${ver}/EconomicHealth-v${ver}.apk`,
  notes: process.env.RELEASE_NOTES || '',
};
fs.writeFileSync(path.join(root, 'version.json'), JSON.stringify(versionJson, null, 1) + '\n');

console.log(`macro.json: ${MACRO.length} indicators, updated ${today}`);
console.log(`version.json: v${ver} (code ${code})`);
