'use strict';

function createMkzRuntime(deps) {
  const { fs, crypto, zlib, vm, hikerFetchSync, localOrigin, mobileUa } = deps;
  const archiveCache = new Map();
  const archiveById = new Map();
  const stateMap = new Map();

  const isMkzSource = (api) => String(api || '').trim().toLowerCase().endsWith('.mkz');

  function openZip(filePath) {
    const key = String(filePath || '').trim();
    if (archiveCache.has(key)) return archiveCache.get(key);
    const buf = fs.readFileSync(key);
    let eocd = -1;
    for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--) {
      if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error('无效的 .mkz 压缩包');
    const cdSize = buf.readUInt32LE(eocd + 12), cdOffset = buf.readUInt32LE(eocd + 16);
    const entries = new Map();
    let off = cdOffset;
    while (off + 46 <= cdOffset + cdSize && buf.readUInt32LE(off) === 0x02014b50) {
      const method = buf.readUInt16LE(off + 10), compSize = buf.readUInt32LE(off + 20);
      const nLen = buf.readUInt16LE(off + 28), eLen = buf.readUInt16LE(off + 30), cLen = buf.readUInt16LE(off + 32);
      const localOff = buf.readUInt32LE(off + 42);
      entries.set(buf.slice(off + 46, off + 46 + nLen).toString('utf8'), { method, compSize, localOff });
      off += 46 + nLen + eLen + cLen;
    }
    const id = crypto.createHash('md5').update(key).digest('hex').slice(0, 12);
    const cache = new Map();
    function readBuf(name) {
      const norm = String(name || '').replace(/\\/g, '/').replace(/^\/+/, '');
      if (cache.has(norm)) return cache.get(norm);
      const ent = entries.get(norm);
      if (!ent || buf.readUInt32LE(ent.localOff) !== 0x04034b50) return null;
      const start = ent.localOff + 30 + buf.readUInt16LE(ent.localOff + 26) + buf.readUInt16LE(ent.localOff + 28);
      const raw = buf.slice(start, start + ent.compSize);
      const out = ent.method === 8 ? zlib.inflateRawSync(raw) : raw;
      cache.set(norm, out);
      return out;
    }
    const arch = { id, entries, readBuf, readText: (n) => { const b = readBuf(n); return b ? b.toString('utf8') : null; } };
    archiveCache.set(key, arch);
    archiveById.set(id, arch);
    return arch;
  }

  function parseEon(src) {
    const s = String(src || '');
    let pos = 0;
    const len = s.length;
    const skipWs = () => {
      while (pos < len) {
        if (/\s/.test(s[pos])) { pos++; continue; }
        if (s[pos] === '/' && s[pos + 1] === '/') { while (pos < len && s[pos] !== '\n') pos++; continue; }
        break;
      }
    };
    const parseStr = (q) => {
      pos++;
      let out = '';
      while (pos < len) {
        const ch = s[pos++];
        if (ch === '\\' && pos < len) {
          const n = s[pos++];
          out += n === 'n' ? '\n' : n === 'r' ? '\r' : n === 't' ? '\t' : n;
        } else if (ch === q) return out;
        else out += ch;
      }
      return out;
    };
    const parseTag = () => {
      const m = s.slice(pos).match(/^<(简|e2|js)>/);
      if (!m) return null;
      pos += m[0].length;
      const close = `</${m[1]}>`, endIdx = s.indexOf(close, pos);
      const code = endIdx < 0 ? s.slice(pos) : s.slice(pos, endIdx);
      pos = endIdx < 0 ? len : endIdx + close.length;
      return { __tag: m[1], code };
    };
    const parseKey = () => {
      skipWs();
      if (pos >= len) return '';
      if (s[pos] === '"' || s[pos] === "'") return parseStr(s[pos]);
      const st = pos;
      while (pos < len && !/[\s:,\[\]{}]/.test(s[pos])) pos++;
      return s.slice(st, pos);
    };
    const parseObj = () => {
      pos++;
      const obj = {};
      while (pos < len) {
        skipWs();
        if (s[pos] === '}') { pos++; break; }
        if (s[pos] === ',') { pos++; continue; }
        const k = parseKey();
        skipWs();
        obj[k] = s[pos] === ':' ? (pos++, parseVal()) : true;
        skipWs();
        if (s[pos] === ',') pos++;
      }
      return obj;
    };
    const parseArr = () => {
      pos++;
      const items = [];
      let isPairs = false;
      while (pos < len) {
        skipWs();
        if (s[pos] === ']') { pos++; break; }
        if (s[pos] === ',') { pos++; continue; }
        const save = pos, ch = s[pos];
        if (ch !== '{' && ch !== '[' && ch !== '<' && ch !== '/') {
          const k = parseKey();
          skipWs();
          if (k && s[pos] === ':') {
            pos++;
            items.push({ key: k, val: parseVal() });
            isPairs = true;
            skipWs();
            if (s[pos] === ',') pos++;
            continue;
          }
          pos = save;
        }
        items.push(parseVal());
        skipWs();
        if (s[pos] === ',') pos++;
      }
      return isPairs ? { __pairs: true, entries: items } : items;
    };
    function parseVal() {
      skipWs();
      if (pos >= len) return undefined;
      const ch = s[pos];
      if (ch === '{') return parseObj();
      if (ch === '[') return parseArr();
      if (ch === '"' || ch === "'") return parseStr(ch);
      if (ch === '<') { const t = parseTag(); if (t) return t; }
      if (ch === '/') {
        const save = pos; pos++;
        const sel = parseTag();
        if (sel && s[pos] === '/') { pos++; skipWs(); return { __listSpec: true, selector: sel, fields: s[pos] === '[' ? parseArr() : [] }; }
        pos = save;
      }
      const st = pos;
      while (pos < len && !/[\s,}\]:]/.test(s[pos])) pos++;
      const tok = s.slice(st, pos);
      if (tok === '真' || tok === 'true') return true;
      if (tok === '假' || tok === 'false') return false;
      return /^-?\d+(\.\d+)?$/.test(tok) ? Number(tok) : tok;
    }
    return parseVal();
  }

  const pairs = (n) => !n ? [] : n.__pairs ? n.entries.map((e) => (e && typeof e === 'object' && 'key' in e && 'val' in e ? e : { key: '', val: e })) : (typeof n === 'object' && !Array.isArray(n) ? Object.entries(n).map(([key, val]) => ({ key, val })) : []);

  function makeCryptoJS() {
    const toBuf = (w) => Buffer.isBuffer(w) ? w : (w && w._buf ? w._buf : Buffer.from(String(w ?? ''), 'utf8'));
    const wrap = (b) => ({ _buf: b, toString: (e) => e ? e.stringify({ _buf: b }) : b.toString('hex') });
    const enc = {
      Utf8: { parse: (s) => wrap(Buffer.from(String(s ?? ''), 'utf8')), stringify: (w) => toBuf(w).toString('utf8') },
      Base64: { parse: (s) => wrap(Buffer.from(String(s ?? ''), 'base64')), stringify: (w) => toBuf(w).toString('base64') },
      Hex: { parse: (s) => wrap(Buffer.from(String(s ?? ''), 'hex')), stringify: (w) => toBuf(w).toString('hex') },
      Latin1: { parse: (s) => wrap(Buffer.from(String(s ?? ''), 'latin1')), stringify: (w) => toBuf(w).toString('latin1') },
    };
    const algo = (kLen, m) => `aes-${kLen <= 16 ? 128 : kLen <= 24 ? 192 : 256}-${m === 'ecb' ? 'ecb' : 'cbc'}`;
    return {
      enc, mode: { CBC: 'cbc', ECB: 'ecb' }, pad: { Pkcs7: 'pkcs7', NoPadding: 'nopadding' },
      MD5: (s) => wrap(crypto.createHash('md5').update(toBuf(s)).digest()),
      AES: {
        decrypt(c, k, cfg = {}) {
          const m = cfg.mode || 'cbc', kb = toBuf(k), iv = m === 'ecb' ? null : toBuf(cfg.iv || Buffer.alloc(16)).slice(0, 16);
          const raw = typeof c === 'string' ? Buffer.from(c, 'base64') : (c && c.ciphertext ? toBuf(c.ciphertext) : toBuf(c));
          const d = crypto.createDecipheriv(algo(kb.length, m), kb, iv);
          if (cfg.padding === 'nopadding') d.setAutoPadding(false);
          return wrap(Buffer.concat([d.update(raw), d.final()]));
        },
        encrypt(p, k, cfg = {}) {
          const m = cfg.mode || 'cbc', kb = toBuf(k), iv = m === 'ecb' ? null : toBuf(cfg.iv || Buffer.alloc(16)).slice(0, 16);
          const e = crypto.createCipheriv(algo(kb.length, m), kb, iv);
          if (cfg.padding === 'nopadding') e.setAutoPadding(false);
          const out = Buffer.concat([e.update(toBuf(p)), e.final()]);
          return { ciphertext: wrap(out), toString: () => out.toString('base64') };
        },
      },
    };
  }

  function cssSelect(html, selector) {
    const parts = String(selector || '').trim().split(/\s+>\s+|\s+/).filter(Boolean);
    if (!parts.length) return [];
    let pool = [String(html || '')];
    for (const part of parts) {
      const m = part.match(/^([a-zA-Z0-9*_-]*)(?:#([a-zA-Z0-9_-]+))?(?:\.([a-zA-Z0-9_.-]+))?(?::eq\((\d+)\))?$/);
      if (!m) continue;
      const tag = m[1] && m[1] !== '*' ? m[1].toLowerCase() : '[a-zA-Z][a-zA-Z0-9]*';
      const id = m[2] || '', cls = m[3] ? m[3].split('.').filter(Boolean) : [], eq = m[4] !== undefined ? parseInt(m[4], 10) : -1;
      const next = [], re = new RegExp(`<(${tag})(\\s[^>]*)?>(?:([\\s\\S]*?)<\\/\\1>)?|<(${tag})(\\s[^>]*)?\\/?>`, 'gi');
      for (const chunk of pool) {
        let mt;
        while ((mt = re.exec(chunk)) !== null) {
          const attrs = mt[2] || mt[5] || '';
          if (id && !(attrs.match(/\bid\s*=\s*["']([^"']+)["']/i)?.[1] === id)) continue;
          if (cls.length) {
            const cl = (attrs.match(/\bclass\s*=\s*["']([^"']+)["']/i)?.[1] || '').split(/\s+/);
            if (!cls.every((c) => cl.includes(c))) continue;
          }
          next.push(mt[0]);
        }
      }
      pool = eq >= 0 ? (next[eq] ? [next[eq]] : []) : next;
      if (!pool.length) break;
    }
    return pool;
  }

  const getAttr = (chunk, attr) => {
    const m = String(chunk || '').match(new RegExp(`\\b${String(attr || '').replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s>]+))`, 'i'));
    return m ? (m[1] ?? m[2] ?? m[3] ?? '') : '';
  };

  function parseE2Ops(expr) {
    const s = String(expr || '').trim(), ops = [];
    for (let i = 0; i < s.length;) {
      if (s[i] !== '.') { i++; continue; }
      const ns = ++i;
      while (i < s.length && /[a-zA-Z0-9_]/.test(s[i])) i++;
      const name = s.slice(ns, i);
      if (s[i] !== '(') continue;
      let d = 1, as = ++i;
      while (i < s.length && d > 0) {
        if (s[i] === '\\' && i + 1 < s.length) { i += 2; continue; }
        if (s[i] === '(') d++; else if (s[i] === ')') d--;
        if (d > 0) i++;
      }
      ops.push({ name, arg: s.slice(as, i) });
      if (s[i] === ')') i++;
    }
    return ops;
  }

  function evalE2Plain(input, ops, vars, wantList) {
    let val = input;
    for (const { name, arg } of ops) {
      if (name === 'var') val = vars && vars[arg] !== undefined ? vars[arg] : '';
      else if (name === 'json') {
        let obj = val;
        if (typeof obj === 'string') {
          try { obj = JSON.parse(obj); } catch (_) { try { obj = vm.runInNewContext('(' + obj + ')', {}, { timeout: 500 }); } catch (__) { obj = null; } }
        }
        if (arg && obj != null) {
          const keys = arg.split('.');
          for (let ki = 0; ki < keys.length; ki++) {
            const k = keys[ki];
            if (obj == null) break;
            if (Array.isArray(obj) && !/^\d+$/.test(k)) {
              obj = (wantList && ki === keys.length - 1)
                ? obj.map((x) => (x && typeof x === 'object' ? x[k] : undefined)).filter((x) => x !== undefined)
                : (obj[0] && typeof obj[0] === 'object' ? obj[0][k] : undefined);
            } else {
              obj = obj[k];
            }
          }
        }
        val = Array.isArray(obj) ? (wantList ? obj.map((x) => typeof x === 'string' ? x : JSON.stringify(x)) : JSON.stringify(obj)) : (obj && typeof obj === 'object' ? JSON.stringify(obj) : (obj == null ? '' : String(obj)));
      } else if (name === 'css' || name === 'get') { const l = cssSelect(Array.isArray(val) ? val.join('\n') : val, arg); val = wantList ? l : (l[0] || ''); }
      else if (name === 'href') val = getAttr(Array.isArray(val) ? val[0] : val, 'href');
      else if (name === 'src') val = getAttr(Array.isArray(val) ? val[0] : val, 'src');
      else if (name === 'a') val = getAttr(Array.isArray(val) ? val[0] : val, arg);
      else if (name === 'fg') val = String(val ?? '').split(arg === '' ? /\r?\n/ : arg.replace(/\\n/g, '\n').replace(/\\\$/g, '$')).filter(Boolean);
      else if (name === 'i') { const a = Array.isArray(val) ? val : [val]; let idx = parseInt(arg, 10) || 0; if (idx < 0) idx += a.length; val = a[idx] ?? ''; }
      else if (name === 'tz' || name === 'tz2') { const str = String(val ?? ''), idx = name === 'tz' ? str.indexOf(arg) : str.lastIndexOf(arg); val = idx >= 0 ? str.slice(0, idx) : str; }
      else if (name === 'ty' || name === 'ty2') { const str = String(val ?? ''), idx = name === 'ty' ? str.indexOf(arg) : str.lastIndexOf(arg); val = idx >= 0 ? str.slice(idx + arg.length) : ''; }
      else if (name === 'th') { const [p, r = ''] = arg.split('##'); try { val = String(val ?? '').replace(new RegExp(p, 'g'), r); } catch (_) { val = String(val ?? '').split(p).join(r); } }
      else if (name === 'z') { try { const m = String(val ?? '').match(new RegExp(arg)); val = m ? (m[1] ?? m[0]) : ''; } catch (_) { val = ''; } }
      else if (name === 't') val = String(Array.isArray(val) ? val[0] : (val ?? '')).replace(/<[^>]+>/g, '').trim();
      else if (name === 'ct') val = String(val ?? '') + arg;
      else if (name === 'dn') { try { val = decodeURIComponent(String(val ?? '')); } catch (_) {} }
      else if (name === 'dn64') { try { val = Buffer.from(String(val ?? ''), 'base64').toString('utf8'); } catch (_) {} }
      else if (name === 'en64') val = Buffer.from(String(val ?? ''), 'utf8').toString('base64');
      else if (name === 'time') { const ts = Number(val); if (ts > 0) val = new Date(ts < 1e12 ? ts * 1000 : ts).toISOString().slice(0, 10); }
      else if (name === 'byt') {
        const str = Array.isArray(val) ? val.join('\n') : String(val ?? '');
        const hits = [];
        const reA = /<a\b[^>]*>[\s\S]*?<\/a>/gi;
        let m;
        while ((m = reA.exec(str))) {
          if (m[0].replace(/<[^>]+>/g, '').includes(arg)) hits.push(m[0]);
        }
        val = wantList ? hits : (hits[0] || '');
      }
      else if (name === 'il') {
        const arr = Array.isArray(val) ? val : (val ? [val] : []);
        try { const re = new RegExp(arg); val = arr.filter((x) => re.test(String(x))); } catch (_) { val = arr.filter((x) => String(x).includes(arg)); }
      }
      else if (name === 'is') {
        const arr = Array.isArray(val) ? val : (val ? [val] : []);
        try { const re = new RegExp(arg); val = arr.filter((x) => !re.test(String(x))); } catch (_) { val = arr.filter((x) => !String(x).includes(arg)); }
      }
      else if (name === 'xu') { val = Array.isArray(val) ? val.slice().reverse() : val; }
      else if (name === 'tzc' || name === 'tzc2') { const str = String(val ?? ''), idx = name === 'tzc' ? str.indexOf(arg) : str.lastIndexOf(arg); val = idx >= 0 ? str.slice(0, idx + arg.length) : str; }
      else if (name === 'z2') { try { const ms = [...String(val ?? '').matchAll(new RegExp(arg, 'g'))].map((m) => m[1] ?? m[0]); val = wantList ? ms : (ms[0] || ''); } catch (_) { val = wantList ? [] : ''; } }
    }
    if (wantList) {
      if (Array.isArray(val)) return val;
      if (typeof val === 'string' && val.trim().startsWith('[')) { try { const a = JSON.parse(val); if (Array.isArray(a)) return a.map((x) => typeof x === 'string' ? x : JSON.stringify(x)); } catch (_) {} }
      return val ? [val] : [];
    }
    return Array.isArray(val) ? String(val[0] ?? '') : String(val ?? '');
  }

  function evalE2(input, expr, vars, wantList = false) {
    const ops = parseE2Ops(expr);
    if (!ops.length) return wantList ? [] : String(input ?? '');
    const segs = [[]];
    for (const op of ops) { if (op.name === 'or') segs.push([]); else segs[segs.length - 1].push(op); }
    for (let si = 0; si < segs.length; si++) {
      const parts = [], cur = [];
      for (const op of segs[si]) { if (op.name === 'c') { parts.push({ ops: cur.splice(0), sep: op.arg }); } else cur.push(op); }
      let res;
      if (parts.length) {
        parts.push({ ops: cur, sep: '' });
        const isIdentity = parts.length === 2 && !parts[0].ops.length && !parts[1].ops.length && !parts[0].sep && !parts[1].sep;
        const joined = isIdentity ? String(input ?? '') : parts.map((p) => (p.ops.length ? evalE2Plain(input, p.ops, vars, false) : '') + p.sep).join('');
        res = wantList ? (joined !== '' ? [joined] : []) : joined;
      } else res = evalE2Plain(input, cur, vars, wantList);
      if ((wantList ? res.length > 0 : String(res).trim() !== '') || si === segs.length - 1) return res;
    }
    return wantList ? [] : '';
  }

  function readBal(str, idx, o, c) {
    if (str[idx] !== o) return null;
    let d = 0, q = '';
    for (let i = idx; i < str.length; i++) {
      const ch = str[i];
      if (q) { if (ch === '\\') i++; else if (ch === q) q = ''; continue; }
      if (ch === '"' || ch === "'") { q = ch; continue; }
      if (ch === o) d++; else if (ch === c && --d === 0) return { inner: str.slice(idx + 1, i), end: i + 1 };
    }
    return null;
  }

  function transpileJian(code) {
    let s = String(code || '').trim(), g = 0;
    s = s.replace(/([^\n;{\s(])([ \t]+)(var\s+[a-zA-Z0-9_\u4e00-\u9fff]+)/g, '$1;$2$3');
    while (g++ < 30) {
      const idx = s.indexOf('判断(');
      if (idx < 0) break;
      const cond = readBal(s, idx + 2, '(', ')');
      if (!cond) break;
      let bs = cond.end;
      while (bs < s.length && /\s/.test(s[bs])) bs++;
      const body = readBal(s, bs, '{', '}');
      if (!body) break;
      const br = body.inner.split(/\r?\n/).map((l) => l.trim().match(/^(.+?)\s*->\s*(.+)$/)).filter(Boolean)
        .map((m) => (m[1].trim() === 'else' || m[1].trim() === '否则') ? `else { return (${m[2].trim()}); }` : `if (__sw == (${m[1].trim()})) { return (${m[2].trim()}); }`);
      s = s.slice(0, idx) + `((__sw) => { ${br.join(' ')} return ""; })(${cond.inner})` + s.slice(body.end);
    }
    g = 0;
    while (g++ < 30) {
      const idx = s.indexOf('循环(');
      if (idx < 0) break;
      const cond = readBal(s, idx + 2, '(', ')');
      if (!cond) break;
      const after = s.slice(cond.end);
      const mArrow = after.match(/^\s*\{\s*([a-zA-Z0-9_\u4e00-\u9fff]+)\s*->/);
      const mPlain = !mArrow ? after.match(/^\s*\{/) : null;
      if (!mArrow && !mPlain) break;
      const vName = mArrow ? mArrow[1] : 'it';
      const rest = after.slice((mArrow || mPlain)[0].length);
      const rm = cond.inner.match(/^(.+?)\s+到\s+(.+)$/);
      const loopHdr = rm
        ? `for (let ${vName} = (${rm[1]}); ${vName} <= (${rm[2]}); ${vName}++) {`
        : `for (let ${vName} = 0; ${vName} < (${cond.inner}); ${vName}++) {`;
      s = s.slice(0, idx) + loopHdr + rest;
    }
    return s.replace(/\belseif\b/g, 'else if').replace(/读源码\(\s*地址\s*:/g, '读源码(').replace(/([^\n;{}])\s+var\s+/g, '$1; var ');
  }

  const interp = (str, vars) => String(str ?? '').replace(/#([a-zA-Z0-9_\u4e00-\u9fff]+)#/g, (_, k) => vars[k] !== undefined ? String(vars[k]) : '');

  function evalNode(node, input, vars, arch, openedRef, writeBack = false) {
    if (node == null) return '';
    if (typeof node === 'string') return interp(node, vars);
    if (typeof node !== 'object') return String(node);
    if (!node.__tag) return node;
    const code = String(node.code || '').trim();
    if (!code) return '';
    if (node.__tag === 'e2') return evalE2(input, code, vars, false);
    if (node.__tag === '简') {
      if (code.startsWith('.')) return evalE2(input, code, vars, false);
      const ctx = vm.createContext(Object.assign({}, vars, {
        数组: () => { const a = []; Object.defineProperty(a, '成员数', { get: () => a.length }); a.加入 = (x) => a.push(x); return a; },
        读资源文件: (n) => arch.readText(`res/${String(n || '').trim()}`) || '',
        读源码: (arg) => {
          let u = '', method = 'GET', headers = { 'User-Agent': mobileUa }, body;
          const reqVars = Object.assign({}, vars);
          if (arg && typeof arg === 'object') {
            if (arg['起始'] !== undefined && vars.PN !== undefined) {
              const start = Number(arg['起始']) || 0;
              reqVars.PN = String(Math.max(start, (Number(vars.PN) || 1) - 1 + start));
            }
            u = interp(arg['地址'] || arg.url || '', reqVars);
            if (arg['请求方式'] || arg.method) method = String(arg['请求方式'] || arg.method).toUpperCase();
            const hdr = arg['协议头'] || arg.headers;
            if (hdr && typeof hdr === 'object') Object.assign(headers, hdr);
            else if (typeof hdr === 'string' && hdr.includes(':')) {
              for (const line of hdr.split(/\r?\n/)) {
                const ci = line.indexOf(':');
                if (ci > 0) headers[line.slice(0, ci).trim()] = line.slice(ci + 1).trim();
              }
            }
            const ck = arg.COOKIE || arg.cookie;
            if (ck) headers.Cookie = String(ck);
            const postData = arg.POST ?? arg.post ?? arg['提交'] ?? arg.body;
            if (postData !== undefined && postData !== '') {
              if (typeof postData === 'string') {
                body = interp(postData, reqVars);
                if (body.startsWith('@')) {
                  body = body.slice(1);
                  if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) headers['Content-Type'] = 'application/json; charset=utf-8';
                }
              } else {
                body = JSON.stringify(postData);
                if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) headers['Content-Type'] = 'application/json; charset=utf-8';
              }
              if (method === 'GET') method = 'POST';
            }
          } else u = interp(String(arg || ''), reqVars);
          return /^https?:\/\//i.test(u) ? hikerFetchSync(u, { method, headers, body }) : '';
        },
        BASE64加密: (s) => Buffer.from(String(s ?? ''), 'utf8').toString('base64'),
        BASE64解密: (s) => { try { return Buffer.from(String(s ?? ''), 'base64').toString('utf8'); } catch (_) { return ''; } },
        取随机数: (a, b) => Math.floor(Math.random() * ((Number(b) || 100) - (Number(a) || 0) + 1)) + (Number(a) || 0),
        e2: (src, ex) => evalE2(src, ex, vars, false),
        e2s: (src, ex) => { const a = evalE2(src, ex, vars, true); Object.defineProperty(a, '成员数', { get: () => a.length }); return a; },
        寻找文本: (s, sub) => String(s ?? '').indexOf(String(sub ?? '')),
        取文本长度: (s) => String(s ?? '').length,
        到整数: (x) => parseInt(x, 10) || 0,
        正则比较: (s, p) => { try { return new RegExp(p).test(String(s ?? '')); } catch (_) { return false; } },
        染色: (t) => String(t ?? ''), 提示框: () => {}, 提示: () => {}, 选择对话框: () => {},
        打开: (t) => { if (openedRef) openedRef.target = String(t || ''); return t; },
      }));
      try {
        const r = vm.runInContext(`String.prototype.e2=function(x){return e2(String(this),x)};String.prototype.e2s=function(x){return e2s(String(this),x)};Object.defineProperty(Array.prototype,'成员数',{get(){return this.length},configurable:true});Array.prototype.加入=function(x){return this.push(x)};\n${transpileJian(code)}`, ctx, { timeout: 15000 });
        if (writeBack && vars) {
          for (const k of Object.keys(ctx)) {
            const cv = ctx[k];
            if (typeof cv === 'string' || typeof cv === 'number' || typeof cv === 'boolean') vars[k] = cv;
          }
        }
        return r == null ? '' : r;
      } catch (_) { return ''; }
    }
    if (node.__tag === 'js') {
      const ctx = vm.createContext(Object.assign({}, vars, {
        CryptoJS: makeCryptoJS(), getCode: () => String(vars['源'] ?? input ?? ''),
        getVar: (k) => (vars && vars[k] !== undefined ? String(vars[k]) : ''),
        setVar: (k, v) => { if (vars) vars[k] = v; },
        putVar: (k, v) => { if (vars) vars[k] = v; },
        e2: (s, ex) => evalE2(s, ex, vars, false),
        e2Arr: (s, ex) => evalE2(s, ex, vars, true),
        getHttp: (u, opt) => /^https?:\/\//i.test(String(u || '')) ? hikerFetchSync(String(u), opt || { headers: { 'User-Agent': mobileUa } }) : '',
        e3: (j) => evalNode({ __tag: '简', code: j }, input, vars, arch, openedRef),
        Buffer, atob: (b) => Buffer.from(String(b || ''), 'base64').toString('binary'), btoa: (s) => Buffer.from(String(s || ''), 'binary').toString('base64'),
      }));
      try { const r = vm.runInContext(code, ctx, { timeout: 10000 }); return r == null ? '' : r; } catch (_) { return ''; }
    }
    return '';
  }

  const dirname = (p) => { const i = String(p || '').lastIndexOf('/'); return i >= 0 ? p.slice(0, i) : ''; };
  function resolvePath(baseDir, rel) {
    const clean = String(rel || '').trim().replace(/\\/g, '/');
    if (!clean) return '';
    if (clean.startsWith('view/')) return clean;
    const parts = [];
    for (const seg of (baseDir ? `${baseDir}/${clean}` : clean).split('/')) {
      if (!seg || seg === '.') continue;
      if (seg === '..') parts.pop(); else parts.push(seg);
    }
    return parts.join('/');
  }
  const rewritePic = (pic, archId, port) => {
    const s = String(pic || '').trim();
    return s.startsWith('res://') ? `${localOrigin}:${port}/mkz/res?id=${encodeURIComponent(archId)}&path=${encodeURIComponent('res/' + s.slice(6).replace(/^\/+/, ''))}` : s;
  };
  function isPlayableTarget(arch, mkPath) {
    if (String(mkPath || '').trim() === '#播放器') return true;
    const txt = mkPath ? arch.readText(mkPath) : null;
    if (!txt) return false;
    const pg = parseEon(txt);
    if (!pg || typeof pg !== 'object') return false;
    if (pg['类型'] === '播放器') return true;
    const hv = pg['属性'] && pg['属性']['头部视图'];
    if (hv) { const ht = arch.readText(resolvePath(dirname(mkPath), hv)); if (ht && parseEon(ht)?.['类型'] === '播放器') return true; }
    return false;
  }
  const regNode = (state, info) => {
    const id = 'mkz_' + crypto.createHash('md5').update(JSON.stringify({ p: info.mkPath, v: info.vars, f: info.filterOverride || '' })).digest('hex').slice(0, 14);
    state.nodes.set(id, info);
    return id;
  };

  function resolveSpecialSource(val, vars) {
    if (val === '#UOKHTTP' || val === '#UJSOUP') {
      const u = interp(String(vars['地址'] || ''), vars);
      return /^https?:\/\//i.test(u) ? hikerFetchSync(u, { headers: { 'User-Agent': mobileUa } }) : '';
    }
    return val;
  }

  function evalSpecList(input, selector, vars, arch) {
    if (!selector) return input != null && input !== '' ? [input] : [];
    const code = String(selector.code || '').trim();
    if (selector.__tag === 'e2' || (selector.__tag === '简' && code.startsWith('.'))) {
      return evalE2(input, code, vars, true);
    }
    if (!code) return input != null && input !== '' ? [input] : [];
    const r = evalNode(selector, input, vars, arch);
    if (Array.isArray(r)) return r.map((x) => (typeof x === 'string' ? x : JSON.stringify(x)));
    if (typeof r === 'string') {
      if (r.trim().startsWith('[')) {
        try { const a = JSON.parse(r); if (Array.isArray(a)) return a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))); } catch (_) {}
      }
      return r ? [r] : [];
    }
    if (r && typeof r === 'object') return [JSON.stringify(r)];
    return [];
  }

  function unescapePlayUrl(u) {
    let s = String(u || '').trim();
    if (s.includes('?') && s.includes('%26')) {
      const qi = s.indexOf('?');
      s = s.slice(0, qi) + s.slice(qi).replace(/%26/gi, '&');
    }
    return s;
  }

  function renderPage(arch, state, mkPath, initVars, pageNum, port, depth = 0) {
    if (depth > 6) return { classes: [], list: [] };
    const txt = arch.readText(mkPath);
    if (!txt) return { classes: [], list: [] };
    const pg = parseEon(txt);
    if (!pg || typeof pg !== 'object') return { classes: [], list: [] };
    const dir = dirname(mkPath), pType = pg['类型'];
    const vars = Object.assign({ K: '11', PN: String(pageNum || 1) }, initVars || {});
    vars.PN = String(pageNum || 1);
    for (const { key, val } of pairs(pg['界面操作'])) {
      let v = evalNode(val, vars['源'] || '', vars, arch, null, !key);
      if (key) {
        if (key === '源') v = resolveSpecialSource(v, vars);
        vars[key] = v;
      }
    }

    const filterFolders = [];
    if ((pType === '列表' || pType === '通用列表') && pg['属性'] && pg['属性']['筛选']) {
      const filterLines = interp(String(pg['属性']['筛选']), vars).split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
      let addedFolders = false;
      for (const line of filterLines) {
        const segs = line.split('+').filter(Boolean);
        if (segs.length < 2 || segs[0] === 'b') continue;
        const vName = segs[0].trim();
        const opts = segs.slice(1).map((x) => { const e = x.indexOf('='); return e > 0 ? { label: x.slice(0, e).trim(), val: x.slice(e + 1).trim() } : null; }).filter(Boolean);
        const shouldInit = opts.length && (vars[vName] === undefined || (vName === '源' && !vars.__filterApplied));
        if (shouldInit) {
          vars[vName] = opts[0].val;
          if (!addedFolders && pageNum === 1 && opts.length > 1) {
            addedFolders = true;
            for (const o of opts.slice(1, 20)) {
              const fid = regNode(state, { mkPath, vars: Object.assign({}, vars, { [vName]: o.val, __filterApplied: true }), filterOverride: `${vName}=${o.val}` });
              filterFolders.push({ vod_id: fid, vod_name: `[分类] ${o.label}`, vod_pic: '', vod_remarks: '筛选', vod_tag: 'folder' });
            }
          }
        }
      }
    }

    let listSpec = null;
    for (const { key, val } of pairs(pg['数据'])) {
      if (key === '表项' && val && val.__listSpec) { listSpec = val; continue; }
      let v = evalNode(val, vars['源'] || '', vars, arch, null, !key);
      if (key) {
        if (key === '源') v = resolveSpecialSource(v, vars);
        vars[key] = v;
      }
    }

    if (pType === '抽屉布局') {
      const mv = pg['属性'] && pg['属性']['主视图'];
      return mv ? renderPage(arch, state, resolvePath(dir, mv), vars, pageNum, port, depth + 1) : { classes: [], list: [] };
    }
    if (pType === '搜索面板') {
      const btns = Array.isArray(pg['按钮']) ? pg['按钮'] : [], classes = [];
      let firstList = [];
      for (let i = 0; i < btns.length; i++) {
        const b = btns[i];
        if (!b || !b['视图']) continue;
        const tp = resolvePath(dir, b['视图']), tid = regNode(state, { mkPath: tp, vars: Object.assign({}, vars) });
        classes.push({ type_id: tid, type_name: String(b['标题'] || `目录${i + 1}`) });
        if (i === 0) firstList = renderPage(arch, state, tp, vars, 1, port, depth + 1).list;
      }
      return { classes, list: firstList };
    }
    if (pType === 'TAB面板') {
      if (pageNum > 1) return { classes: [], list: [] };
      const views = Array.isArray(pg['视图']) ? pg['视图'] : [];
      const expanded = [];
      for (let i = 0; i < views.length; i++) {
        const v = views[i], ref = typeof v === 'string' ? v : v?.['引用'];
        if (!ref) continue;
        const rawTitle = typeof v === 'string' ? ref.replace(/\.mk$/i, '') : interp(String(v['标题'] || ref.replace(/\.mk$/i, '') || `分区${i + 1}`), vars);
        const varName = typeof v === 'object' && v ? String(v['变量名'] || '').trim() : '';
        const lines = rawTitle.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
        if (varName && (lines.length > 1 || (lines.length === 1 && lines[0].includes('=')))) {
          for (const line of lines) {
            const eq = line.indexOf('=');
            const label = eq >= 0 ? line.slice(0, eq).trim() : line;
            const val = eq >= 0 ? line.slice(eq + 1).trim() : line;
            if (!label) continue;
            expanded.push({ ref, title: label, vars: Object.assign({}, vars, { [varName]: val }) });
          }
        } else {
          const title = rawTitle.trim() || `分区${i + 1}`;
          expanded.push({ ref, title, vars: Object.assign({}, vars) });
        }
      }
      if (expanded.length === 1) {
        return renderPage(arch, state, resolvePath(dir, expanded[0].ref), expanded[0].vars, pageNum, port, depth + 1);
      }
      const items = [], classes = [];
      for (const e of expanded) {
        const tid = regNode(state, { mkPath: resolvePath(dir, e.ref), vars: e.vars });
        classes.push({ type_id: tid, type_name: e.title });
        items.push({ vod_id: tid, vod_name: e.title, vod_pic: '', vod_remarks: '子目录', vod_tag: 'folder' });
      }
      return { classes, list: items };
    }
    if (pType === '标签块') {
      if (pageNum > 1) return { classes: [], list: [] };
      const viewRef = pg['属性'] && pg['属性']['视图'];
      if (!viewRef) return { classes: [], list: [] };
      const tp = resolvePath(dir, viewRef);
      const rawList = listSpec ? evalSpecList(vars['源'], listSpec.selector, vars, arch) : [];
      const items = [], classes = [];
      for (let i = 0; i < rawList.length; i++) {
        const raw = rawList[i];
        const iv = Object.assign({}, vars, { '源': raw });
        for (const { key, val } of pairs(listSpec.fields)) {
          const v = evalNode(val, raw, iv, arch, null, !key);
          if (key) iv[key] = v;
        }
        const title = String(iv['标题'] || `分组${i + 1}`).replace(/<[^>]+>/g, '').trim();
        const tid = regNode(state, { mkPath: tp, vars: iv });
        classes.push({ type_id: tid, type_name: title });
        items.push({ vod_id: tid, vod_name: title, vod_pic: '', vod_remarks: '分组', vod_tag: 'folder' });
      }
      if (items.length === 1) {
        const only = state.nodes.get(items[0].vod_id);
        if (only) return renderPage(arch, state, only.mkPath, only.vars, pageNum, port, depth + 1);
      }
      return { classes, list: items };
    }
    if (pType === '线性面板' || pType === '滚动面板') {
      for (const v of (Array.isArray(pg['视图']) ? pg['视图'] : [])) {
        const ref = typeof v === 'string' ? v : v?.['引用'];
        if (!ref || /logo|hd\.mk|banner/i.test(ref)) continue;
        const sub = renderPage(arch, state, resolvePath(dir, ref), vars, pageNum, port, depth + 1);
        if (sub.list.length > 0) return sub;
      }
      return { classes: [], list: [] };
    }
    if (pType === '列表' || pType === '通用列表') {
      if (pageNum > 1 && !txt.includes('#PN#')) return { classes: [], list: [] };
      const rawList = listSpec ? evalSpecList(vars['源'], listSpec.selector, vars, arch) : [];
      const clickEv = Array.isArray(pg['事件']) ? pg['事件'].find((e) => e['名称'] === '项目被点击') : null;
      const list = [...filterFolders];
      for (const raw of rawList) {
        const iv = Object.assign({}, vars, { '源': raw });
        for (const { key, val } of pairs(listSpec.fields)) iv[key] = evalNode(val, raw, iv, arch);
        const title = String(iv['标题'] || '').replace(/<[^>]+>/g, '').trim();
        if (!title) continue;
        const opened = {};
        if (clickEv && clickEv['操作']) evalNode(clickEv['操作'], raw, iv, arch, opened);
        const tp = opened.target === '#播放器' ? '#播放器' : (opened.target ? resolvePath(dir, opened.target) : '');
        const pic = rewritePic(iv['图片'] || '', arch.id, port);
        const remarks = String(iv['右上'] || iv['简介'] || '').replace(/<[^>]+>/g, '').trim().slice(0, 40);
        const playable = tp ? isPlayableTarget(arch, tp) : false;
        const nid = regNode(state, { mkPath: tp, vars: iv, title, pic, remarks });
        list.push({ vod_id: nid, vod_name: title, vod_pic: pic, vod_remarks: remarks || (playable ? '' : '目录'), vod_tag: playable ? '' : 'folder' });
      }
      return { classes: [], list };
    }
    return { classes: [], list: [] };
  }

  function runPlayPage(arch, nodeInfo) {
    if (nodeInfo.mkPath === '#播放器') {
      const u = unescapePlayUrl(nodeInfo.vars?.['地址'] || '');
      return { list: [{ vod_id: nodeInfo.title || 'mkz_vod', vod_name: nodeInfo.title || '', vod_pic: nodeInfo.pic || '', vod_remarks: nodeInfo.remarks || '', vod_content: '', vod_play_from: '默认线路', vod_play_url: u ? `正片$${u}` : '' }] };
    }
    let mkPath = nodeInfo.mkPath, txt = arch.readText(mkPath);
    if (!txt) return { list: [] };
    const vars = Object.assign({}, nodeInfo.vars || {});
    let pg = parseEon(txt);
    if (pg && pg['类型'] !== '播放器' && pg['属性'] && pg['属性']['头部视图']) {
      for (const { key, val } of pairs(pg['界面操作'])) { let v = evalNode(val, vars['源'] || '', vars, arch); if (key === '源') v = resolveSpecialSource(v, vars); vars[key] = v; }
      for (const { key, val } of pairs(pg['数据'])) { if (key !== '表项') { let v = evalNode(val, vars['源'] || '', vars, arch); if (key === '源') v = resolveSpecialSource(v, vars); vars[key] = v; } }
      mkPath = resolvePath(dirname(mkPath), pg['属性']['头部视图']);
      txt = arch.readText(mkPath);
      if (!txt) return { list: [] };
      pg = parseEon(txt);
    }
    if (!pg || pg['类型'] !== '播放器') return { list: [] };
    for (const { key, val } of pairs(pg['界面操作'])) { let v = evalNode(val, vars['源'] || '', vars, arch); if (key === '源') v = resolveSpecialSource(v, vars); vars[key] = v; }
    let srcSpec = null;
    for (const { key, val } of pairs(pg['数据'])) {
      if (key === '源项' && val && val.__listSpec) { srcSpec = val; continue; }
      let v = evalNode(val, vars['源'] || '', vars, arch);
      if (key === '源') v = resolveSpecialSource(v, vars);
      vars[key] = v;
    }
    const ifaceAddr = pairs(pg['接口']).find((p) => p.key === '地址')?.val;
    const playFroms = [], playUrls = [];
    const srcList = srcSpec ? evalSpecList(vars['源'], srcSpec.selector, vars, arch) : [vars['源']];
    for (let si = 0; si < srcList.length; si++) {
      const rawSrc = srcList[si], sv = Object.assign({}, vars, { '源': rawSrc });
      let epSpec = null;
      if (srcSpec) for (const { key, val } of pairs(srcSpec.fields)) { if (key === '表项' && val && val.__listSpec) { epSpec = val; continue; } sv[key] = evalNode(val, rawSrc, sv, arch); }
      const route = String(sv['标题'] || `线路${si + 1}`).replace(/<[^>]+>/g, '').trim();
      const eps = [];
      const epRawList = epSpec ? evalSpecList(rawSrc, epSpec.selector, sv, arch) : [];
      for (let ei = 0; ei < epRawList.length; ei++) {
        const ev = Object.assign({}, sv, { '源': epRawList[ei] });
        for (const { key, val } of pairs(epSpec.fields)) ev[key] = evalNode(val, epRawList[ei], ev, arch);
        const epTitle = String(ev['标题'] || `第${ei + 1}集`).replace(/<[^>]+>/g, '').trim();
        let epAddr = String(ev['地址'] || '').trim();
        if (!epAddr) continue;
        if (ifaceAddr) {
          let res = evalNode(ifaceAddr, epAddr, Object.assign({}, ev, { '地址': epAddr }), arch);
          if (typeof res === 'string') {
            const tr = res.trim();
            if ((tr.startsWith('[') && tr.endsWith(']')) || (tr.startsWith('{') && tr.endsWith('}'))) {
              try { res = JSON.parse(tr); } catch (_) {}
            }
          }
          if (Array.isArray(res) && res.length) {
            let added = 0;
            res.forEach((r) => {
              const ru = unescapePlayUrl(r && (r.url || r.src || ''));
              if (ru && /^https?:\/\//i.test(ru)) { eps.push(`${epTitle}-${r.name || r.title || '线路'}$${ru}`); added++; }
            });
            if (added > 0) continue;
          } else if (res && typeof res === 'object' && res.url && /^https?:\/\//i.test(String(res.url).trim())) {
            epAddr = unescapePlayUrl(res.url);
          } else if (typeof res === 'string' && /^https?:\/\//i.test(res.trim())) {
            epAddr = unescapePlayUrl(res.trim());
          }
        }
        epAddr = unescapePlayUrl(epAddr);
        eps.push(`${epTitle}$${epAddr}`);
      }
      if (eps.length) { playFroms.push(route); playUrls.push(eps.join('#')); }
    }
    return { list: [{ vod_id: nodeInfo.title || 'mkz_vod', vod_name: nodeInfo.title || '', vod_pic: nodeInfo.pic || '', vod_remarks: nodeInfo.remarks || '', vod_content: '', vod_play_from: playFroms.join('$$$') || '默认线路', vod_play_url: playUrls.join('$$$') }] };
  }

  async function invokeMkzSpider(payload, port) {
    const api = String(payload.api || '').trim(), action = String(payload.action || 'home').trim(), params = payload.params || {};
    const arch = openZip(api);
    let state = stateMap.get(arch.id);
    if (!state) { state = { nodes: new Map() }; stateMap.set(arch.id, state); }
    const entry = parseEon(arch.readText('main.eon') || '')?.['轻站']?.['主页'] || 'view/主页.mk';
    if (action === 'home') { const r = renderPage(arch, state, entry, { K: '11' }, 1, port); return { class: r.classes, list: r.list }; }
    if (action === 'category') {
      const pg = Math.max(1, Number(params.pg || params.page || 1) || 1);
      const node = state.nodes.get(String(params.tid || params.type_id || '').trim());
      if (!node || !node.mkPath) return { list: [] };
      return { list: renderPage(arch, state, node.mkPath, node.vars, pg, port).list, page: pg };
    }
    if (action === 'detail') {
      const id = String(Array.isArray(params.ids) ? params.ids[0] : (params.ids || params.id || '')).trim();
      const node = state.nodes.get(id);
      return node && node.mkPath ? runPlayPage(arch, node) : { list: [] };
    }
    if (action === 'play') {
      const u = unescapePlayUrl(params.id || params.url || '');
      const isDirect = /\.(m3u8|mp4|flv|mkv|ts|m4s)(\?|$)/i.test(u) || /bilivideo\.com|acgvideo\.com/i.test(u);
      const hdr = { 'User-Agent': mobileUa };
      if (/bilivideo\.com|acgvideo\.com/i.test(u)) hdr.Referer = 'https://www.bilibili.com/';
      return { parse: isDirect ? 0 : 1, url: u, header: hdr };
    }
    return { list: [] };
  }

  function handleMkzResProxy(reqUrl, res) {
    const arch = archiveById.get(reqUrl.searchParams.get('id') || ''), rel = reqUrl.searchParams.get('path') || '';
    const buf = arch && rel ? arch.readBuf(rel) : null;
    if (!buf) { res.writeHead(404); return res.end('not found'); }
    const l = rel.toLowerCase();
    res.writeHead(200, { 'Content-Type': l.endsWith('.png') ? 'image/png' : l.endsWith('.gif') ? 'image/gif' : 'image/jpeg', 'Cache-Control': 'public, max-age=3600' });
    res.end(buf);
  }

  return { isMkzSource, invokeMkzSpider, handleMkzResProxy };
}

module.exports = { createMkzRuntime };
