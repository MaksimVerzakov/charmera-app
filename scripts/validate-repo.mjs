#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const errors = [];

function check(condition, message) {
  if (!condition) errors.push(message);
}

// 1. Required repository files
const requiredFiles = [
  'AGENTS.md',
  'CLAUDE.md',
  'DESIGN.md',
  'SECURITY.md',
  'README.md',
  '.gitignore',
  'docs/HARDWARE.md',
  'docs/ARCHITECTURE.md',
  'docs/PRIVACY_POLICY.md',
  'docs/PUBLISHING.md',
  'apps/android/app/proguard-rules.pro',
  'packages/design-tokens/tokens.json',
  'apps/android/README.md',
  'apps/ios/README.md',
  'apps/web/README.md',
  '.githooks/pre-push',
  '.githooks/pre-commit',
  '.github/workflows/pr-check.yml',
  '.github/workflows/release.yml',
  '.github/pull_request_template.md',
  'scripts/upload-pr-screenshots.mjs',
];

for (const rel of requiredFiles) {
  const full = path.join(root, rel);
  check(fs.existsSync(full), `Missing required file: ${rel}`);
}

// 2. Git hooks must be executable
for (const hook of ['.githooks/pre-push', '.githooks/pre-commit']) {
  const full = path.join(root, hook);
  if (fs.existsSync(full)) {
    const mode = fs.statSync(full).mode;
    check((mode & 0o111) !== 0, `Git hook is not executable: ${hook}`);
  }
}

// 3. Validate packages/design-tokens/tokens.json schema & hex format
const tokensPath = path.join(root, 'packages/design-tokens/tokens.json');
if (fs.existsSync(tokensPath)) {
  let tokens;
  try {
    tokens = JSON.parse(fs.readFileSync(tokensPath, 'utf8'));
  } catch (err) {
    errors.push(`Invalid JSON in packages/design-tokens/tokens.json: ${err.message}`);
  }

  if (tokens) {
    const hexRe = /^#([0-9A-F]{6}|[0-9A-F]{8})$/;

    const colorGroups = ['brand', 'surface', 'ink', 'border', 'status'];
    for (const group of colorGroups) {
      check(tokens.color && tokens.color[group], `Missing color.${group} in tokens.json`);
      if (tokens.color?.[group]) {
        for (const [key, val] of Object.entries(tokens.color[group])) {
          check(
            typeof val === 'string' && hexRe.test(val),
            `Invalid uppercase hex color at color.${group}.${key}: ${val}`
          );
        }
      }
    }

    // Validate all 7 Blind-Box editions
    const editions = tokens.color?.editions ?? {};
    const editionKeys = Object.keys(editions);
    check(editionKeys.length === 7, `Expected 7 blind-box editions in tokens.json, found ${editionKeys.length}`);
    const editionColorFields = [
      'headerBg',
      'headerContent',
      'surfaceCanvas',
      'surfaceSpec',
      'surfaceFloating',
      'inkPrimary',
      'inkSecondary',
      'borderHairline',
      'accent',
      'accentContent',
    ];
    for (const [key, ed] of Object.entries(editions)) {
      check(typeof ed.isDark === 'boolean', `Missing boolean isDark on color.editions.${key}`);
      check(typeof ed.followsSystem === 'boolean', `Missing boolean followsSystem on color.editions.${key}`);
      for (const field of editionColorFields) {
        check(
          typeof ed[field] === 'string' && hexRe.test(ed[field]),
          `Invalid hex color at color.editions.${key}.${field}: ${ed[field]}`
        );
      }
      check(Array.isArray(ed.stripe), `Missing stripe array at color.editions.${key}.stripe`);
      if (Array.isArray(ed.stripe)) {
        for (const [idx, s] of ed.stripe.entries()) {
          check(
            typeof s === 'string' && hexRe.test(s),
            `Invalid hex color at color.editions.${key}.stripe[${idx}]: ${s}`
          );
        }
      }
    }

    // Validate typography roles
    const expectedTypeRoles = ['display', 'headline', 'title', 'body', 'label', 'monoMeta'];
    for (const role of expectedTypeRoles) {
      const def = tokens.typography?.scale?.[role];
      check(Boolean(def), `Missing typography.scale.${role}`);
      if (def) {
        check(typeof def.sizeSp === 'number' && def.sizeSp > 0, `Invalid sizeSp on typography.scale.${role}`);
        check(typeof def.lineHeightSp === 'number' && def.lineHeightSp >= def.sizeSp, `Invalid lineHeightSp on typography.scale.${role}`);
      }
    }

    // Validate radii & spacing
    for (const key of ['xs', 'sm', 'input', 'card', 'panel', 'pill', 'full']) {
      check(typeof tokens.radiusDp?.[key] === 'number', `Missing radiusDp.${key}`);
    }
    for (const key of ['xs', 'sm', 'md', 'lg', 'xl', 'xxl']) {
      check(typeof tokens.spacingDp?.[key] === 'number', `Missing spacingDp.${key}`);
    }

    // 4. Cross-check DESIGN.md references all primary brand/surface/ink/status hex values
    const designMd = fs.readFileSync(path.join(root, 'DESIGN.md'), 'utf8');
    for (const group of colorGroups) {
      for (const [key, val] of Object.entries(tokens.color[group])) {
        check(
          designMd.includes(val),
          `DESIGN.md does not document color.${group}.${key} (${val})`
        );
      }
    }
  }
}

// 5. Cross-check HARDWARE.md documents verified Charmera VID/PID
const hardwareMdPath = path.join(root, 'docs/HARDWARE.md');
if (fs.existsSync(hardwareMdPath)) {
  const hw = fs.readFileSync(hardwareMdPath, 'utf8');
  check(hw.includes('0x1b3f'), 'docs/HARDWARE.md must document verified USB VID 0x1b3f');
  check(hw.includes('0x8301'), 'docs/HARDWARE.md must document verified USB PID 0x8301');
  check(hw.includes('idx1'), 'docs/HARDWARE.md must document AVI idx1 frame-hold timing');
}

if (errors.length > 0) {
  console.error('Repository validation FAILED:');
  for (const err of errors) {
    console.error(`  ✗ ${err}`);
  }
  process.exit(1);
}

console.log('✓ Repository validation passed (docs, hooks, design tokens, and hardware spec verified).');
