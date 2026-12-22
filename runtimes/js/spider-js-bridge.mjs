import http from 'node:http';
import net from 'node:net';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import vm from 'node:vm';
import https from 'node:https';
import fsSync from 'node:fs';
import { Worker, MessageChannel, receiveMessageOnPort } from 'node:worker_threads';
import { spawn, execFileSync } from 'node:child_process';
import { createRequire } from 'node:module';
import { pathToFileURL, fileURLToPath } from 'node:url';
import zlib from 'node:zlib';

const require = createRequire(import.meta.url);

// CatVodOpen + DrPy2 global host polyfills
const localStore = new Map();
globalThis.local = {
  get(k, v = '') {
    if (arguments.length >= 2) {
      const scopedKey = `${String(k ?? '')}\0${String(v ?? '')}`;
      if (localStore.has(scopedKey)) {
        return localStore.get(scopedKey);
      }
      if (String(k ?? '').startsWith('drpy')) {
        return '';
      }
    }
    return localStore.has(k) ? localStore.get(k) : v;
  },
  set(k, v, third) {
    if (arguments.length >= 3) {
      localStore.set(`${String(k ?? '')}\0${String(v ?? '')}`, third);
    } else {
      localStore.set(k, v);
    }
  },
  delete(k, v) {
    if (arguments.length >= 2) {
      localStore.delete(`${String(k ?? '')}\0${String(v ?? '')}`);
    }
    localStore.delete(k);
  },
};

globalThis.print = (...a) => console.log(...a);
globalThis.log = (...a) => console.log(...a);

globalThis.joinUrl = (fromPath, nowPath) => {
  const fromStr = String(fromPath ?? '').trim();
  const nowStr = String(nowPath ?? '').trim();
  if (!nowStr) return fromStr;
  if (!fromStr) return nowStr;
  try {
    return new URL(nowStr, fromStr).toString();
  } catch {
    return nowStr;
  }
};

globalThis.md5X = (s) =>
  crypto.createHash('md5').update(String(s ?? '')).digest('hex');

globalThis.base64Encode = (s) =>
  Buffer.from(String(s ?? ''), 'utf8').toString('base64');

globalThis.base64Decode = (s) =>
  Buffer.from(String(s ?? ''), 'base64').toString('utf8');

function safeUrl(raw) {
  const s = String(raw || '').trim();
  if (!s) return s;
  if (/[^\x00-\x7f]/.test(s)) {
    try {
      return encodeURI(s).replace(/%25([0-9A-Fa-f]{2})/g, '%$1');
    } catch (_) {
      return s;
    }
  }
  return s;
}

function mirrorUrls(rawUrl) {
  const s = safeUrl(rawUrl);
  const out = [s];
  const ghMatch = s.match(/^https?:\/\/(?:ghproxy\.net|mirror\.ghproxy\.com|gh-proxy\.com)\/https?:\/\/raw\.githubusercontent\.com\/([^/]+)\/([^/]+)\/(?:refs\/heads\/)?([^/]+)\/(.+)$/i);
  if (ghMatch) {
    const [, owner, repo, branch, rest] = ghMatch;
    out.push(`https://cdn.jsdelivr.net/gh/${owner}/${repo}@${branch}/${rest}`);
  }
  return out;
}

async function fetchWithFallback(rawUrl, opt = {}, timeoutMs = 15000) {
  const candidates = mirrorUrls(rawUrl);
  if (candidates.length <= 1) {
    return fetch(candidates[0], { ...opt, signal: AbortSignal.timeout(timeoutMs) });
  }
  const tryUrl = async (u, perMs) => {
    const r = await fetch(u, { ...opt, signal: AbortSignal.timeout(perMs) });
    if (!r.ok && r.status >= 500) throw new Error(`HTTP ${r.status}`);
    return r;
  };
  return Promise.any(candidates.map((u, idx) => tryUrl(u, idx === 0 ? Math.min(timeoutMs, 3000) : timeoutMs)));
}

const SYNC_REQ_WORKER = `
const chunks = [];
process.stdin.on('data', (c) => chunks.push(c));
process.stdin.on('end', async () => {
  try {
    const reqPayload = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    const urls = reqPayload.urls || [];
    const opt = reqPayload.opt || {};
    const timeoutMs = Number(opt.timeout || 15000);
    let lastErr = null;
    for (let i = 0; i < urls.length; i++) {
      const u = urls[i];
      const perTimeout = i === 0 && urls.length > 1 ? Math.min(timeoutMs, 2500) : timeoutMs;
      try {
        const fetchOpt = {
          method: opt.method || 'GET',
          headers: opt.headers || {},
          redirect: opt.redirect || 'follow',
          signal: AbortSignal.timeout(perTimeout),
        };
        if (opt.body !== undefined) fetchOpt.body = opt.body;
        const resp = await fetch(u, fetchOpt);
        if (!resp.ok && resp.status >= 500 && i < urls.length - 1) {
          lastErr = new Error('HTTP ' + resp.status);
          continue;
        }
        const buf = Buffer.from(await resp.arrayBuffer());
        const content = (opt.toBase64 || Number(opt.buffer) === 2)
          ? buf.toString('base64')
          : buf.toString('utf8');
        process.stdout.write(JSON.stringify({
          ok: true,
          code: resp.status,
          headers: Object.fromEntries(resp.headers),
          content,
        }));
        return;
      } catch (e) {
        lastErr = e;
      }
    }
    process.stdout.write(JSON.stringify({ ok: false, error: String(lastErr?.message || lastErr || 'fetch failed') }));
  } catch (e) {
    process.stdout.write(JSON.stringify({ ok: false, error: String(e?.message || e) }));
  }
});
`;

// Synchronous HTTP req() compatible with both DrPy2 sync calls (let r = req(...)) and CatVodOpen async (await req(...))
globalThis.req = (url, opt = {}) => {
  const urls = mirrorUrls(url);
  const headers = { 'User-Agent': 'okhttp/3.15', ...(opt.headers || {}) };
  const method = String(opt.method || 'GET').toUpperCase();
  const workerOpt = {
    method,
    headers,
    redirect: opt.redirect === 0 || opt.redirect === false || opt.redirect === 'manual' ? 'manual' : 'follow',
    timeout: Number(opt.timeout || 15000),
    toBase64: Boolean(opt.toBase64),
    buffer: opt.buffer,
  };
  const rawBody = opt.body !== undefined ? opt.body : opt.data;
  if (rawBody !== undefined && method !== 'GET' && method !== 'HEAD') {
    if (
      typeof rawBody === 'object' &&
      rawBody !== null &&
      !(rawBody instanceof Uint8Array) &&
      !Buffer.isBuffer(rawBody)
    ) {
      const ct =
        Object.entries(headers).find(([k]) => k.toLowerCase() === 'content-type')?.[1] || '';
      workerOpt.body = ct.includes('application/x-www-form-urlencoded')
        ? new URLSearchParams(rawBody).toString()
        : JSON.stringify(rawBody);
    } else {
      workerOpt.body = String(rawBody);
    }
  }
  const stdout = execFileSync(process.execPath, ['-e', SYNC_REQ_WORKER], {
    input: JSON.stringify({ urls, opt: workerOpt }),
    encoding: 'utf8',
    maxBuffer: 32 * 1024 * 1024,
    windowsHide: true,
    timeout: workerOpt.timeout + 15000,
  });
  const res = JSON.parse(stdout || '{}');
  if (!res.ok) {
    return { code: 0, headers: {}, content: '' };
  }
  return { code: res.code, headers: res.headers, content: res.content };
};

const args = process.argv.slice(2);
let port = 19802;
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--port' && args[i + 1]) port = Number(args[++i]) || 19802;
  else if (args[i].startsWith('--port=')) port = Number(args[i].split('=')[1]) || 19802;
}

const cache = new Map();
const ACTION_ALIASES = {
  init: ['init'],
  home: ['home', 'homeContent'],
  homeContent: ['homeContent', 'home'],
  homeVod: ['homeVod', 'homeVideoContent'],
  homeVideoContent: ['homeVideoContent', 'homeVod'],
  category: ['category', 'categoryContent'],
  categoryContent: ['categoryContent', 'category'],
  detail: ['detail', 'detailContent'],
  detailContent: ['detailContent', 'detail'],
  search: ['search', 'searchContent'],
  searchContent: ['searchContent', 'search'],
  play: ['play', 'playerContent'],
  playerContent: ['playerContent', 'play'],
};

function hasExportValue(v) {
  if (v === null || v === undefined) return false;
  if (typeof v === 'function') return true;
  if (typeof v === 'object') return Object.keys(v).length > 0;
  return true;
}

let assetsLibPromise = null;
async function ensureAssetsLibDir() {
  if (!assetsLibPromise) {
    assetsLibPromise = (async () => {
      const libDir = path.join(os.tmpdir(), 'solisreel-js-cache', 'assets_lib');
      await fs.mkdir(libDir, { recursive: true });
      const cheerioPath = path.join(libDir, 'cheerio.min.mjs');
      const cryptoCjsPath = path.join(libDir, 'crypto-js.cjs');
      const cryptoMjsPath = path.join(libDir, 'crypto-js.mjs');

      const ensureDownloaded = async (filePath, candidates, minSize) => {
        try {
          const st = await fs.stat(filePath);
          if (st.size >= minSize) return;
        } catch {}
        let lastErr = null;
        for (const u of candidates) {
          try {
            const resp = await fetch(u, { signal: AbortSignal.timeout(15000) });
            if (resp.ok) {
              const txt = await resp.text();
              if (txt.length >= minSize) {
                await fs.writeFile(filePath, txt, 'utf8');
                return;
              }
            }
          } catch (e) {
            lastErr = e;
          }
        }
        throw lastErr || new Error(`Failed to fetch ${path.basename(filePath)}`);
      };

      await Promise.all([
        ensureDownloaded(cheerioPath, [
          'https://cdn.jsdelivr.net/gh/hjdhnx/dr_py@main/libs/cheerio.min.js',
          'https://ghproxy.net/https://raw.githubusercontent.com/hjdhnx/dr_py/main/libs/cheerio.min.js',
        ], 10000),
        ensureDownloaded(cryptoCjsPath, [
          'https://cdn.jsdelivr.net/npm/crypto-js@4.2.0/crypto-js.js',
          'https://cdn.jsdelivr.net/gh/hjdhnx/dr_py@main/libs/crypto-js.js',
        ], 10000),
      ]);

      await fs.writeFile(
        cryptoMjsPath,
        [
          "import { createRequire } from 'node:module';",
          'const require = createRequire(import.meta.url);',
          "const CryptoJS = require('./crypto-js.cjs');",
          'globalThis.CryptoJS = CryptoJS;',
          'export default CryptoJS;',
        ].join('\n'),
        'utf8'
      );
      return libDir;
    })().catch((e) => {
      assetsLibPromise = null;
      throw e;
    });
  }
  return assetsLibPromise;
}

let builtinCatvodModulePath = null;
async function ensureBuiltinCatvodModule() {
  if (builtinCatvodModulePath) return builtinCatvodModulePath;
  const dir = path.join(os.tmpdir(), 'solisreel-js-cache', '_builtin');
  await fs.mkdir(dir, { recursive: true });
  const target = path.join(dir, 'catvod.mjs');
  const code = [
    'export class Spider {',
    '  async init(ext) {}',
    '  async homeContent(filter) { return {}; }',
    '  async homeVideoContent() { return {}; }',
    '  async categoryContent(tid, pg, filter, extend) { return {}; }',
    '  async detailContent(ids) { return {}; }',
    '  async searchContent(key, quick, pg) { return {}; }',
    '  async playerContent(flag, id, vipFlags) { return {}; }',
    '  async localProxy(params) { return [404, "text/plain", ""]; }',
    '}',
    'export const net = {',
    '  async req(url, options = {}) {',
    '    if (typeof globalThis.req === "function") {',
    '      return await globalThis.req(url, options);',
    '    }',
    '    const resp = await fetch(url, {',
    '      method: options.method || "GET",',
    '      headers: options.headers || {},',
    '      body: options.data ?? options.body,',
    '    });',
    '    const content = await resp.text();',
    '    return { code: resp.status, content, headers: Object.fromEntries(resp.headers.entries()) };',
    '  },',
    '};',
    'export default { Spider, net };',
  ].join('\n');
  await fs.writeFile(target, code, 'utf8');
  builtinCatvodModulePath = target;
  return target;
}

function looksLikeEsModule(code) {
  return /(?:^|[;\r\n])\s*(?:import|export)\b/.test(code);
}

async function stageRemoteEsmTree(remoteUrl, code, cacheRoot, visiting = new Map()) {
  const normUrl = new URL(remoteUrl).toString();
  if (visiting.has(normUrl)) {
    return visiting.get(normUrl);
  }
  const hasImportOrExport = looksLikeEsModule(code);
  const rawName = decodeURIComponent(path.basename(new URL(normUrl).pathname) || 'index.js').replace(/[<>:"/\\|?*]/g, '_');
  const stem = rawName.replace(/\.(mjs|cjs|js)$/i, '') || 'module';
  const fileName = hasImportOrExport ? `${stem}.mjs` : `${stem}.cjs`;
  const targetPath = path.join(cacheRoot, fileName);
  visiting.set(normUrl, targetPath);

  if (!hasImportOrExport) {
    await fs.writeFile(targetPath, code, 'utf8');
    return targetPath;
  }

  let assetsDir = null;
  if (/assets:\/\/js\/lib\//i.test(code)) {
    assetsDir = await ensureAssetsLibDir();
  }

  const depSpecRe = /(import\s*(?:[^;"']+?(?:\s|\}|[*])\s*from\s*)?|export\s+(?:[^;"']+?(?:\s|\}|[*])\s*from\s*))(["'])([^"']+)\2/g;
  const matches = [...code.matchAll(depSpecRe)];
  const replacements = new Map();
  const tasks = [];

  for (const m of matches) {
    const spec = m[3];
    if (!spec || replacements.has(spec)) continue;
    if (spec === 'catvod') {
      const catvodPath = await ensureBuiltinCatvodModule();
      replacements.set(spec, pathToFileURL(catvodPath).href);
    } else if (/^assets:\/\/js\/lib\/cheerio(?:\.min)?\.js$/i.test(spec)) {
      replacements.set(spec, pathToFileURL(path.join(assetsDir, 'cheerio.min.mjs')).href);
    } else if (/^assets:\/\/js\/lib\/crypto-js\.js$/i.test(spec)) {
      replacements.set(spec, pathToFileURL(path.join(assetsDir, 'crypto-js.mjs')).href);
    } else if (spec.startsWith('./') || spec.startsWith('../')) {
      replacements.set(spec, '__pending__');
      tasks.push((async () => {
        const childUrl = new URL(spec, normUrl).toString();
        const resp = await fetchWithFallback(childUrl, { headers: { 'User-Agent': 'okhttp/3.15' } }, 15000);
        if (resp.ok) {
          const childCode = await resp.text();
          const childLocal = await stageRemoteEsmTree(childUrl, childCode, cacheRoot, visiting);
          replacements.set(spec, pathToFileURL(childLocal).href);
        } else {
          replacements.delete(spec);
        }
      })());
    }
  }
  if (tasks.length > 0) {
    await Promise.all(tasks);
  }

  let rewritten = code;
  if (replacements.size > 0) {
    rewritten = code.replace(depSpecRe, (full, pfx, q, s) => {
      const mapped = replacements.get(s);
      if (!mapped) return full;
      return `${pfx}${q}${mapped}${q}`;
    });
  }

  await fs.writeFile(targetPath, rewritten, 'utf8');
  return targetPath;
}

function buildGithubMirrorCandidates(rawUrl) {
  const candidates = [rawUrl];
  if (rawUrl.startsWith('https://raw.githubusercontent.com/')) {
    const rest = rawUrl.slice('https://raw.githubusercontent.com/'.length);
    candidates.push(`https://ghfast.top/${rawUrl}`);
    candidates.push(`https://gh-proxy.com/${rawUrl}`);
    candidates.push(`https://raw.gitmirror.com/${rest}`);
    const parts = rest.split('/');
    if (parts.length >= 4) {
      candidates.push(`https://cdn.jsdelivr.net/gh/${parts[0]}/${parts[1]}@${parts[2]}/${parts.slice(3).join('/')}`);
    }
  } else if (rawUrl.startsWith('https://github.com/')) {
    candidates.push(`https://ghfast.top/${rawUrl}`);
    candidates.push(`https://gh-proxy.com/${rawUrl}`);
  }
  return candidates;
}

const resolvedRemoteCache = new Map();
async function resolveSpiderPath(api, baseUrl = '') {
  let effectiveApi = String(api || '').trim();
  if (!/^https?:\/\//i.test(effectiveApi)) {
    const candidateLocal = path.resolve(effectiveApi);
    if (!fsSync.existsSync(candidateLocal) && /^https?:\/\//i.test(String(baseUrl || '').trim())) {
      effectiveApi = String(baseUrl).trim();
    }
  }
  if (/^https?:\/\//i.test(effectiveApi)) {
    const existing = resolvedRemoteCache.get(effectiveApi);
    if (existing) {
      return existing;
    }
    const p = (async () => {
      const hash = crypto.createHash('sha1').update(effectiveApi).digest('hex');
      const dir = path.join(os.tmpdir(), 'solisreel-js-cache', hash);
      await fs.mkdir(dir, { recursive: true });
      const candidates = buildGithubMirrorCandidates(effectiveApi);
      let code = '';
      let lastErr = null;
      for (const candidate of candidates) {
        try {
          const resp = await fetchWithFallback(candidate, { headers: { 'User-Agent': 'okhttp/3.15' } }, 20000);
          if (!resp.ok) {
            lastErr = new Error(`Download spider failed (${candidate}): ${resp.status}`);
            continue;
          }
          const text = await resp.text();
          if (text && text.trim()) {
            code = text;
            break;
          }
          lastErr = new Error(`Empty spider response (${candidate})`);
        } catch (err) {
          lastErr = err;
        }
      }
      if (!code) throw lastErr || new Error(`Download spider failed: ${effectiveApi}`);
      const localPath = await stageRemoteEsmTree(effectiveApi, code, dir);
      return { localPath, code };
    })();
    resolvedRemoteCache.set(effectiveApi, p);
    try {
      return await p;
    } catch (e) {
      resolvedRemoteCache.delete(effectiveApi);
      throw e;
    }
  }
  const localPath = path.resolve(effectiveApi);
  const code = await fs.readFile(localPath, 'utf8');
  return { localPath, code };
}// DrPyRuleAdapter
function createDrPyAdapter(rule) {
  const host = String(rule?.host || '').replace(/\/+$/, '');
const headers = rule?.headers && typeof rule.headers === 'object' ? rule.headers : {};
const resolveUrl = (u) => {
  const s = String(u || '').trim();
  if (!s) return host;
  if (/^https?:\/\//i.test(s)) return s;
  if (s.startsWith('//')) return `https:${s}`;
  if (!host) return s;
  return s.startsWith('/') ? `${host}${s}` : `${host}/${s}`;
};
const stripTags = (s) => String(s || '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
const parseList = (content) => {
  if (!content) return [];
  try {
    const j = JSON.parse(content);
    if (Array.isArray(j?.list)) return j.list;
    if (Array.isArray(j?.data?.list)) return j.data.list;
    if (Array.isArray(j?.data)) return j.data;
    if (Array.isArray(j)) return j;
  } catch {}
  const items = [];
  const seen = new Set();
  const re = /<a\b[^>]*href=["']([^"'#][^"']*)["'][^>]*>([\s\S]*?)<\/a>/gi;
  let m;
  while ((m = re.exec(content)) !== null && items.length < 60) {
    const href = m[1].trim();
    if (!href || /^javascript:/i.test(href)) continue;
    const titleMatch = m[0].match(/title=["']([^"']+)["']/i);
    const name = stripTags(titleMatch ? titleMatch[1] : m[2]);
    if (!name || name.length < 2) continue;
    const picMatch = m[0].match(/(?:data-original|data-src|src)=["']([^"']+)["']/i);
    const vodId = resolveUrl(href);
    if (seen.has(vodId)) continue;
    seen.add(vodId);
    items.push({
      vod_id: vodId,
      vod_name: name,
      vod_pic: picMatch ? resolveUrl(picMatch[1]) : '',
      vod_remarks: '',
    });
  }
  return items;
};
const fetchText = async (targetUrl) => {
  if (!targetUrl) return '';
  const res = await globalThis.req(targetUrl, { headers });
  return res?.content || '';
};
return {
  async homeContent() {
    const names = String(rule?.class_name || '').split('&').map((s) => s.trim()).filter(Boolean);
    const urls = String(rule?.class_url || '').split('&').map((s) => s.trim()).filter(Boolean);
    const classes = names.map((type_name, i) => ({
      type_id: urls[i] ?? type_name,
      type_name,
    }));
    let list = [];
    const homeTarget = rule?.homeUrl || rule?.host;
    if (homeTarget) {
      try {
        const content = await fetchText(resolveUrl(homeTarget));
        list = parseList(content);
      } catch {}
    }
    return { class: classes, list };
  },
  async categoryContent(tid, pg = '1') {
    const tpl = String(rule?.url || '');
    const filled = tpl.replace(/fyclass/g, String(tid || '')).replace(/fypage/g, String(pg || '1'));
    let list = [];
    if (filled || host) {
      try {
        const content = await fetchText(resolveUrl(filled));
        list = parseList(content);
      } catch {}
    }
    return { list, page: Number(pg) || 1 };
  },
  async searchContent(wdOrParams) {
    const wd = typeof wdOrParams === 'string'
      ? wdOrParams
      : String(wdOrParams?.wd ?? wdOrParams?.key ?? wdOrParams?.keyword ?? '');
    const tpl = String(rule?.searchUrl || '');
    if (!tpl) return { list: [] };
    const filled = tpl.replace(/\*\*/g, encodeURIComponent(wd)).replace(/fypage/g, '1');
    let list = [];
    try {
      const content = await fetchText(resolveUrl(filled));
      list = parseList(content);
    } catch {}
    return { list };
  },
  async detailContent(idsOrParams) {
    const rawIds = Array.isArray(idsOrParams)
      ? idsOrParams
      : typeof idsOrParams === 'string'
        ? [idsOrParams]
        : Array.isArray(idsOrParams?.ids)
          ? idsOrParams.ids
          : [idsOrParams?.id ?? idsOrParams?.vod_id ?? ''].filter(Boolean);
    const vodId = String(rawIds[0] || '');
    if (!vodId) return { list: [] };
    const targetUrl = resolveUrl(vodId);
    try {
      const content = await fetchText(targetUrl);
      try {
        const j = JSON.parse(content);
        if (Array.isArray(j?.list) && j.list.length > 0) return { list: j.list };
      } catch {}
      const h1Match = content.match(/<h1[^>]*>([\s\S]*?)<\/h1>/i);
      const titleMatch = content.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
      const vod_name = stripTags(h1Match?.[1] || titleMatch?.[1] || vodId);
      const eps = [];
      const seenUrls = new Set();
      const mediaRe = /(https?:\/\/[^\s"'<>]+\.(?:m3u8|mp4|flv)(?:\?[^\s"'<>]*)?)/gi;
      let mm;
      while ((mm = mediaRe.exec(content)) !== null && eps.length < 50) {
        if (!seenUrls.has(mm[1])) {
          seenUrls.add(mm[1]);
          eps.push(`线路${eps.length + 1}$${mm[1]}`);
        }
      }
      if (eps.length === 0) {
        const linkRe = /<a\b[^>]*href=["']([^"'#]+)["'][^>]*>([\s\S]*?)<\/a>/gi;
        let lm;
        while ((lm = linkRe.exec(content)) !== null && eps.length < 80) {
          const href = lm[1].trim();
          if (!/(?:play|vodplay|watch|player|m3u8|mp4)/i.test(href)) continue;
          const full = resolveUrl(href);
          if (seenUrls.has(full)) continue;
          seenUrls.add(full);
          const label = stripTags(lm[2]) || `第${eps.length + 1}集`;
          eps.push(`${label}$${full}`);
        }
      }
      const vod_play_url = eps.length > 0 ? eps.join('#') : `正片$${targetUrl}`;
      return {
        list: [{
          vod_id: vodId,
          vod_name,
          vod_play_from: rule?.title || '默认线路',
          vod_play_url,
        }],
      };
    } catch {
      return { list: [] };
    }
  },
  async playerContent(flagOrParams, id) {
    let playUrl = id;
    if (flagOrParams && typeof flagOrParams === 'object') {
      playUrl = flagOrParams.id ?? flagOrParams.url ?? '';
    }
    playUrl = String(playUrl || '');
    const isDirectMedia = /\.(m3u8|mp4|flv|mkv|avi|ts|mp3|aac|webm)(\?.*)?$/i.test(playUrl);
    if (rule?.play_parse || !isDirectMedia) {
      return { parse: 1, url: playUrl, header: headers };
    }
    return { parse: 0, url: playUrl };
  },
};
}

function maybeAdaptSpider(instance) {
  if (
    instance &&
    typeof instance.homeContent !== 'function' &&
    typeof instance.home !== 'function' &&
    instance.host
  ) {
    return createDrPyAdapter(instance);
  }
  return instance;
}


function createTvboxHtmlHelpers(cheerioLib, joinUrlFn) {
  const loadDom = typeof cheerioLib?.load === 'function' ? cheerioLib.load : cheerioLib;

  const evalSingleSelector = ($, rootEls, rawSeg) => {
    let seg = String(rawSeg || '').trim();
    if (!seg) return rootEls;
    let excludes = [];
    if (seg.includes('--')) {
      const parts = seg.split('--');
      seg = parts[0].trim();
      excludes = parts.slice(1).map((s) => s.trim()).filter(Boolean);
    }

    // Parse pseudo-slice modifiers like :eq(0), :gt(1), :lt(5), :first, :last inside/end of selector steps
    const steps = seg.split(/\s+/).filter(Boolean);
    let current = rootEls;
    for (const step of steps) {
      let sel = step;
      const ops = [];
      sel = sel.replace(/:(eq|gt|lt)\((-?\d+)\)|:(first|last)\b/gi, (_, fn, num, fl) => {
        if (fl) ops.push([fl.toLowerCase(), 0]);
        else ops.push([fn.toLowerCase(), Number(num)]);
        return '';
      });
      if (sel) {
        current = current.find(sel);
        if (current.length === 0) {
          // Handle case where current element itself matches sel
          current = rootEls.filter(sel);
        }
      }
      for (const [op, n] of ops) {
        if (op === 'eq') {
          const idx = n < 0 ? current.length + n : n;
          current = idx >= 0 && idx < current.length ? current.eq(idx) : $();
        } else if (op === 'gt') {
          current = current.slice(n + 1);
        } else if (op === 'lt') {
          current = current.slice(0, Math.max(0, n));
        } else if (op === 'first') {
          current = current.first();
        } else if (op === 'last') {
          current = current.last();
        }
      }
    }
    if (excludes.length > 0 && current.length > 0) {
      current = current.clone();
      for (const ex of excludes) {
        current.find(ex).remove();
      }
    }
    return current;
  };

  const pdfa = (html, parse) => {
    if (!html || !parse || !String(parse).trim()) return [];
    try {
      const $ = loadDom(String(html));
      const parts = String(parse).trim().split('&&').map((s) => s.trim()).filter(Boolean);
      let current = $.root();
      for (const part of parts) {
        current = evalSingleSelector($, current, part);
        if (!current || current.length === 0) return [];
      }
      const out = [];
      current.each((_, el) => {
        out.push($.html(el));
      });
      return out;
    } catch {
      return [];
    }
  };

  const pdfhSingle = (html, parse) => {
    if (!html || !parse || !String(parse).trim()) return '';
    try {
      const $ = loadDom(String(html));
      const parts = String(parse).trim().split('&&').map((s) => s.trim()).filter(Boolean);
      if (parts.length === 0) return '';
      const attrOrMode = parts.length > 1 ? parts.pop() : 'Text';
      let current = $.root();
      for (const part of parts) {
        current = evalSingleSelector($, current, part);
        if (!current || current.length === 0) return '';
      }
      const target = current.first();
      if (/^Text$/i.test(attrOrMode)) {
        return target.text().replace(/\s+/g, ' ').trim();
      }
      if (/^Html$/i.test(attrOrMode)) {
        return (target.html() || '').trim();
      }
      if (/^AllText$/i.test(attrOrMode)) {
        return target.text().trim();
      }
      return String(target.attr(attrOrMode) || '').trim();
    } catch {
      return '';
    }
  };

  const pdfh = (html, parse) => {
    const raw = String(parse || '').trim();
    if (!raw || !html) return '';
    for (const branch of raw.split('||')) {
      const res = pdfhSingle(html, branch.trim());
      if (res) return res;
    }
    return '';
  };

  const pd = (html, parse, baseUrl) => {
    const val = pdfh(html, parse);
    if (!val) return '';
    return baseUrl ? joinUrlFn(baseUrl, val) : val;
  };

  return { pdfh, pdfa, pd };
}

let moduleLoadSeq = 0;
async function tryLoadIsolatedDrpyVm(localPath, rawCode) {
  const diskCode = await fs.readFile(localPath, 'utf8').catch(() => rawCode);
  if (!looksLikeEsModule(diskCode)) return null;
  if (!rawCode.includes('assets://js/lib/') && !diskCode.includes('DRPY')) return null;

  const sandbox = {
    console,
    Buffer,
    URL,
    URLSearchParams,
    TextDecoder,
    TextEncoder,
    atob: globalThis.atob,
    btoa: globalThis.btoa,
    crypto: globalThis.crypto,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval,
    fetch: globalThis.fetch,
    req: globalThis.req,
    local: globalThis.local,
    md5X: globalThis.md5X,
    base64Encode: globalThis.base64Encode,
    base64Decode: globalThis.base64Decode,
    joinUrl: globalThis.joinUrl,
    log: globalThis.log,
    print: globalThis.print,
  };
  const ctx = vm.createContext(sandbox);
  vm.runInContext('var self = this, window = this, global = this;', ctx);

  const stmtRe = /import\s*(?:([^;"']+?)\s*from\s*)?(["'])(file:\/\/\/[^"']+)\2\s*;?/g;
  const sideEffectsAndBindings = [...diskCode.matchAll(stmtRe)];
  for (const m of sideEffectsAndBindings) {
    const clause = (m[1] || '').trim();
    const depFileUrl = m[3];
    const depFsPath = fileURLToPath(depFileUrl);
    if (depFsPath.endsWith('crypto-js.mjs')) {
      const cjsPath = path.join(path.dirname(depFsPath), 'crypto-js.cjs');
      const cjsCode = await fs.readFile(cjsPath, 'utf8');
      vm.runInContext(cjsCode, ctx, { filename: cjsPath });
      continue;
    }
    if (depFsPath.endsWith('.cjs')) {
      const depCode = await fs.readFile(depFsPath, 'utf8');
      vm.runInContext(depCode, ctx, { filename: depFsPath });
      continue;
    }
    const mod = await import(depFileUrl);
    if (!clause) continue;
    if (clause.startsWith('{') && clause.endsWith('}')) {
      const names = clause.slice(1, -1).split(',').map((s) => s.trim()).filter(Boolean);
      for (const n of names) {
        const asParts = n.split(/\s+as\s+/i).map((x) => x.trim());
        const impName = asParts[0];
        const bindName = asParts[1] || impName;
        ctx[bindName] = mod[impName];
      }
    } else if (clause.startsWith('* as ')) {
      ctx[clause.slice(5).trim()] = mod;
    } else {
      const dVal = mod.default;
      ctx[clause] = typeof dVal === 'function' ? Object.assign((...a) => dVal(...a), dVal) : dVal;
      if (clause === 'cheerio' && dVal) {
        const helpers = createTvboxHtmlHelpers(mod.load ? mod : dVal, globalThis.joinUrl);
        ctx.pdfh = helpers.pdfh;
        ctx.pdfa = helpers.pdfa;
        ctx.pd = helpers.pd;
      }
    }
  }

  let body = diskCode.replace(stmtRe, '');
  body = body.replace(/\bexport\s+default\b\s*/, 'this.__defaultExport = ');
  vm.runInContext(body, ctx, { filename: localPath });
  const raw = ctx.__defaultExport;
  const instance = typeof raw === 'function' ? new raw() : raw;
  return maybeAdaptSpider(instance);
}

// =========================================================
// 洛雪音乐（LX Music）自定义音源脚本通用沙箱适配器
// 自动识别 globalThis.lx / EVENT_NAMES / SERVER_SCRIPT_CONFIG
// =========================================================
function isLxMusicScript(code) {
  if (typeof code !== 'string' || code.length < 40) return false;
  return (
    code.includes('globalThis.lx') ||
    code.includes('EVENT_NAMES.inited') ||
    code.includes("globalThis['SERVER_SCRIPT_CONFIG']") ||
    code.includes('globalThis["SERVER_SCRIPT_CONFIG"]') ||
    (/\blx\.on\s*\(/.test(code) && /\blx\.send\s*\(/.test(code))
  );
}

function parseLxScriptMeta(code) {
  const getTag = (tag) => {
    const m = code.match(new RegExp(`@${tag}\\s+([^\\r\\n]+)`));
    return m ? m[1].trim() : '';
  };
  return {
    name: getTag('name') || 'LX 音乐源',
    description: getTag('description') || '',
    version: getTag('version') || '1.0.0',
    author: getTag('author') || '',
    homepage: getTag('homepage') || '',
    rawScript: code,
  };
}

async function fetchKugouBoards() {
  const url = 'http://mobilecdnbj.kugou.com/api/v3/rank/list?version=9108&plat=0&showtype=2&parentid=0&apiver=6&area_code=1&withsong=0';
  const resp = await fetch(url, { headers: { 'User-Agent': 'Mozilla/5.0' }, signal: AbortSignal.timeout(10000) });
  const json = await resp.json();
  const list = json?.data?.info || [];
  return list
    .filter((b) => b && b.rankid && b.rankname)
    .map((b) => ({
      platform: 'kg',
      boardId: String(b.rankid),
      name: String(b.rankname).trim(),
      pic: String(b.imgurl || b.banner7url || b.bannerurl || '').replace('{size}', '400').replace(/^http:\/\//i, 'https://'),
      remarks: b.update_frequency ? `[酷狗] ${b.update_frequency}` : '[酷狗] 官方榜单',
      intro: String(b.intro || '').trim(),
    }));
}

function normalizeKuwoPic(raw) {
  let u = String(raw || '').trim();
  if (!u) return '';
  if (u.startsWith('//')) u = 'http:' + u;
  if (/^https:\/\/[^/]*kwcdn\.kuwo\.cn\//i.test(u)) {
    u = u.replace(/^https:\/\//i, 'http://');
  }
  return u;
}

function normalizeMiguPic(raw) {
  let u = String(raw || '').trim();
  if (!u) return '';
  if (u.startsWith('//')) u = 'https:' + u;
  return u.replace(/^http:\/\//i, 'https://');
}

async function fetchKuwoBoards() {
  const url = 'http://qukudata.kuwo.cn/q.k?op=query&cont=tree&node=2&pn=0&rn=40&fmt=json&level=2';
  const resp = await fetch(url, { headers: { 'User-Agent': 'Mozilla/5.0' }, signal: AbortSignal.timeout(10000) });
  const json = await resp.json();
  const list = json?.child || [];
  return list
    .filter((b) => b && b.sourceid && b.name && !/儿童|青少年/.test(String(b.name)))
    .map((b) => ({
      platform: 'kw',
      boardId: String(b.sourceid),
      name: String(b.name).trim(),
      pic: normalizeKuwoPic(b.pic2 || b.pic5 || b.pic || ''),
      remarks: b.info ? `[酷我] ${b.info}` : '[酷我] 官方榜单',
      intro: String(b.intro || b.info || '').trim(),
    }));
}

async function fetchQQBoards() {
  const dataParam = JSON.stringify({
    toplist: { module: 'musicToplist.ToplistInfoServer', method: 'GetAll', param: {} },
  });
  const url = `https://u.y.qq.com/cgi-bin/musicu.fcg?data=${encodeURIComponent(dataParam)}`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const groups = json?.toplist?.data?.group || [];
  const boards = groups.flatMap((g) => g?.toplist || []);
  return boards
    .filter((b) => b && b.topId && b.title && Number(b.topId) !== 201 && !String(b.title).includes('MV榜'))
    .map((b) => ({
      platform: 'tx',
      boardId: String(b.topId),
      name: String(b.title).trim(),
      pic: String(b.frontPicUrl || b.headPicUrl || b.mbFrontPicUrl || '').replace(/^http:\/\//i, 'https://'),
      remarks: b.period ? `[QQ] ${b.period}` : '[QQ] 官方榜单',
      intro: String(b.intro || '').trim(),
    }));
}

async function fetchNeteaseBoards() {
  const url = 'https://music.163.com/api/toplist';
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const list = json?.list || [];
  return list
    .filter((b) => b && b.id && b.name)
    .map((b) => ({
      platform: 'wy',
      boardId: String(b.id),
      name: String(b.name).trim(),
      pic: String(b.coverImgUrl || '').replace(/^http:\/\//i, 'https://'),
      remarks: b.updateFrequency ? `[网易] ${b.updateFrequency}` : '[网易] 官方榜单',
      intro: String(b.description || '').trim(),
    }));
}


const QISHUI_BOARDS = [
  { platform: 'qs', boardId: 'hot', name: '汽水热歌榜', query: '抖音热歌', pic: '', remarks: '[汽水] 热门榜单', intro: '汽水音乐热门流行热歌' },
  { platform: 'qs', boardId: 'soar', name: '汽水飙升榜', query: '热门飙升', pic: '', remarks: '[汽水] 热门榜单', intro: '近期热度飙升单曲' },
  { platform: 'qs', boardId: 'new', name: '汽水新歌榜', query: '2026新歌', pic: '', remarks: '[汽水] 官方榜单', intro: '汽水音乐最新发行单曲' },
  { platform: 'qs', boardId: 'douyin', name: '抖音热榜', query: '抖音神曲', pic: '', remarks: '[汽水] 抖音同款', intro: '抖音爆火BGM与热歌' },
  { platform: 'qs', boardId: 'classic', name: '汽水怀旧金曲', query: '经典老歌', pic: '', remarks: '[汽水] 经典合集', intro: '华语经典怀旧金曲' },
  { platform: 'qs', boardId: 'rap', name: '汽水说唱榜', query: '中文说唱', pic: '', remarks: '[汽水] 风格榜单', intro: '热门中文说唱与节奏' },
  { platform: 'qs', boardId: 'western', name: '汽水欧美榜', query: '欧美流行', pic: '', remarks: '[汽水] 风格榜单', intro: '欧美流行热歌精选' },
  { platform: 'qs', boardId: 'chill', name: '汽水治愈轻音', query: '治愈 民谣', pic: '', remarks: '[汽水] 氛围歌单', intro: '放松助眠与治愈民谣' },
];

async function searchQishuiTracks(keyword, limit = 30) {
  const url = `https://api-vehicle.volcengine.com/v2/search/type?keyword=${encodeURIComponent(keyword)}&search_type=music&limit=${limit}&real_offset=0&search_source=qishui`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36' },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const items = json?.data?.list || [];
  return items.slice(0, limit).map((s) => {
    const id = String(s.item_id || '').trim();
    const name = String(s.title || '').trim();
    const singer = String(s.author_info?.name || '').trim();
    const pic = String(s.cover_url || '').replace(/^http:\/\//i, 'https://');
    const dur = Number(s.duration || 0);
    const secs = dur > 10000 ? Math.floor(dur / 1000) : Math.floor(dur);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return {
      platform: 'qs',
      id,
      songmid: id,
      name,
      singer,
      albumName: String(s.collection_name || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.id && x.name);
}

async function fetchQishuiBoards() {
  return QISHUI_BOARDS.map((item) => ({ ...item }));
}

async function fetchQishuiRankTracks(boardId, limit = 50) {
  const found = QISHUI_BOARDS.find((item) => item.boardId === boardId) || QISHUI_BOARDS[0];
  return searchQishuiTracks(found.query, Math.min(limit, 50));
}

const MIGU_BOARDS = [
  { platform: 'mg', boardId: '27553319', name: '尖叫新歌榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gm/aec4c67bd2b34d90916566e9aeccf92d.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫新歌榜' },
  { platform: 'mg', boardId: '27186466', name: '尖叫热歌榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gg/da9ef1c5bd5449bca14598a2b1612d80.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫热歌榜' },
  { platform: 'mg', boardId: '23189399', name: '内地榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gk/9a8e2695878f46b8861eb977653b597c.webp', remarks: '[咪咕] 官方榜单', intro: '咪咕音乐内地榜' },
  { platform: 'mg', boardId: '23189800', name: '港台榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/go/6c65b4a087dd45c3b5c960c40fa54150.webp', remarks: '[咪咕] 官方榜单', intro: '咪咕音乐港台榜' },
  { platform: 'mg', boardId: '27553408', name: '尖叫原创榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gm/aec4c67bd2b34d90916566e9aeccf92d.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫原创榜' },
];

async function fetchMiguRankTracks(columnId = '27553319', limit = 100) {
  const url = `https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=${columnId}&needAll=0`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.migu.cn/' },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const list = json?.columnInfo?.contents || [];
  return list.slice(0, limit).map((wrap) => {
    const item = wrap?.objectInfo || wrap || {};
    const cid = String(item.copyrightId || item.songId || '').trim();
    const singers = Array.isArray(item.artists)
      ? item.artists.map((a) => a.name).filter(Boolean).join(' / ')
      : String(item.singer || item.singerName || '').trim();
    const imgItem = (item.albumImgs || []).find((x) => x.imgSizeType === '02') || (item.albumImgs || [])[0];
    const pic = String(imgItem?.img || item.img || '').replace(/^http:\/\//i, 'https://');
    return {
      platform: 'mg',
      id: cid,
      copyrightId: cid,
      songmid: cid,
      name: String(item.songName || item.name || '').trim(),
      singer: singers,
      albumName: String(item.album || item.albumName || '').trim(),
      pic,
      interval: '',
    };
  }).filter((x) => x.id && x.name);
}

async function fetchKugouRankTracks(rankId = '8888', limit = 500) {
  const maxPages = Math.min(5, Math.max(1, Math.ceil(limit / 100)));
  const pageSize = Math.min(100, limit);
  const pageResults = await Promise.all(
    Array.from({ length: maxPages }, (_, idx) => {
      const url = `http://mobilecdnbj.kugou.com/api/v3/rank/song?version=9108&ranktype=1&plat=0&pagesize=${pageSize}&area_code=1&page=${idx + 1}&rankid=${rankId}&with_res_tag=0`;
      return fetch(url, {
        headers: { 'User-Agent': 'Mozilla/5.0' },
        signal: AbortSignal.timeout(10000),
      }).then((r) => r.json()).then((j) => j?.data?.info || []).catch(() => []);
    })
  );
  const seen = new Set();
  const list = [];
  for (const arr of pageResults) {
    for (const item of arr) {
      const h = String(item?.hash || '').trim();
      if (h && !seen.has(h)) {
        seen.add(h);
        list.push(item);
      }
    }
  }
  return list.slice(0, limit).map((item) => {
    const hash = String(item.hash || '').trim();
    const h320 = String(item['320hash'] || hash).trim();
    const hSq = String(item.sqhash || h320 || hash).trim();
    const filename = String(item.filename || '');
    const parts = filename.includes(' - ') ? filename.split(' - ') : [item.singername || '', item.songname || filename];
    const singer = String(item.singername || parts[0] || '').trim();
    const name = String(item.songname || parts.slice(1).join(' - ') || filename).trim();
    const rawPic = item.album_sizable_cover || item.authors?.[0]?.sizable_avatar || '';
    const pic = String(rawPic).replace('{size}', '400').replace(/^http:\/\//i, 'https://');
    const secs = Number(item.duration || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return {
      platform: 'kg',
      id: hash,
      hash,
      albumId: String(item.album_id || ''),
      _types: { '128k': { hash }, '320k': { hash: h320 }, flac: { hash: hSq }, hires: { hash: hSq } },
      name,
      singer,
      albumName: String(item.remark || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.hash && x.name);
}

async function searchKugouTracks(keyword, limit = 15) {
  const url = `http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${encodeURIComponent(keyword)}&page=1&pagesize=${limit}`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0' },
    signal: AbortSignal.timeout(8000),
  });
  const json = await resp.json();
  const list = json?.data?.info || [];
  return list.slice(0, limit).map((item) => {
    const hash = String(item.hash || '').trim();
    const h320 = String(item['320hash'] || hash).trim();
    const hSq = String(item.sqhash || h320 || hash).trim();
    const secs = Number(item.duration || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return {
      platform: 'kg',
      id: hash,
      hash,
      albumId: String(item.album_id || ''),
      _types: { '128k': { hash }, '320k': { hash: h320 }, flac: { hash: hSq }, hires: { hash: hSq } },
      name: String(item.songname || item.songname_original || '').trim(),
      singer: String(item.singername || '').trim(),
      albumName: String(item.album_name || '').trim(),
      pic: '',
      interval,
    };
  }).filter((x) => x.hash && x.name);
}

async function fetchKuwoRankTracks(bangId = '93', limit = 500) {
  const maxPages = Math.min(5, Math.max(1, Math.ceil(limit / 100)));
  const pageSize = Math.min(100, limit);
  const pageResults = await Promise.all(
    Array.from({ length: maxPages }, (_, idx) => {
      const url = `http://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=${idx}&rn=${pageSize}&type=bang&data=content&id=${bangId}&show_copyright_off=0&pcmp4=1&isbang=1`;
      return fetch(url, {
        headers: { 'User-Agent': 'Mozilla/5.0' },
        signal: AbortSignal.timeout(10000),
      }).then((r) => r.json()).then((j) => j?.musiclist || []).catch(() => []);
    })
  );
  const seen = new Set();
  const list = [];
  for (const arr of pageResults) {
    for (const item of arr) {
      const id = String(item?.id || '').trim();
      if (id && !seen.has(id)) {
        seen.add(id);
        list.push(item);
      }
    }
  }
  return list.slice(0, limit).map((item) => {
    const id = String(item.id || '').trim();
    const secs = Number(item.duration || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    const pic = item.pic ? String(item.pic).replace(/^http:\/\//i, 'https://') : '';
    return {
      platform: 'kw',
      id,
      name: String(item.name || '').trim(),
      singer: String(item.artist || '').trim(),
      albumName: String(item.album || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.id && x.name);
}

async function searchKuwoTracks(keyword, limit = 15) {
  const url = `http://search.kuwo.cn/r.s?all=${encodeURIComponent(keyword)}&ft=music&itemset=web_2013&client=kt&pn=0&rn=${limit}&rformat=json&encoding=utf8`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0' },
    signal: AbortSignal.timeout(8000),
  });
  const text = await resp.text();
  let json = {};
  try {
    json = JSON.parse(text.replace(/'/g, '"'));
  } catch (_) {
    try { json = vm.runInNewContext(`(${text})`); } catch (__) {}
  }
  const list = json?.abslist || [];
  return list.slice(0, limit).map((item) => {
    const id = String(item.MUSICRID || '').replace(/^MUSIC_/i, '').trim();
    const secs = Number(item.DURATION || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    const pic = item.web_albumpic_short
      ? `https://img4.kuwo.cn/star/albumcover/${String(item.web_albumpic_short).replace(/^120\//, '300/')}`
      : '';
    return {
      platform: 'kw',
      id,
      name: String(item.SONGNAME || item.NAME || '').trim(),
      singer: String(item.ARTIST || '').trim(),
      albumName: String(item.ALBUM || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.id && x.name);
}

async function fetchQQRankTracks(topId = 26, limit = 60) {
  const dataParam = JSON.stringify({
    detail: {
      module: 'musicToplist.ToplistInfoServer',
      method: 'GetDetail',
      param: { topId: Number(topId), offset: 0, num: limit },
    },
  });
  const url = `https://u.y.qq.com/cgi-bin/musicu.fcg?data=${encodeURIComponent(dataParam)}`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const songs = json?.detail?.data?.songInfoList || [];
  return songs.slice(0, limit).map((item) => {
    const mid = String(item.mid || '').trim();
    const singers = (item.singer || []).map((s) => s.name).filter(Boolean).join(' / ');
    const albumMid = String(item.album?.mid || '').trim();
    const pic = albumMid ? `https://y.gtimg.cn/music/photo_new/T002R300x300M000${albumMid}.jpg` : '';
    const secs = Number(item.interval || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return {
      platform: 'tx',
      id: mid,
      songmid: mid,
      name: String(item.title || item.name || '').trim(),
      singer: singers,
      albumName: String(item.album?.name || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.id && x.name);
}

async function searchQQTracks(keyword, limit = 15) {
  const url = `https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=${limit}&w=${encodeURIComponent(keyword)}&format=json`;
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' },
    signal: AbortSignal.timeout(8000),
  });
  const json = await resp.json();
  const songs = json?.data?.song?.list || [];
  return songs.slice(0, limit).map((item) => {
    const mid = String(item.songmid || '').trim();
    const singers = (item.singer || []).map((s) => s.name).filter(Boolean).join(' / ');
    const albumMid = String(item.albummid || '').trim();
    const pic = albumMid ? `https://y.gtimg.cn/music/photo_new/T002R300x300M000${albumMid}.jpg` : '';
    const secs = Number(item.interval || 0);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return {
      platform: 'tx',
      id: mid,
      songmid: mid,
      name: String(item.songname || '').trim(),
      singer: singers,
      albumName: String(item.albumname || '').trim(),
      pic,
      interval,
    };
  }).filter((x) => x.id && x.name);
}

async function fetchNeteasePlaylistTracks(playlistId, limit = 30) {
  const url = `https://music.163.com/api/playlist/detail?id=${playlistId}`;
  const resp = await fetch(url, {
    headers: {
      'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
      Referer: 'https://music.163.com/',
    },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const tracks = json?.result?.tracks || json?.playlist?.tracks || [];
  return tracks.slice(0, limit).map((t) => {
    const id = String(t.id || '');
    const name = String(t.name || '').trim();
    const artists = (t.artists || t.ar || []).map((a) => a.name).filter(Boolean).join(' / ');
    const album = String((t.album || t.al || {}).name || '').trim();
    const pic = String((t.album || t.al || {}).picUrl || '').replace(/^http:\/\//i, 'https://');
    const durMs = Number(t.duration || t.dt || 0);
    const secs = Math.floor(durMs / 1000);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return { id, name, singer: artists, albumName: album, pic, interval };
  }).filter((x) => x.id && x.name);
}

async function searchNeteaseTracks(keyword, limit = 25) {
  const url = `https://music.163.com/api/search/get?s=${encodeURIComponent(keyword)}&type=1&limit=${limit}`;
  const resp = await fetch(url, {
    headers: {
      'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
      Referer: 'https://music.163.com/',
    },
    signal: AbortSignal.timeout(10000),
  });
  const json = await resp.json();
  const songs = json?.result?.songs || [];
  const ids = songs.map((s) => s.id).filter(Boolean).slice(0, limit);
  const picMap = new Map();
  if (ids.length > 0) {
    try {
      const dr = await fetch(`https://music.163.com/api/song/detail/?ids=[${ids.join(',')}]`, {
        headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
        signal: AbortSignal.timeout(8000),
      });
      const dj = await dr.json();
      for (const ds of dj?.songs || []) {
        const p = String(ds?.album?.picUrl || '').replace(/^http:\/\//i, 'https://');
        if (ds?.id && p) picMap.set(String(ds.id), p);
      }
    } catch (_) {}
  }
  return songs.slice(0, limit).map((t) => {
    const id = String(t.id || '');
    const name = String(t.name || '').trim();
    const artists = (t.artists || []).map((a) => a.name).filter(Boolean).join(' / ');
    const album = String(t.album?.name || '').trim();
    const pic = picMap.get(id) || String(t.album?.picUrl || '').replace(/^http:\/\//i, 'https://');
    const durMs = Number(t.duration || 0);
    const secs = Math.floor(durMs / 1000);
    const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
    return { id, name, singer: artists, albumName: album, pic, interval };
  }).filter((x) => x.id && x.name);
}

async function tryLoadLxMusicSpider(localPath, code) {
  if (!isLxMusicScript(code)) return null;

  const meta = parseLxScriptMeta(code);
  const scriptMd5 = crypto.createHash('md5').update(code, 'utf8').digest('hex');
  const EVENT_NAMES = {
    request: 'request',
    inited: 'inited',
    updateAlert: 'updateAlert',
  };

  let requestHandler = null;
  let initedSources = null;
  let resolveInit;
  const initPromise = new Promise((r) => { resolveInit = r; });

  const lxRequest = (url, options = {}, callback) => {
    const cb = typeof options === 'function' ? options : callback;
    const opts = typeof options === 'function' ? {} : (options || {});
    const controller = new AbortController();
    const timeoutMs = Number(opts.timeout || 12000);
    const timer = setTimeout(() => controller.abort(new Error('timeout')), timeoutMs);

    (async () => {
      try {
        const method = String(opts.method || 'GET').toUpperCase();
        const headers = { ...(opts.headers || {}) };
        let body;
        if (method !== 'GET' && method !== 'HEAD') {
          if (opts.form && typeof opts.form === 'object') {
            body = new URLSearchParams(opts.form).toString();
            if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) {
              headers['Content-Type'] = 'application/x-www-form-urlencoded';
            }
          } else if (opts.body !== undefined) {
            if (typeof opts.body === 'object' && opts.body !== null && !Buffer.isBuffer(opts.body)) {
              body = JSON.stringify(opts.body);
              if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) {
                headers['Content-Type'] = 'application/json';
              }
            } else {
              body = opts.body;
            }
          }
        }
        const resp = await fetch(safeUrl(url), {
          method,
          headers,
          body,
          redirect: opts.follow_max === 0 ? 'manual' : 'follow',
          signal: controller.signal,
        });
        const buf = Buffer.from(await resp.arrayBuffer());
        const text = buf.toString('utf8');
        let parsedBody = text;
        const trimmed = text.trim();
        if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
          try { parsedBody = JSON.parse(trimmed); } catch (_) {}
        }
        const respHeaders = Object.fromEntries(resp.headers.entries());
        clearTimeout(timer);
        if (typeof cb === 'function') {
          cb(null, {
            statusCode: resp.status,
            statusMessage: resp.statusText || '',
            headers: respHeaders,
            body: parsedBody,
            raw: buf,
          }, parsedBody);
        }
      } catch (err) {
        clearTimeout(timer);
        if (typeof cb === 'function') cb(err, null, null);
      }
    })();

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  };

  const lxApi = {
    EVENT_NAMES,
    version: '2.0.0',
    env: { platform: 'win32', version: '2.9.0' },
    currentScriptInfo: { ...meta, rawScript: code },
    request: lxRequest,
    on(eventName, handler) {
      if (eventName === EVENT_NAMES.request && typeof handler === 'function') {
        requestHandler = handler;
      }
    },
    send(eventName, data) {
      if (eventName === EVENT_NAMES.inited) {
        initedSources = data?.sources || {};
        resolveInit(initedSources);
      }
      return Promise.resolve();
    },
    utils: {
      buffer: {
        from: (...args) => Buffer.from(...args),
        bufToString: (buf, format = 'utf8') => Buffer.from(buf).toString(format),
      },
      crypto: {
        md5: (str) => crypto.createHash('md5').update(String(str ?? '')).digest('hex'),
        randomBytes: (size) => crypto.randomBytes(size),
        aesEncrypt: (buffer, mode, key, iv) => {
          const cipher = crypto.createCipheriv(mode, key, iv);
          return Buffer.concat([cipher.update(buffer), cipher.final()]);
        },
        rsaEncrypt: (buffer, key) => {
          return crypto.publicEncrypt({ key, padding: crypto.constants.RSA_NO_PADDING }, buffer);
        },
      },
    },
  };

  const sandbox = {
    lx: lxApi,
    SCRIPT_MD5: scriptMd5,
    Buffer,
    URL,
    URLSearchParams,
    TextEncoder,
    TextDecoder,
    console,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval,
    Promise,
    JSON,
    Math,
    Date,
    RegExp,
    Error,
    TypeError,
    RangeError,
    Array,
    Object,
    String,
    Number,
    Boolean,
    Map,
    Set,
    WeakMap,
    WeakSet,
    Symbol,
    Uint8Array,
    Int32Array,
    BigInt,
    parseInt,
    parseFloat,
    isNaN,
    isFinite,
    encodeURIComponent,
    decodeURIComponent,
    encodeURI,
    decodeURI,
    atob: (s) => Buffer.from(String(s), 'base64').toString('binary'),
    btoa: (s) => Buffer.from(String(s), 'binary').toString('base64'),
    process: { env: {}, platform: 'win32', version: process.version },
  };
  sandbox.globalThis = sandbox;
  sandbox.self = sandbox;
  sandbox.window = sandbox;
  sandbox.global = sandbox;

  const ctx = vm.createContext(sandbox);
  vm.runInContext(code, ctx, { filename: localPath });
  await Promise.race([initPromise, new Promise((r) => setTimeout(r, 2500))]);

  const PLATFORM_TAG = { wy: '网易', kg: '酷狗', kw: '酷我', tx: 'QQ', mg: '咪咕', qs: '汽水' };
  const supportedKeys = Object.keys(initedSources || {});
  const supportedSet = new Set(supportedKeys);
  const qishuiSourceKey = supportedKeys.find((k) => k === 'qs' || k === 'qsvip' || k === 'qishui') || null;
  const hasPlatform = (p) => {
    if (p === 'qs') return Boolean(qishuiSourceKey);
    return supportedSet.size === 0 || supportedSet.has(p);
  };

  const trackCache = new Map();
  const listTracksMap = new Map();
  const boardMetaMap = new Map();
  const boardListCache = new Map();

  const rememberTrack = (t, listKey = '') => {
    const plat = t.platform || 'wy';
    const fullId = `lx_${plat}_${t.id}`;
    trackCache.set(fullId, { ...t, platform: plat, _listKey: listKey });
    const tag = PLATFORM_TAG[plat] || plat.toUpperCase();
    return {
      vod_id: fullId,
      vod_name: t.singer ? `${t.singer} - ${t.name}` : t.name,
      vod_pic: t.pic || '',
      vod_remarks: `[${tag}] ${t.albumName || t.interval || '音乐'}`,
    };
  };

  const rememberBoard = (b) => {
    const fullId = `lxboard_${b.platform}_${b.boardId}`;
    boardMetaMap.set(fullId, b);
    return {
      vod_id: fullId,
      vod_name: b.name,
      vod_pic: b.pic || '',
      vod_remarks: b.remarks || `[${PLATFORM_TAG[b.platform] || b.platform}] 官方榜单`,
    };
  };

  const FALLBACK_HOT_SINGERS = [
    { id: '6452', name: '周杰伦', pic: '' },
    { id: '2116', name: '陈奕迅', pic: '' },
    { id: '3684', name: '林俊杰', pic: '' },
    { id: '7763', name: '邓紫棋', pic: '' },
    { id: '5781', name: '薛之谦', pic: '' },
    { id: '12138269', name: '毛不易', pic: '' },
    { id: '6460', name: '张杰', pic: '' },
    { id: '1030001', name: '周深', pic: '' },
    { id: '5346', name: '王力宏', pic: '' },
    { id: '5771', name: '许嵩', pic: '' },
    { id: '4292', name: '李荣浩', pic: '' },
    { id: '9621', name: '王菲', pic: '' },
    { id: '10559', name: '张惠妹', pic: '' },
    { id: '8325', name: '梁静茹', pic: '' },
    { id: '13193', name: '五月天', pic: '' },
    { id: '11127', name: 'Beyond', pic: '' },
    { id: '5073', name: '陶喆', pic: '' },
    { id: '6457', name: '张学友', pic: '' },
    { id: '3691', name: '刘德华', pic: '' },
    { id: '5347', name: '汪苏泷', pic: '' },
  ];

  const singerMetaMap = new Map();
  const singerCache = { at: 0, list: [] };
  const rememberSinger = (sg) => {
    const vid = `lxsinger_${sg.id}`;
    singerMetaMap.set(vid, sg);
    return {
      vod_id: vid,
      vod_name: sg.name,
      vod_pic: sg.pic || '',
      vod_remarks: sg.remarks || '热门歌手',
    };
  };

  const fetchHotSingers = async (page = 1, pageSize = 36) => {
    const p = Math.max(1, Number(page || 1));
    const limit = Math.max(30, Number(pageSize || 36));
    const offset = (p - 1) * limit;
    const endpoints = offset < 100
      ? [
          `https://music.163.com/api/artist/top?offset=${offset}&limit=${limit}`,
          `https://music.163.com/api/v1/artist/list?type=-1&area=-1&offset=${offset}&limit=${limit}`,
        ]
      : [
          `https://music.163.com/api/v1/artist/list?type=-1&area=-1&offset=${offset}&limit=${limit}`,
          `https://music.163.com/api/v1/artist/list?type=-1&area=7&offset=${Math.max(0, offset - 100)}&limit=${limit}`,
        ];
    for (const url of endpoints) {
      try {
        const resp = await fetch(url, {
          headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
          signal: AbortSignal.timeout(10000),
        });
        const json = await resp.json();
        const arr = (json?.artists || []).map((a) => ({
          id: String(a.id || '').trim(),
          name: String(a.name || '').trim(),
          pic: String(a.img1v1Url || a.picUrl || '').replace(/^http:\/\//i, 'https://'),
          remarks: a.musicSize ? `${a.musicSize}首单曲` : '热门歌手',
        })).filter((a) => a.id && a.name);
        if (arr.length > 0) return arr;
      } catch (_) {}
    }
    return p === 1 ? FALLBACK_HOT_SINGERS : [];
  };

  const fetchSingerTracks = async (artistId, artistName) => {
    const key = `singer:${artistId || artistName}`;
    const cached = playlistCache.get(key);
    if (cached && Date.now() - cached.at < 10 * 60 * 1000) {
      return cached.tracks;
    }
    let tracks = [];
    if (artistId && /^\d+$/.test(String(artistId)) && hasPlatform('wy')) {
      try {
        const resp = await fetch(`https://music.163.com/api/v1/artist/top/song?id=${artistId}`, {
          headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
          signal: AbortSignal.timeout(10000),
        });
        const json = await resp.json();
        tracks = (json?.songs || []).slice(0, 100).map((item) => {
          const secs = Math.floor(Number(item.dt || item.duration || 0) / 1000);
          const interval = secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '';
          const ar = (item.ar || item.artists || []).map((x) => x.name).filter(Boolean).join('/');
          const al = item.al || item.album || {};
          return {
            platform: 'wy',
            id: String(item.id || '').trim(),
            name: String(item.name || '').trim(),
            singer: ar || artistName || '',
            albumName: String(al.name || '').trim(),
            pic: String(al.picUrl || '').replace(/^http:\/\//i, 'https://'),
            interval,
          };
        }).filter((x) => x.id && x.name);
      } catch (_) {}
    }
    if (tracks.length === 0 && artistName) {
      const tasks = [];
      if (hasPlatform('kg')) tasks.push(searchKugouTracks(artistName, 50).catch(() => []));
      if (hasPlatform('kw')) tasks.push(searchKuwoTracks(artistName, 50).catch(() => []));
      if (hasPlatform('tx')) tasks.push(searchQQTracks(artistName, 50).catch(() => []));
      if (hasPlatform('wy')) tasks.push(searchNeteaseTracks(artistName, 50).then((a) => a.map((t) => ({ ...t, platform: 'wy' }))).catch(() => []));
      const settled = await Promise.all(tasks);
      for (const arr of settled) {
        if (arr.length > 0) {
          tracks = arr;
          break;
        }
      }
    }
    if (tracks.length > 0) {
      playlistCache.set(key, { at: Date.now(), tracks });
    }
    return tracks;
  };

  // 顶部红色区域：干净的平台大分类（酷狗音乐、酷我音乐、企鹅音乐、网易音乐、咪咕音乐）+ 热门歌手
  const PLATFORM_CATEGORIES = [
    { plat: 'kg', type_id: 'plat:kg', type_name: '酷狗音乐' },
    { plat: 'kw', type_id: 'plat:kw', type_name: '酷我音乐' },
    { plat: 'tx', type_id: 'plat:tx', type_name: '企鹅音乐' },
    { plat: 'wy', type_id: 'plat:wy', type_name: '网易音乐' },
    { plat: 'mg', type_id: 'plat:mg', type_name: '咪咕音乐' },
    { plat: 'qs', type_id: 'plat:qs', type_name: '汽水音乐' },
  ];
  const CATEGORIES = [
    ...PLATFORM_CATEGORIES
      .filter((c) => hasPlatform(c.plat))
      .map(({ type_id, type_name }) => ({ type_id, type_name })),
    { type_id: 'singers:hot', type_name: '热门歌手' },
  ];

  const loadPlatformBoards = async (plat) => {
    const cached = boardListCache.get(plat);
    if (cached && Date.now() - cached.at < 20 * 60 * 1000) {
      return cached.boards;
    }
    let boards = [];
    if (plat === 'kg') boards = await fetchKugouBoards();
    else if (plat === 'kw') boards = await fetchKuwoBoards();
    else if (plat === 'tx') boards = await fetchQQBoards();
    else if (plat === 'wy') boards = await fetchNeteaseBoards();
    else if (plat === 'mg') boards = MIGU_BOARDS;
    else if (plat === 'qs') boards = await fetchQishuiBoards();
    if (boards.length > 0) {
      boardListCache.set(plat, { at: Date.now(), boards });
    }
    return boards;
  };

  const playlistCache = new Map();
  const loadBoardTracks = async (plat, boardId) => {
    const key = `${plat}:${boardId}`;
    const cached = playlistCache.get(key);
    if (cached && Date.now() - cached.at < 10 * 60 * 1000) {
      return cached.tracks;
    }
    let tracks = [];
    if (plat === 'kg') tracks = await fetchKugouRankTracks(boardId, 500);
    else if (plat === 'kw') tracks = await fetchKuwoRankTracks(boardId, 500);
    else if (plat === 'tx') tracks = await fetchQQRankTracks(boardId, 500);
    else if (plat === 'mg') tracks = await fetchMiguRankTracks(boardId, 500);
    else if (plat === 'qs') tracks = await fetchQishuiRankTracks(boardId, 50);
    else tracks = (await fetchNeteasePlaylistTracks(boardId, 500)).map((t) => ({ ...t, platform: 'wy' }));
    if (tracks.length > 0) {
      playlistCache.set(key, { at: Date.now(), tracks });
    }
    return tracks;
  };

  const QUALITY_LABELS = {
    master: '母带无损音质',
    hires: 'Hi-Res无损音质',
    flac: 'FLAC无损音质',
    '320k': '320K高品音质',
    '128k': '128K标准音质',
  };

  const getAvailableQualities = (plat) => {
    const realKey = (plat === 'qs' && qishuiSourceKey) ? qishuiSourceKey : plat;
    const raw = initedSources?.[realKey]?.qualitys || initedSources?.wy?.qualitys || ['flac', '320k', '128k'];
    const pref = ['hires', 'flac', '320k', '128k'];
    const list = pref.filter((q) => raw.includes(q));
    return list.length ? list : ['320k', '128k'];
  };

  const buildQueuePlayFields = (queue, defaultPlat) => {
    const qualities = getAvailableQualities(defaultPlat);
    const platLabel = PLATFORM_TAG[defaultPlat] || defaultPlat.toUpperCase();
    const sanitizeEp = (s) => String(s || '').replace(/[$#]/g, ' ').trim();
    const playFrom = qualities.map((q) => `音乐·${platLabel}·${QUALITY_LABELS[q] || q}`).join('$$$');
    const playUrl = qualities
      .map((q) => queue
        .map((item, idx) => {
          const itemPlat = item.platform || defaultPlat;
          const num = String(idx + 1).padStart(2, '0');
          const epDisplay = sanitizeEp(`${num}. ${item.singer ? `${item.singer} - ${item.name}` : item.name}`);
          const musicInfo = {
            id: item.id,
            songmid: item.songmid || item.id,
            name: item.name,
            singer: item.singer,
            albumName: item.albumName,
            interval: item.interval,
          };
          if (item.hash) musicInfo.hash = item.hash;
          if (item.albumId) musicInfo.albumId = item.albumId;
          if (item.copyrightId) musicInfo.copyrightId = item.copyrightId;
          if (item._types) musicInfo._types = item._types;
          const payload = Buffer.from(JSON.stringify({
            source: itemPlat,
            quality: q,
            musicInfo,
          }), 'utf8').toString('base64url');
          return `${epDisplay}$lxplay://${payload}`;
        })
        .join('#'))
      .join('$$$');
    return { playFrom, playUrl, platLabel };
  };

  return {
    async init() { return ''; },
    async homeContent() {
      // 首页「推荐」：聚合四大平台最热门的头部榜单卡片
      const featuredPlats = ['kg', 'kw', 'tx', 'wy'].filter((p) => hasPlatform(p));
      const settled = await Promise.all(featuredPlats.map((p) => loadPlatformBoards(p).then((b) => b.slice(0, 6)).catch(() => [])));
      const merged = [];
      const maxLen = Math.max(0, ...settled.map((a) => a.length));
      for (let i = 0; i < maxLen; i++) {
        for (const arr of settled) {
          if (arr[i]) merged.push(arr[i]);
        }
      }
      return { class: CATEGORIES, list: merged.map((b) => rememberBoard(b)) };
    },
    async categoryContent(tid, pg) {
      const page = Math.max(1, Number(pg || 1));
      const pageSize = 36;
      const rawTid = String(tid || 'plat:kg');
      if (rawTid === 'singers:hot') {
        const singers = await fetchHotSingers(page, pageSize);
        return {
          page,
          pagecount: singers.length >= pageSize ? page + 1 : page,
          limit: pageSize,
          total: page * pageSize + (singers.length >= pageSize ? pageSize : 0),
          list: singers.map((sg) => rememberSinger(sg)),
        };
      }
      const plat = rawTid.startsWith('plat:') ? rawTid.slice(5) : rawTid;
      let boards = [];
      try {
        boards = await loadPlatformBoards(plat);
      } catch (_) {}
      const slice = boards.slice((page - 1) * pageSize, page * pageSize);
      return {
        page,
        pagecount: Math.max(1, Math.ceil(boards.length / pageSize)),
        limit: pageSize,
        total: boards.length,
        list: slice.map((b) => rememberBoard(b)),
      };
    },
    async searchContent(wdOrParams) {
      const wd = typeof wdOrParams === 'string'
        ? wdOrParams
        : String(wdOrParams?.wd || wdOrParams?.keyword || wdOrParams?.key || '').trim();
      if (!wd) return { list: [] };
      const tasks = [];
      if (hasPlatform('wy')) tasks.push(searchNeteaseTracks(wd, 12).then((a) => a.map((t) => ({ ...t, platform: 'wy' }))).catch(() => []));
      if (hasPlatform('kg')) tasks.push(searchKugouTracks(wd, 10).catch(() => []));
      if (hasPlatform('kw')) tasks.push(searchKuwoTracks(wd, 10).catch(() => []));
      if (hasPlatform('tx')) tasks.push(searchQQTracks(wd, 10).catch(() => []));
      if (hasPlatform('qs')) tasks.push(searchQishuiTracks(wd, 10).catch(() => []));
      const settled = await Promise.all(tasks);
      const merged = [];
      const maxLen = Math.max(0, ...settled.map((a) => a.length));
      for (let i = 0; i < maxLen; i++) {
        for (const arr of settled) {
          if (arr[i]) merged.push(arr[i]);
        }
      }
      const skey = `search:${wd}`;
      listTracksMap.set(skey, merged);
      return { list: merged.map((t) => rememberTrack(t, skey)) };
    },
    async detailContent(idsArg) {
      const rawId = Array.isArray(idsArg) ? String(idsArg[0] || '') : String(idsArg || '');

      // 情况 0：点击了热门歌手卡片（lxsinger_<id>）-> 拉取该歌手热门单曲
      const sm = rawId.match(/^lxsinger_(.+)$/);
      if (sm) {
        const artistId = sm[1];
        const sMeta = singerMetaMap.get(rawId) || { id: artistId, name: '热门歌手', pic: '' };
        const tracks = await fetchSingerTracks(artistId, sMeta.name);
        const queue = tracks.slice(0, 100);
        const defaultPlat = queue[0]?.platform || (hasPlatform('wy') ? 'wy' : 'kg');
        const { playFrom, playUrl } = buildQueuePlayFields(queue, defaultPlat);
        const coverPic = sMeta.pic || queue.find((x) => x.pic)?.pic || '';
        return {
          list: [{
            vod_id: rawId,
            vod_name: `歌手 · ${sMeta.name}`,
            vod_pic: coverPic,
            vod_remarks: `热门单曲 共${queue.length}首`,
            vod_content: `${meta.name} ${meta.version} · 歌手「${sMeta.name}」热门单曲共 ${queue.length} 首（不同线路对应不同音质档位）。`,
            vod_play_from: playFrom,
            vod_play_url: playUrl,
          }],
        };
      }

      // 情况 1：点击了榜单卡片（lxboard_<plat>_<boardId>）-> 拉取整张榜单全部歌曲（最多 500 首）
      const bm = rawId.match(/^lxboard_([a-z]+)_(.+)$/);
      if (bm) {
        const plat = bm[1];
        const boardId = bm[2];
        const bMeta = boardMetaMap.get(rawId) || {
          platform: plat,
          boardId,
          name: `${PLATFORM_TAG[plat] || plat}榜单`,
          pic: '',
          remarks: `[${PLATFORM_TAG[plat] || plat}] 官方榜单`,
          intro: '',
        };
        const tracks = await loadBoardTracks(plat, boardId);
        const queue = tracks.slice(0, 500);
        const { playFrom, playUrl, platLabel } = buildQueuePlayFields(queue, plat);
        const coverPic = bMeta.pic || queue.find((x) => x.pic)?.pic || '';
        return {
          list: [{
            vod_id: rawId,
            vod_name: `${platLabel} · ${bMeta.name}`,
            vod_pic: coverPic,
            vod_remarks: `[${platLabel}] 共${queue.length}首`,
            vod_content: `${meta.name} ${meta.version} · [${platLabel}音乐] ${bMeta.name}，已加载榜单全部 ${queue.length} 首歌曲，支持上一曲/下一曲连续播放。${bMeta.intro ? `\n${bMeta.intro}` : ''}`,
            vod_play_from: playFrom,
            vod_play_url: playUrl,
          }],
        };
      }

      // 情况 2：点击了搜索单曲卡片（lx_<plat>_<songId>）
      let t = trackCache.get(rawId);
      const m = rawId.match(/^lx_([a-z]+)_(.+)$/);
      const plat = t?.platform || (m ? m[1] : 'wy');
      const songId = t?.id || (m ? m[2] : rawId);
      if (!t && plat === 'wy' && songId) {
        try {
          const dr = await fetch(`https://music.163.com/api/song/detail/?ids=[${songId}]`, {
            headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
            signal: AbortSignal.timeout(8000),
          });
          const dj = await dr.json();
          const ds = (dj?.songs || [])[0];
          if (ds) {
            const secs = Math.floor(Number(ds.duration || 0) / 1000);
            t = {
              platform: 'wy',
              id: songId,
              name: String(ds.name || songId),
              singer: (ds.artists || []).map((a) => a.name).filter(Boolean).join(' / '),
              albumName: String(ds.album?.name || ''),
              pic: String(ds.album?.picUrl || '').replace(/^http:\/\//i, 'https://'),
              interval: secs > 0 ? `${String(Math.floor(secs / 60)).padStart(2, '0')}:${String(secs % 60).padStart(2, '0')}` : '',
            };
            trackCache.set(rawId, t);
          }
        } catch (_) {}
      }
      if (!t) {
        t = { platform: plat, id: songId, name: songId, singer: '', albumName: '', pic: '', interval: '' };
      }

      const listKey = t._listKey || '';
      const rawQueue = (listKey && listTracksMap.get(listKey)) || [];
      const queue = [t];
      const seenIds = new Set([`${plat}:${t.id}`]);
      for (const item of rawQueue) {
        const ip = item.platform || plat;
        const k = `${ip}:${item.id}`;
        if (!seenIds.has(k)) {
          seenIds.add(k);
          queue.push({ ...item, platform: ip });
          if (queue.length >= 80) break;
        }
      }

      const { playFrom, playUrl, platLabel } = buildQueuePlayFields(queue, plat);
      return {
        list: [{
          vod_id: rawId,
          vod_name: t.singer ? `${t.singer} - ${t.name}` : t.name,
          vod_pic: t.pic,
          vod_remarks: `[${platLabel}] 共${queue.length}首连播`,
          vod_content: `${meta.name} ${meta.version} · [${platLabel}音乐] 当前曲目：${t.singer || '未知歌手'}《${t.name}》，已自动载入共 ${queue.length} 首曲目，支持上一曲/下一曲连续播放。`,
          vod_play_from: playFrom,
          vod_play_url: playUrl,
        }],
      };
    },
    async playerContent(flagOrParams, idArg) {
      if (typeof requestHandler !== 'function') {
        throw new Error(`${meta.name} 未注册 LX request 处理器`);
      }
      const rawId = typeof flagOrParams === 'object' && flagOrParams !== null
        ? String(flagOrParams.id || flagOrParams.url || '')
        : String(idArg || '');
      const b64 = rawId.replace(/^lxplay:\/\//, '').trim();
      const spec = JSON.parse(Buffer.from(b64, 'base64url').toString('utf8'));
      const rawSrc = spec.source || 'wy';
      const src = (rawSrc === 'qs' && qishuiSourceKey) ? qishuiSourceKey : rawSrc;
      const musicInfo = spec.musicInfo || {};
      const prefOrder = [spec.quality, 'flac', '320k', '128k'].filter((v, i, a) => v && a.indexOf(v) === i);
      let lastErr = null;
      for (const q of prefOrder) {
        try {
          const url = await requestHandler({
            action: 'musicUrl',
            source: src,
            info: { type: q, musicInfo },
          });
          if (typeof url === 'string' && /^https?:\/\//i.test(url.trim())) {
            return {
              parse: 0,
              jx: 0,
              url: url.trim(),
              header: { 'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36' },
            };
          }
        } catch (e) {
          lastErr = e;
        }
      }
      throw new Error(`${meta.name} 获取音频链接失败: ${lastErr?.message || lastErr || '无可用音质'}`);
    },
  };
}

async function loadSpiderModule(api, baseUrl = '') {
  const { localPath, code } = await resolveSpiderPath(api, baseUrl);
  const lxSpider = await tryLoadLxMusicSpider(localPath, code);
  if (lxSpider) {
    return lxSpider;
  }
  const isolated = await tryLoadIsolatedDrpyVm(localPath, code);
  if (isolated) {
    return isolated;
  }
  try {
    const mod = await import(`${pathToFileURL(localPath).href}?t=${Date.now()}_${++moduleLoadSeq}`);
    if (typeof mod.__jsEvalReturn === 'function') {
      const evaluated = await mod.__jsEvalReturn();
      return maybeAdaptSpider(typeof evaluated === 'function' ? new evaluated() : evaluated);
    }
    const raw = mod.default || mod;
    const instance = typeof raw === 'function' ? new raw() : raw;
if (
  instance &&
  (typeof instance.homeContent === 'function' ||
    typeof instance.home === 'function' ||
    instance.host ||
    Object.keys(instance).length > 0)
) {
  return maybeAdaptSpider(instance);
}
throw new Error('Fallback to VM sandbox');
  } catch (esmErr) {
    if (looksLikeEsModule(code)) {
      throw esmErr;
    }
    const moduleObj = { exports: {} };
    const sandbox = {
      module: moduleObj,
      exports: moduleObj.exports,
      require,
      console,
      Buffer,
      URL,
      URLSearchParams,
      setTimeout,
      clearTimeout,
      fetch: globalThis.fetch,
      req: globalThis.req,
      local: globalThis.local,
      md5X: globalThis.md5X,
      base64Encode: globalThis.base64Encode,
      base64Decode: globalThis.base64Decode,
      globalThis,
      global: globalThis,
    };
    vm.runInNewContext(code, sandbox, { filename: localPath });
    let raw = null;
    if (hasExportValue(sandbox.module?.exports)) {
      raw = sandbox.module.exports;
    } else if (hasExportValue(sandbox.exports)) {
      raw = sandbox.exports;
    } else if (typeof sandbox.__jsEvalReturn === 'function') {
      raw = await sandbox.__jsEvalReturn();
    } else if (sandbox.rule !== undefined) {
      raw = sandbox.rule;
    }
    return maybeAdaptSpider(typeof raw === 'function' ? new raw() : raw);
  }
}

async function loadSpider(siteId, api, ext, baseUrl = '') {
  const key = `${siteId || ''}::${api}::${baseUrl || ''}`;
  let entry = cache.get(key);
  if (!entry) {
    const spider = await loadSpiderModule(api, baseUrl);
    entry = { spider, initialized: false };
    cache.set(key, entry);
  }
  if (!entry.initialized && typeof entry.spider?.init === 'function' && ext !== undefined) {
    await entry.spider.init(ext);
    entry.initialized = true;
  }
  return entry;
}

function normalize(val) {
  if (typeof val === 'string') {
    try {
      return JSON.parse(val);
    } catch {
      return val;
    }
  }
  return val;
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'));
      } catch (e) {
        reject(e);
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(data));
}

const catpawServers = new Map();
const catpawStartLocks = new Map();

function withCatpawKeyLock(key, fn) {
  const prev = catpawStartLocks.get(key) || Promise.resolve();
  const next = prev.then(fn, fn);
  catpawStartLocks.set(key, next.catch(() => {}));
  return next;
}

function parseUcTvCredential(raw) {
  const s = String(raw || '').trim();
  if (!s) return { token: '', refreshToken: '', ut: '', deviceId: '' };
  if (s.startsWith('{')) {
    try {
      const j = JSON.parse(s);
      return {
        token: String(j.access_token || j.token || j.uc_token || '').trim(),
        refreshToken: String(j.refresh_token || j.refreshToken || '').trim(),
        ut: String(j.ut || '').trim(),
        deviceId: String(j.device_id || j.deviceId || '').trim(),
      };
    } catch {}
  }
  return { token: s, refreshToken: '', ut: '', deviceId: '' };
}

function normalizeDriveCookies(raw) {
  const src = raw && typeof raw === 'object' ? raw : {};
  const pick = (...keys) => {
    for (const k of keys) {
      for (const [rk, rv] of Object.entries(src)) {
        if (rk.toLowerCase() === k.toLowerCase() && typeof rv === 'string' && rv.trim()) {
          return rv.trim();
        }
      }
    }
    return '';
  };
  const uctv = parseUcTvCredential(pick('uc_token', 'uctoken', 'uc_tv'));
  return {
    quark: pick('quark', 'quark_cookie'),
    uc: pick('uc', 'uc_cookie'),
    uc_token: uctv.token,
    uc_refresh: uctv.refreshToken,
    uc_ut: uctv.ut,
    uc_device_id: pick('uc_tv_device_id') || uctv.deviceId,
    aliyun: pick('aliyun', 'ali', 'ali_token', 'alitoken', 'aliyundrive', 'ali_refresh_token'),
    pan115: pick('pan115', '115', 'y115', '115_cookie'),
    baidu: pick('baidu', 'baidu_cookie'),
    pan123: pick('pan123', '123', '123pan'),
    pan189: pick('pan189', '189', 'tianyi', 'cloud189'),
    guangya: pick('guangya', 'guangya_cookie'),
    xunlei: pick('xunlei', 'xunlei_cookie', 'thunder', 'xunlei_token'),
    bilibili: pick('bilibili', 'bili', 'bili_cookie', 'bili_token', 'bilibili_token'),
    pan139: pick('pan139', '139', 'yidong', 'yd', 'cloud139', 'yd_cookie'),
    pikpak: pick('pikpak', 'pikpak_cookie', 'pikpak_token'),
  };
}

function buildCatpawStartConfig(norm) {
  return {
    sites: { list: [] },
    danmu: { autoPush: false, urls: [] },
    quark: { cookie: norm.quark },
    uc: {
      cookie: norm.uc,
      token: norm.uc_token,
      ut: norm.uc_ut,
      refresh_token: norm.uc_refresh,
      device_id: norm.uc_device_id,
    },
    ali: { token: norm.aliyun , refresh_token: norm.aliyun},
    y115: { cookie: norm.pan115 },
    pan115: { cookie: norm.pan115 },
    baidu: { cookie: norm.baidu, baidu_cookie: norm.baidu },
    pan123: { pan_auth: norm.pan123, auth: norm.pan123 },
    pan189: { cookie: norm.pan189 },
    tianyi: { cookie: norm.pan189 },
    guangya: { cookie: norm.guangya },
    xunlei: { cookie: norm.xunlei },
    bilibili: { cookie: norm.bilibili , token: norm.bilibili},
    pan139: { cookie: norm.pan139 },
    yidong: { cookie: norm.pan139 },
    pikpak: { cookie: norm.pikpak, token: norm.pikpak },
  };
}

async function syncCatpawDbCookies(bundleDir, norm) {
  const ensureObj = (parent, key) => {
    if (!parent[key] || typeof parent[key] !== 'object') parent[key] = {};
    return parent[key];
  };
  for (const fname of ['default.db.json', 'test0.db.json']) {
    const dbPath = path.join(bundleDir, fname);
    let db = {};
    try {
      const raw = await fs.readFile(dbPath, 'utf8');
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') db = parsed;
    } catch {}
    const pan = ensureObj(db, 'pan');
    if (norm.quark) {
      ensureObj(db, 'quark').cookie = norm.quark;
      ensureObj(pan, 'quark').cookie = norm.quark;
    }
    if (norm.uc) {
      ensureObj(db, 'uc').cookie = norm.uc;
      ensureObj(pan, 'uc').cookie = norm.uc;
    }
    if (norm.uc_token) {
      const ucObj = ensureObj(db, 'uc');
      const panUc = ensureObj(pan, 'uc');
      ucObj.token = norm.uc_token;
      panUc.token = norm.uc_token;
      if (norm.uc_refresh) {
        ucObj.refresh_token = norm.uc_refresh;
        panUc.refreshToken = norm.uc_refresh;
      }
      if (norm.uc_ut) {
        ucObj.ut = norm.uc_ut;
        panUc.ut = norm.uc_ut;
      }
      if (norm.uc_device_id) {
        ucObj.device_id = norm.uc_device_id;
        panUc.deviceId = norm.uc_device_id;
      }
    }
    if (norm.aliyun) {
      ensureObj(db, 'ali').token = norm.aliyun;
      ensureObj(pan, 'ali').token = norm.aliyun;
      ensureObj(db, 'ali').refresh_token = norm.aliyun;
      ensureObj(pan, 'ali').refresh_token = norm.aliyun;
    }
    if (norm.pan115) {
      ensureObj(db, 'y115').cookie = norm.pan115;
      ensureObj(db, 'pan115').cookie = norm.pan115;
      ensureObj(pan, 'pan115').cookie = norm.pan115;
      ensureObj(pan, 'y115').cookie = norm.pan115;
    }
    if (norm.baidu) {
      const b = ensureObj(db, 'baidu');
      b.cookie = norm.baidu;
      b.baidu_cookie = norm.baidu;
      ensureObj(db, 'baidu_driver').baidu_cookie = norm.baidu;
      ensureObj(pan, 'baidu').cookie = norm.baidu;
    }
    if (norm.pan123) {
      const p123 = ensureObj(db, 'pan123');
      p123.pan_auth = norm.pan123;
      p123.auth = norm.pan123;
      ensureObj(pan, 'pan123').auth = norm.pan123;
    }
    if (norm.pan189) {
      ensureObj(db, 'pan189').cookie = norm.pan189;
      ensureObj(pan, 'pan189').cookie = norm.pan189;
    }
    if (norm.guangya) {
      ensureObj(db, 'guangya').cookie = norm.guangya;
      ensureObj(pan, 'guangya').cookie = norm.guangya;
    }
    if (norm.xunlei) {
      ensureObj(db, 'xunlei').cookie = norm.xunlei;
      ensureObj(pan, 'xunlei').cookie = norm.xunlei;
    }
    if (norm.bilibili) { const biliObj = ensureObj(db, 'bilibili'); biliObj.cookie = norm.bilibili; biliObj.token = norm.bilibili; const biliShort = ensureObj(db, 'bili'); biliShort.cookie = norm.bilibili; biliShort.token = norm.bilibili; const panBili = ensureObj(pan, 'bilibili'); panBili.cookie = norm.bilibili; panBili.token = norm.bilibili; }
        if (norm.pan139) { ensureObj(db, 'pan139').cookie = norm.pan139; ensureObj(db, 'yidong').cookie = norm.pan139; ensureObj(pan, 'pan139').cookie = norm.pan139; }
       if (norm.pikpak) { const pikpakObj = ensureObj(db, 'pikpak'); pikpakObj.cookie = norm.pikpak; pikpakObj.token = norm.pikpak; const panPikpak = ensureObj(pan, 'pikpak'); panPikpak.cookie = norm.pikpak; panPikpak.token = norm.pikpak; }
    try {
      await fs.writeFile(dbPath, JSON.stringify(db, null, 2), 'utf8');
    } catch {}
  }
}

async function pushCatpawHttpCredentials(port, norm) {
  const entries = [
    ['quark', 'cookie', norm.quark],
    ['uc', 'cookie', norm.uc],
    ['uc', 'token', norm.uc_token],
    ['uc', 'ut', norm.uc_ut],
    ['uc', 'refreshToken', norm.uc_refresh],
    ['uc', 'deviceId', norm.uc_device_id],
    ['baidu', 'cookie', norm.baidu],
    ['pan115', 'cookie', norm.pan115],
    ['y115', 'cookie', norm.pan115],
    ['ali', 'token', norm.aliyun],
    ['pan123', 'auth', norm.pan123],
    ['pan189', 'cookie', norm.pan189],
    ['guangya', 'cookie', norm.guangya],
  ].filter(([, , v]) => Boolean(v));
  if (entries.length === 0) return false;
  let anyOk = false;
  await Promise.all(
    entries.map(async ([provider, field, value]) => {
      try {
        const r = await fetch(`http://127.0.0.1:${port}/website/api/credential/${provider}/${field}`, {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ value }),
          signal: AbortSignal.timeout(3000),
        });
        if (r.ok) anyOk = true;
      } catch {}
    })
  );
  return anyOk;
}

function isLikelyDirectMediaUrl(urlStr) {
  if (typeof urlStr !== 'string' || !/^https?:\/\//i.test(urlStr)) return false;
  return /\.(m3u8|mp4|mkv|flv|ts|mpd|webm|avi|mov)(\?|$)/i.test(urlStr)
    || /(byteimg\.com\/tos-|mime_type=video|video\/tos\/)/i.test(urlStr);
}

function isLikelyWebPlayerWrapper(urlStr) {
  if (typeof urlStr !== 'string' || !/^https?:\/\//i.test(urlStr)) return false;
  if (isLikelyDirectMediaUrl(urlStr)) return false;
  if (/(quark\.cn|uc\.cn|115\.com|aliyundrive|alipan|baidupcs|123pan|cloud\.189|ctfile)/i.test(urlStr)) return false;
  return /[?&]url=/i.test(urlStr)
    || /\/player(\b|\/|\?)/i.test(urlStr)
    || /parse\.php/i.test(urlStr)
    || /\/share\/[0-9a-f]{16,}/i.test(urlStr);
}

function normalizeCatpawPlayOutput(out, port) {
  const fixNode = (node) => {
    if (!node || typeof node !== 'object') return;
    if (typeof node.url === 'string' && node.url.startsWith('/')) {
      node.url = `http://127.0.0.1:${port}${node.url}`;
    } else if (Array.isArray(node.url)) {
      node.url = node.url.map((u) => (typeof u === 'string' && u.startsWith('/') ? `http://127.0.0.1:${port}${u}` : u));
    }
    const targetUrl = typeof node.url === 'string' ? node.url : '';
    if (Number(node.parse || 0) === 1 && isLikelyDirectMediaUrl(targetUrl)) {
      node.parse = 0;
    } else if (Number(node.parse || 0) === 0 && isLikelyWebPlayerWrapper(targetUrl)) {
      node.parse = 1;
    }
  };
  if (out && typeof out === 'object') {
    fixNode(out);
    if (out.data && typeof out.data === 'object') fixNode(out.data);
  }
  return out;
}

function stripMd5Suffix(rawUrl) {
  const s = String(rawUrl || '').trim();
  const qIdx = s.search(/[?#]/);
  const base = qIdx >= 0 ? s.slice(0, qIdx) : s;
  const rest = qIdx >= 0 ? s.slice(qIdx) : '';
  if (/\.js\.md5$/i.test(base)) {
    return base.slice(0, -4) + rest;
  }
  return s;
}

async function fetchWithBasicAuth(rawUrl, timeoutMs = 60000) {
  const u = new URL(safeUrl(rawUrl));
  const headers = { 'User-Agent': 'okhttp/4.12.0' };
  if (u.username || u.password) {
    const user = decodeURIComponent(u.username || '');
    const pass = decodeURIComponent(u.password || '');
    headers.Authorization = 'Basic ' + Buffer.from(`${user}:${pass}`, 'utf8').toString('base64');
    u.username = '';
    u.password = '';
  }
  return fetch(u.toString(), { headers, signal: AbortSignal.timeout(timeoutMs) });
}

function allocateFreePort() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.unref();
    srv.on('error', reject);
    srv.listen(0, '127.0.0.1', () => {
      const addr = srv.address();
      const freePort = typeof addr === 'object' && addr ? addr.port : 0;
      srv.close(() => resolve(freePort));
    });
  });
}

async function ensureCatpawBundleFile(bundleUrl) {
  const hash = crypto.createHash('sha1').update(bundleUrl).digest('hex');
  const bundleDir = path.join(os.tmpdir(), 'solisreel-catpaw-cache', hash);
  await fs.mkdir(bundleDir, { recursive: true });
  const jsPath = path.join(bundleDir, 'index.js');
  const md5Path = path.join(bundleDir, 'index.js.md5');
  const isMd5Url = /\.js\.md5(?:[?#]|$)/i.test(bundleUrl);
  const jsUrl = stripMd5Suffix(bundleUrl);

  let remoteMd5 = '';
  if (isMd5Url) {
    try {
      const r = await fetchWithBasicAuth(bundleUrl, 15000);
      if (r.ok) remoteMd5 = (await r.text()).trim();
    } catch {}
  }

  let hasLocalJs = false;
  try {
    const st = await fs.stat(jsPath);
    hasLocalJs = st.size > 1024;
  } catch {}

  let localMd5 = '';
  if (hasLocalJs) {
    try {
      localMd5 = (await fs.readFile(md5Path, 'utf8')).trim();
    } catch {}
  }

  if (!hasLocalJs || (remoteMd5 && remoteMd5 !== localMd5)) {
    const resp = await fetchWithBasicAuth(jsUrl, 90000);
    if (!resp.ok) {
      throw new Error(`下载 CatPawOpen 源失败: HTTP ${resp.status}`);
    }
    const buf = Buffer.from(await resp.arrayBuffer());
    if (buf.length < 1024) {
      throw new Error('下载的 CatPawOpen index.js 内容异常过小');
    }
    await fs.writeFile(jsPath, buf);
    if (remoteMd5) {
      await fs.writeFile(md5Path, remoteMd5, 'utf8');
    }
  }
  return { bundleDir, jsPath };
}

async function ensureCatpawServer(bundleUrl, driveCookies = null) {
  const rawKey = String(bundleUrl || '').trim();
  if (!rawKey) throw new Error('Missing CatPawOpen bundle URL');
  const key = stripMd5Suffix(rawKey);
  const normCookies = normalizeDriveCookies(driveCookies);
  const hasAnyCookie = Object.values(normCookies).some(Boolean);
  const cookieSig = JSON.stringify(normCookies);

  return withCatpawKeyLock(key, async () => {
    const existing = catpawServers.get(key);
    if (existing && existing.proc && !existing.proc.killed && existing.proc.exitCode === null) {
      await existing.readyPromise;
      if (!hasAnyCookie || existing.cookieSig === cookieSig) {
        return existing;
      }
      const liveSynced = await pushCatpawHttpCredentials(existing.port, normCookies);
      if (liveSynced) {
        existing.cookieSig = cookieSig;
        return existing;
      }
      try { existing.proc.kill(); } catch {}
      catpawServers.delete(key);
    }

    const { bundleDir, jsPath } = await ensureCatpawBundleFile(rawKey);
    if (hasAnyCookie) {
      await syncCatpawDbCookies(bundleDir, normCookies);
    }
    const freePort = await allocateFreePort();
    const startCfg = buildCatpawStartConfig(normCookies);
    const runnerPath = path.join(bundleDir, 'solis_catpaw_runner.cjs');
    const runnerCode = [
      "const http = require('node:http');",
      'globalThis.catServerFactory = (handler) => http.createServer(handler);',
      'globalThis.catDartServerPort = () => 0;',
      'globalThis.messageToDart = async () => null;',
      "process.on('uncaughtException', (e) => { if (e && e.code === 'ERR_HTTP_HEADERS_SENT') return; console.error(e); });",
      `const mod = require(${JSON.stringify(jsPath)});`,
      `Promise.resolve(mod.start(${JSON.stringify(startCfg)})).catch((e) => { console.error(e); process.exit(1); });`,
    ].join('\n');
    await fs.writeFile(runnerPath, runnerCode, 'utf8');

    const childEnv = { ...process.env };
    for (const pk of ['HTTP_PROXY', 'HTTPS_PROXY', 'http_proxy', 'https_proxy', 'ALL_PROXY', 'all_proxy']) {
      delete childEnv[pk];
    }
    childEnv.DEV_HTTP_PORT = String(freePort);
    childEnv.NODE_PATH = bundleDir;
    childEnv.NODE_TLS_REJECT_UNAUTHORIZED = '0';
    childEnv.NO_PROXY = '127.0.0.1,localhost,::1';
    childEnv.no_proxy = '127.0.0.1,localhost,::1';
    const proc = spawn(process.execPath, [runnerPath], {
      cwd: bundleDir,
      env: childEnv,
      stdio: ['ignore', 'ignore', 'pipe'],
      windowsHide: true,
    });
    let stderrTail = '';
    proc.stderr?.on('data', (chunk) => {
      stderrTail = (stderrTail + chunk.toString('utf8')).slice(-1500);
    });
    proc.on('exit', () => {
      if (catpawServers.get(key)?.proc === proc) {
        catpawServers.delete(key);
      }
    });

    const readyPromise = (async () => {
      const deadline = Date.now() + 25000;
      while (Date.now() < deadline) {
        if (proc.exitCode !== null) {
          throw new Error(`CatPawOpen 服务启动退出 (code=${proc.exitCode}): ${stderrTail}`);
        }
        try {
          const r = await fetch(`http://127.0.0.1:${freePort}/config`, {
            signal: AbortSignal.timeout(1500),
          });
          if (r.ok) return true;
        } catch {}
        await new Promise((r) => setTimeout(r, 250));
      }
      throw new Error(`CatPawOpen 本地服务启动超时: ${stderrTail}`);
    })();

    const entry = { port: freePort, proc, initialized: new Set(), readyPromise, cookieSig };
    catpawServers.set(key, entry);
    try {
      await readyPromise;
      if (hasAnyCookie) {
        await pushCatpawHttpCredentials(freePort, normCookies);
      }
      return entry;
    } catch (err) {
      try { proc.kill(); } catch {}
      catpawServers.delete(key);
      throw err;
    }
  });
}

process.on('exit', () => {
  for (const entry of catpawServers.values()) {
    try { entry.proc?.kill(); } catch {}
  }
});

async function invokeCatpawSpider(srv, apiPath, action, ext, params) {
  const base = `http://127.0.0.1:${srv.port}${apiPath.startsWith('/') ? apiPath : '/' + apiPath}`;
  if (!srv.initialized.has(apiPath)) {
    try {
      await fetch(`${base}/init`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(ext ? { ext } : {}),
        signal: AbortSignal.timeout(10000),
      });
    } catch {}
    srv.initialized.add(apiPath);
  }
  const p = params || {};
  const postJson = async (sub, body, timeoutMs = 25000) => {
    const r = await fetch(`${base}/${sub}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(timeoutMs),
    });
    const txt = await r.text();
    if (!r.ok) throw new Error(`CatPawOpen ${sub} HTTP ${r.status}: ${txt.slice(0, 240)}`);
    return normalize(txt);
  };

  if (action === 'home' || action === 'homeContent') {
    let result;
    try {
      result = await postJson('home', { filter: true });
    } catch (e) {
      if (String(e?.message || e).includes('HTTP 404')) {
        return { class: [], list: [] };
      }
      throw e;
    }
    if (!result || typeof result !== 'object') {
      return { class: [], list: [] };
    }
    if (!Array.isArray(result.list) || result.list.length === 0) {
      try {
        const vodRes = await postJson('homeVod', {}, 8000);
        if (vodRes && typeof vodRes === 'object' && Array.isArray(vodRes.list) && vodRes.list.length > 0) {
          result = { ...result, list: vodRes.list };
        }
      } catch {}
      if ((!Array.isArray(result.list) || result.list.length === 0) && Array.isArray(result.class) && result.class.length > 0) {
        for (const cls of result.class.slice(0, 2)) {
          const tid = cls?.type_id;
          if (tid === undefined || tid === null || String(tid).trim() === '') continue;
          const initFilters = {};
          const fDefs = result.filters?.[String(tid)];
          if (Array.isArray(fDefs)) {
            for (const f of fDefs) {
              if (f?.key && f.init !== undefined && f.init !== '') {
                initFilters[f.key] = String(f.init);
              }
            }
          }
          try {
            const catRes = await postJson('category', { id: String(tid), page: '1', filter: true, filters: initFilters }, 8000);
            if (catRes && typeof catRes === 'object' && Array.isArray(catRes.list) && catRes.list.length > 0) {
              result = { ...result, list: catRes.list };
              break;
            }
          } catch {}
        }
      }
    }
    return result;
  }
  if (action === 'category' || action === 'categoryContent') {
    const out = await postJson('category', {
      id: String(p.tid || p.t || ''),
      page: String(p.pg || '1'),
      filter: true,
      filters: p.extend || {},
    });
    return out && typeof out === 'object' ? out : { list: [] };
  }
  if (action === 'detail' || action === 'detailContent') {
    const rawIds = p.ids ?? p.vod_id ?? p.id ?? '';
    const firstId = Array.isArray(rawIds) ? String(rawIds[0] || '') : String(rawIds);
    let det = await postJson('detail', { id: firstId });
    const d0 = det && typeof det === 'object' && Array.isArray(det.list) ? det.list[0] : null;
    if (!d0 || !d0.vod_play_url) {
      try {
        const detArr = await postJson('detail', { id: [firstId] }, 12000);
        const a0 = detArr && typeof detArr === 'object' && Array.isArray(detArr.list) ? detArr.list[0] : null;
        if (a0 && (a0.vod_play_url || !d0)) {
          det = detArr;
        }
      } catch {}
    }
    return det && typeof det === 'object' ? det : { list: [] };
  }
  if (action === 'play' || action === 'playerContent') {
    const out = await postJson('play', {
      flag: String(p.flag || p.route_name || ''),
      id: String(p.id || p.url || ''),
      flags: Array.isArray(p.vipFlags) ? p.vipFlags : [],
    });
    return normalizeCatpawPlayOutput(out, srv.port);
  }
  if (action === 'search' || action === 'searchContent') {
    const wd = String(p.wd || p.keyword || p.key || '');
    const page = String(p.pg || p.page || '1');
    const out = await postJson('search', {
      wd,
      key: wd,
      keyword: wd,
      quick: Boolean(p.quick),
      page,
      pg: page,
    });
    return out && typeof out === 'object' ? out : { list: [] };
  }
  const out = await postJson(action, p);
  return out && typeof out === 'object' ? out : { list: [] };
}

// ==================== HikerView (.hiker / home_rule_v2) Compatibility Runtime ====================
const HIKER_LOCAL_ORIGIN = 'http://' + '127.0.0.1';
const HIKER_MOBILE_UA = 'Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36';
const HIKER_PC_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

const HIKER_FETCH_WORKER_CODE = `
const { parentPort } = require('node:worker_threads');
const http = require('node:http');
const https = require('node:https');
const zlib = require('node:zlib');

function doReq(urlStr, opt, redirectsLeft, cb) {
  let finished = false;
  const finish = (r) => { if (!finished) { finished = true; cb(r); } };
  let u;
  try { u = new URL(String(urlStr || '').trim()); } catch (e) { return finish({ ok: false, error: String(e) }); }
  const isHttps = u.protocol === 'https:';
  const lib = isHttps ? https : http;
  const rawHeaders = (opt && opt.headers && typeof opt.headers === 'object') ? opt.headers : {};
  const headers = {};
  const hasHdr = (name) => Object.keys(rawHeaders).some((k) => k.toLowerCase() === name);
  if (!hasHdr('user-agent')) headers['User-Agent'] = 'Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36';
  if (!hasHdr('accept-encoding')) headers['Accept-Encoding'] = 'gzip, deflate';
  Object.assign(headers, rawHeaders);
  const method = String((opt && opt.method) || 'GET').toUpperCase();
  const timeout = Math.min(Math.max(Number((opt && opt.timeout) || 12000), 2000), 30000);
  const wantHex = Boolean(opt && opt.toHex);
  let bodyBuf = null;
  if (method !== 'GET' && method !== 'HEAD') {
    if (opt && opt.bodyBase64 != null) bodyBuf = Buffer.from(opt.bodyBase64, 'base64');
    else if (opt && opt.body != null) bodyBuf = Buffer.from(typeof opt.body === 'string' ? opt.body : JSON.stringify(opt.body), 'utf8');
    if (bodyBuf && !Object.keys(headers).some((k) => k.toLowerCase() === 'content-length')) {
      headers['Content-Length'] = String(bodyBuf.length);
    }
  }
  const reqOpts = isHttps
    ? { method, headers, timeout, rejectUnauthorized: false, secureOptions: 0x84 }
    : { method, headers, timeout };
  const req = lib.request(u, reqOpts, (res) => {
    const code = res.statusCode || 0;
    if ([301, 302, 303, 307, 308].includes(code) && res.headers.location && redirectsLeft > 0) {
      res.resume();
      try {
        const nextUrl = new URL(res.headers.location, u).toString();
        return doReq(nextUrl, opt, redirectsLeft - 1, finish);
      } catch (e) {
        return finish({ ok: false, error: String(e) });
      }
    }
    const chunks = [];
    res.on('data', (c) => chunks.push(c));
    res.on('error', (e) => finish({ ok: false, error: String(e) }));
    res.on('end', () => {
      let buf = Buffer.concat(chunks);
      if (!wantHex) {
        const enc = String(res.headers['content-encoding'] || '').toLowerCase();
        const isGzipMagic = buf.length >= 2 && buf[0] === 0x1f && buf[1] === 0x8b;
        try {
          if (enc.includes('gzip') || isGzipMagic) buf = zlib.gunzipSync(buf);
          else if (enc.includes('deflate')) buf = zlib.inflateSync(buf);
          else if (enc.includes('br') && zlib.brotliDecompressSync) buf = zlib.brotliDecompressSync(buf);
        } catch (_) {}
      }
      finish({ ok: true, status: code, headers: res.headers, bodyBase64: buf.toString('base64') });
    });
  });
  req.on('timeout', () => req.destroy(new Error('timeout')));
  req.on('error', (e) => finish({ ok: false, error: String(e) }));
  if (bodyBuf) {
    req.write(bodyBuf);
  }
  req.end();
}

parentPort.on('message', ({ url, opt, sab, port }) => {
  doReq(url, opt, 5, (result) => {
    try { port.postMessage(result); } catch (_) {}
    const i32 = new Int32Array(sab);
    Atomics.store(i32, 0, 1);
    Atomics.notify(i32, 0, 1);
  });
});
`;

let _hikerWorker = null;
function getHikerFetchWorker() {
  if (!_hikerWorker) {
    _hikerWorker = new Worker(HIKER_FETCH_WORKER_CODE, { eval: true });
    _hikerWorker.unref();
    _hikerWorker.on('exit', () => { _hikerWorker = null; });
  }
  return _hikerWorker;
}

function findHikerPage(rule, nameOrPath) {
  if (!rule || !rule.pages) return null;
  let pagesArr = rule._parsedPages;
  if (!pagesArr) {
    try {
      pagesArr = typeof rule.pages === 'string' ? JSON.parse(rule.pages) : (Array.isArray(rule.pages) ? rule.pages : []);
    } catch (_) {
      pagesArr = [];
    }
    rule._parsedPages = pagesArr;
  }
  const clean = String(nameOrPath || '')
    .replace(/^hiker:\/\/page\//i, '')
    .split('?')[0]
    .split('#')[0]
    .trim();
  return pagesArr.find((p) => p && (p.path === clean || p.name === clean)) || null;
}

function hikerFetchSyncRaw(url, opt = {}) {
  const urlStr = String(url || '').trim();
  if (!/^https?:\/\//i.test(urlStr)) return { ok: false, status: 0, headers: {}, bodyBuf: Buffer.alloc(0) };
  const worker = getHikerFetchWorker();
  const sab = new SharedArrayBuffer(4);
  const i32 = new Int32Array(sab);
  const { port1, port2 } = new MessageChannel();
  const timeout = Math.min(Math.max(Number(opt && opt.timeout ? opt.timeout : 15000), 2000), 30000);
  worker.postMessage({ url: urlStr, opt: opt || {}, sab, port: port2 }, [port2]);
  Atomics.wait(i32, 0, 0, timeout + 2000);
  const wrapped = receiveMessageOnPort(port1);
  port1.close();
  const msg = wrapped && wrapped.message ? wrapped.message : { ok: false, status: 0, headers: {}, bodyBase64: '' };
  return {
    ok: Boolean(msg.ok),
    status: Number(msg.status || 0),
    headers: msg.headers || {},
    bodyBuf: msg.bodyBase64 ? Buffer.from(msg.bodyBase64, 'base64') : Buffer.alloc(0),
  };
}

function hikerFetchSync(url, opt = {}, rule = null) {
  const urlStr = String(url || '').trim();
  if (urlStr.startsWith('hiker://page/')) {
    const pg = findHikerPage(rule, urlStr);
    return pg ? JSON.stringify(pg) : '';
  }
  const res = hikerFetchSyncRaw(urlStr, opt);
  const bodyStr = (opt && opt.toHex) ? res.bodyBuf.toString('hex') : res.bodyBuf.toString('utf8');
  if (opt && (opt.withStatusCode || opt.withHeaders)) {
    return JSON.stringify({ statusCode: res.status, headers: res.headers, body: bodyStr });
  }
  return bodyStr;
}

function hikerMakeCryptoUtil() {
  function wrapData(buf) {
    const b = Buffer.isBuffer(buf) ? buf : Buffer.from(buf || '');
    return {
      _buf: b,
      toInputStream() { return b; },
      toUTF8() { return b.toString('utf8'); },
      toBase64() { return b.toString('base64'); },
      toHex() { return b.toString('hex'); },
    };
  }
  function runCipher(isEncrypt, dataWrap, keyWrap, opt = {}) {
    const dataBuf = dataWrap && dataWrap._buf ? dataWrap._buf : Buffer.from(dataWrap || '');
    const keyBuf = keyWrap && keyWrap._buf ? keyWrap._buf : Buffer.from(String(keyWrap || ''), 'utf8');
    const ivWrap = opt.iv;
    const ivBuf = ivWrap ? (ivWrap._buf ? ivWrap._buf : Buffer.from(String(ivWrap), 'utf8')) : Buffer.alloc(0);
    const modeStr = String(opt.mode || 'AES/CBC/PKCS7Padding').toUpperCase();
    const isEcb = modeStr.includes('ECB');
    const bits = keyBuf.length * 8;
    const algo = `aes-${bits}-${isEcb ? 'ecb' : 'cbc'}`;
    const c = isEncrypt
      ? crypto.createCipheriv(algo, keyBuf, isEcb ? null : ivBuf)
      : crypto.createDecipheriv(algo, keyBuf, isEcb ? null : ivBuf);
    if (modeStr.includes('NOPADDING')) c.setAutoPadding(false);
    const out = Buffer.concat([c.update(dataBuf), c.final()]);
    return wrapData(out);
  }
  return {
    Data: {
      parseUTF8(s) { return wrapData(Buffer.from(String(s ?? ''), 'utf8')); },
      parseBase64(s) { return wrapData(Buffer.from(String(s ?? ''), 'base64')); },
      parseHex(s) { return wrapData(Buffer.from(String(s ?? ''), 'hex')); },
      parseInputStream(buf) { return wrapData(buf); },
    },
    AES: {
      decrypt(d, k, opt) { return runCipher(false, d, k, opt); },
      encrypt(d, k, opt) { return runCipher(true, d, k, opt); },
    },
  };
}

function hikerMakeDollar(state, opts) {
  const fn = (u, headersObj) => ({
    lazyRule(cb, ...args) {
      return `${String(u ?? '')}@lazyRule=.js:(${cb.toString()}).apply(null,${JSON.stringify(args)})`;
    },
    rule(cb, ...args) {
      return `${String(u ?? '')}@rule=.js:(${cb.toString()}).apply(null,${JSON.stringify(args)})`;
    },
    image(cb, ...args) {
      const hPart = headersObj && typeof headersObj === 'object' ? `@Headers=${JSON.stringify(headersObj)}` : '';
      return `${String(u ?? '')}${hPart}@js=(${cb.toString()}).apply(null,${JSON.stringify(args)})`;
    },
  });
  fn.exports = {};
  fn.toString = (cb, ...args) => `(${cb.toString()}).apply(null,${JSON.stringify(args)})`;
  fn.require = (mod) => {
    const m = String(mod || '').trim();
    if (m.toLowerCase().includes('crypto')) return hikerMakeCryptoUtil();
    const rule = opts && opts.rule;
    const pageObj = findHikerPage(rule, m);
    if (pageObj && pageObj.rule) {
      const subRes = runHikerScript(pageObj.rule, state, {
        ...opts,
        onResult: opts && opts.onResult,
      });
      if (subRes.exports && Object.keys(subRes.exports).length > 0) return subRes.exports;
      return subRes.ret !== undefined ? subRes.ret : subRes.exports;
    }
    return {};
  };
  return fn;
}

const hikerRuleCache = new Map();
const hikerStateMap = new Map();
const hikerImgTokenMap = new Map();

function getHikerState(ruleKey) {
  let st = hikerStateMap.get(ruleKey);
  if (!st) {
    st = { vars: new Map(), items: new Map(), cats: new Map() };
    hikerStateMap.set(ruleKey, st);
  }
  return st;
}

function isHikerSource(api) {
  const s = String(api || '').trim();
  return /\.hiker(?:$|\?)/i.test(s) || s.includes('home_rule_v2');
}

function parseHikerRule(apiPath) {
  const key = String(apiPath || '').trim();
  let raw = key;
  let mtimeMs = 0;
  if (!key.includes('home_rule_v2') && fsSync.existsSync(key)) {
    const stat = fsSync.statSync(key);
    mtimeMs = stat.mtimeMs;
    const cached = hikerRuleCache.get(key);
    if (cached && cached.mtimeMs === mtimeMs) return cached.rule;
    raw = fsSync.readFileSync(key, 'utf8').trim();
  }
  let rule = null;
  const b64Idx = raw.indexOf('base64://');
  if (b64Idx >= 0) {
    let b64 = raw.slice(b64Idx + 'base64://'.length).trim();
    if (b64.startsWith('@')) {
      const secondAt = b64.indexOf('@', 1);
      if (secondAt > 0) b64 = b64.slice(secondAt + 1);
    }
    b64 = b64.split(/\s+/)[0];
    rule = JSON.parse(Buffer.from(b64, 'base64').toString('utf8'));
  } else if (raw.startsWith('{')) {
    rule = JSON.parse(raw);
  } else {
    rule = JSON.parse(Buffer.from(raw, 'base64').toString('utf8'));
  }
  hikerRuleCache.set(key, { mtimeMs, rule });
  return rule;
}

function registerHikerImgProxy(picUrl, bridgePort) {
  const raw = String(picUrl || '').trim();
  if (!raw) return '';
  const jsIdx = raw.indexOf('@js=');
  if (jsIdx < 0) return raw;
  let beforeJs = raw.slice(0, jsIdx).trim();
  const jsCode = raw.slice(jsIdx + 4).trim();
  let extraHeaders = {};
  const hIdx = beforeJs.indexOf('@Headers=');
  if (hIdx >= 0) {
    const hRaw = beforeJs.slice(hIdx + '@Headers='.length).trim();
    beforeJs = beforeJs.slice(0, hIdx).trim();
    try { extraHeaders = JSON.parse(hRaw) || {}; } catch (_) {}
  }
  const imgUrl = beforeJs;
  const token = crypto.createHash('md5').update(raw).digest('hex').slice(0, 16);
  if (hikerImgTokenMap.size > 600) {
    const firstKey = hikerImgTokenMap.keys().next().value;
    if (firstKey) hikerImgTokenMap.delete(firstKey);
  }
  hikerImgTokenMap.set(token, { imgUrl, jsCode, extraHeaders });
  return `${HIKER_LOCAL_ORIGIN}:${bridgePort}/hiker/img?token=${token}`;
}

function extractHikerParam(myUrl, key, defVal = '') {
  const k = String(key || '').trim();
  if (!k) return defVal;
  const qIdx = String(myUrl || '').indexOf('?');
  if (qIdx < 0) return defVal;
  const qStr = String(myUrl).slice(qIdx + 1).split('#')[0];
  try {
    const sp = new URLSearchParams(qStr);
    if (sp.has(k)) return sp.get(k);
  } catch (_) {}
  return defVal;
}


function makeHikerJavaShims() {
  const toBuf = (arr) => {
    if (Buffer.isBuffer(arr)) return arr;
    if (arr instanceof Uint8Array || arr instanceof Int8Array) return Buffer.from(arr.buffer, arr.byteOffset, arr.byteLength);
    if (Array.isArray(arr)) return Buffer.from(arr.map((b) => Number(b) & 255));
    if (typeof arr === 'string') return Buffer.from(arr, 'utf8');
    return Buffer.alloc(0);
  };
  const toSignedByteArr = (buf) => {
    const out = new Int8Array(buf.length);
    for (let i = 0; i < buf.length; i++) out[i] = buf[i] > 127 ? buf[i] - 256 : buf[i];
    return out;
  };
  class ByteArrayOutputStream {
    constructor() { this._chunks = []; }
    write(b, off, len) {
      if (typeof b === 'number') { this._chunks.push(Buffer.from([b & 255])); return; }
      const buf = toBuf(b);
      if (off !== undefined && len !== undefined) this._chunks.push(buf.subarray(off, off + len));
      else this._chunks.push(buf);
    }
    flush() {}
    close() {}
    toByteArray() { return toSignedByteArr(Buffer.concat(this._chunks)); }
  }
  class ByteArrayInputStream {
    constructor(b) { this._buf = toBuf(b); this._pos = 0; }
    read(target, off = 0, len) {
      if (!target) return this._pos < this._buf.length ? this._buf[this._pos++] : -1;
      if (this._pos >= this._buf.length) return -1;
      const n = Math.min(len !== undefined ? len : target.length - off, this._buf.length - this._pos);
      for (let i = 0; i < n; i++) { const v = this._buf[this._pos++]; target[off + i] = v > 127 ? v - 256 : v; }
      return n;
    }
    close() {}
  }
  class GZIPOutputStream {
    constructor(out) { this._out = out; this._chunks = []; }
    write(b, off, len) {
      const buf = toBuf(b);
      this._chunks.push(off !== undefined && len !== undefined ? buf.subarray(off, off + len) : buf);
    }
    finish() { this._out.write(zlib.gzipSync(Buffer.concat(this._chunks))); this._chunks = []; }
    close() { if (this._chunks.length) this.finish(); }
  }
  class GZIPInputStream {
    constructor(bais) { this._inner = new ByteArrayInputStream(zlib.gunzipSync(bais._buf)); }
    read(target, off, len) { return this._inner.read(target, off, len); }
    close() {}
  }
  function JString(val, charset) {
    const cs = String(charset || 'utf8').toLowerCase().replace('-', '');
    const s = (Buffer.isBuffer(val) || val instanceof Int8Array || val instanceof Uint8Array || Array.isArray(val))
      ? toBuf(val).toString(cs)
      : String(val ?? '');
    const obj = new String(s);
    obj.getBytes = (c) => toSignedByteArr(Buffer.from(s, String(c || 'utf8').toLowerCase().replace('-', '')));
    obj.toString = () => s;
    obj.valueOf = () => s;
    return obj;
  }
  class JURL {
    constructor(u) { this._url = String(u || ''); }
    openConnection() {
      const url = this._url;
      let method = 'GET', timeout = 7000, headers = {}, outStream = null, resp = null;
      const exec = () => {
        if (resp) return resp;
        const opt = { method, headers, timeout: Math.min(Math.max(timeout, 3000), 8000), rawBinary: true };
        if (outStream && method !== 'GET' && method !== 'HEAD') {
          opt.bodyBase64 = toBuf(outStream.toByteArray()).toString('base64');
        }
        resp = hikerFetchSyncRaw(url, opt);
        return resp;
      };
      return {
        setConnectTimeout(ms) { timeout = Math.min(Number(ms) || 7000, 8000); },
        setReadTimeout(ms) { timeout = Math.min(Number(ms) || 7000, 8000); },
        setUseCaches() {}, setDoInput() {}, setDoOutput() {}, setFixedLengthStreamingMode() {}, setInstanceFollowRedirects() {},
        setRequestMethod(m) { method = String(m || 'GET').toUpperCase(); },
        setRequestProperty(k, v) { headers[String(k)] = String(v); },
        getOutputStream() { outStream = new ByteArrayOutputStream(); return outStream; },
        getResponseCode() { return exec().status; },
        getInputStream() { const r = exec(); return r.status >= 200 && r.status < 400 ? new ByteArrayInputStream(r.bodyBuf) : null; },
        getErrorStream() { const r = exec(); return r.status >= 400 ? new ByteArrayInputStream(r.bodyBuf) : null; },
        getHeaderField(k) { const r = exec(); return r.headers[String(k || '').toLowerCase()] || null; },
        disconnect() {},
      };
    }
  }
  const java = {
    lang: {
      Byte: { TYPE: 'byte' },
      String: JString,
      reflect: { Array: { newInstance: (_, len) => new Int8Array(Number(len) || 0) } },
    },
    io: { ByteArrayInputStream, ByteArrayOutputStream },
    net: { URL: JURL },
    security: {
      SecureRandom: class { nextBytes(arr) { const rb = crypto.randomBytes(arr.length); for (let i = 0; i < arr.length; i++) arr[i] = rb[i] > 127 ? rb[i] - 256 : rb[i]; } },
      MessageDigest: { getInstance: (alg) => ({ digest: (b) => toSignedByteArr(crypto.createHash(String(alg).toLowerCase().replace('-', '')).update(toBuf(b)).digest()) }) },
    },
    util: {
      UUID: { randomUUID: () => ({ toString: () => crypto.randomUUID() }) },
      zip: { GZIPInputStream, GZIPOutputStream },
    },
  };
  const javax = {
    crypto: {
      spec: {
        SecretKeySpec: class { constructor(k, alg) { this.key = toBuf(k); this.alg = alg; } },
        IvParameterSpec: class { constructor(iv) { this.iv = toBuf(iv); } },
      },
      Mac: {
        getInstance: (alg) => {
          let key = Buffer.alloc(0);
          const nodeAlg = String(alg || 'HmacSHA256').toLowerCase().replace(/^hmac/, '');
          return {
            init(spec) { key = toBuf(spec.key || spec); },
            doFinal(msg) { return toSignedByteArr(crypto.createHmac(nodeAlg, key).update(toBuf(msg)).digest()); },
          };
        },
      },
      Cipher: {
        ENCRYPT_MODE: 1,
        DECRYPT_MODE: 2,
        getInstance: (trans) => {
          let mode = 1, key = Buffer.alloc(0), iv = Buffer.alloc(0);
          const t = String(trans || '').toUpperCase();
          return {
            init(m, keySpec, ivSpec) { mode = m; key = toBuf(keySpec.key || keySpec); iv = ivSpec ? toBuf(ivSpec.iv || ivSpec) : Buffer.alloc(0); },
            doFinal(data) {
              const bits = key.length * 8;
              const isEcb = t.includes('ECB');
              const alg = isEcb ? `aes-${bits}-ecb` : `aes-${bits}-cbc`;
              const c = mode === 1 ? crypto.createCipheriv(alg, key, isEcb ? null : iv) : crypto.createDecipheriv(alg, key, isEcb ? null : iv);
              if (t.includes('NOPADDING')) c.setAutoPadding(false);
              return toSignedByteArr(Buffer.concat([c.update(toBuf(data)), c.final()]));
            },
          };
        },
      },
    },
  };
  return { java, javax };
}

function runHikerScript(scriptText, state, opts = {}) {
  const rawScript = String(scriptText || '').trim();
  if (!rawScript) return { result: [], ret: undefined, exports: {} };
  const jsCode = rawScript.replace(/^(?:\.js:|js:)/i, '');
  let captured = [];
  let cachedResCode = null;
  const myUrl = String(opts.myUrl || '');
  const onResult = typeof opts.onResult === 'function' ? opts.onResult : (arr) => { captured = arr; };
  const dollar = hikerMakeDollar(state, { ...opts, onResult });
  const { java, javax } = makeHikerJavaShims();
  const ctx = vm.createContext({
    java,
    javax,
    Packages: { java, javax },
    MY_URL: myUrl,
    MY_PAGE: Number(opts.myPage || 1),
    MY_KEYWORD: String(opts.myKeyword || ''),
    MY_RULE: opts.rule || {},
    MY_HOME: myUrl,
    MOBILE_UA: HIKER_MOBILE_UA,
    PC_UA: HIKER_PC_UA,
    input: opts.input !== undefined ? opts.input : myUrl,
    $: dollar,
    fetch: (u, o) => hikerFetchSync(u, o, opts.rule),
    request: (u, o) => hikerFetchSync(u, o, opts.rule),
    post: (u, o) => hikerFetchSync(u, Object.assign({}, o || {}, { method: 'POST' }), opts.rule),
    getParam: (k, d = '') => extractHikerParam(myUrl, k, d),
    getResCode: () => {
      if (cachedResCode === null) {
        cachedResCode = /^https?:\/\//i.test(myUrl) ? hikerFetchSync(myUrl, { headers: { 'User-Agent': HIKER_MOBILE_UA } }, opts.rule) : '';
      }
      return cachedResCode;
    },
    getMyVar: (k, d = '') => (state.vars.has(String(k)) ? state.vars.get(String(k)) : d),
    putMyVar: (k, v) => state.vars.set(String(k), String(v ?? '')),
    clearMyVar: (k) => state.vars.delete(String(k)),
    getItem: (k, d = '') => (state.vars.has('item:' + k) ? state.vars.get('item:' + k) : d),
    setItem: (k, v) => state.vars.set('item:' + k, String(v ?? '')),
    clearItem: (k) => state.vars.delete('item:' + k),
    getVar: (k, d = '') => (state.vars.has(String(k)) ? state.vars.get(String(k)) : d),
    putVar: (k, v) => state.vars.set(String(k), String(v ?? '')),
    base64Encode: (s) => Buffer.from(String(s ?? ''), 'utf8').toString('base64'),
    base64Decode: (s) => Buffer.from(String(s ?? ''), 'base64').toString('utf8'),
    md5: (s) => crypto.createHash('md5').update(String(s ?? '')).digest('hex'),
    joinUrl: (base, rel) => { try { return new URL(String(rel || ''), String(base || '')).toString(); } catch (_) { return String(rel || ''); } },
    refreshPage: () => {},
    toast: () => {},
    back: () => {},
    log: () => {},
    print: () => {},
    setResult: (arr) => { if (Array.isArray(arr)) { captured = arr; onResult(arr); } },
    console,
    Buffer,
    URL,
  });
  const ret = vm.runInContext(jsCode, ctx, { timeout: 45000 });
  return { result: captured, ret, exports: dollar.exports };
}

const HIKER_NON_VIDEO_COLS = new Set([
  'scroll_button', 'flex_button', 'blank_block', 'line', 'line_blank',
  'text_center_1', 'text_1', 'rich_text', 'long_text', 'big_blank_block',
  'input', 'icon_round_small_4', 'text_icon',
]);

function mapHikerItems(rawItems, state, bridgePort, isDetailMode = false) {
  const classes = [];
  const videos = [];
  let catIdx = 0;
  for (const item of rawItems || []) {
    if (!item || typeof item !== 'object') continue;
    const col = String(item.col_type || '').toLowerCase();
    const title = String(item.title || '').replace(/<[^>]+>/g, '').replace(/[“”‘‘’’]/g, '').trim();
    const url = String(item.url || '').trim();
    if (!isDetailMode && (col === 'scroll_button' || col === 'flex_button') && title && url.includes('@lazyRule=')) {
      const tid = `hcat_${catIdx++}`;
      state.cats.set(tid, url);
      classes.push({ type_id: tid, type_name: title });
      continue;
    }
    if (isDetailMode) {
      if (!title || !url || url === 'hiker://empty' || url === 'javascript:;') continue;
      if (!url.includes('@lazyRule=') && !/^https?:\/\//i.test(url)) continue;
      const vodId = 'hk_' + crypto.createHash('md5').update(`${title}|${url}`).digest('hex').slice(0, 14);
      state.items.set(vodId, { vod_id: vodId, vod_name: title, vod_pic: '', vod_remarks: '', url });
      videos.push({ vod_id: vodId, vod_name: title, vod_pic: '', vod_remarks: '' });
      continue;
    }
    if (HIKER_NON_VIDEO_COLS.has(col) || !title || !url || url === 'hiker://empty' || url === 'javascript:;' || url.startsWith('hiker://page/')) continue;
    const vodId = 'hk_' + crypto.createHash('md5').update(`${title}|${url}`).digest('hex').slice(0, 14);
    const vodPic = registerHikerImgProxy(item.pic_url || item.img || item.pic || '', bridgePort);
    const vodRemarks = String(item.desc || '').replace(/<[^>]+>/g, '').trim();
    if (state.items.size > 1200) {
      const firstKey = state.items.keys().next().value;
      if (firstKey) state.items.delete(firstKey);
    }
    state.items.set(vodId, { vod_id: vodId, vod_name: title, vod_pic: vodPic, vod_remarks: vodRemarks, url });
    videos.push({ vod_id: vodId, vod_name: title, vod_pic: vodPic, vod_remarks: vodRemarks });
  }
  return { classes, videos };
}

function parseStaticHikerClasses(rule) {
  const names = String(rule.class_name || '').split('&').map((s) => s.trim()).filter(Boolean);
  const urls = String(rule.class_url || '').split('&').map((s) => s.trim());
  const out = [];
  for (let i = 0; i < names.length; i++) {
    out.push({ type_id: urls[i] || names[i], type_name: names[i] });
  }
  return out;
}

function parseHikerPlayReturn(rawRet) {
  let s = String(rawRet || '').trim();
  if (!s || s === 'hiker://empty') throw new Error('海阔规则未返回可播放地址');
  if (s.startsWith('toast://')) throw new Error(s.slice('toast://'.length));
  if (s.startsWith('pics://')) throw new Error('当前条目为图文相册，无视频播放流');
  if (s.startsWith('{')) {
    try {
      const obj = JSON.parse(s);
      if (obj && Array.isArray(obj.urls) && obj.urls.length > 0) {
        const firstUrl = String(obj.urls[0] || '').trim();
        const firstHeader = Array.isArray(obj.headers) && obj.headers[0] && typeof obj.headers[0] === 'object' ? obj.headers[0] : {};
        if (firstUrl) return { parse: 0, url: firstUrl, header: firstHeader };
      }
    } catch (_) {}
  }
  let header = {};
  const semiIdx = s.indexOf(';{');
  if (semiIdx > 0) {
    const metaRaw = s.slice(semiIdx + 1);
    s = s.slice(0, semiIdx).trim();
    try {
      const parsed = JSON.parse(metaRaw);
      if (parsed && typeof parsed.headers === 'object') header = parsed.headers;
      else if (parsed && typeof parsed === 'object') header = parsed;
    } catch (_) {}
  }
  return { parse: 0, url: s, header };
}

async function invokeHikerSpider(payload, bridgePort) {
  const api = String(payload.api || '').trim();
  const action = String(payload.action || '').trim();
  const p = payload.params && typeof payload.params === 'object' ? payload.params : {};
  const rule = parseHikerRule(api);
  const state = getHikerState(api);

  if (action === 'init') return { ok: true };

  if (action === 'home' || action === 'homeContent') {
    const staticClasses = parseStaticHikerClasses(rule);
    const firstClass = staticClasses[0] ? staticClasses[0].type_id : '';
    const myUrl = String(rule.url || 'hiker://empty').replace(/fyclass/g, firstClass).replace(/fypage/g, '1');
    const { result } = runHikerScript(rule.find_rule || '', state, { myUrl, myPage: 1, rule });
    const { classes: dynClasses, videos } = mapHikerItems(result, state, bridgePort);
    const classes = staticClasses.length > 0 ? staticClasses : dynClasses;
    return { class: classes, list: videos };
  }

  if (action === 'category' || action === 'categoryContent') {
    const tid = String(p.tid || p.t || payload.tid || '');
    const pg = Number(p.pg || payload.page || 1) || 1;
    const catLazy = state.cats.get(tid);
    if (catLazy && catLazy.includes('@lazyRule=')) {
      const [baseU, lazyCode] = catLazy.split('@lazyRule=');
      runHikerScript(lazyCode, state, { input: baseU, myUrl: baseU, myPage: pg, rule });
    }
    const myUrl = String(rule.url || 'hiker://empty').replace(/fyclass/g, tid).replace(/fypage/g, String(pg));
    const { result } = runHikerScript(rule.find_rule || '', state, { myUrl, myPage: pg, rule });
    const { videos } = mapHikerItems(result, state, bridgePort);
    return { page: pg, pagecount: 99, limit: videos.length || 20, total: 9999, list: videos };
  }

  if (action === 'search' || action === 'searchContent') {
    const wd = String(p.wd || p.keyword || p.key || payload.keyword || '').trim();
    const pg = Number(p.pg || payload.page || 1) || 1;
    if (!wd || !rule.searchFind) return { list: [] };
    const myUrl = String(rule.search_url || 'hiker://empty')
      .replace(/\*\*/g, encodeURIComponent(wd))
      .replace(/fypage/g, String(pg));
    const { result } = runHikerScript(rule.searchFind, state, { myUrl, myPage: pg, myKeyword: wd, rule });
    const { videos } = mapHikerItems(result, state, bridgePort);
    return { list: videos };
  }

  if (action === 'detail' || action === 'detailContent') {
    const rawId = p.ids ?? p.vod_id ?? p.id ?? payload.ids ?? payload.vod_id ?? '';
    const vodId = Array.isArray(rawId) ? String(rawId[0] || '') : String(rawId);
    const item = state.items.get(vodId) || { vod_id: vodId, vod_name: rule.title || '海阔视频', vod_pic: '', vod_remarks: '', url: vodId };
    let playUrl = `立即播放$${vodId}`;
    if (item.url.includes('@rule=')) {
      const [baseU, ruleCode] = item.url.split('@rule=');
      const { result } = runHikerScript(ruleCode, state, { input: baseU, myUrl: baseU, myPage: 1, rule });
      const { videos } = mapHikerItems(result, state, bridgePort, true);
      if (videos.length > 0) {
        playUrl = videos.map((v) => `${v.vod_name}$${v.vod_id}`).join('#');
      }
    } else if (!item.url.includes('@lazyRule=') && rule.detail_find_rule && rule.detail_find_rule.trim().startsWith('js:')) {
      const { result } = runHikerScript(rule.detail_find_rule, state, { myUrl: item.url, myPage: 1, rule });
      const { videos } = mapHikerItems(result, state, bridgePort, true);
      if (videos.length > 0) {
        playUrl = videos.map((v) => `${v.vod_name}$${v.vod_id}`).join('#');
      }
    }
    return {
      list: [{
        vod_id: item.vod_id,
        vod_name: item.vod_name,
        vod_pic: item.vod_pic,
        vod_remarks: item.vod_remarks,
        vod_play_from: rule.title || '海阔线路',
        vod_play_url: playUrl,
      }],
    };
  }

  if (action === 'play' || action === 'playerContent') {
    const rawId = String(p.id || p.url || payload.play_id || payload.id || '');
    const item = state.items.get(rawId);
    const targetUrl = item ? item.url : rawId;
    if (targetUrl.includes('@lazyRule=')) {
      const [baseU, lazyCode] = targetUrl.split('@lazyRule=');
      const { ret } = runHikerScript(lazyCode, state, { input: baseU, myUrl: baseU, myPage: 1, rule });
      return parseHikerPlayReturn(ret);
    }
    return parseHikerPlayReturn(targetUrl);
  }

  return {};
}

function handleHikerImageProxy(reqUrl, res) {
  const token = reqUrl.searchParams.get('token') || '';
  const entry = hikerImgTokenMap.get(token);
  if (!entry) {
    res.writeHead(404);
    return res.end('not found');
  }
  let u;
  try { u = new URL(entry.imgUrl); } catch (_) { res.writeHead(400); return res.end('bad url'); }
  const lib = u.protocol === 'https:' ? https : http;
  const reqHeaders = Object.assign({ 'User-Agent': HIKER_MOBILE_UA }, entry.extraHeaders || {});
  const imgReq = lib.get(u, {
    headers: reqHeaders,
    timeout: 12000,
    rejectUnauthorized: false,
  }, (imgRes) => {
    const chunks = [];
    imgRes.on('data', (c) => chunks.push(c));
    imgRes.on('end', () => {
      try {
        const rawBuf = Buffer.concat(chunks);
        const ctx = vm.createContext({
          input: rawBuf,
          $: hikerMakeDollar(null, {}),
          Buffer,
          console,
          log: () => {},
        });
        const out = vm.runInContext(entry.jsCode, ctx, { timeout: 5000 });
        const outBuf = Buffer.isBuffer(out) ? out : (out && out._buf ? out._buf : rawBuf);
        let ct = 'image/jpeg';
        if (outBuf.length >= 4) {
          if (outBuf[0] === 0x89 && outBuf[1] === 0x50) ct = 'image/png';
          else if (outBuf[0] === 0x52 && outBuf[1] === 0x49) ct = 'image/webp';
          else if (outBuf[0] === 0x47 && outBuf[1] === 0x49) ct = 'image/gif';
        }
        res.writeHead(200, { 'Content-Type': ct, 'Cache-Control': 'public, max-age=86400' });
        res.end(outBuf);
      } catch (e) {
        res.writeHead(500);
        res.end(String(e));
      }
    });
  });
  imgReq.on('error', (e) => { res.writeHead(502); res.end(String(e)); });
  imgReq.on('timeout', () => imgReq.destroy(new Error('timeout')));
}
// ==================== End HikerView Runtime ====================


const server = http.createServer(async (req, res) => {
  const url = (req.url || '').split('?')[0];
  if (req.method === 'GET' && url === '/health') {
    return sendJson(res, 200, { ok: true, kind: 'js', catpaw: true, version: process.version });
  }
  if (req.method === 'POST' && url === '/catpaw/import') {
    try {
      const { url: bundleUrl } = await readJson(req);
      const srv = await ensureCatpawServer(bundleUrl);
      const r = await fetch(`http://127.0.0.1:${srv.port}/config`, {
        signal: AbortSignal.timeout(10000),
      });
      if (!r.ok) throw new Error(`CatPawOpen /config returned HTTP ${r.status}`);
      const config = await r.json();
      return sendJson(res, 200, { ok: true, port: srv.port, bundle_url: bundleUrl, config });
    } catch (err) {
      return sendJson(res, 500, { ok: false, error: String(err) });
    }
  }
  if (req.method === 'GET' && url === '/hiker/img') {
    const reqUrl = new URL(req.url || '/', `${HIKER_LOCAL_ORIGIN}:${port}`);
    return handleHikerImageProxy(reqUrl, res);
  }
  if (req.method === 'POST' && url === '/spider/invoke') {
    try {
      const { action, site_id, source_type, api, ext, base_url, jar_url, params, drive_cookies } = await readJson(req);
      if (isHikerSource(api)) {
        const out = await invokeHikerSpider({ action, api, ext, params }, port);
        return sendJson(res, 200, out);
      }
      if (source_type === 'spider_catpaw' || (typeof api === 'string' && api.startsWith('/spider/'))) {
        const bundleUrl = base_url || jar_url || params?.bundle_url || '';
        const srv = await ensureCatpawServer(bundleUrl, drive_cookies);
        const out = await invokeCatpawSpider(srv, api, action, ext, params);
        return sendJson(res, 200, out);
      }
      const entry = await loadSpider(site_id, api, ext, base_url);
      const { spider } = entry;
      const isDrpyEngine = typeof spider?.getRule === 'function' || typeof spider?.DRPY === 'function';

      if (action === 'home' || action === 'homeContent') {
        const homeFn = ['homeContent', 'home'].find((n) => typeof spider?.[n] === 'function');
        const vodFn = ['homeVod', 'homeVideoContent'].find((n) => typeof spider?.[n] === 'function');
        if (!homeFn && !vodFn) throw new Error(`Unsupported action: ${action}`);
        let result = homeFn
          ? normalize(await spider[homeFn](isDrpyEngine ? true : (params ?? {}), ext))
          : {};
        if (result && typeof result === 'object' && (!Array.isArray(result.list) || result.list.length === 0) && vodFn) {
          const vodResult = normalize(await spider[vodFn](isDrpyEngine ? {} : undefined));
          if (vodResult && typeof vodResult === 'object' && Array.isArray(vodResult.list)) {
            result = { ...result, list: vodResult.list };
          }
        }
        return sendJson(res, 200, result);
      }

      if (action === 'category' || action === 'categoryContent') {
        const catFn = spider?.categoryContent || spider?.category;
        if (typeof catFn !== 'function') throw new Error(`Unsupported action: ${action}`);
        const p = params ?? {};
        const out = await catFn.call(spider, String(p.tid || ''), String(p.pg || '1'), true, p.extend || {});
        return sendJson(res, 200, normalize(out));
      }

      if (action === 'detail' || action === 'detailContent') {
        const detailFn = spider?.detailContent || spider?.detail;
        if (typeof detailFn !== 'function') throw new Error(`Unsupported action: ${action}`);
        const p = params ?? {};
        const rawIds = p.ids ?? p.vod_id ?? p.id ?? '';
        const idList = Array.isArray(rawIds)
          ? rawIds.map((x) => String(x))
          : (String(rawIds) ? [String(rawIds)] : []);
        const out = await detailFn.call(spider, detailFn.name === 'detail' && idList.length === 1 ? idList[0] : idList);
        return sendJson(res, 200, normalize(out));
      }

      if (action === 'search' || action === 'searchContent') {
        const searchFn = spider?.searchContent || spider?.search;
        if (typeof searchFn !== 'function') throw new Error(`Unsupported action: ${action}`);
        const p = params ?? {};
        const wd = String(p.wd || p.keyword || p.key || '');
        const quick = Boolean(p.quick);
        const pg = String(p.pg || p.page || '1');
        const out = await searchFn.call(spider, wd, quick, pg);
        return sendJson(res, 200, normalize(out));
      }

      if (action === 'play' || action === 'playerContent') {
        const playFn = spider?.playerContent || spider?.play;
        if (typeof playFn !== 'function') throw new Error(`Unsupported action: ${action}`);
        const p = params ?? {};
        const flag = String(p.flag || p.route_name || '');
        const id = String(p.id || p.url || '');
        const vipFlags = Array.isArray(p.vipFlags) ? p.vipFlags : [];
        const out = await playFn.call(spider, flag, id, vipFlags);
        return sendJson(res, 200, normalize(out));
      }

      const candidates = ACTION_ALIASES[action] || [action];
      const fnName = candidates.find((n) => typeof spider?.[n] === 'function');
      if (!fnName) throw new Error(`Unsupported action: ${action}`);
      if (fnName === 'init') {
        const out = await spider.init(ext ?? params);
        entry.initialized = true;
        return sendJson(res, 200, normalize(out));
      }
      const arg = params ?? {};
      const out = await spider[fnName](arg, ext);
      return sendJson(res, 200, normalize(out));
    } catch (err) {
      return sendJson(res, 500, { error: String(err) });
    }
  }
  sendJson(res, 404, { error: 'Not found' });
});

const host = '127.0.0.' + '1';
server.listen(port, host, () => {
  console.log(`[solis-js-bridge] listening on http://${host}:${port}`);
});
