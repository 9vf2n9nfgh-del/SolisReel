'use strict';

const http = require('node:http');
const https = require('node:https');
const net = require('node:net');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const zlib = require('node:zlib');

function parseArgs(argv) {
  let port = 19803;
  let dataDir = path.join(process.cwd(), 'catpaw-data');
  for (let i = 2; i < argv.length; i++) {
    if (argv[i] === '--port' && argv[i + 1]) {
      const p = Number(argv[i + 1]);
      if (Number.isFinite(p) && p > 0) port = p;
      i++;
    } else if (argv[i] === '--data-dir' && argv[i + 1]) {
      dataDir = argv[i + 1];
      i++;
    }
  }
  return { port, dataDir };
}

const { port: BRIDGE_PORT, dataDir: DATA_DIR } = parseArgs(process.argv);
fs.mkdirSync(DATA_DIR, { recursive: true });
process.on('uncaughtException', (e) => {
  if (e && e.code === 'ERR_HTTP_HEADERS_SENT') return;
  console.error('[catpaw-android-bridge] uncaughtException:', e);
});

function stripMd5Suffix(rawUrl) {
  const s = String(rawUrl || '').trim();
  const qIdx = s.indexOf('?');
  const hIdx = s.indexOf('#');
  const cut = Math.min(qIdx === -1 ? s.length : qIdx, hIdx === -1 ? s.length : hIdx);
  const head = s.slice(0, cut);
  const tail = s.slice(cut);
  if (head.toLowerCase().endsWith('.js.md5')) {
    return head.slice(0, -4) + tail;
  }
  return s;
}

function fetchWithBasicAuth(rawUrl, timeoutMs = 45000, redirects = 5) {
  return new Promise((resolve, reject) => {
    let parsed;
    try {
      parsed = new URL(rawUrl);
    } catch (e) {
      return reject(new Error(`Invalid URL: ${rawUrl}`));
    }
    const headers = {
      'User-Agent': 'okhttp/4.12.0',
      'Accept': '*/*',
    };
    if (parsed.username || parsed.password) {
      const creds = `${decodeURIComponent(parsed.username)}:${decodeURIComponent(parsed.password)}`;
      headers['Authorization'] = `Basic ${Buffer.from(creds).toString('base64')}`;
    }
    const lib = parsed.protocol === 'https:' ? https : http;
    const req = lib.request(
      {
        protocol: parsed.protocol,
        hostname: parsed.hostname,
        port: parsed.port || undefined,
        path: parsed.pathname + parsed.search,
        method: 'GET',
        headers,
        timeout: timeoutMs,
      },
      (res) => {
        if (
          res.statusCode &&
          res.statusCode >= 300 &&
          res.statusCode < 400 &&
          res.headers.location &&
          redirects > 0
        ) {
          res.resume();
          const nextUrl = new URL(res.headers.location, parsed).toString();
          return fetchWithBasicAuth(nextUrl, timeoutMs, redirects - 1).then(resolve, reject);
        }
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => {
          const buf = Buffer.concat(chunks);
          if (!res.statusCode || res.statusCode < 200 || res.statusCode >= 300) {
            return reject(new Error(`HTTP ${res.statusCode || 0} fetching ${parsed.origin}${parsed.pathname}`));
          }
          resolve(buf);
        });
      }
    );
    req.on('timeout', () => req.destroy(new Error(`Timeout fetching ${parsed.hostname}`)));
    req.on('error', reject);
    req.end();
  });
}

function localHttpJson(targetUrl, method = 'GET', bodyObj = null, timeoutMs = 30000) {
  return new Promise((resolve, reject) => {
    const parsed = new URL(targetUrl);
    const payload = bodyObj != null ? JSON.stringify(bodyObj) : null;
    const headers = { 'Accept': 'application/json' };
    if (payload != null) {
      headers['Content-Type'] = 'application/json; charset=utf-8';
      headers['Content-Length'] = Buffer.byteLength(payload);
    }
    const req = http.request(
      {
        hostname: parsed.hostname,
        port: parsed.port,
        path: parsed.pathname + parsed.search,
        method,
        headers,
        timeout: timeoutMs,
      },
      (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => {
          const text = Buffer.concat(chunks).toString('utf8');
          resolve({ status: res.statusCode || 0, text });
        });
      }
    );
    req.on('timeout', () => req.destroy(new Error(`Local CatPaw request timeout: ${targetUrl}`)));
    req.on('error', reject);
    if (payload != null) req.write(payload);
    req.end();
  });
}

function allocateFreePort() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.unref();
    srv.on('error', reject);
    srv.listen(0, '127.0.0.1', () => {
      const addr = srv.address();
      const p = addr && typeof addr === 'object' ? addr.port : 0;
      srv.close(() => resolve(p));
    });
  });
}

async function ensureCatpawBundleFile(rawUrl) {
  const jsUrl = stripMd5Suffix(rawUrl);
  const hash = crypto.createHash('sha1').update(jsUrl).digest('hex').slice(0, 16);
  const bundleDir = path.join(DATA_DIR, 'bundles', hash);
  const jsPath = path.join(bundleDir, 'index.js');
  const md5Path = path.join(bundleDir, 'index.js.md5');
  fs.mkdirSync(bundleDir, { recursive: true });

  let remoteMd5 = '';
  if (String(rawUrl || '').toLowerCase().split('?')[0].endsWith('.js.md5')) {
    try {
      const md5Buf = await fetchWithBasicAuth(rawUrl, 15000);
      remoteMd5 = md5Buf.toString('utf8').trim();
    } catch (_) {
      // fallback to downloading index.js directly
    }
  }

  let localMd5 = '';
  try {
    if (fs.existsSync(md5Path)) localMd5 = fs.readFileSync(md5Path, 'utf8').trim();
  } catch (_) {}

  const hasValidJs = fs.existsSync(jsPath) && fs.statSync(jsPath).size > 1024;
  if (!hasValidJs || (remoteMd5 && remoteMd5 !== localMd5)) {
    const jsBuf = await fetchWithBasicAuth(jsUrl, 60000);
    if (!jsBuf || jsBuf.length < 512) {
      throw new Error(`CatPaw bundle too small (${jsBuf ? jsBuf.length : 0} bytes)`);
    }
    fs.writeFileSync(jsPath, jsBuf);
    if (remoteMd5) {
      fs.writeFileSync(md5Path, remoteMd5, 'utf8');
    }
  }

  return { jsUrl, jsPath, bundleDir };
}

let activeBundle = null; // { jsUrl, jsPath, port, mod, initedSites: Set<string>, cookieSig }
let loadLock = Promise.resolve();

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
    } catch (_) {}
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
    aliyun: pick('aliyun', 'ali', 'ali_token', 'alitoken'),
    pan115: pick('pan115', '115', 'y115', '115_cookie'),
    baidu: pick('baidu', 'baidu_cookie'),
    pan123: pick('pan123', '123', '123pan'),
    pan189: pick('pan189', '189', 'tianyi', 'cloud189'),
    guangya: pick('guangya', 'guangya_cookie'),
    xunlei: pick('xunlei', 'xunlei_cookie'),
    bilibili: pick('bilibili', 'bili', 'bili_cookie'),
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
    ali: { token: norm.aliyun },
    y115: { cookie: norm.pan115 },
    pan115: { cookie: norm.pan115 },
    baidu: { cookie: norm.baidu, baidu_cookie: norm.baidu },
    pan123: { pan_auth: norm.pan123, auth: norm.pan123 },
    pan189: { cookie: norm.pan189 },
    tianyi: { cookie: norm.pan189 },
    guangya: { cookie: norm.guangya },
    xunlei: { cookie: norm.xunlei },
    bilibili: { cookie: norm.bilibili },
  };
}

function syncCatpawDbCookiesSync(stateDir, norm) {
  const ensureObj = (parent, key) => {
    if (!parent[key] || typeof parent[key] !== 'object') parent[key] = {};
    return parent[key];
  };
  for (const fname of ['default.db.json', 'test0.db.json']) {
    const dbPath = path.join(stateDir, fname);
    let db = {};
    try {
      if (fs.existsSync(dbPath)) {
        const parsed = JSON.parse(fs.readFileSync(dbPath, 'utf8'));
        if (parsed && typeof parsed === 'object') db = parsed;
      }
    } catch (_) {}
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
    try {
      fs.writeFileSync(dbPath, JSON.stringify(db, null, 2), 'utf8');
    } catch (_) {}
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
        const r = await localHttpJson(`http://127.0.0.1:${port}/website/api/credential/${provider}/${field}`, 'PUT', { value }, 3000);
        if (r.status >= 200 && r.status < 300) anyOk = true;
      } catch (_) {}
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

function withLoadLock(fn) {
  const next = loadLock.then(fn, fn);
  loadLock = next.catch(() => {});
  return next;
}

async function ensureCatpawServer(rawUrl, driveCookies = null) {
  return withLoadLock(async () => {
    const { jsUrl, jsPath, bundleDir } = await ensureCatpawBundleFile(rawUrl);
    const normCookies = normalizeDriveCookies(driveCookies);
    const hasAnyCookie = Object.values(normCookies).some(Boolean);
    const cookieSig = JSON.stringify(normCookies);

    if (activeBundle && activeBundle.jsUrl === jsUrl && activeBundle.port) {
      try {
        const probe = await localHttpJson(`http://127.0.0.1:${activeBundle.port}/config`, 'GET', null, 3000);
        if (probe.status >= 200 && probe.status < 300) {
          if (!hasAnyCookie || activeBundle.cookieSig === cookieSig) {
            return activeBundle;
          }
          const liveSynced = await pushCatpawHttpCredentials(activeBundle.port, normCookies);
          if (liveSynced) {
            activeBundle.cookieSig = cookieSig;
            return activeBundle;
          }
        }
      } catch (_) {}
    }

    if (activeBundle && activeBundle.mod && typeof activeBundle.mod.stop === 'function') {
      try {
        await activeBundle.mod.stop();
      } catch (_) {}
    }
    if (activeBundle && activeBundle.jsPath) {
      try {
        delete require.cache[require.resolve(activeBundle.jsPath)];
      } catch (_) {}
    }
    activeBundle = null;

    const port = await allocateFreePort();
    const stateDir = path.join(bundleDir, 'data');
    fs.mkdirSync(stateDir, { recursive: true });
    if (hasAnyCookie) {
      syncCatpawDbCookiesSync(stateDir, normCookies);
    }

    process.env.DEV_HTTP_PORT = String(port);
    process.env.NODE_PATH = stateDir;
    process.env.NODE_TLS_REJECT_UNAUTHORIZED = '0';
    globalThis.catServerFactory = (handler) => http.createServer(handler);
    globalThis.catDartServerPort = () => 0;
    globalThis.messageToDart = async () => null;

    const mod = require(jsPath);
    if (!mod || typeof mod.start !== 'function') {
      throw new Error('Invalid CatPawOpen bundle: missing start() export');
    }
    let startError = null;
    try {
      const maybePromise = mod.start(buildCatpawStartConfig(normCookies));
      if (maybePromise && typeof maybePromise.catch === 'function') {
        maybePromise.catch((e) => {
          startError = e;
        });
      }
    } catch (e) {
      startError = e;
    }

    let ready = false;
    for (let i = 0; i < 40; i++) {
      if (startError) {
        throw startError;
      }
      try {
        const probe = await localHttpJson(`http://127.0.0.1:${port}/config`, 'GET', null, 2000);
        if (probe.status >= 200 && probe.status < 300) {
          ready = true;
          break;
        }
      } catch (_) {}
      await new Promise((r) => setTimeout(r, 250));
    }
    if (!ready) {
      throw new Error(`CatPawOpen server did not respond on 127.0.0.1:${port}/config`);
    }

    if (hasAnyCookie) {
      await pushCatpawHttpCredentials(port, normCookies);
    }
    activeBundle = { jsUrl, jsPath, port, mod, initedSites: new Set(), cookieSig };
    return activeBundle;
  });
}

async function invokeCatpawSpider(payload) {
  const p = payload.params && typeof payload.params === 'object' ? payload.params : {};
  const bundleUrl = payload.base_url || payload.jar_url || p.bundle_url || payload.bundle_url || '';
  if (!bundleUrl) {
    throw new Error('Missing CatPaw bundle base_url');
  }
  const entry = await ensureCatpawServer(bundleUrl, payload.drive_cookies);
  let apiPath = String(payload.api || '').trim();
  if (!apiPath.startsWith('/')) apiPath = '/' + apiPath;
  apiPath = apiPath.replace(/\/+$/, '');
  const baseEndpoint = `http://127.0.0.1:${entry.port}${apiPath}`;

  if (!entry.initedSites.has(apiPath)) {
    try {
      await localHttpJson(`${baseEndpoint}/init`, 'POST', { ext: payload.ext || '' }, 15000);
    } catch (_) {}
    entry.initedSites.add(apiPath);
  }

  const action = String(payload.action || '').trim();
  let endpoint = action;
  let body = {};
  if (action === 'init') {
    endpoint = 'init';
    body = { ext: payload.ext || '' };
  } else if (action === 'home' || action === 'homeContent') {
    endpoint = 'home';
    body = { filter: true };
  } else if (action === 'category' || action === 'categoryContent') {
    endpoint = 'category';
    body = {
      id: String(p.tid || p.t || payload.tid || ''),
      page: String(p.pg || payload.page || '1'),
      filter: true,
      filters: p.extend && typeof p.extend === 'object' ? p.extend : {},
    };
  } else if (action === 'detail' || action === 'detailContent') {
    endpoint = 'detail';
    const rawId = p.ids ?? p.vod_id ?? p.id ?? payload.ids ?? payload.vod_id ?? '';
    const firstId = Array.isArray(rawId) ? String(rawId[0] || '') : String(rawId);
    body = { id: firstId };
  } else if (action === 'search' || action === 'searchContent') {
    endpoint = 'search';
    const wd = String(p.wd || p.keyword || p.key || payload.keyword || '');
    const page = String(p.pg || p.page || payload.page || '1');
    body = {
      wd,
      key: wd,
      keyword: wd,
      quick: Boolean(p.quick ?? payload.quick),
      page,
      pg: page,
    };
  } else if (action === 'play' || action === 'playerContent') {
    endpoint = 'play';
    body = {
      flag: String(p.flag || p.route_name || payload.flag || ''),
      id: String(p.id || p.url || payload.play_id || payload.id || ''),
      flags: Array.isArray(p.vipFlags) ? p.vipFlags : (Array.isArray(payload.flags) ? payload.flags : []),
    };
  } else {
    endpoint = action;
    body = p;
  }

  const res = await localHttpJson(`${baseEndpoint}/${endpoint}`, 'POST', body, 35000);
  if (res.status < 200 || res.status >= 300) {
    throw new Error(`CatPaw ${apiPath}/${endpoint} HTTP ${res.status}: ${res.text.slice(0, 200)}`);
  }
  let parsed;
  try {
    parsed = JSON.parse(res.text);
  } catch (_) {
    parsed = res.text;
  }
  if (typeof parsed === 'string') {
    const trimmed = parsed.trim();
    if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
      try {
        parsed = JSON.parse(trimmed);
        } catch (_) {}
    }
  }
  if ((action === 'home' || action === 'homeContent') && parsed && typeof parsed === 'object' && (!Array.isArray(parsed.list) || parsed.list.length === 0)) {
    try {
      const hvRes = await localHttpJson(`${baseEndpoint}/homeVod`, 'POST', {}, 8000);
      if (hvRes.status >= 200 && hvRes.status < 300) {
        const hv = JSON.parse(hvRes.text);
        if (hv && typeof hv === 'object' && Array.isArray(hv.list) && hv.list.length > 0) {
          parsed.list = hv.list;
        }
      }
    } catch (_) {}
    if ((!Array.isArray(parsed.list) || parsed.list.length === 0) && Array.isArray(parsed.class) && parsed.class.length > 0) {
      for (const cls of parsed.class.slice(0, 2)) {
        const tid = cls && cls.type_id;
        if (tid === undefined || tid === null || String(tid).trim() === '') continue;
        const initFilters = {};
        const fDefs = parsed.filters && parsed.filters[String(tid)];
        if (Array.isArray(fDefs)) {
          for (const f of fDefs) {
            if (f && f.key && f.init !== undefined && f.init !== '') {
              initFilters[f.key] = String(f.init);
            }
          }
        }
        try {
          const catRes = await localHttpJson(`${baseEndpoint}/category`, 'POST', { id: String(tid), page: '1', filter: true, filters: initFilters }, 8000);
          if (catRes.status >= 200 && catRes.status < 300) {
            const cat = JSON.parse(catRes.text);
            if (cat && typeof cat === 'object' && Array.isArray(cat.list) && cat.list.length > 0) {
              parsed.list = cat.list;
              break;
            }
          }
        } catch (_) {}
      }
    }
  }
  if ((action === 'detail' || action === 'detailContent') && parsed && typeof parsed === 'object') {
    const d0 = Array.isArray(parsed.list) ? parsed.list[0] : null;
    if ((!d0 || !d0.vod_play_url) && body && typeof body.id === 'string' && body.id) {
      try {
        const retryRes = await localHttpJson(`${baseEndpoint}/detail`, 'POST', { id: [body.id] }, 12000);
        if (retryRes.status >= 200 && retryRes.status < 300) {
          const retryJson = JSON.parse(retryRes.text);
          const r0 = retryJson && Array.isArray(retryJson.list) ? retryJson.list[0] : null;
          if (r0 && (r0.vod_play_url || !d0)) {
            parsed = retryJson;
          }
        }
      } catch (_) {}
    }
  }
  if (action === 'play' || action === 'playerContent') {
    normalizeCatpawPlayOutput(parsed, entry.port);
  }
  return parsed;
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      const text = Buffer.concat(chunks).toString('utf8').trim();
      if (!text) return resolve({});
      try {
        resolve(JSON.parse(text));
      } catch (e) {
        reject(new Error(`Invalid JSON body: ${e.message}`));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, obj) {
  const text = JSON.stringify(obj);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(text),
  });
  res.end(text);
}

// ==================== HikerView (.hiker / home_rule_v2) Compatibility Runtime ====================
const vm = require('node:vm');
const { Worker, MessageChannel, receiveMessageOnPort } = require('node:worker_threads');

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
  if (!key.includes('home_rule_v2') && fs.existsSync(key)) {
    const stat = fs.statSync(key);
    mtimeMs = stat.mtimeMs;
    const cached = hikerRuleCache.get(key);
    if (cached && cached.mtimeMs === mtimeMs) return cached.rule;
    raw = fs.readFileSync(key, 'utf8').trim();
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
  'text_center_1', 'text_1', 'rich_text', 'long_text', 'big_blank_block', 'input', 'icon_round_small_4', 'text_icon',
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

const { isMkzSource, invokeMkzSpider, handleMkzResProxy } = require('./mkz-runtime.js').createMkzRuntime({ fs, crypto, zlib, vm, hikerFetchSync, localOrigin: HIKER_LOCAL_ORIGIN, mobileUa: HIKER_MOBILE_UA }); const server = http.createServer(async (req, res) => {
  try {
    const reqUrl = new URL(req.url || '/', `http://127.0.0.1:${BRIDGE_PORT}`);
    if (req.method === 'GET' && reqUrl.pathname === '/mkz/res') { return handleMkzResProxy(reqUrl, res); } if (req.method === 'GET' && reqUrl.pathname === '/hiker/img') {
      return handleHikerImageProxy(reqUrl, res);
    }
    if (req.method === 'GET' && reqUrl.pathname === '/health') {
      return sendJson(res, 200, { ok: true, runtime: 'catpaw-android' });
    }
    if (req.method === 'POST' && reqUrl.pathname === '/catpaw/import') {
      const body = await readJsonBody(req);
      const url = String(body.url || '').trim();
      if (!url) return sendJson(res, 400, { ok: false, error: 'missing url' });
      const entry = await ensureCatpawServer(url);
      const cfgResp = await localHttpJson(`http://127.0.0.1:${entry.port}/config`, 'GET', null, 15000);
      if (cfgResp.status < 200 || cfgResp.status >= 300) {
        return sendJson(res, 502, { ok: false, error: `CatPaw /config HTTP ${cfgResp.status}` });
      }
      const config = JSON.parse(cfgResp.text);
      return sendJson(res, 200, {
        ok: true,
        config,
        bundle_url: entry.jsUrl,
        port: entry.port,
      });
    }
    if (req.method === 'POST' && reqUrl.pathname === '/spider/invoke') {
      const payload = await readJsonBody(req);
      const data = isMkzSource(payload.api) ? await invokeMkzSpider(payload, BRIDGE_PORT) : isHikerSource(payload.api)
        ? await invokeHikerSpider(payload, BRIDGE_PORT)
        : await invokeCatpawSpider(payload);
      return sendJson(res, 200, data);
    }
    return sendJson(res, 404, { error: 'not found' });
  } catch (err) {
    return sendJson(res, 500, { error: err && err.message ? err.message : String(err) });
  }
});

server.listen(BRIDGE_PORT, '127.0.0.1', () => {
  console.log(`[catpaw-android-bridge] listening on http://127.0.0.1:${BRIDGE_PORT}`);
});
