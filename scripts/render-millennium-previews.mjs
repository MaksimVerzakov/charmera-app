#!/usr/bin/env node
//
// Draws the still pictures of the Millennium cameras (picker thumbnail, header icon, preview frame)
// from the same meshes, textures and shaders as the live OpenGL camera in the app, using WebGL in
// headless Chromium. Works on any system; needs Node, Playwright with Chromium, and an Android build.
//
// The 1987 pictures come from scripts/render-charmera-turntable.swift instead.
//
// Usage:
//   node scripts/render-millennium-previews.mjs                 write the app's WebP files
//   node scripts/render-millennium-previews.mjs --sheet x.png   also save every design at many angles
//   node scripts/render-millennium-previews.mjs --scenes <dir>  reuse scenes exported earlier
//
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';

const { chromium } = createRequire(import.meta.url)('playwright');
const repoRoot = resolve(import.meta.dirname, '..');
const assetsDir = join(repoRoot, 'apps/android/app/src/main/assets/charmera_3d');
const option = (name) => {
  const i = process.argv.indexOf(name);
  return i > 0 ? process.argv[i + 1] : undefined;
};

let scenesDir = option('--scenes');
if (!scenesDir) {
  scenesDir = mkdtempSync(join(tmpdir(), 'charmera-scenes-'));
  execFileSync(
    './gradlew',
    [':app:testDebugUnitTest', '--tests', '*CharmeraSceneExport', '--rerun', '--console=plain', '-q'],
    { cwd: join(repoRoot, 'apps/android'), env: { ...process.env, CHARMERA_SCENE_DIR: scenesDir }, stdio: 'inherit' },
  );
}

const readText = (path) => readFileSync(join(scenesDir, path), 'utf8');
const readImage = (path) => {
  const file = join(scenesDir, path);
  return existsSync(file) ? `data:image/png;base64,${readFileSync(file).toString('base64')}` : null;
};
const millennium = JSON.parse(readText('editions.json'));

// Cameras of render-charmera-turntable.swift, so both series are framed alike
const studio = { fov: 23, eye: [0, 2.35, 12.2], target: [0, -0.06, 0] };
const views = {
  frame_08: { ...studio, width: 560, height: 350, yaw: 0, pitch: 1.5, quality: 0.82 },
  thumb: { ...studio, width: 220, height: 140, yaw: 14, pitch: 2.5, quality: 0.86 },
  front: { ortho: 1.78, eye: [0, 0.06, 12], target: [0, 0.06, 0], width: 220, height: 120, yaw: 0, pitch: 0, quality: 0.88 },
};

const browser = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage();
page.on('console', (message) => console.log(message.text()));
page.on('pageerror', (error) => { throw error; });
await page.evaluate(setUpRenderer, { vertex: readText('vertex.glsl'), fragment: readText('fragment.glsl') });

async function loadEdition(key) {
  const textures = {};
  for (const slot of ['FRONT', 'RIGHT', 'LEFT', 'TOP', 'PCB']) textures[slot] = readImage(`${key}/${slot}.png`);
  textures.SHADOW = readImage('SHADOW.png');
  await page.evaluate((scene) => globalThis.loadScene(scene), { parts: JSON.parse(readText(`${key}/parts.json`)), textures });
}
const toBuffer = (dataUrl) => Buffer.from(dataUrl.slice(dataUrl.indexOf(',') + 1), 'base64');

for (const key of millennium) {
  await loadEdition(key);
  mkdirSync(join(assetsDir, key), { recursive: true });
  for (const [name, view] of Object.entries(views)) {
    const webp = await page.evaluate((v) => globalThis.draw(v, 'image/webp'), view);
    writeFileSync(join(assetsDir, key, `${name}.webp`), toBuffer(webp));
  }
  console.log(`✓ ${key}`);
}

const sheetPath = option('--sheet');
if (sheetPath) {
  // The app's own camera, at tilts across the range the phone's motion can reach
  const live = { fov: 22, eye: [0, 0.25, 10.6], target: [0, -0.04, 0], width: 420, height: 230, movingShadow: true };
  const tilts = [[-24, -10], [-12, 8], [0, 0], [10, 14], [18, -6], [28, 10]];
  const rows = [];
  for (const key of (option('--only') ?? millennium.join(',')).split(',')) {
    await loadEdition(key);
    const row = [];
    for (const [yaw, pitch] of tilts) row.push(await page.evaluate((v) => globalThis.draw(v, 'image/png'), { ...live, yaw, pitch }));
    rows.push(row);
  }
  writeFileSync(sheetPath, toBuffer(await page.evaluate((r) => globalThis.joinRows(r), rows)));
  console.log(`✓ ${sheetPath}`);
}
await browser.close();

/** Runs in the browser. Mirrors `CharmeraGlController.drawFrame`. */
function setUpRenderer({ vertex, fragment }) {
  const SUPERSAMPLE = 3;
  const canvas = document.createElement('canvas');
  const gl = canvas.getContext('webgl2', { alpha: true, antialias: true, premultipliedAlpha: true, preserveDrawingBuffer: true });
  const program = gl.createProgram();
  for (const [type, source] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, fragment]]) {
    const shader = gl.createShader(type);
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(shader));
    gl.attachShader(program, shader);
  }
  gl.linkProgram(program);
  gl.useProgram(program);
  const uniform = (name) => gl.getUniformLocation(program, name);

  const radians = (degrees) => (degrees * Math.PI) / 180;
  const multiply = (a, b) => {
    const out = new Float32Array(16);
    for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) for (let k = 0; k < 4; k++) out[c * 4 + r] += a[k * 4 + r] * b[c * 4 + k];
    return out;
  };
  const rotateX = (d) => { const c = Math.cos(radians(d)), s = Math.sin(radians(d)); return [1, 0, 0, 0, 0, c, s, 0, 0, -s, c, 0, 0, 0, 0, 1]; };
  const rotateY = (d) => { const c = Math.cos(radians(d)), s = Math.sin(radians(d)); return [c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1]; };
  const translate = (x, y, z) => [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, x, y, z, 1];
  const projection = ({ fov, ortho, width, height }) => {
    const near = 1, far = 40, aspect = width / height;
    if (ortho) return [1 / (ortho * aspect), 0, 0, 0, 0, 1 / ortho, 0, 0, 0, 0, -2 / (far - near), 0, 0, 0, -(far + near) / (far - near), 1];
    const f = 1 / Math.tan(radians(fov) / 2);
    return [f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) / (near - far), -1, 0, 0, (2 * far * near) / (near - far), 0];
  };
  // Every camera here stays in the x = 0 plane, so looking at the target is a tilt around X
  const lookAt = ({ eye, target }) => multiply(
    rotateX((Math.atan2(eye[1] - target[1], eye[2] - target[2]) * 180) / Math.PI),
    translate(-eye[0], -eye[1], -eye[2]),
  );

  let parts = [];
  let textures = {};
  globalThis.loadScene = async (scene) => {
    for (const part of parts) { gl.deleteBuffer(part.vbo); gl.deleteBuffer(part.ibo); }
    Object.values(textures).forEach((texture) => gl.deleteTexture(texture));
    textures = {};
    for (const [slot, url] of Object.entries(scene.textures)) {
      if (!url) continue;
      const image = new Image();
      image.src = url;
      await image.decode();
      textures[slot] = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, textures[slot]);
      // Android hands premultiplied bitmaps to OpenGL
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, image);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    }
    parts = scene.parts.map((part) => {
      const vbo = gl.createBuffer(), ibo = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(part.vertices), gl.STATIC_DRAW);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
      gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(part.indices), gl.STATIC_DRAW);
      return { ...part, vbo, ibo };
    });
  };

  globalThis.draw = (view, type) => {
    const { width, height, yaw, pitch } = view;
    canvas.width = width * SUPERSAMPLE;
    canvas.height = height * SUPERSAMPLE;
    gl.viewport(0, 0, canvas.width, canvas.height);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.depthMask(true);
    gl.clearColor(0, 0, 0, 0);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.uniform3fv(uniform('uCameraPos'), view.eye);
    gl.uniform1i(uniform('uTex'), 0);

    const camera = multiply(projection(view), lookAt(view));
    const tilt = multiply(rotateX(pitch), rotateY(yaw));
    const shadowTilt = view.movingShadow
      ? multiply(translate(-yaw * 0.012, 0, 0), multiply(rotateX(pitch * 0.45), rotateY(yaw * 0.55)))
      : translate(0, 0, 0);
    for (const part of parts) {
      if (part.pass === 0 && view.ortho) continue; // the header icon has no shadow
      const model = part.pass === 0 ? shadowTilt : tilt;
      if (part.holePunch) {
        gl.disable(gl.BLEND);
        gl.depthFunc(gl.ALWAYS);
        gl.depthRange(1, 1);
      }
      gl.depthMask(part.holePunch || part.depthWrite);
      if (part.cullFrontFaces) { gl.enable(gl.CULL_FACE); gl.cullFace(gl.FRONT); } else gl.disable(gl.CULL_FACE);
      const texture = textures[part.slot];
      if (texture) gl.bindTexture(gl.TEXTURE_2D, texture);
      gl.uniform1i(uniform('uUseTexture'), texture ? 1 : 0);
      gl.uniformMatrix4fv(uniform('uMvp'), false, multiply(camera, model));
      gl.uniformMatrix4fv(uniform('uModel'), false, new Float32Array(model));
      gl.uniform3fv(uniform('uBaseColor'), part.color);
      gl.uniform1f(uniform('uRoughness'), part.roughness);
      gl.uniform1f(uniform('uMetalness'), part.metalness);
      gl.uniform1f(uniform('uClearCoat'), part.clearCoat);
      gl.uniform1f(uniform('uFresnel'), part.fresnel);
      gl.uniform1f(uniform('uReflection'), part.reflection);
      gl.uniform1f(uniform('uAlpha'), part.alpha);
      gl.uniform1i(uniform('uUnlit'), part.unlit ? 1 : 0);
      gl.uniform1i(uniform('uHolePunch'), part.holePunch ? 1 : 0);
      gl.bindBuffer(gl.ARRAY_BUFFER, part.vbo);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, part.ibo);
      [[3, 0], [3, 12], [2, 24]].forEach(([size, offset], i) => {
        gl.enableVertexAttribArray(i);
        gl.vertexAttribPointer(i, size, gl.FLOAT, false, 32, offset);
      });
      gl.drawElements(gl.TRIANGLES, part.indices.length, gl.UNSIGNED_SHORT, 0);
      if (part.holePunch) {
        gl.depthRange(0, 1);
        gl.depthFunc(gl.LEQUAL);
        gl.enable(gl.BLEND);
      }
    }

    const out = new OffscreenCanvas(width, height);
    const context = out.getContext('2d');
    context.imageSmoothingQuality = 'high';
    context.drawImage(canvas, 0, 0, width, height);
    const visible = document.createElement('canvas');
    visible.width = width;
    visible.height = height;
    visible.getContext('2d').drawImage(out, 0, 0);
    return visible.toDataURL(type, view.quality);
  };

  globalThis.joinRows = async (rows) => {
    const images = await Promise.all(rows.map((row) => Promise.all(row.map(async (url) => {
      const image = new Image();
      image.src = url;
      await image.decode();
      return image;
    }))));
    const { width, height } = images[0][0];
    const sheet = document.createElement('canvas');
    sheet.width = width * images[0].length;
    sheet.height = height * images.length;
    const context = sheet.getContext('2d');
    context.fillStyle = 'white';
    context.fillRect(0, 0, sheet.width, sheet.height);
    images.forEach((row, y) => row.forEach((image, x) => context.drawImage(image, x * width, y * height)));
    return sheet.toDataURL('image/png');
  };
}
