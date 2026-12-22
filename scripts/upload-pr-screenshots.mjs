#!/usr/bin/env node
/**
 * Uploads Before/After UI screenshots for a Pull Request to the orphan `pr-assets` branch
 * so `main` stays completely free of binary PR preview assets.
 *
 * Usage:
 *   node scripts/upload-pr-screenshots.mjs <pr-number> <name=path.png> [<name=path.png> ...]
 *
 * Example:
 *   node scripts/upload-pr-screenshots.mjs 11 \
 *     before-camera.png=/tmp/before/CameraTabPreview.png \
 *     after-camera.png=/tmp/after/CameraTabPreview.png
 */
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import process from 'node:process';

function git(args, cwd) {
  return execFileSync('git', args, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
}

const [prNumber, ...fileSpecs] = process.argv.slice(2);
if (!prNumber || !/^\d+$/.test(prNumber) || fileSpecs.length === 0) {
  console.error('Usage: node scripts/upload-pr-screenshots.mjs <pr-number> <dest-name.png=source-path.png> ...');
  process.exit(1);
}

const repoRoot = git(['rev-parse', '--show-toplevel'], process.cwd());
const remoteUrl = git(['remote', 'get-url', 'origin'], repoRoot);
const repoMatch = remoteUrl.match(/github\.com[:/]([^/]+\/[^/.]+?)(?:\.git)?$/);
if (!repoMatch) {
  console.error(`Could not parse GitHub owner/repo from origin URL: ${remoteUrl}`);
  process.exit(1);
}
const repoSlug = repoMatch[1];

const files = fileSpecs.map((spec) => {
  const eq = spec.indexOf('=');
  if (eq === -1) {
    const abs = path.resolve(spec);
    return { destName: path.basename(abs), srcPath: abs };
  }
  const destName = spec.slice(0, eq).trim();
  const srcPath = path.resolve(spec.slice(eq + 1).trim());
  return { destName, srcPath };
});

for (const f of files) {
  if (!fs.existsSync(f.srcPath)) {
    console.error(`Screenshot file not found: ${f.srcPath}`);
    process.exit(1);
  }
  if (!/^[A-Za-z0-9._-]+\.(png|jpg|jpeg|webp)$/i.test(f.destName)) {
    console.error(`Invalid destination filename (use alphanumeric/._- ending in .png/.jpg/.webp): ${f.destName}`);
    process.exit(1);
  }
}

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'charmera-pr-assets-'));
try {
  // Check if origin/pr-assets exists
  let remoteHasBranch = false;
  try {
    const lsRemote = git(['ls-remote', '--heads', 'origin', 'pr-assets'], repoRoot);
    remoteHasBranch = lsRemote.length > 0;
  } catch {
    remoteHasBranch = false;
  }

  if (remoteHasBranch) {
    git(['fetch', 'origin', 'pr-assets'], repoRoot);
    git(['worktree', 'add', '--detach', tmpDir, 'FETCH_HEAD'], repoRoot);
  } else {
    git(['worktree', 'add', '--orphan', '-b', 'pr-assets', tmpDir], repoRoot);
    // Clean any tracked files from orphan index
    try {
      git(['rm', '-rf', '.'], tmpDir);
    } catch {
      // empty orphan index
    }
  }

  const prFolder = path.join(tmpDir, `pr-${prNumber}`);
  fs.mkdirSync(prFolder, { recursive: true });

  const uploadedUrls = [];
  for (const f of files) {
    const targetPath = path.join(prFolder, f.destName);
    fs.copyFileSync(f.srcPath, targetPath);
    uploadedUrls.push({
      name: f.destName,
      url: `https://github.com/${repoSlug}/blob/pr-assets/pr-${prNumber}/${f.destName}?raw=true`,
    });
  }

  git(['add', `pr-${prNumber}`], tmpDir);
  const status = git(['status', '--porcelain'], tmpDir);
  if (status.length > 0) {
    git(['commit', '-m', `chore(pr-assets): add before/after UI screenshots for PR #${prNumber}`], tmpDir);
    git(['push', 'origin', 'HEAD:refs/heads/pr-assets'], tmpDir);
    console.log(`✓ Pushed ${files.length} screenshot(s) to origin/pr-assets under pr-${prNumber}/`);
  } else {
    console.log(`ℹ Screenshots in pr-${prNumber}/ are already up to date on origin/pr-assets.`);
  }

  console.log('\nEmbed URLs (work in both public & private GitHub PR descriptions):');
  for (const item of uploadedUrls) {
    console.log(`  - ${item.name}: ${item.url}`);
  }
} finally {
  try {
    git(['worktree', 'remove', '--force', tmpDir], repoRoot);
    git(['worktree', 'prune'], repoRoot);
  } catch {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}
