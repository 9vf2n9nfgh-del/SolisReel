(function () {
  if (window.__solisLxAdapterReady) return;
  window.__solisLxAdapterReady = true;

  const pendingHttp = Object.create(null);
  let httpSeq = 0;

  window.__solisHttpResolve = function (reqId, rawJson) {
    const entry = pendingHttp[reqId];
    if (!entry) return;
    delete pendingHttp[reqId];
    try {
      entry.resolve(JSON.parse(rawJson));
    } catch (e) {
      entry.resolve({ code: 0, content: '', headers: {}, error: String(e) });
    }
  };

  function httpAsync(url, options) {
    return new Promise((resolve) => {
      const reqId = 'lx_http_' + (++httpSeq) + '_' + Date.now();
      const optStr = options ? JSON.stringify(options) : '{}';
      if (typeof SolisJsHost !== 'undefined' && typeof SolisJsHost.reqAsync === 'function') {
        pendingHttp[reqId] = { resolve };
        try {
          SolisJsHost.reqAsync(reqId, String(url), optStr);
        } catch (e) {
          delete pendingHttp[reqId];
          resolve({ code: 0, content: '', headers: {}, error: String(e) });
        }
      } else {
        try {
          const raw = SolisJsHost.req(String(url), optStr);
          resolve(JSON.parse(raw));
        } catch (e) {
          resolve({ code: 0, content: '', headers: {}, error: String(e) });
        }
      }
    });
  }

  // Lightweight Buffer polyfill for Android WebView (supports utf8/base64/base64url/hex/binary)
  const textEncoder = new TextEncoder();
  const textDecoder = new TextDecoder('utf-8');

  function bytesToBase64(bytes) {
    let bin = '';
    const chunk = 0x8000;
    for (let i = 0; i < bytes.length; i += chunk) {
      bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(bin);
  }

  function base64ToBytes(b64) {
    let norm = String(b64 || '').replace(/-/g, '+').replace(/_/g, '/').replace(/\s+/g, '');
    while (norm.length % 4 !== 0) norm += '=';
    const bin = atob(norm);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i) & 0xff;
    return out;
  }

  function bytesToHex(bytes) {
    let s = '';
    for (let i = 0; i < bytes.length; i++) s += bytes[i].toString(16).padStart(2, '0');
    return s;
  }

  function hexToBytes(hex) {
    const clean = String(hex || '').replace(/[^0-9a-fA-F]/g, '');
    const out = new Uint8Array(Math.floor(clean.length / 2));
    for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
    return out;
  }

  function wrapBuffer(u8) {
    const buf = u8 instanceof Uint8Array ? u8 : new Uint8Array(u8 || 0);
    buf.toString = function (enc) {
      const e = String(enc || 'utf8').toLowerCase();
      if (e === 'base64') return bytesToBase64(this);
      if (e === 'base64url') return bytesToBase64(this).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
      if (e === 'hex') return bytesToHex(this);
      if (e === 'binary' || e === 'latin1') {
        let s = '';
        for (let i = 0; i < this.length; i++) s += String.fromCharCode(this[i]);
        return s;
      }
      return textDecoder.decode(this);
    };
    return buf;
  }

  const SolisBuffer = {
    isBuffer(v) {
      return v instanceof Uint8Array;
    },
    from(input, encoding) {
      if (input instanceof Uint8Array) return wrapBuffer(new Uint8Array(input));
      if (Array.isArray(input)) return wrapBuffer(new Uint8Array(input));
      if (input instanceof ArrayBuffer) return wrapBuffer(new Uint8Array(input));
      const str = String(input == null ? '' : input);
      const enc = String(encoding || 'utf8').toLowerCase();
      if (enc === 'base64' || enc === 'base64url') return wrapBuffer(base64ToBytes(str));
      if (enc === 'hex') return wrapBuffer(hexToBytes(str));
      if (enc === 'binary' || enc === 'latin1') {
        const out = new Uint8Array(str.length);
        for (let i = 0; i < str.length; i++) out[i] = str.charCodeAt(i) & 0xff;
        return wrapBuffer(out);
      }
      return wrapBuffer(textEncoder.encode(str));
    },
    concat(list) {
      let total = 0;
      const arr = (list || []).map((x) => (x instanceof Uint8Array ? x : SolisBuffer.from(x)));
      for (const a of arr) total += a.length;
      const out = new Uint8Array(total);
      let off = 0;
      for (const a of arr) {
        out.set(a, off);
        off += a.length;
      }
      return wrapBuffer(out);
    },
  };

  if (typeof window.Buffer === 'undefined') {
    window.Buffer = SolisBuffer;
  }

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
      const m = code.match(new RegExp('@' + tag + '\\s+([^\\r\\n]+)'));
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

  function parseJsonSafe(text) {
    if (!text) return {};
    try { return JSON.parse(text); } catch (_) { return {}; }
  }

  async function fetchKugouBoards() {
    const url = 'http://mobilecdnbj.kugou.com/api/v3/rank/list?version=9108&plat=0&showtype=2&parentid=0&apiver=6&area_code=1&withsong=0';
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
    const json = parseJsonSafe(resp.content);
    const list = (json && json.data && json.data.info) || [];
    return list
      .filter((b) => b && b.rankid && b.rankname)
      .map((b) => ({
        platform: 'kg',
        boardId: String(b.rankid),
        name: String(b.rankname).trim(),
        pic: String(b.imgurl || b.banner7url || b.bannerurl || '').replace('{size}', '400').replace(/^http:\/\//i, 'https://'),
        remarks: b.update_frequency ? ('[酷狗] ' + b.update_frequency) : '[酷狗] 官方榜单',
        intro: String(b.intro || '').trim(),
      }));
  }

  function normalizeKuwoPic(raw) {
    let u = String(raw || '').trim();
    if (!u) return '';
    if (u.startsWith('//')) u = 'http:' + u;
    // kwcdn.kuwo.cn returns HTTP 503 on HTTPS, must stay HTTP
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
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
    const json = parseJsonSafe(resp.content);
    const list = (json && json.child) || [];
    return list
      .filter((b) => b && b.sourceid && b.name && !/儿童|青少年/.test(String(b.name)))
      .map((b) => ({
        platform: 'kw',
        boardId: String(b.sourceid),
        name: String(b.name).trim(),
        pic: normalizeKuwoPic(b.pic2 || b.pic5 || b.pic || ''),
        remarks: b.info ? ('[酷我] ' + b.info) : '[酷我] 官方榜单',
        intro: String(b.intro || b.info || '').trim(),
      }));
  }

  async function fetchQQBoards() {
    const dataParam = JSON.stringify({
      toplist: { module: 'musicToplist.ToplistInfoServer', method: 'GetAll', param: {} },
    });
    const url = 'https://u.y.qq.com/cgi-bin/musicu.fcg?data=' + encodeURIComponent(dataParam);
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' } });
    const json = parseJsonSafe(resp.content);
    const groups = (json && json.toplist && json.toplist.data && json.toplist.data.group) || [];
    const boards = [];
    for (const g of groups) {
      if (g && Array.isArray(g.toplist)) {
        for (const b of g.toplist) boards.push(b);
      }
    }
    return boards
      .filter((b) => b && b.topId && b.title && Number(b.topId) !== 201 && !String(b.title).includes('MV榜'))
      .map((b) => ({
        platform: 'tx',
        boardId: String(b.topId),
        name: String(b.title).trim(),
        pic: String(b.frontPicUrl || b.headPicUrl || b.mbFrontPicUrl || '').replace(/^http:\/\//i, 'https://'),
        remarks: b.period ? ('[QQ] ' + b.period) : '[QQ] 官方榜单',
        intro: String(b.intro || '').trim(),
      }));
  }

  async function fetchNeteaseBoards() {
    const url = 'https://music.163.com/api/toplist';
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' } });
    const json = parseJsonSafe(resp.content);
    const list = (json && json.list) || [];
    return list
      .filter((b) => b && b.id && b.name)
      .map((b) => ({
        platform: 'wy',
        boardId: String(b.id),
        name: String(b.name).trim(),
        pic: String(b.coverImgUrl || '').replace(/^http:\/\//i, 'https://'),
        remarks: b.updateFrequency ? ('[网易] ' + b.updateFrequency) : '[网易] 官方榜单',
        intro: String(b.description || '').trim(),
      }));
  }

  const MIGU_BOARDS = [
    { platform: 'mg', boardId: '27553319', name: '尖叫新歌榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gm/aec4c67bd2b34d90916566e9aeccf92d.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫新歌榜' },
    { platform: 'mg', boardId: '27186466', name: '尖叫热歌榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gg/da9ef1c5bd5449bca14598a2b1612d80.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫热歌榜' },
    { platform: 'mg', boardId: '23189399', name: '内地榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gk/9a8e2695878f46b8861eb977653b597c.webp', remarks: '[咪咕] 官方榜单', intro: '咪咕音乐内地榜' },
    { platform: 'mg', boardId: '23189800', name: '港台榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/go/6c65b4a087dd45c3b5c960c40fa54150.webp', remarks: '[咪咕] 官方榜单', intro: '咪咕音乐港台榜' },
    { platform: 'mg', boardId: '27553408', name: '尖叫原创榜', pic: 'https://d.musicapp.migu.cn/data/oss/column/00/1w/gm/aec4c67bd2b34d90916566e9aeccf92d.webp', remarks: '[咪咕] 每日更新', intro: '咪咕音乐尖叫原创榜' },
  ];

  async function fetchMiguRankTracks(columnId, limit) {
    const url = 'https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=' + columnId + '&needAll=0';
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.migu.cn/' } });
    const json = parseJsonSafe(resp.content);
    const list = (json && json.columnInfo && json.columnInfo.contents) || [];
    return list.slice(0, limit).map((wrap) => {
      const item = (wrap && wrap.objectInfo) || wrap || {};
      const cid = String(item.copyrightId || item.songId || '').trim();
      const singers = Array.isArray(item.artists)
        ? item.artists.map((a) => a.name).filter(Boolean).join(' / ')
        : String(item.singer || item.singerName || '').trim();
      const imgs = item.albumImgs || [];
      const imgItem = imgs.find((x) => x.imgSizeType === '02') || imgs[0];
      const pic = normalizeMiguPic((imgItem && (imgItem.img || imgItem.webpImg)) || item.img || item.picUrl || '');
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

  async function fetchKugouRankTracks(rankId, limit) {
    const maxTotal = Math.max(100, Number(limit || 500));
    const pageSize = 100;
    const maxPages = Math.min(5, Math.ceil(maxTotal / pageSize));
    const list = [];
    for (let pg = 1; pg <= maxPages; pg++) {
      const url = 'http://mobilecdnbj.kugou.com/api/v3/rank/song?version=9108&ranktype=1&plat=0&pagesize=' + pageSize + '&area_code=1&page=' + pg + '&rankid=' + rankId + '&with_res_tag=0';
      const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
      const json = parseJsonSafe(resp.content);
      const chunk = (json && json.data && json.data.info) || [];
      if (!chunk.length) break;
      for (let i = 0; i < chunk.length; i++) list.push(chunk[i]);
      if (chunk.length < pageSize || list.length >= maxTotal) break;
    }
    return list.slice(0, maxTotal).map((item) => {
      const hash = String(item.hash || '').trim();
      const h320 = String(item['320hash'] || hash).trim();
      const hSq = String(item.sqhash || h320 || hash).trim();
      const filename = String(item.filename || '');
      const parts = filename.includes(' - ') ? filename.split(' - ') : [item.singername || '', item.songname || filename];
      const singer = String(item.singername || parts[0] || '').trim();
      const name = String(item.songname || parts.slice(1).join(' - ') || filename).trim();
      const rawPic = item.album_sizable_cover || (item.authors && item.authors[0] && item.authors[0].sizable_avatar) || '';
      const pic = String(rawPic).replace('{size}', '400').replace(/^http:\/\//i, 'https://');
      const secs = Number(item.duration || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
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

  async function searchKugouTracks(keyword, limit) {
    const url = 'http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=' + encodeURIComponent(keyword) + '&page=1&pagesize=' + limit;
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
    const json = parseJsonSafe(resp.content);
    const list = (json && json.data && json.data.info) || [];
    return list.slice(0, limit).map((item) => {
      const hash = String(item.hash || '').trim();
      const h320 = String(item['320hash'] || hash).trim();
      const hSq = String(item.sqhash || h320 || hash).trim();
      const secs = Number(item.duration || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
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

  async function fetchKuwoRankTracks(bangId, limit) {
    const maxTotal = Math.max(100, Number(limit || 500));
    const pageSize = 100;
    const maxPages = Math.min(5, Math.ceil(maxTotal / pageSize));
    const list = [];
    for (let pn = 0; pn < maxPages; pn++) {
      const url = 'http://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=' + pn + '&rn=' + pageSize + '&type=bang&data=content&id=' + bangId + '&show_copyright_off=0&pcmp4=1&isbang=1';
      const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
      const json = parseJsonSafe(resp.content);
      const chunk = (json && json.musiclist) || [];
      if (!chunk.length) break;
      for (let i = 0; i < chunk.length; i++) list.push(chunk[i]);
      if (chunk.length < pageSize || list.length >= maxTotal) break;
    }
    return list.slice(0, maxTotal).map((item) => {
      const id = String(item.id || '').trim();
      const secs = Number(item.duration || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
      const pic = normalizeKuwoPic(item.pic || item.albumpic || '');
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

  async function searchKuwoTracks(keyword, limit) {
    const url = 'http://search.kuwo.cn/r.s?all=' + encodeURIComponent(keyword) + '&ft=music&itemset=web_2013&client=kt&pn=0&rn=' + limit + '&rformat=json&encoding=utf8';
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0' } });
    const text = resp.content || '';
    let json = parseJsonSafe(text.replace(/'/g, '"'));
    if (!json || !json.abslist) {
      try { json = (new Function('return (' + text + ')'))(); } catch (_) { json = {}; }
    }
    const list = (json && json.abslist) || [];
    return list.slice(0, limit).map((item) => {
      const id = String(item.MUSICRID || '').replace(/^MUSIC_/i, '').trim();
      const secs = Number(item.DURATION || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
      const pic = item.web_albumpic_short
        ? normalizeKuwoPic('http://img4.kwcdn.kuwo.cn/star/albumcover/' + String(item.web_albumpic_short).replace(/^120\//, '300/'))
        : normalizeKuwoPic(item.hts_MVPIC || item.pic || '');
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

  async function fetchQQRankTracks(topId, limit) {
    const dataParam = JSON.stringify({
      detail: {
        module: 'musicToplist.ToplistInfoServer',
        method: 'GetDetail',
        param: { topId: Number(topId), offset: 0, num: limit },
      },
    });
    const url = 'https://u.y.qq.com/cgi-bin/musicu.fcg?data=' + encodeURIComponent(dataParam);
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' } });
    const json = parseJsonSafe(resp.content);
    const songs = (json && json.detail && json.detail.data && json.detail.data.songInfoList) || [];
    return songs.slice(0, limit).map((item) => {
      const mid = String(item.mid || '').trim();
      const singers = (item.singer || []).map((s) => s.name).filter(Boolean).join(' / ');
      const albumMid = String((item.album && item.album.mid) || '').trim();
      const pic = albumMid ? 'https://y.gtimg.cn/music/photo_new/T002R300x300M000' + albumMid + '.jpg' : '';
      const secs = Number(item.interval || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
      return {
        platform: 'tx',
        id: mid,
        songmid: mid,
        name: String(item.title || item.name || '').trim(),
        singer: singers,
        albumName: String((item.album && item.album.name) || '').trim(),
        pic,
        interval,
      };
    }).filter((x) => x.id && x.name);
  }

  async function searchQQTracks(keyword, limit) {
    const url = 'https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=' + limit + '&w=' + encodeURIComponent(keyword) + '&format=json';
    const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://y.qq.com/' } });
    const json = parseJsonSafe(resp.content);
    const songs = (json && json.data && json.data.song && json.data.song.list) || [];
    return songs.slice(0, limit).map((item) => {
      const mid = String(item.songmid || '').trim();
      const singers = (item.singer || []).map((s) => s.name).filter(Boolean).join(' / ');
      const albumMid = String(item.albummid || '').trim();
      const pic = albumMid ? 'https://y.gtimg.cn/music/photo_new/T002R300x300M000' + albumMid + '.jpg' : '';
      const secs = Number(item.interval || 0);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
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

  async function fetchNeteasePlaylistTracks(playlistId, limit) {
    const url = 'https://music.163.com/api/playlist/detail?id=' + playlistId;
    const resp = await httpAsync(url, {
      headers: {
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
        Referer: 'https://music.163.com/',
      },
    });
    const json = parseJsonSafe(resp.content);
    const tracks = (json && json.result && json.result.tracks) || (json && json.playlist && json.playlist.tracks) || [];
    return tracks.slice(0, limit).map((t) => {
      const id = String(t.id || '');
      const name = String(t.name || '').trim();
      const artists = (t.artists || t.ar || []).map((a) => a.name).filter(Boolean).join(' / ');
      const albumObj = t.album || t.al || {};
      const album = String(albumObj.name || '').trim();
      const pic = String(albumObj.picUrl || '').replace(/^http:\/\//i, 'https://');
      const durMs = Number(t.duration || t.dt || 0);
      const secs = Math.floor(durMs / 1000);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
      return { platform: 'wy', id, name, singer: artists, albumName: album, pic, interval };
    }).filter((x) => x.id && x.name);
  }

  async function searchNeteaseTracks(keyword, limit) {
    const url = 'https://music.163.com/api/search/get?s=' + encodeURIComponent(keyword) + '&type=1&limit=' + limit;
    const resp = await httpAsync(url, {
      headers: {
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
        Referer: 'https://music.163.com/',
      },
    });
    const json = parseJsonSafe(resp.content);
    const songs = (json && json.result && json.result.songs) || [];
    const ids = songs.map((s) => s.id).filter(Boolean).slice(0, limit);
    const picMap = Object.create(null);
    if (ids.length > 0) {
      try {
        const dr = await httpAsync('https://music.163.com/api/song/detail/?ids=[' + ids.join(',') + ']', {
          headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
        });
        const dj = parseJsonSafe(dr.content);
        for (const ds of (dj && dj.songs) || []) {
          const p = String((ds && ds.album && ds.album.picUrl) || '').replace(/^http:\/\//i, 'https://');
          if (ds && ds.id && p) picMap[String(ds.id)] = p;
        }
      } catch (_) {}
    }
    return songs.slice(0, limit).map((t) => {
      const id = String(t.id || '');
      const name = String(t.name || '').trim();
      const artists = (t.artists || []).map((a) => a.name).filter(Boolean).join(' / ');
      const album = String((t.album && t.album.name) || '').trim();
      const pic = picMap[id] || String((t.album && t.album.picUrl) || '').replace(/^http:\/\//i, 'https://');
      const durMs = Number(t.duration || 0);
      const secs = Math.floor(durMs / 1000);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
      return { platform: 'wy', id, name, singer: artists, albumName: album, pic, interval };
    }).filter((x) => x.id && x.name);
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

  async function searchQishuiTracks(keyword, limit) {
    const url = 'https://api-vehicle.volcengine.com/v2/search/type?keyword=' +
      encodeURIComponent(keyword) + '&search_type=music&limit=' + (limit || 30) + '&real_offset=0&search_source=qishui';
    const resp = await httpAsync(url, {
      headers: {
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
      },
    });
    const json = parseJsonSafe(resp.content);
    const items = (json && json.data && json.data.list) || [];
    return items.slice(0, limit || 30).map((s) => {
      const id = String(s.item_id || '').trim();
      const name = String(s.title || '').trim();
      const singer = String((s.author_info && s.author_info.name) || '').trim();
      const pic = String(s.cover_url || '').replace(/^http:\/\//i, 'https://');
      const dur = Number(s.duration || 0);
      const secs = dur > 10000 ? Math.floor(dur / 1000) : Math.floor(dur);
      const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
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
    return QISHUI_BOARDS.map((b) => Object.assign({}, b));
  }

  async function fetchQishuiRankTracks(boardId, limit) {
    const found = QISHUI_BOARDS.find((b) => b.boardId === boardId) || QISHUI_BOARDS[0];
    return searchQishuiTracks(found.query, Math.min(limit || 50, 50));
  }

  window.__solisTryLoadLxSpider = async function (scriptCode) {
    if (!isLxMusicScript(scriptCode)) return null;

    const meta = parseLxScriptMeta(scriptCode);
    const scriptMd5 = SolisJsHost.md5(scriptCode);
    const EVENT_NAMES = {
      request: 'request',
      inited: 'inited',
      updateAlert: 'updateAlert',
    };

    let requestHandler = null;
    let initedSources = null;
    let resolveInit;
    const initPromise = new Promise((r) => { resolveInit = r; });

    const lxRequest = (url, options, callback) => {
      const cb = typeof options === 'function' ? options : callback;
      const opts = typeof options === 'function' ? {} : (options || {});
      let aborted = false;

      (async () => {
        try {
          const method = String(opts.method || 'GET').toUpperCase();
          const reqOpts = {
            method,
            headers: Object.assign({}, opts.headers || {}),
          };
          if (method !== 'GET' && method !== 'HEAD') {
            if (opts.form && typeof opts.form === 'object') {
              reqOpts.postType = 'form';
              reqOpts.data = opts.form;
            } else if (opts.body !== undefined) {
              reqOpts.body = opts.body;
            }
          }
          const resp = await httpAsync(url, reqOpts);
          if (aborted) return;
          if (resp.code === 0 && resp.error) {
            if (typeof cb === 'function') cb(new Error(resp.error), null, null);
            return;
          }
          const text = String(resp.content || '');
          let parsedBody = text;
          const trimmed = text.trim();
          if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
            try { parsedBody = JSON.parse(trimmed); } catch (_) {}
          }
          if (typeof cb === 'function') {
            cb(null, {
              statusCode: resp.code || 200,
              statusMessage: '',
              headers: resp.headers || {},
              body: parsedBody,
              raw: SolisBuffer.from(text, 'utf8'),
            }, parsedBody);
          }
        } catch (err) {
          if (!aborted && typeof cb === 'function') cb(err, null, null);
        }
      })();

      return () => { aborted = true; };
    };

    const lxApi = {
      EVENT_NAMES,
      version: '2.0.0',
      env: { platform: 'android', version: '2.9.0' },
      currentScriptInfo: Object.assign({}, meta, { rawScript: scriptCode }),
      request: lxRequest,
      on(eventName, handler) {
        if (eventName === EVENT_NAMES.request && typeof handler === 'function') {
          requestHandler = handler;
        }
      },
      send(eventName, data) {
        if (eventName === EVENT_NAMES.inited) {
          initedSources = (data && data.sources) || {};
          resolveInit(initedSources);
        }
        return Promise.resolve();
      },
      utils: {
        buffer: {
          from: (...args) => SolisBuffer.from(...args),
          bufToString: (buf, format) => SolisBuffer.from(buf).toString(format || 'utf8'),
        },
        crypto: {
          md5: (str) => SolisJsHost.md5(str == null ? '' : String(str)),
          randomBytes: (size) => {
            if (typeof SolisJsHost.randomBytesBase64 === 'function') {
              return SolisBuffer.from(SolisJsHost.randomBytesBase64(Number(size) || 16), 'base64');
            }
            const arr = new Uint8Array(Number(size) || 16);
            if (window.crypto && window.crypto.getRandomValues) window.crypto.getRandomValues(arr);
            return wrapBuffer(arr);
          },
          aesEncrypt: (buffer, mode, key, iv) => {
            if (typeof SolisJsHost.aesEncryptBase64 === 'function') {
              const b64 = SolisJsHost.aesEncryptBase64(
                SolisBuffer.from(buffer).toString('base64'),
                String(mode || 'aes-128-ecb'),
                SolisBuffer.from(key).toString('base64'),
                iv ? SolisBuffer.from(iv).toString('base64') : ''
              );
              return SolisBuffer.from(b64, 'base64');
            }
            return SolisBuffer.from(buffer);
          },
          rsaEncrypt: (buffer) => SolisBuffer.from(buffer),
        },
      },
    };

    window.lx = lxApi;
    globalThis.lx = lxApi;
    window.SCRIPT_MD5 = scriptMd5;
    globalThis.SCRIPT_MD5 = scriptMd5;

    const runner = new Function('lx', 'SCRIPT_MD5', 'Buffer', scriptCode);
    runner(lxApi, scriptMd5, SolisBuffer);

    await Promise.race([initPromise, new Promise((r) => setTimeout(r, 2500))]);

    const PLATFORM_TAG = { wy: '网易', kg: '酷狗', kw: '酷我', tx: 'QQ', mg: '咪咕', qs: '汽水' };
    const supportedKeys = Object.keys(initedSources || {});
    const qishuiSourceKey = supportedKeys.find((k) => k === 'qs' || k === 'qsvip' || k === 'qishui') || null;
    const hasPlatform = (p) => {
      if (p === 'qs') return Boolean(qishuiSourceKey);
      return supportedKeys.length === 0 || supportedKeys.includes(p);
    };

    const trackCache = new Map();
    const listTracksMap = new Map();
    const boardMetaMap = new Map();
    const boardListCache = new Map();

    const rememberTrack = (t, listKey) => {
      const plat = t.platform || 'wy';
      const fullId = 'lx_' + plat + '_' + t.id;
      trackCache.set(fullId, Object.assign({}, t, { platform: plat, _listKey: listKey || '' }));
      const tag = PLATFORM_TAG[plat] || plat.toUpperCase();
      return {
        vod_id: fullId,
        vod_name: t.singer ? (t.singer + ' - ' + t.name) : t.name,
        vod_pic: t.pic || '',
        vod_remarks: '[' + tag + '] ' + (t.albumName || t.interval || '音乐'),
      };
    };

    const rememberBoard = (b) => {
      const fullId = 'lxboard_' + b.platform + '_' + b.boardId;
      boardMetaMap.set(fullId, b);
      return {
        vod_id: fullId,
        vod_name: b.name,
        vod_pic: b.pic || '',
        vod_remarks: b.remarks || ('[' + (PLATFORM_TAG[b.platform] || b.platform) + '] 官方榜单'),
      };
    };

    const PLATFORM_CATEGORIES = [
      { plat: 'kg', type_id: 'plat:kg', type_name: '酷狗音乐' },
      { plat: 'kw', type_id: 'plat:kw', type_name: '酷我音乐' },
      { plat: 'tx', type_id: 'plat:tx', type_name: '企鹅音乐' },
      { plat: 'wy', type_id: 'plat:wy', type_name: '网易音乐' },
      { plat: 'mg', type_id: 'plat:mg', type_name: '咪咕音乐' },
      { plat: 'qs', type_id: 'plat:qs', type_name: '汽水音乐' },
    ];
    const CATEGORIES = PLATFORM_CATEGORIES
      .filter((c) => hasPlatform(c.plat))
      .map((c) => ({ type_id: c.type_id, type_name: c.type_name }))
      .concat([{ type_id: 'singers:hot', type_name: '热门歌手' }]);

    const FALLBACK_SINGERS = [
      { id: '6452', name: '周杰伦' }, { id: '3684', name: '林俊杰' }, { id: '2116', name: '陈奕迅' },
      { id: '7763', name: 'G.E.M.邓紫棋' }, { id: '5781', name: '薛之谦' }, { id: '12138269', name: '毛不易' },
      { id: '6472', name: '张杰' }, { id: '9621', name: '王菲' }, { id: '5771', name: '许嵩' },
      { id: '3685', name: '林宥嘉' }, { id: '4292', name: '李荣浩' }, { id: '6460', name: '张学友' },
      { id: '10559', name: '张惠妹' }, { id: '11127', name: 'Beyond' }, { id: '13193', name: '五月天' },
      { id: '9255', name: '任贤齐' }, { id: '5346', name: '汪苏泷' }, { id: '6731', name: '赵雷' }
    ];

    const fetchHotSingers = async (page, pageSize) => {
      const limit = Math.max(30, Number(pageSize || 36));
      const offset = (Math.max(1, Number(page || 1)) - 1) * limit;
      const mapArtists = (arr) => (arr || []).map((a) => ({
        vod_id: 'lxsinger_' + String(a.id || '') + '_' + encodeURIComponent(String(a.name || '')),
        vod_name: String(a.name || '').trim(),
        vod_pic: String(a.img1v1Url || a.picUrl || '').replace(/^http:\/\//i, 'https://'),
        vod_remarks: a.musicSize ? ('热门歌手 · ' + a.musicSize + '首') : '热门歌手',
      })).filter((x) => x.vod_name);

      // 第 1~3 页优先拉取全站热门歌手榜，之后自动衔接全曲库歌手分页（支持上百位歌手无限下滑加载）
      const endpoints = offset < 100
        ? [
            'https://music.163.com/api/artist/top?offset=' + offset + '&limit=' + limit,
            'https://music.163.com/api/v1/artist/list?type=-1&area=-1&offset=' + offset + '&limit=' + limit,
          ]
        : [
            'https://music.163.com/api/v1/artist/list?type=-1&area=-1&offset=' + offset + '&limit=' + limit,
            'https://music.163.com/api/v1/artist/list?type=-1&area=7&offset=' + Math.max(0, offset - 100) + '&limit=' + limit,
          ];

      for (let i = 0; i < endpoints.length; i++) {
        try {
          const resp = await httpAsync(endpoints[i], { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' } });
          const json = parseJsonSafe(resp.content);
          const arr = (json && json.artists) || [];
          const mapped = mapArtists(arr);
          if (mapped.length > 0) return mapped;
        } catch (_) {}
      }
      if (page > 1) return [];
      return FALLBACK_SINGERS.map((a) => ({
        vod_id: 'lxsinger_' + a.id + '_' + encodeURIComponent(a.name),
        vod_name: a.name,
        vod_pic: '',
        vod_remarks: '热门歌手',
      }));
    };

    const fetchSingerTracks = async (artistId, artistName) => {
      const tracks = [];
      if (artistId && /^\d+$/.test(artistId)) {
        try {
          const url = 'https://music.163.com/api/v1/artist/top/song?id=' + artistId;
          const resp = await httpAsync(url, { headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' } });
          const json = parseJsonSafe(resp.content);
          const songs = (json && json.songs) || [];
          for (let i = 0; i < songs.length; i++) {
            const t = songs[i];
            const id = String(t.id || '').trim();
            const name = String(t.name || '').trim();
            if (!id || !name) continue;
            const artists = (t.ar || t.artists || []).map((x) => x.name).filter(Boolean).join(' / ') || artistName;
            const al = t.al || t.album || {};
            const pic = String(al.picUrl || '').replace(/^http:\/\//i, 'https://');
            const secs = Math.floor(Number(t.dt || t.duration || 0) / 1000);
            const interval = secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '';
            tracks.push({ platform: hasPlatform('wy') ? 'wy' : (hasPlatform('kg') ? 'kg' : 'kw'), id, name, singer: artists, albumName: String(al.name || '').trim(), pic, interval });
          }
        } catch (_) {}
      }
      if (tracks.length === 0 && artistName) {
        if (hasPlatform('kg')) {
          const kg = await searchKugouTracks(artistName, 50).catch(() => []);
          for (let i = 0; i < kg.length; i++) tracks.push(kg[i]);
        } else if (hasPlatform('kw')) {
          const kw = await searchKuwoTracks(artistName, 50).catch(() => []);
          for (let i = 0; i < kw.length; i++) tracks.push(kw[i]);
        } else if (hasPlatform('wy')) {
          const wy = await searchNeteaseTracks(artistName, 50).catch(() => []);
          for (let i = 0; i < wy.length; i++) tracks.push(wy[i]);
        }
      }
      return tracks;
    };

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
      const key = plat + ':' + boardId;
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
      else tracks = await fetchNeteasePlaylistTracks(boardId, 500);
      if (tracks.length > 0) {
        playlistCache.set(key, { at: Date.now(), tracks });
      }
      return tracks;
    };

    const QUALITY_LABELS = {
      master: '母带无损',
      hires: 'Hi-Res无损音质',
      flac: 'FLAC无损音质',
      '320k': '320K高品音质',
      '128k': '128K标准音质',
    };

    const getAvailableQualities = (plat) => {
      const realKey = (plat === 'qs' && qishuiSourceKey) ? qishuiSourceKey : plat;
      const raw = (initedSources && initedSources[realKey] && initedSources[realKey].qualitys) ||
        (initedSources && initedSources.wy && initedSources.wy.qualitys) ||
        ['flac', '320k', '128k'];
      const pref = ['hires', 'flac', '320k', '128k'];
      const list = pref.filter((q) => raw.includes(q));
      return list.length ? list : ['320k', '128k'];
    };

    const buildQueuePlayFields = (queue, defaultPlat) => {
      const qualities = getAvailableQualities(defaultPlat);
      const platLabel = PLATFORM_TAG[defaultPlat] || defaultPlat.toUpperCase();
      const sanitizeEp = (s) => String(s || '').replace(/[$#]/g, ' ').trim();
      const playFrom = qualities.map((q) => '音乐·' + platLabel + '·' + (QUALITY_LABELS[q] || q)).join('$$$');
      const playUrl = qualities.map((q) => {
        return queue.map((item, idx) => {
          const itemPlat = item.platform || defaultPlat;
          const num = String(idx + 1).padStart(2, '0');
          const epDisplay = sanitizeEp(num + '. ' + (item.singer ? (item.singer + ' - ' + item.name) : item.name));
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
          const payload = SolisBuffer.from(JSON.stringify({
            source: itemPlat,
            quality: q,
            musicInfo,
          }), 'utf8').toString('base64url');
          return epDisplay + '$lxplay://' + payload;
        }).join('#');
      }).join('$$$');
      return { playFrom, playUrl, platLabel };
    };

    return {
      async init() { return ''; },
      async home() {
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
      async category(tid, pg) {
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
            list: singers,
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
      async search(wd) {
        const kw = String(wd || '').trim();
        if (!kw) return { list: [] };
        const tasks = [];
        if (hasPlatform('wy')) tasks.push(searchNeteaseTracks(kw, 12).catch(() => []));
        if (hasPlatform('kg')) tasks.push(searchKugouTracks(kw, 10).catch(() => []));
        if (hasPlatform('kw')) tasks.push(searchKuwoTracks(kw, 10).catch(() => []));
        if (hasPlatform('tx')) tasks.push(searchQQTracks(kw, 10).catch(() => []));
        if (hasPlatform('qs')) tasks.push(searchQishuiTracks(kw, 10).catch(() => []));
        const settled = await Promise.all(tasks);
        const merged = [];
        const maxLen = Math.max(0, ...settled.map((a) => a.length));
        for (let i = 0; i < maxLen; i++) {
          for (const arr of settled) {
            if (arr[i]) merged.push(arr[i]);
          }
        }
        const skey = 'search:' + kw;
        listTracksMap.set(skey, merged);
        return { list: merged.map((t) => rememberTrack(t, skey)) };
      },
      async detail(idsArg) {
        const rawId = Array.isArray(idsArg) ? String(idsArg[0] || '') : String(idsArg || '');

        const sm = rawId.match(/^lxsinger_([^_]*)_(.+)$/);
        if (sm) {
          const artistId = sm[1];
          let artistName = sm[2];
          try { artistName = decodeURIComponent(artistName); } catch (_) {}
          const sTracks = await fetchSingerTracks(artistId, artistName);
          const defaultPlat = (sTracks[0] && sTracks[0].platform) || (hasPlatform('wy') ? 'wy' : 'kg');
          const built = buildQueuePlayFields(sTracks.slice(0, 200), defaultPlat);
          const coverPic = ((sTracks.find((x) => x.pic) || {}).pic || '');
          return {
            list: [{
              vod_id: rawId,
              vod_name: '歌手 · ' + artistName,
              vod_pic: coverPic,
              vod_remarks: '热门歌曲 · 共' + sTracks.length + '首',
              vod_content: artistName + ' 热门单曲合集（不同线路对应不同音质档位）',
              vod_play_from: built.playFrom,
              vod_play_url: built.playUrl,
            }],
          };
        }

        const bm = rawId.match(/^lxboard_([a-z]+)_(.+)$/);
        if (bm) {
          const plat = bm[1];
          const boardId = bm[2];
          const bMeta = boardMetaMap.get(rawId) || {
            platform: plat,
            boardId,
            name: (PLATFORM_TAG[plat] || plat) + '榜单',
            pic: '',
            remarks: '[' + (PLATFORM_TAG[plat] || plat) + '] 官方榜单',
            intro: '',
          };
          const tracks = await loadBoardTracks(plat, boardId);
          const queue = tracks.slice(0, 500);
          const built = buildQueuePlayFields(queue, plat);
          const coverPic = bMeta.pic || ((queue.find((x) => x.pic) || {}).pic || '');
          return {
            list: [{
              vod_id: rawId,
              vod_name: built.platLabel + ' · ' + bMeta.name,
              vod_pic: coverPic,
              vod_remarks: '[' + built.platLabel + '] 共' + queue.length + '首',
              vod_content: meta.name + ' ' + meta.version + ' · [' + built.platLabel + '音乐] ' + bMeta.name + '，已加载榜单全部 ' + queue.length + ' 首歌曲，支持上一曲/下一曲连续播放。' + (bMeta.intro ? ('\n' + bMeta.intro) : ''),
              vod_play_from: built.playFrom,
              vod_play_url: built.playUrl,
            }],
          };
        }

        let t = trackCache.get(rawId);
        const m = rawId.match(/^lx_([a-z]+)_(.+)$/);
        const plat = (t && t.platform) || (m ? m[1] : 'wy');
        const songId = (t && t.id) || (m ? m[2] : rawId);
        if (!t && plat === 'wy' && songId) {
          try {
            const dr = await httpAsync('https://music.163.com/api/song/detail/?ids=[' + songId + ']', {
              headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://music.163.com/' },
            });
            const dj = parseJsonSafe(dr.content);
            const ds = dj && dj.songs && dj.songs[0];
            if (ds) {
              const secs = Math.floor(Number(ds.duration || 0) / 1000);
              t = {
                platform: 'wy',
                id: songId,
                name: String(ds.name || songId),
                singer: (ds.artists || []).map((a) => a.name).filter(Boolean).join(' / '),
                albumName: String((ds.album && ds.album.name) || ''),
                pic: String((ds.album && ds.album.picUrl) || '').replace(/^http:\/\//i, 'https://'),
                interval: secs > 0 ? String(Math.floor(secs / 60)).padStart(2, '0') + ':' + String(secs % 60).padStart(2, '0') : '',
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
        const seenIds = new Set([plat + ':' + t.id]);
        for (const item of rawQueue) {
          const ip = item.platform || plat;
          const k = ip + ':' + item.id;
          if (!seenIds.has(k)) {
            seenIds.add(k);
            queue.push(Object.assign({}, item, { platform: ip }));
            if (queue.length >= 80) break;
          }
        }

        const built = buildQueuePlayFields(queue, plat);
        return {
          list: [{
            vod_id: rawId,
            vod_name: t.singer ? (t.singer + ' - ' + t.name) : t.name,
            vod_pic: t.pic,
            vod_remarks: '[' + built.platLabel + '] 共' + queue.length + '首连播',
            vod_content: meta.name + ' ' + meta.version + ' · [' + built.platLabel + '音乐] 当前曲目：' + (t.singer || '未知歌手') + '《' + t.name + '》，已自动载入共 ' + queue.length + ' 首曲目，支持上一曲/下一曲连续播放。',
            vod_play_from: built.playFrom,
            vod_play_url: built.playUrl,
          }],
        };
      },
      async play(flag, idArg) {
        if (typeof requestHandler !== 'function') {
          throw new Error(meta.name + ' 未注册 LX request 处理器');
        }
        const rawId = String(idArg || '');
        const b64 = rawId.replace(/^lxplay:\/\//, '').trim();
        const spec = JSON.parse(SolisBuffer.from(b64, 'base64url').toString('utf8'));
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
        throw new Error(meta.name + ' 获取音频链接失败: ' + ((lastErr && lastErr.message) || lastErr || '无可用音质'));
      },
    };
  };
})();
