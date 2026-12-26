
/* =====================================================================
   MAIN THREAD
   Sections:  PLY PARSER / SPLAT PREVIEW / VIEWER & MATERIALS /
              PIPELINE (construct, unwrap, bake, quads) / EXPORTERS / UI
   ===================================================================== */
'use strict';
const $ = s => document.querySelector(s);
const SH_C0 = 0.28209479177387814;
const clamp01 = v => v < 0 ? 0 : v > 1 ? 1 : v;
const fmt = n => n.toLocaleString('en-US');

const state = {
  file: null, data: null,           // parsed PLY
  splats: null,                     // splats in centred coordinates
  mesh: null,                       // constructed triangle mesh
  uv: null,                         // {uvs, chart, islands, coverage}
  tex: null,                        // {canvas, texture, W, H}
  quad: null,                       // {faces, quads, tex}
  showQuad: false, view: 'before', busy: false
};

/* ================= PLY PARSER ================= */
const PLY_TYPES = { char: ['Int8', 1], int8: ['Int8', 1], uchar: ['Uint8', 1], uint8: ['Uint8', 1], short: ['Int16', 2], int16: ['Int16', 2],
  ushort: ['Uint16', 2], uint16: ['Uint16', 2], int: ['Int32', 4], int32: ['Int32', 4], uint: ['Uint32', 4], uint32: ['Uint32', 4],
  float: ['Float32', 4], float32: ['Float32', 4], double: ['Float64', 8], float64: ['Float64', 8] };

function parsePLY(buffer) {
  const bytes = new Uint8Array(buffer);
  const head = new TextDecoder('latin1').decode(bytes.subarray(0, Math.min(bytes.length, 65536)));
  const end = head.match(/end_header[ \t]*\r?\n/);
  if (!head.startsWith('ply') || !end) throw new Error('Invalid PLY: the header is missing or incomplete.');
  const headerLen = end.index + end[0].length;
  let format = null; const elements = [];
  for (const line of head.slice(0, end.index).split(/\r?\n/)) {
    const p = line.trim().split(/\s+/);
    if (p[0] === 'format') format = p[1];
    else if (p[0] === 'element') elements.push({ name: p[1], count: +p[2], props: [] });
    else if (p[0] === 'property' && elements.length) {
      const el = elements[elements.length - 1];
      if (p[1] === 'list') el.props.push({ name: p[4], list: true, countType: PLY_TYPES[p[2]], type: PLY_TYPES[p[3]] });
      else el.props.push({ name: p[2], type: PLY_TYPES[p[1]] });
      const pr = el.props[el.props.length - 1];
      if (!pr.type || (pr.list && !pr.countType)) throw new Error('Invalid PLY: unknown property type in "' + line + '".');
    }
  }
  if (!['ascii', 'binary_little_endian', 'binary_big_endian'].includes(format)) throw new Error('Invalid PLY: unsupported format "' + format + '".');
  const ascii = format === 'ascii', little = format === 'binary_little_endian';
  const view = new DataView(buffer);
  let offset = headerLen;
  let tokens = null, ti = 0;
  if (ascii) tokens = new TextDecoder().decode(bytes.subarray(headerLen)).split(/\s+/).filter(s => s.length);
  const read = type => {
    if (ascii) { if (ti >= tokens.length) throw new Error('Invalid PLY: file ends early.'); return +tokens[ti++]; }
    if (offset + type[1] > buffer.byteLength) throw new Error('Invalid PLY: file ends early.');
    const v = view['get' + type[0]](offset, little); offset += type[1]; return v;
  };
  const out = { columns: {}, types: {}, count: 0, faces: [] };
  for (const el of elements) {
    if (el.name === 'vertex') {
      out.count = el.count;
      const cols = el.props.map(p => p.list ? null : new Float32Array(el.count));
      el.props.forEach((p, i) => { if (!p.list) { out.columns[p.name] = cols[i]; out.types[p.name] = p.type[0]; } });
      for (let v = 0; v < el.count; v++) for (let i = 0; i < el.props.length; i++) {
        const p = el.props[i];
        if (p.list) { const n = read(p.countType); for (let k = 0; k < n; k++) read(p.type); } else cols[i][v] = read(p.type);
      }
    } else {
      for (let v = 0; v < el.count; v++) for (const p of el.props) {
        if (!p.list) { read(p.type); continue; }
        const n = read(p.countType), a = [];
        for (let k = 0; k < n; k++) a.push(read(p.type));
        if (el.name === 'face' && /vertex_ind/.test(p.name)) for (let k = 1; k + 1 < a.length; k++) out.faces.push(a[0], a[k], a[k + 1]);
      }
    }
  }
  if (!out.count) throw new Error('No splats or vertices found in this PLY.');
  if (!out.columns.x || !out.columns.y || !out.columns.z) throw new Error('Invalid PLY: vertices have no x, y, z.');
  return out;
}

/* Convert parsed columns into splat arrays. Meshes and point clouds become surfels,
   so construction and baking use one code path. */
function toSplats(d) {
  const c = d.columns;
  const gaussian = !!(c.f_dc_0 && c.scale_0 && c.rot_0 && c.opacity);
  const finite = i => Number.isFinite(c.x[i]) && Number.isFinite(c.y[i]) && Number.isFinite(c.z[i]);
  const colorScale = name => d.types[name] === 'Uint8' ? 1 / 255 : d.types[name] === 'Uint16' ? 1 / 65535 : 1;
  const rgb = c.red ? ['red', 'green', 'blue'] : c.r ? ['r', 'g', 'b'] : null;
  const vcol = i => rgb ? rgb.map(n => clamp01(c[n][i] * colorScale(n))) : [0.7, 0.7, 0.7];
  const P = [], Q = [], S = [], A = [], C = [];
  const push = (p, q, s, a, col) => { P.push(...p); Q.push(...q); S.push(...s); A.push(a); C.push(...col); };
  if (gaussian) {
    for (let i = 0; i < d.count; i++) {
      if (!finite(i)) continue;
      const q = [c.rot_0[i], c.rot_1[i], c.rot_2[i], c.rot_3[i]];
      const l = Math.hypot(...q) || 1;
      push([c.x[i], c.y[i], c.z[i]], q.map(v => v / l), [Math.exp(c.scale_0[i]), Math.exp(c.scale_1[i]), Math.exp(c.scale_2[i])],
        1 / (1 + Math.exp(-c.opacity[i])), [c.f_dc_0[i], c.f_dc_1[i], c.f_dc_2[i]].map(v => clamp01(0.5 + SH_C0 * v)));
    }
  } else if (d.faces.length) {
    const T = d.faces, V = i => [c.x[i], c.y[i], c.z[i]];
    let total = 0; const areas = [];
    for (let t = 0; t < T.length; t += 3) {
      if (T[t] >= d.count || T[t+1] >= d.count || T[t+2] >= d.count) throw new Error('Invalid PLY: a face points past the vertex list.');
      const a = V(T[t]), b = V(T[t+1]), e = V(T[t+2]);
      const u = [b[0]-a[0], b[1]-a[1], b[2]-a[2]], v = [e[0]-a[0], e[1]-a[1], e[2]-a[2]];
      const n = [u[1]*v[2]-u[2]*v[1], u[2]*v[0]-u[0]*v[2], u[0]*v[1]-u[1]*v[0]];
      const l = Math.hypot(...n); areas.push([l / 2, n.map(x => x / (l || 1))]); total += l / 2;
    }
    const N = 250000, spacing = Math.sqrt(total / N);
    let carry = 0;
    areas.forEach(([ar, n], f) => {
      carry += ar / total * N;
      const k = Math.floor(carry); carry -= k;
      // rotation taking the local z axis onto the face normal
      let q = n[2] < -0.9999 ? [0, 1, 0, 0] : [1 + n[2], -n[1], n[0], 0];
      const ql = Math.hypot(...q); q = q.map(x => x / ql);
      const ids = [T[f*3], T[f*3+1], T[f*3+2]], vs = ids.map(V), cs = ids.map(vcol);
      for (let j = 0; j < k; j++) {
        const r1 = Math.sqrt((j + 0.5) / k), r2 = (j * 0.618034 + 0.13) % 1;
        const w = [1 - r1, r1 * (1 - r2), r1 * r2];
        const mix = arr => [0, 1, 2].map(x => arr[0][x]*w[0] + arr[1][x]*w[1] + arr[2][x]*w[2]);
        push(mix(vs), q, [spacing, spacing, spacing * 0.15], 0.98, mix(cs));
      }
    });
  } else {
    let mn = [Infinity, Infinity, Infinity], mx = [-Infinity, -Infinity, -Infinity];
    for (let i = 0; i < d.count; i++) if (finite(i)) [c.x[i], c.y[i], c.z[i]].forEach((v, k) => { mn[k] = Math.min(mn[k], v); mx[k] = Math.max(mx[k], v); });
    const s = 1.2 * Math.max(mx[0]-mn[0], mx[1]-mn[1], mx[2]-mn[2]) / Math.sqrt(d.count);
    for (let i = 0; i < d.count; i++) if (finite(i)) push([c.x[i], c.y[i], c.z[i]], [1, 0, 0, 0], [s, s, s], 0.95, vcol(i));
  }
  if (!A.length) throw new Error('No splats found in this PLY.');
  return { gaussian, kind: gaussian ? 'Gaussian splat' : d.faces.length ? 'Mesh (vertex colour)' : 'Point cloud',
    splats: { n: A.length, pos: Float32Array.from(P), quat: Float32Array.from(Q), scale: Float32Array.from(S), alpha: Float32Array.from(A), color: Float32Array.from(C) } };
}

/* ================= VIEWER ================= */
let renderer, scene, camera, controls, splatObj = null, origMesh = null, meshGroup = null, wireObj = null, solidObj = null;
let needSort = true; const lastDir = new THREE.Vector3();

function initViewer() {
  const vp = $('#viewport');
  renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.setClearColor(0x16181d);
  vp.appendChild(renderer.domElement);
  scene = new THREE.Scene();
  camera = new THREE.PerspectiveCamera(45, 1, 0.001, 1000);
  camera.position.set(0, 0.3, 2.5);
  controls = new THREE.OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true; controls.dampingFactor = 0.12;
  const resize = () => {
    const w = vp.clientWidth || 1, h = vp.clientHeight || 1;
    renderer.setSize(w, h); camera.aspect = w / h; camera.updateProjectionMatrix(); needSort = true;
  };
  new ResizeObserver(resize).observe(vp); resize();
  (function loop() {
    requestAnimationFrame(loop);
    controls.update();
    if (splatObj && splatObj.visible) sortSplats();
    renderer.render(scene, camera);
  })();
}

/* ---------------- SPLAT PREVIEW (instanced anisotropic Gaussians) ---------------- */
const SPLAT_VS = `
attribute vec3 center; attribute vec4 rgba; attribute vec3 covA; attribute vec3 covB;
uniform vec2 viewport;
varying vec4 vColor; varying vec2 vUv;
void main(){
  vec4 cam = modelViewMatrix * vec4(center, 1.0);
  vec4 clip = projectionMatrix * cam;
  if (cam.z > -0.001 || abs(clip.x) > 1.4*clip.w || abs(clip.y) > 1.4*clip.w) { gl_Position = vec4(0.0,0.0,2.0,1.0); return; }
  mat3 V = mat3(covA.x, covA.y, covA.z,  covA.y, covB.x, covB.y,  covA.z, covB.y, covB.z);
  float fx = projectionMatrix[0][0]*viewport.x*0.5, fy = projectionMatrix[1][1]*viewport.y*0.5;
  mat3 J = mat3(fx/cam.z, 0.0, -fx*cam.x/(cam.z*cam.z),  0.0, fy/cam.z, -fy*cam.y/(cam.z*cam.z),  0.0, 0.0, 0.0);
  mat3 W = transpose3(mat3(modelViewMatrix)) * J;
  mat3 c = transpose3(W) * V * W;
  float a = c[0][0] + 0.25, b = c[0][1], d = c[1][1] + 0.25;
  float mid = (a + d)*0.5, rad = length(vec2((a - d)*0.5, b));
  float l1 = mid + rad, l2 = max(mid - rad, 0.1);
  vec2 dir = abs(b) < 1e-6 ? (a >= d ? vec2(1.0,0.0) : vec2(0.0,1.0)) : normalize(vec2(b, l1 - a));
  vec2 major = min(sqrt(l1)*2.83, 1024.0)*dir, minor = min(sqrt(l2)*2.83, 1024.0)*vec2(dir.y, -dir.x);
  vec2 offset = position.x*major + position.y*minor;
  gl_Position = vec4(clip.xy/clip.w + offset*2.0/viewport, clip.z/clip.w, 1.0);
  vColor = rgba; vUv = position.xy;
}`;
const SPLAT_FS = `
precision highp float;
varying vec4 vColor; varying vec2 vUv;
void main(){
  float r = dot(vUv, vUv);
  if (r > 1.0) discard;
  float a = vColor.a * exp(-4.0*r);
  if (a < 0.004) discard;
  gl_FragColor = vec4(vColor.rgb*a, a);
}`;

function buildSplatObject(S) {
  const n = S.n, data = new Float32Array(n * 13);
  for (let i = 0; i < n; i++) {
    const w = S.quat[i*4], x = S.quat[i*4+1], y = S.quat[i*4+2], z = S.quat[i*4+3];
    const R = [1-2*(y*y+z*z), 2*(x*y-w*z), 2*(x*z+w*y), 2*(x*y+w*z), 1-2*(x*x+z*z), 2*(y*z-w*x), 2*(x*z-w*y), 2*(y*z+w*x), 1-2*(x*x+y*y)];
    const cov = [0, 0, 0, 0, 0, 0];
    for (let k = 0; k < 3; k++) {
      const s2 = S.scale[i*3+k] ** 2, a = R[k], b = R[3+k], c = R[6+k];
      cov[0] += a*a*s2; cov[1] += a*b*s2; cov[2] += a*c*s2; cov[3] += b*b*s2; cov[4] += b*c*s2; cov[5] += c*c*s2;
    }
    data.set([S.pos[i*3], S.pos[i*3+1], S.pos[i*3+2], S.color[i*3], S.color[i*3+1], S.color[i*3+2], S.alpha[i], ...cov], i * 13);
  }
  const geo = new THREE.InstancedBufferGeometry();
  geo.setAttribute('position', new THREE.Float32BufferAttribute([-1,-1,0, 1,-1,0, 1,1,0, -1,1,0], 3));
  geo.setIndex([0,1,2, 0,2,3]);
  const inter = new THREE.InstancedInterleavedBuffer(data.slice(), 13);
  inter.setUsage(THREE.DynamicDrawUsage);
  [['center', 3, 0], ['rgba', 4, 3], ['covA', 3, 7], ['covB', 3, 10]].forEach(([name, size, off]) => geo.setAttribute(name, new THREE.InterleavedBufferAttribute(inter, size, off)));
  geo.instanceCount = n;
  const mat = new THREE.ShaderMaterial({
    vertexShader: 'mat3 transpose3(mat3 m){ return mat3(m[0][0],m[1][0],m[2][0], m[0][1],m[1][1],m[2][1], m[0][2],m[1][2],m[2][2]); }\n' + SPLAT_VS,
    fragmentShader: SPLAT_FS, uniforms: { viewport: { value: new THREE.Vector2(1, 1) } },
    transparent: true, depthTest: false, depthWrite: false, side: THREE.DoubleSide,
    blending: THREE.CustomBlending, blendSrc: THREE.OneFactor, blendDst: THREE.OneMinusSrcAlphaFactor
  });
  const mesh = new THREE.Mesh(geo, mat);
  mesh.frustumCulled = false;
  mesh.onBeforeRender = r => r.getDrawingBufferSize(mat.uniforms.viewport.value);
  mesh.userData = { source: data, inter, pos: S.pos, keys: new Int32Array(n), order: new Int32Array(n) };
  return mesh;
}
/* back-to-front counting sort, only when the view direction changes */
function sortSplats() {
  const dir = camera.getWorldDirection(new THREE.Vector3());
  if (!needSort && dir.distanceTo(lastDir) < 0.03) return;
  needSort = false; lastDir.copy(dir);
  const { source, inter, pos, keys, order } = splatObj.userData, n = keys.length;
  let min = Infinity, max = -Infinity;
  const depth = new Float32Array(n);
  for (let i = 0; i < n; i++) { const d = pos[i*3]*dir.x + pos[i*3+1]*dir.y + pos[i*3+2]*dir.z; depth[i] = d; if (d < min) min = d; if (d > max) max = d; }
  const bins = new Int32Array(65536), k = 65535 / (max - min || 1);
  for (let i = 0; i < n; i++) { keys[i] = (max - depth[i]) * k | 0; bins[keys[i]]++; }
  for (let i = 1; i < 65536; i++) bins[i] += bins[i-1];
  for (let i = n - 1; i >= 0; i--) order[--bins[keys[i]]] = i;
  const out = inter.array;
  for (let i = 0; i < n; i++) { const s = order[i] * 13, o = i * 13; for (let j = 0; j < 13; j++) out[o+j] = source[s+j]; }
  inter.needsUpdate = true;
}

/* ---------------- INSPECTION MATERIALS ---------------- */
function makeMatcap(kind) {
  const size = 256, cv = document.createElement('canvas'); cv.width = cv.height = size;
  const g = cv.getContext('2d'), img = g.createImageData(size, size);
  const P = { grey: { base: [150,150,155], sky: 80, spec: 45, pow: 18, rim: 18 }, warm: { base: [178,112,86], sky: 75, spec: 55, pow: 22, rim: 30 },
    metal: { base: [105,115,130], sky: 90, spec: 220, pow: 60, rim: 90 }, jade: { base: [70,150,115], sky: 70, spec: 160, pow: 40, rim: 60 } }[kind];
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
    let nx = x / (size-1) * 2 - 1, ny = 1 - y / (size-1) * 2;
    const r = Math.hypot(nx, ny); if (r > 1) { nx /= r; ny /= r; }
    const nz = Math.sqrt(Math.max(0, 1 - nx*nx - ny*ny));
    const diff = Math.max(0, -0.4*nx + 0.6*ny + 0.69*nz);
    const spec = Math.pow(Math.max(0, -0.22*nx + 0.36*ny + 0.9*nz), P.pow);
    const rim = Math.pow(1 - nz, 2.5);
    const band = kind === 'metal' ? 0.28 * Math.sin(ny * 6.5) : 0;
    const o = (y * size + x) * 4;
    for (let k = 0; k < 3; k++) img.data[o+k] = Math.max(0, Math.min(255, P.base[k] * (0.32 + 0.85 * diff + band) + P.spec * spec + P.rim * rim));
    img.data[o+3] = 255;
  }
  g.putImageData(img, 0, 0);
  const t = new THREE.CanvasTexture(cv); return t;
}
const matcaps = {};
const meshMaterial = new THREE.ShaderMaterial({
  extensions: { derivatives: true },
  uniforms: { mode: { value: 0 }, flatShade: { value: 0 }, cavity: { value: 0 }, map: { value: null }, matcap: { value: null } },
  vertexShader: `
    attribute float curv; attribute vec3 vcolor;
    varying vec3 vN; varying vec3 vPos; varying vec2 vUv; varying vec3 vCol; varying float vCurv;
    void main(){ vec4 p = modelViewMatrix*vec4(position,1.0); vPos = p.xyz; vN = normalMatrix*normal; vUv = uv; vCol = vcolor; vCurv = curv; gl_Position = projectionMatrix*p; }`,
  fragmentShader: `
    uniform int mode; uniform int flatShade; uniform int cavity; uniform sampler2D map; uniform sampler2D matcap;
    varying vec3 vN; varying vec3 vPos; varying vec2 vUv; varying vec3 vCol; varying float vCurv;
    void main(){
      vec3 n = flatShade == 1 ? normalize(cross(dFdx(vPos), dFdy(vPos))) : normalize(vN) * (gl_FrontFacing ? 1.0 : -1.0);
      vec3 col;
      if (mode == 0) col = texture2D(map, vUv).rgb;
      else if (mode == 1) {
        float key = max(dot(n, normalize(vec3(0.5,0.7,0.6))), 0.0), fill = max(dot(n, normalize(vec3(-0.7,0.1,0.4))), 0.0);
        float spec = pow(max(dot(reflect(normalize(vPos), n), normalize(vec3(0.4,0.6,0.7))), 0.0), 24.0);
        col = vec3(0.62) * (0.28 + 0.66*key + 0.22*fill + 0.08*n.y) + 0.08*spec;
      } else if (mode == 2) {
        vec3 v = normalize(vPos), x = normalize(vec3(-v.z, 0.0, v.x)), y = cross(v, x);
        col = texture2D(matcap, vec2(dot(x, n), dot(y, n)) * 0.495 + 0.5).rgb;
      } else col = vCol;
      if (cavity == 1 && (mode == 1 || mode == 2)) col *= 1.0 - clamp(vCurv*3.2, -0.3, 0.65);
      gl_FragColor = vec4(col, 1.0);
    }`
});
const wireMaterial = new THREE.LineBasicMaterial({ color: 0x0c0d10, transparent: true, opacity: 0.75 });

const view = () => ({ mode: $('#matMode').value, wire: $('#tgWire').classList.contains('on'), over: $('#tgOver').classList.contains('on'),
  smooth: $('#tgSmooth').classList.contains('on'), cavity: $('#tgCavity').classList.contains('on'), cull: $('#tgCull').classList.contains('on') });

function disposeObject(o) {
  if (!o) return;
  o.traverse(c => { if (c.geometry) c.geometry.dispose(); if (c.material && c.material !== meshMaterial && c.material !== wireMaterial) c.material.dispose(); });
  scene.remove(o);
}
/* faces: [{v:[...], src:[triCorner...]}] for quads, or null for the triangle mesh */
function renderGeometry(faces) {
  const m = state.mesh, uvs = state.uv ? state.uv.uvs : null;
  const map = new Map(), pos = [], nor = [], uv = [], col = [], cur = [], index = [], source = [];
  const vert = (v, corner) => {
    const u = uvs ? uvs[corner*2] : 0, w = uvs ? uvs[corner*2+1] : 0;
    const key = v + '_' + u + '_' + w;
    let i = map.get(key);
    if (i === undefined) {
      i = source.length; map.set(key, i); source.push(v);
      pos.push(m.P[v*3], m.P[v*3+1], m.P[v*3+2]); nor.push(m.N[v*3], m.N[v*3+1], m.N[v*3+2]);
      uv.push(u, w); col.push(m.colors[v*3], m.colors[v*3+1], m.colors[v*3+2]); cur.push(m.curv[v]);
    }
    return i;
  };
  const edges = new Set(), line = [];
  const edge = (a, b) => {
    const k = a < b ? a + '_' + b : b + '_' + a;
    if (!edges.has(k)) { edges.add(k); line.push(m.P[a*3], m.P[a*3+1], m.P[a*3+2], m.P[b*3], m.P[b*3+1], m.P[b*3+2]); }
  };
  const list = faces || Array.from({ length: m.T.length / 3 }, (_, t) => ({ v: [m.T[t*3], m.T[t*3+1], m.T[t*3+2]], src: [t*3, t*3+1, t*3+2] }));
  for (const f of list) {
    const ids = f.v.map((v, k) => vert(v, f.src[k]));
    index.push(ids[0], ids[1], ids[2]);
    if (ids.length === 4) index.push(ids[0], ids[2], ids[3]);       // quads split along the original diagonal
    f.v.forEach((v, k) => edge(v, f.v[(k + 1) % f.v.length]));
  }
  return { pos: new Float32Array(pos), nor: new Float32Array(nor), uv: new Float32Array(uv), col: new Float32Array(col), cur: new Float32Array(cur), index: new Uint32Array(index), line: new Float32Array(line) };
}
const activeTex = () => state.showQuad && state.quad ? state.quad.tex : state.tex;
const showDisplaced = () => $('#tgDisp').classList.contains('on') && !!(activeTex() && activeTex().disp);

/* Subdivide every triangle and push the new vertices along the smooth normal by the
   baked height. Vertices that share a position (UV seams) get one averaged height,
   so the displaced surface stays closed. */
function displacedGeometry(faces, disp) {
  const b = renderGeometry(faces), nt = b.index.length / 3;
  const k = Math.max(2, Math.min(4, Math.floor(Math.sqrt(400000 / nt))));
  const perTri = (k + 1) * (k + 2) / 2, total = nt * perTri;
  const pos = new Float32Array(total*3), nor = new Float32Array(total*3), uv = new Float32Array(total*2), col = new Float32Array(total*3), cur = new Float32Array(total);
  const index = new Uint32Array(nt * k * k * 3), weld = new Uint32Array(total), keys = new Map(), sum = [], cnt = [];
  const { h, W, H } = disp;
  const sample = (u, v) => {
    const x = Math.max(0, Math.min(W - 1, u * W - 0.5)), y = Math.max(0, Math.min(H - 1, v * H - 0.5));
    const x0 = x | 0, y0 = y | 0, x1 = Math.min(W - 1, x0 + 1), y1 = Math.min(H - 1, y0 + 1), fx = x - x0, fy = y - y0;
    return (h[y0*W+x0] * (1-fx) + h[y0*W+x1] * fx) * (1-fy) + (h[y1*W+x0] * (1-fx) + h[y1*W+x1] * fx) * fy;
  };
  let v = 0, o = 0;
  for (let t = 0; t < nt; t++) {
    const ids = [b.index[t*3], b.index[t*3+1], b.index[t*3+2]], base = v;
    for (let i = 0; i <= k; i++) for (let j = 0; j <= k - i; j++, v++) {
      const w = [1 - (i + j) / k, i / k, j / k];
      for (let c = 0; c < 3; c++) {
        pos[v*3+c] = b.pos[ids[0]*3+c]*w[0] + b.pos[ids[1]*3+c]*w[1] + b.pos[ids[2]*3+c]*w[2];
        nor[v*3+c] = b.nor[ids[0]*3+c]*w[0] + b.nor[ids[1]*3+c]*w[1] + b.nor[ids[2]*3+c]*w[2];
        col[v*3+c] = b.col[ids[0]*3+c]*w[0] + b.col[ids[1]*3+c]*w[1] + b.col[ids[2]*3+c]*w[2];
      }
      uv[v*2] = b.uv[ids[0]*2]*w[0] + b.uv[ids[1]*2]*w[1] + b.uv[ids[2]*2]*w[2];
      uv[v*2+1] = b.uv[ids[0]*2+1]*w[0] + b.uv[ids[1]*2+1]*w[1] + b.uv[ids[2]*2+1]*w[2];
      cur[v] = b.cur[ids[0]]*w[0] + b.cur[ids[1]]*w[1] + b.cur[ids[2]]*w[2];
      const key = Math.round(pos[v*3]*2e4) + ',' + Math.round(pos[v*3+1]*2e4) + ',' + Math.round(pos[v*3+2]*2e4);
      let id = keys.get(key);
      if (id === undefined) { id = sum.length; keys.set(key, id); sum.push(0); cnt.push(0); }
      weld[v] = id; sum[id] += sample(uv[v*2], uv[v*2+1]); cnt[id]++;
    }
    const at = (i, j) => base + i * (k + 1) - i * (i - 1) / 2 + j;
    for (let i = 0; i < k; i++) for (let j = 0; j < k - i; j++) {
      index[o++] = at(i, j); index[o++] = at(i+1, j); index[o++] = at(i, j+1);
      if (j < k - i - 1) { index[o++] = at(i+1, j); index[o++] = at(i+1, j+1); index[o++] = at(i, j+1); }
    }
  }
  for (let i = 0; i < total; i++) {
    const l = Math.hypot(nor[i*3], nor[i*3+1], nor[i*3+2]) || 1, d = sum[weld[i]] / cnt[weld[i]] / l;
    for (let c = 0; c < 3; c++) pos[i*3+c] += nor[i*3+c] * d;
  }
  const acc = new Float32Array(sum.length * 3);
  for (let t = 0; t < index.length; t += 3) {
    const a = index[t]*3, c = index[t+1]*3, e = index[t+2]*3;
    const ux = pos[c]-pos[a], uy = pos[c+1]-pos[a+1], uz = pos[c+2]-pos[a+2], vx = pos[e]-pos[a], vy = pos[e+1]-pos[a+1], vz = pos[e+2]-pos[a+2];
    const x = uy*vz-uz*vy, y = uz*vx-ux*vz, z = ux*vy-uy*vx;
    for (let q = 0; q < 3; q++) { const w = weld[index[t+q]]*3; acc[w] += x; acc[w+1] += y; acc[w+2] += z; }
  }
  for (let i = 0; i < total; i++) {
    const w = weld[i]*3, l = Math.hypot(acc[w], acc[w+1], acc[w+2]) || 1;
    nor[i*3] = acc[w]/l; nor[i*3+1] = acc[w+1]/l; nor[i*3+2] = acc[w+2]/l;
  }
  return { pos, nor, uv, col, cur, index, line: null };
}

function rebuildMeshView() {
  disposeObject(meshGroup); meshGroup = null;
  if (!state.mesh) return;
  const faces = state.showQuad && state.quad ? state.quad.faces : null;
  const d = showDisplaced() ? displacedGeometry(faces, activeTex().disp) : renderGeometry(faces);
  const g = new THREE.BufferGeometry();
  [['position', d.pos, 3], ['normal', d.nor, 3], ['uv', d.uv, 2], ['vcolor', d.col, 3], ['curv', d.cur, 1]].forEach(([n, a, s]) => g.setAttribute(n, new THREE.BufferAttribute(a, s)));
  g.setIndex(new THREE.BufferAttribute(d.index, 1));
  const lg = d.line ? new THREE.BufferGeometry() : new THREE.WireframeGeometry(g);
  if (d.line) lg.setAttribute('position', new THREE.BufferAttribute(d.line, 3));
  solidObj = new THREE.Mesh(g, meshMaterial);
  wireObj = new THREE.LineSegments(lg, wireMaterial);
  meshGroup = new THREE.Group(); meshGroup.add(solidObj, wireObj); scene.add(meshGroup);
  applyView();
}
function applyView() {
  const v = view(), u = meshMaterial.uniforms;
  const tex = state.showQuad && state.quad ? state.quad.tex : state.tex;
  const hasTex = !!tex, hasDisp = !!(tex && tex.disp);
  $('#matMode option[value="tex"]').disabled = !hasTex;
  $('#matMode option[value="disp"]').disabled = !hasDisp;
  $('#tgDisp').disabled = !hasDisp;
  let mode = v.mode;
  if (mode === 'tex' && !hasTex) mode = 'vcol';
  if (mode === 'disp' && !hasDisp) mode = 'clay';
  u.mode.value = { tex: 0, disp: 0, clay: 1, matcap: 2, vcol: 3 }[mode];
  u.map.value = mode === 'disp' ? tex.disp.texture : tex ? tex.texture : null;
  const mc = $('#matcapSel').value;
  u.matcap.value = matcaps[mc] || (matcaps[mc] = makeMatcap(mc));
  u.flatShade.value = v.smooth ? 0 : 1;
  u.cavity.value = v.cavity ? 1 : 0;
  meshMaterial.side = v.cull ? THREE.FrontSide : THREE.DoubleSide;
  meshMaterial.polygonOffset = true; meshMaterial.polygonOffsetFactor = 1; meshMaterial.polygonOffsetUnits = 1;
  $('#matcapSel').style.display = v.mode === 'matcap' ? '' : 'none';
  const after = state.view === 'after';
  if (meshGroup) {
    meshGroup.visible = after;
    solidObj.visible = !v.wire;
    wireObj.visible = v.wire || v.over;
    wireMaterial.color.set(v.wire ? 0x9fb4ff : 0x0c0d10);
  }
  if (splatObj) splatObj.visible = !after;
  if (origMesh) origMesh.visible = !after;
  $('#btnBefore').classList.toggle('on', !after); $('#btnAfter').classList.toggle('on', after);
  $('#inspect').style.display = after ? '' : 'none';
  needSort = true;
}
function setView(v) {
  if (v === 'after' && !state.mesh) { toast('Click "Construct Model" first. There is no mesh to show yet.', 'warn'); return; }
  state.view = v; applyView();
}

/* ================= PIPELINE ================= */
const WORKER_URL = URL.createObjectURL(new Blob([$('#workerSrc').textContent], { type: 'text/javascript' }));
function makeWorker() {
  const w = new Worker(WORKER_URL);
  let id = 0; const pending = new Map();
  w.onmessage = e => {
    const m = e.data;
    if (m.type === 'progress') { if (w.onProgress) w.onProgress(m.text, m.p); return; }
    const p = pending.get(m.id); if (!p) return;
    pending.delete(m.id);
    m.type === 'done' ? p.resolve(m.result) : p.reject(new Error(m.message));
  };
  w.onerror = e => { pending.forEach(p => p.reject(new Error(e.message || 'Worker failed (out of memory?)'))); pending.clear(); };
  w.call = (cmd, data, transfer) => new Promise((resolve, reject) => { pending.set(++id, { resolve, reject }); w.postMessage(Object.assign({ cmd, id }, data), transfer || []); });
  return w;
}
let mainWorker = null;

function status(text, p) {
  $('#status').textContent = text;
  $('#bar').style.width = p === undefined ? '0%' : Math.round(p * 100) + '%';
  $('#pct').textContent = p === undefined ? '' : Math.round(p * 100) + '%';
}
function toast(msg, type) {
  const t = $('#toast'); t.textContent = msg; t.className = type || '';
  t.style.display = 'block'; clearTimeout(toast.h); toast.h = setTimeout(() => t.style.display = 'none', type === 'err' ? 9000 : 4000);
}
function counts() {
  const s = state.splats, m = state.mesh, q = state.showQuad && state.quad;
  $('#counts').textContent = [s ? fmt(s.n) + ' splats' : '', m ? fmt(m.P.length / 3) + ' verts' : '',
    q ? fmt(q.faces.length) + ' faces' : m ? fmt(m.T.length / 3) + ' tris' : ''].filter(Boolean).join('  ·  ');
}
function updateButtons() {
  const b = state.busy;
  $('#btnConstruct').disabled = b || !state.splats;
  $('#btnBake').disabled = b || !state.mesh;
  $('#btnRebake').disabled = b || !state.uv;
  ['#btnGLB', '#btnPNG', '#btnOBJ'].forEach(s => $(s).disabled = b || !state.tex);
  const noDisp = b || !(state.tex && activeTex().disp);
  $('#btnDispPNG').disabled = noDisp; $('#btnDispGLB').disabled = noDisp;
  $('#btnQuad').disabled = b || !state.tex;
  ['#btnQuadGLB', '#btnQuadOBJ', '#btnToggleQuad'].forEach(s => $(s).disabled = b || !state.quad);
  $('#btnToggleQuad').textContent = state.showQuad ? 'Switch to triangle version' : 'Show quad version';
  $('#file').disabled = b;
  counts();
}
async function run(fn) {
  if (state.busy) return;
  state.busy = true; updateButtons();
  try { await fn(); }
  catch (err) { console.error(err); toast(err.message || String(err), 'err'); status('Error: ' + (err.message || err)); }
  state.busy = false; updateButtons();
}
const nextFrame = () => new Promise(r => requestAnimationFrame(() => setTimeout(r, 0)));

function disposeTex(t) { if (t) { t.texture.dispose(); if (t.disp) t.disp.texture.dispose(); } }
function resetFrom(step) {       // 'load' | 'construct' | 'uv'
  if (step === 'load') { state.mesh = null; }
  disposeTex(state.quad && state.quad.tex); state.quad = null; state.showQuad = false;
  disposeTex(state.tex); state.tex = null; state.uv = null;
  $('#thumbWrap').style.display = 'none'; $('#dispWrap').style.display = 'none'; $('#uvInfo').textContent = ''; $('#quadInfo').textContent = '';
}

async function loadFile(file) {
  if (!file) return;
  if (!/\.ply$/i.test(file.name)) { toast('Please choose a .ply file.', 'err'); return; }
  await run(async () => {
    status('Reading ' + file.name, 0.1); await nextFrame();
    const data = parsePLY(await file.arrayBuffer());
    status('Parsing splats', 0.5); await nextFrame();
    const { gaussian, kind, splats } = toSplats(data);
    // centre on the robust bounding box; before and after share these coordinates
    const lo = [], hi = [], step = Math.max(1, Math.floor(splats.n / 50000));
    for (let k = 0; k < 3; k++) {
      const a = []; for (let i = 0; i < splats.n; i += step) a.push(splats.pos[i*3+k]);
      a.sort((x, y) => x - y);
      lo.push(a[Math.floor(a.length * 0.002)]); hi.push(a[Math.ceil(a.length * 0.998) - 1]);
    }
    const center = [0, 1, 2].map(k => (lo[k] + hi[k]) / 2), size = [0, 1, 2].map(k => hi[k] - lo[k]);
    for (let i = 0; i < splats.n; i++) for (let k = 0; k < 3; k++) splats.pos[i*3+k] -= center[k];
    // replace everything from the previous file
    resetFrom('load');
    disposeObject(meshGroup); meshGroup = null; disposeObject(splatObj); splatObj = null; disposeObject(origMesh); origMesh = null;
    if (mainWorker) mainWorker.terminate();
    mainWorker = makeWorker(); mainWorker.onProgress = status;
    await mainWorker.call('splats', { splats });
    state.file = file.name; state.data = data; state.splats = splats;
    status('Building preview', 0.8); await nextFrame();
    if (!gaussian && data.faces.length) {
      const c = data.columns, pos = new Float32Array(data.count * 3), col = new Float32Array(data.count * 3);
      const rgb = c.red ? ['red', 'green', 'blue'] : c.r ? ['r', 'g', 'b'] : null;
      for (let i = 0; i < data.count; i++) {
        pos.set([c.x[i] - center[0], c.y[i] - center[1], c.z[i] - center[2]], i * 3);
        col.set(rgb ? rgb.map(n => c[n][i] / (data.types[n] === 'Uint8' ? 255 : data.types[n] === 'Uint16' ? 65535 : 1)) : [0.7, 0.7, 0.7], i * 3);
      }
      const g = new THREE.BufferGeometry();
      g.setAttribute('position', new THREE.BufferAttribute(pos, 3)); g.setAttribute('color', new THREE.BufferAttribute(col, 3));
      g.setIndex(new THREE.BufferAttribute(Uint32Array.from(data.faces), 1));
      origMesh = new THREE.Mesh(g, new THREE.MeshBasicMaterial({ vertexColors: true, side: THREE.DoubleSide })); scene.add(origMesh);
    } else { splatObj = buildSplatObject(splats); scene.add(splatObj); }
    state.view = 'before'; applyView();
    fitCamera(Math.max(...size) || 1);
    $('#info').innerHTML = `<b>${file.name.replace(/[<>&]/g, '')}</b><br>Detected: ${kind}<br>${gaussian ? 'Splats' : 'Vertices'}: ${fmt(gaussian ? splats.n : data.count)}` +
      `${data.faces.length ? '<br>Faces: ' + fmt(data.faces.length / 3) : ''}<br>Size: ${size.map(v => v.toPrecision(3)).join(' × ')}`;
    status('Loaded. Adjust Density, then click "Construct Model".');
  });
}
function fitCamera(extent) {
  const up = $('#upSel').value;
  camera.up.set(0, up === 'y' ? 1 : up === '-y' ? -1 : 0, up === 'z' ? 1 : 0);
  // OrbitControls reads camera.up once, so make a fresh one
  controls.dispose();
  controls = new THREE.OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true; controls.dampingFactor = 0.12;
  const d = extent * 1.9;
  if (up === 'z') camera.position.set(0, -d, d * 0.2); else camera.position.set(0, (up === 'y' ? 1 : -1) * d * 0.15, d);
  camera.near = d / 1000; camera.far = d * 100; camera.updateProjectionMatrix();
  controls.target.set(0, 0, 0); controls.update();
  needSort = true;
}

async function construct() {
  await run(async () => {
    status('Building density field', 0); await nextFrame();
    const t0 = performance.now();
    mainWorker.onProgress = status;
    const mesh = await mainWorker.call('construct', { density: +$('#density').value });
    resetFrom('construct');
    state.mesh = mesh;
    rebuildMeshView(); setView('after');
    status(`Done: ${fmt(mesh.P.length / 3)} vertices, ${fmt(mesh.T.length / 3)} triangles (${((performance.now() - t0) / 1000).toFixed(1)}s)`, 1);
  });
}

function texSize() {
  const W = Math.round(+$('#texW').value), H = Math.round(+$('#texH').value);
  if (!(W >= 64 && W <= 8192 && H >= 64 && H <= 8192)) throw new Error('Texture width and height must be between 64 and 8192.');
  return [W, H];
}
function updateEstimate() {
  const W = +$('#texW').value || 0, H = +$('#texH').value || 0, mb = v => (v / 1048576).toFixed(1) + ' MB';
  $('#estimate').textContent = `Estimated PNG ≈ ${mb(W * H * 1.3)} · GPU memory ≈ ${mb(W * H * 4 * 1.333)}`;
}

/* multi-worker bake of the current UV layout */
async function bakeTexture(W, H) {
  const m = state.mesh, uvs = state.uv.uvs;
  const count = Math.max(1, Math.min(6, (navigator.hardwareConcurrency || 2) - 1));
  const bands = Math.max(count, 8), workers = [], partial = new Array(bands).fill(0);
  const report = () => status('Baking texture from splats', partial.reduce((a, b) => a + b, 0) / bands * 0.92);
  const rgba = new Uint8ClampedArray(W * H * 4);
  const wantDisp = $('#chkDisp').checked, heights = wantDisp ? new Float32Array(W * H) : null;
  report();
  try {
    let next = 0;
    await Promise.all(Array.from({ length: count }, async () => {
      const w = makeWorker(); workers.push(w);
      await w.call('bakeInit', { splats: state.splats, voxel: m.voxel });
      while (next < bands) {
        const b = next++;
        const y0 = Math.floor(b * H / bands), y1 = Math.floor((b + 1) * H / bands);
        w.onProgress = (_, p) => { partial[b] = p; report(); };
        const part = await w.call('bake', { job: { W, H, y0, y1, P: m.P, N: m.N, T: m.T, uvs, offset: m.offset, disp: wantDisp } });
        rgba.set(part.rgba, y0 * W * 4); if (wantDisp) heights.set(part.height, y0 * W); partial[b] = 1; report();
      }
    }));
    status('Padding island edges', 0.94);
    const pad = Math.max(8, Math.min(16, Math.round(Math.min(W, H) / 128)));
    const full = await workers[0].call('dilate', { rgba, W, H, passes: pad }, [rgba.buffer]);
    const canvas = document.createElement('canvas'); canvas.width = W; canvas.height = H;
    canvas.getContext('2d').putImageData(new ImageData(full, W, H), 0, 0);
    const texture = new THREE.CanvasTexture(canvas);
    texture.flipY = false;
    texture.anisotropy = renderer.capabilities.getMaxAnisotropy();
    let disp = null;
    if (wantDisp) {
      status('Building displacement map', 0.97);
      const r = await workers[0].call('finishHeight', { h: heights, W, H, passes: pad }, [heights.buffer]);
      disp = makeDisp(r.h, r.range, W, H);
    }
    return { canvas, texture, W, H, disp };
  } finally { workers.forEach(w => w.terminate()); }
}
/* 8-bit preview of the height map (export is 16-bit) */
function makeDisp(h, range, W, H) {
  const canvas = document.createElement('canvas'); canvas.width = W; canvas.height = H;
  const g = canvas.getContext('2d'), img = g.createImageData(W, H), px = img.data;
  for (let i = 0; i < W * H; i++) { const v = 127.5 + 127.5 * h[i] / range; px[i*4] = px[i*4+1] = px[i*4+2] = v; px[i*4+3] = 255; }
  g.putImageData(img, 0, 0);
  const texture = new THREE.CanvasTexture(canvas); texture.flipY = false;
  return { h, range, W, H, canvas, texture };
}
function showThumb(tex) {
  const t = $('#thumb'), k = 220 / Math.max(tex.W, tex.H);
  t.width = Math.max(1, Math.round(tex.W * k)); t.height = Math.max(1, Math.round(tex.H * k));
  t.getContext('2d').drawImage(tex.canvas, 0, 0, t.width, t.height);
  $('#thumbLabel').textContent = `${tex.W} × ${tex.H} — click to view full size`;
  $('#thumbWrap').style.display = '';
  const d = tex.disp;
  $('#dispWrap').style.display = d ? '' : 'none';
  if (d) {
    const c = $('#dispThumb'); c.width = t.width; c.height = t.height;
    c.getContext('2d').drawImage(d.canvas, 0, 0, c.width, c.height);
    $('#dispLabel').textContent = `Displacement from splat geometry · black −${d.range.toPrecision(3)} · mid-grey 0 · white +${d.range.toPrecision(3)} (model units)`;
  }
}
async function generateAndBake() {
  await run(async () => {
    const [W, H] = texSize();
    const t0 = performance.now();
    status('Generating UVs', 0); await nextFrame();
    mainWorker.onProgress = status;
    const uv = await mainWorker.call('unwrap', { P: state.mesh.P, T: state.mesh.T, W, H });
    resetFrom('uv'); state.uv = uv;
    $('#uvInfo').textContent = `UV islands: ${fmt(uv.islands)} · coverage: ${uv.coverage.toFixed(1)}%`;
    updateButtons();
    state.tex = await bakeTexture(W, H);
    showThumb(state.tex);
    $('#matMode').value = 'tex';
    rebuildMeshView(); setView('after');
    status(`Done: texture baked in ${((performance.now() - t0) / 1000).toFixed(1)}s`, 1);
  });
}
async function rebake() {
  await run(async () => {
    const [W, H] = texSize();
    const t0 = performance.now();
    const tex = await bakeTexture(W, H);
    disposeTex(state.tex); state.tex = tex;
    if (state.quad) { disposeTex(state.quad.tex); state.quad = null; state.showQuad = false; $('#quadInfo').textContent = 'Texture was rebaked: run "Try Quad Version" again.'; }
    showThumb(tex); $('#matMode').value = 'tex';
    rebuildMeshView(); setView('after');
    status(`Done: texture rebaked at ${W} × ${H} in ${((performance.now() - t0) / 1000).toFixed(1)}s`, 1);
  });
}

async function tryQuads() {
  await run(async () => {
    status('Quad conversion', 0); await nextFrame();
    mainWorker.onProgress = status;
    const q = await mainWorker.call('quads', { P: state.mesh.P, T: state.mesh.T, chart: state.uv.chart });
    const ratio = q.quads / q.faces.length;
    if (ratio < 0.3) throw new Error(`Quad conversion produced a poor result (${(ratio * 100).toFixed(0)}% quads). The triangle version is unchanged.`);
    const [W, H] = texSize();
    const tex = await bakeTexture(W, H);
    disposeTex(state.quad && state.quad.tex);
    state.quad = { faces: q.faces, quads: q.quads, tex };
    state.showQuad = true;
    const tris = q.faces.length - q.quads;
    $('#quadInfo').textContent = `Quads: ${fmt(q.quads)} · triangles: ${fmt(tris)} · ${(ratio * 100).toFixed(1)}% quads`;
    showThumb(tex);
    rebuildMeshView(); setView('after');
    status(`Done: quad version ready, ${(ratio * 100).toFixed(1)}% quads`, 1);
  });
}
function toggleQuad() {
  if (!state.quad) return;
  state.showQuad = !state.showQuad;
  showThumb(state.showQuad ? state.quad.tex : state.tex);
  rebuildMeshView(); setView('after'); updateButtons();
}

/* ================= EXPORTERS ================= */
const baseName = () => (state.file || 'model.ply').replace(/\.ply$/i, '');
function download(blob, name) {
  window.__lastDownloads = (window.__lastDownloads || []).concat([{ name, blob }]);
  const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = name;
  document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 5000);
}
const pngBlob = canvas => new Promise((res, rej) => canvas.toBlob(b => b ? res(b) : rej(new Error('PNG encoding failed (texture too large?)')), 'image/png'));
function exportData(faces) {
  return zUp(renderGeometry(faces));
}
function zUp(d) {
  if ($('#chkZup').checked) for (const a of [d.pos, d.nor]) for (let i = 0; i < a.length; i += 3) { const y = a[i+1]; a[i+1] = a[i+2]; a[i+2] = -y; }
  return d;
}
/* binary glTF 2.0 with an embedded PNG, unlit, base colour texture only */
async function buildGLB(faces, tex, data) {
  const d = data || exportData(faces), name = baseName();
  const png = new Uint8Array(await (await pngBlob(tex.canvas)).arrayBuffer());
  const min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < d.pos.length; i++) { const k = i % 3; if (d.pos[i] < min[k]) min[k] = d.pos[i]; if (d.pos[i] > max[k]) max[k] = d.pos[i]; }
  const chunks = [[d.pos, 34962], [d.nor, 34962], [d.uv, 34962], [d.index, 34963], [png, 0]];
  let off = 0;
  const bufferViews = chunks.map(([a, target]) => {
    const v = { buffer: 0, byteOffset: off, byteLength: a.byteLength };
    if (target) v.target = target;
    off += Math.ceil(a.byteLength / 4) * 4;
    return v;
  });
  const nv = d.pos.length / 3;
  const json = { asset: { version: '2.0', generator: 'PLY to GLB Converter' }, scene: 0, scenes: [{ nodes: [0] }],
    nodes: [{ mesh: 0, name }], extensionsUsed: ['KHR_materials_unlit'],
    meshes: [{ name, primitives: [{ attributes: { POSITION: 0, NORMAL: 1, TEXCOORD_0: 2 }, indices: 3, material: 0 }] }],
    materials: [{ name: name + '_diffuse', doubleSided: false, pbrMetallicRoughness: { baseColorTexture: { index: 0 }, metallicFactor: 0, roughnessFactor: 1 }, extensions: { KHR_materials_unlit: {} } }],
    textures: [{ source: 0, sampler: 0 }], samplers: [{ magFilter: 9729, minFilter: 9987, wrapS: 33071, wrapT: 33071 }],
    images: [{ bufferView: 4, mimeType: 'image/png', name: name + '_diffuse' }],
    accessors: [
      { bufferView: 0, componentType: 5126, count: nv, type: 'VEC3', min, max },
      { bufferView: 1, componentType: 5126, count: nv, type: 'VEC3' },
      { bufferView: 2, componentType: 5126, count: nv, type: 'VEC2' },
      { bufferView: 3, componentType: 5125, count: d.index.length, type: 'SCALAR' }],
    bufferViews, buffers: [{ byteLength: off }] };
  let text = new TextEncoder().encode(JSON.stringify(json));
  const jsonLen = Math.ceil(text.length / 4) * 4;
  const total = 12 + 8 + jsonLen + 8 + off;
  const out = new Uint8Array(total), dv = new DataView(out.buffer);
  [0x46546C67, 2, total, jsonLen, 0x4E4F534A].forEach((v, i) => dv.setUint32(i * 4, v, true));
  out.fill(32, 20, 20 + jsonLen); out.set(text, 20);
  dv.setUint32(20 + jsonLen, off, true); dv.setUint32(24 + jsonLen, 0x004E4942, true);
  const bin = 28 + jsonLen;
  chunks.forEach(([a], i) => out.set(new Uint8Array(a.buffer, a.byteOffset, a.byteLength), bin + bufferViews[i].byteOffset));
  return new Blob([out], { type: 'model/gltf-binary' });
}
/* 16-bit greyscale PNG (canvas can only write 8-bit, which would band the displacement) */
async function png16(disp) {
  if (!window.CompressionStream) throw new Error('This browser cannot write 16-bit PNG files. Please use a current Chrome, Edge, Firefox or Safari.');
  const { h, range, W, H } = disp, stride = W * 2 + 1, raw = new Uint8Array(stride * H);
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
    const v = Math.max(0, Math.min(65535, Math.round(32767.5 + 32767.5 * h[y*W+x] / range))), o = y * stride + 1 + x * 2;
    raw[o] = v >> 8; raw[o+1] = v & 255;
  }
  const z = new Uint8Array(await new Response(new Blob([raw]).stream().pipeThrough(new CompressionStream('deflate'))).arrayBuffer());
  const table = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  const chunk = (type, data) => {
    const out = new Uint8Array(12 + data.length), dv = new DataView(out.buffer);
    dv.setUint32(0, data.length); for (let i = 0; i < 4; i++) out[4+i] = type.charCodeAt(i); out.set(data, 8);
    let c = 0xFFFFFFFF; for (let i = 4; i < 8 + data.length; i++) c = table[(c ^ out[i]) & 255] ^ (c >>> 8);
    dv.setUint32(8 + data.length, (c ^ 0xFFFFFFFF) >>> 0);
    return out;
  };
  const ihdr = new Uint8Array(13), dv = new DataView(ihdr.buffer);
  dv.setUint32(0, W); dv.setUint32(4, H); ihdr[8] = 16;
  return new Blob([new Uint8Array([137,80,78,71,13,10,26,10]), chunk('IHDR', ihdr), chunk('IDAT', z), chunk('IEND', new Uint8Array(0))], { type: 'image/png' });
}
/* OBJ keeps real quads (glTF can only store triangles) */
async function exportOBJ(faces, tex, suffix) {
  const name = baseName() + suffix, m = state.mesh, uvs = state.uv.uvs, zup = $('#chkZup').checked;
  const vec = (a, i) => zup ? `${a[i*3].toFixed(6)} ${a[i*3+2].toFixed(6)} ${(-a[i*3+1]).toFixed(6)}` : `${a[i*3].toFixed(6)} ${a[i*3+1].toFixed(6)} ${a[i*3+2].toFixed(6)}`;
  const out = [`# ${name}`, `mtllib ${name}.mtl`, `usemtl diffuse`];
  for (let i = 0; i < m.P.length / 3; i++) out.push('v ' + vec(m.P, i));
  for (let i = 0; i < m.N.length / 3; i++) out.push('vn ' + vec(m.N, i));
  for (let i = 0; i < uvs.length / 2; i++) out.push(`vt ${uvs[i*2].toFixed(6)} ${(1 - uvs[i*2+1]).toFixed(6)}`);
  const list = faces || Array.from({ length: m.T.length / 3 }, (_, t) => ({ v: [m.T[t*3], m.T[t*3+1], m.T[t*3+2]], src: [t*3, t*3+1, t*3+2] }));
  for (const f of list) out.push('f ' + f.v.map((v, k) => `${v+1}/${f.src[k]+1}/${v+1}`).join(' '));
  download(new Blob([out.join('\n') + '\n'], { type: 'text/plain' }), name + '.obj');
  const d = tex.disp, dispLine = d ? `disp -mm ${-d.range} ${2 * d.range} ${name}_displacement.png\n` : '';
  download(new Blob([`newmtl diffuse\nKd 1 1 1\nillum 0\nmap_Kd ${name}.png\n${dispLine}`], { type: 'text/plain' }), name + '.mtl');
  if (d) download(await png16(d), name + '_displacement.png');
  download(await pngBlob(tex.canvas), name + '.png');
}

/* ================= UI ================= */
function wire() {
  const drop = $('#drop'), file = $('#file');
  drop.addEventListener('click', () => { if (!state.busy) file.click(); });
  file.addEventListener('change', () => { loadFile(file.files[0]); file.value = ''; });
  addEventListener('dragover', e => { e.preventDefault(); document.body.classList.add('dragging'); });
  addEventListener('dragleave', e => { if (!e.relatedTarget) document.body.classList.remove('dragging'); });
  addEventListener('drop', e => { e.preventDefault(); document.body.classList.remove('dragging'); if (!state.busy && e.dataTransfer.files[0]) loadFile(e.dataTransfer.files[0]); });
  $('#density').addEventListener('input', e => $('#densityVal').textContent = (+e.target.value).toFixed(2));
  $('#btnConstruct').addEventListener('click', construct);
  $('#texW').addEventListener('input', updateEstimate); $('#texH').addEventListener('input', updateEstimate);
  document.querySelectorAll('[data-size]').forEach(b => b.addEventListener('click', () => { $('#texW').value = $('#texH').value = b.dataset.size; updateEstimate(); }));
  $('#btnBake').addEventListener('click', generateAndBake);
  $('#btnRebake').addEventListener('click', rebake);
  $('#btnGLB').addEventListener('click', () => run(async () => { status('Writing GLB', 0.5); download(await buildGLB(null, state.tex), baseName() + '.glb'); status('Exported ' + baseName() + '.glb', 1); }));
  $('#btnPNG').addEventListener('click', () => run(async () => { download(await pngBlob(state.tex.canvas), baseName() + '.png'); status('Exported texture PNG', 1); }));
  $('#btnOBJ').addEventListener('click', () => run(async () => { status('Writing OBJ', 0.5); await exportOBJ(null, state.tex, ''); status('Exported OBJ, MTL and PNG', 1); }));
  $('#btnDispPNG').addEventListener('click', () => run(async () => {
    const d = activeTex().disp; download(await png16(d), baseName() + '_displacement.png');
    status(`Exported 16-bit displacement. In Blender: Midlevel 0.5, Strength ${(2 * d.range).toPrecision(4)}, Non-Color.`, 1);
  }));
  $('#btnDispGLB').addEventListener('click', () => run(async () => {
    status('Writing displaced GLB', 0.4); await nextFrame();
    const quad = state.showQuad && state.quad, tex = activeTex();
    const data = zUp(displacedGeometry(quad ? state.quad.faces : null, tex.disp));
    download(await buildGLB(null, tex, data), baseName() + '_displaced.glb');
    status(`Exported ${baseName()}_displaced.glb (${fmt(data.index.length / 3)} triangles)`, 1);
  }));
  $('#tgDisp').addEventListener('click', e => { e.currentTarget.classList.toggle('on'); run(async () => { status('Updating displacement preview', 0.5); await nextFrame(); rebuildMeshView(); setView('after'); status(showDisplaced() ? 'Displacement preview on' : 'Displacement preview off'); }); });
  const openBig = src => { const big = $('#bigTex'); big.width = src.width; big.height = src.height; big.getContext('2d').drawImage(src, 0, 0); $('#modal').style.display = 'flex'; };
  $('#dispThumb').addEventListener('click', () => openBig(activeTex().disp.canvas));
  $('#btnQuad').addEventListener('click', tryQuads);
  $('#btnToggleQuad').addEventListener('click', toggleQuad);
  $('#btnQuadGLB').addEventListener('click', () => run(async () => { status('Writing quad GLB', 0.5); download(await buildGLB(state.quad.faces, state.quad.tex), baseName() + '_quad.glb'); status('Exported ' + baseName() + '_quad.glb (glTF stores quads as triangle pairs)', 1); }));
  $('#btnQuadOBJ').addEventListener('click', () => run(async () => { status('Writing quad OBJ', 0.5); await exportOBJ(state.quad.faces, state.quad.tex, '_quad'); status('Exported quad OBJ, MTL and PNG', 1); }));
  $('#btnBefore').addEventListener('click', () => setView('before'));
  $('#btnAfter').addEventListener('click', () => setView('after'));
  ['#tgWire', '#tgOver', '#tgSmooth', '#tgCavity', '#tgCull'].forEach(s => $(s).addEventListener('click', e => { e.currentTarget.classList.toggle('on'); applyView(); }));
  $('#matMode').addEventListener('change', applyView); $('#matcapSel').addEventListener('change', applyView);
  $('#upSel').addEventListener('change', () => { const s = controls.target.distanceTo(camera.position) / 1.9; fitCamera(s); });
  $('#thumb').addEventListener('click', () => {
    const tex = state.showQuad && state.quad ? state.quad.tex : state.tex;
    const big = $('#bigTex'); big.width = tex.W; big.height = tex.H; big.getContext('2d').drawImage(tex.canvas, 0, 0);
    $('#modal').style.display = 'flex';
  });
  $('#bigTex').addEventListener('click', e => { e.stopPropagation(); e.currentTarget.classList.toggle('actual'); });
  $('#modal').addEventListener('click', () => { $('#modal').style.display = 'none'; const b = $('#bigTex'); b.classList.remove('actual'); b.width = b.height = 1; });
  updateEstimate(); updateButtons();
}

try { initViewer(); wire(); applyView(); status('Drop a .ply file to begin.'); }
catch (err) { console.error(err); $('#status').textContent = 'Could not start: ' + err.message + ' (WebGL is required)'; }
window.__app = { state, camera: () => camera, controls: () => controls };
