const invoke = (cmd, args = {}) => {
  if (window.__TAURI__?.core?.invoke) {
    return window.__TAURI__.core.invoke(cmd, args);
  }
  if (window.__TAURI_INTERNALS__?.invoke) {
    return window.__TAURI_INTERNALS__.invoke(cmd, args);
  }
  return Promise.reject(new Error('Tauri IPC 未就绪'));
};

const listenEvent = (name, cb) => {
  if (window.__TAURI__?.event?.listen) {
    return window.__TAURI__.event.listen(name, cb);
  }
  return Promise.resolve(() => {});
};

const DEMO_TEST_STREAM = {
  key: 'demo:oceans',
  vod_id: 'demo_oceans',
  source_id: 'demo',
  source_name: '试映演示流',
  vod_name: 'Oceans (OLED 240Hz 试映)',
  vod_pic: '',
  route_name: '演示直链',
  episode_index: 0,
  episode_name: 'MP4 试映',
  url: 'https://vjs.zencdn.net/v/oceans.mp4',
  start_pos_secs: 0,
  use_relay: true,
};

const state = {
  currentView: 'home',
  currentNavKey: 'home',
  previousView: 'home',
  navHistory: [],
  settings: null,
  engine: null,
  sources: [],
  lives: [],
  liveChannels: [],
  liveGroup: '全部',
  history: [],
  favorites: [],
  detail: null,
  detailRouteIdx: 0,
  quarkPath: [{ fid: '0', name: '根目录' }],
  quarkItems: [],
  playerContext: null,
  telemetryTimer: null,
  seeking: false,
  autoNextTriggered: false,
  playbackStartedAt: 0,
  playbackSeenActive: false,
  drawerOpen: false,
  hudHideTimer: null,
  hudLastMoveAt: 0,
  pickerType: 'all',
  pickerGroup: localStorage.getItem('solisreel.lastPickerGroup') || '全部',
  pickerSearch: '',
  pickerOnlyOk: false,
  pickerKbIndex: -1,
  pickerFiltered: [],
  settingsType: 'all',
  settingsGroup: '全部',
  settingsSearch: '',
  settingsHealthFilter: 'all',
  sourceHealthMap: new Map(),
  probeRunning: false,
  probeAbortFlag: false,
  selectedSourceIds: new Set(),
  selectedLiveIds: new Set(),
  filteredSettingsSources: [],
  relayBaseUrl: '',
  homeCategories: [],
  homeFiltersMap: {},
  homeFilterValues: {},
  homeFiltersExpanded: false,
  homeResolvedSourceId: '',
  homePage: 1,
  homeCurrentItems: [],
  homeHasMore: false,
  homeLoadingMore: false,
  homeFeedCache: new Map(),
  homeLoadSeq: 0,
  homeCatSeq: 0,
  homeCategoryCache: new Map(),
  detailCache: new Map(),
  detailInflight: new Map(),
  detailLoadSeq: 0,
  detailEpReverse: false,
  detailEpSearch: '',
  homeCategoryId: '',
  homeRecommendList: [],
  folderStack: [],
};

function isConfigLikeSource(sourceId, item = null) {
  if (item?.vod_tag === 'folder') return false;
  if (item?.action) return true;
  const src = state.sources.find((s) => s.id === sourceId);
  const hint = `${src?.name || ''} ${src?.api || ''}`;
  return /配置|中心|云盘|网盘|Config|MyDrive|PanConfig|FishConfig/i.test(hint);
}

function isDoubanCatalogSource(sourceId) {
  const src = state.sources.find((s) => s.id === sourceId);
  const api = String(src?.api || '').toLowerCase();
  return /\/spider\/(?:douban|modou|newdb|gengxin)\b/i.test(api);
}

function isNonPlayableCatalogDetail(sourceId, detail) {
  const routes = Array.isArray(detail?.routes) ? detail.routes : [];
  if (routes.length === 0) {
    return isDoubanCatalogSource(sourceId);
  }
  return routes.every((r) => {
    const eps = Array.isArray(r?.episodes) ? r.episodes : [];
    if (eps.length === 0) return true;
    return eps.every((ep) => {
      const u = String(ep?.url || '').trim().toLowerCase();
      return !u || u.startsWith('msearch:') || u.includes('douban.com/subject/');
    });
  });
}

async function fetchVodDetailCached(sourceId, vodId) {
  const key = `${sourceId}:${vodId}`;
  const hit = state.detailCache.get(key);
  if (hit && (Date.now() - hit.ts) < 10 * 60 * 1000) {
    return hit.detail;
  }
  if (state.detailInflight.has(key)) {
    return state.detailInflight.get(key);
  }
  const p = invoke('cms_detail', { sourceId, vodId })
    .then((detail) => {
      if (detail && !detail.dialog?.dialog_id && Array.isArray(detail.routes) && detail.routes.length > 0) {
        if (state.detailCache.size >= 150) {
          const oldest = state.detailCache.keys().next().value;
          if (oldest !== undefined) state.detailCache.delete(oldest);
        }
        state.detailCache.set(key, { detail, ts: Date.now() });
      }
      return detail;
    })
    .finally(() => {
      state.detailInflight.delete(key);
    });
  state.detailInflight.set(key, p);
  return p;
}

function prefetchVodDetail(sourceId, vodId) {
  if (!sourceId || !vodId) return;
  fetchVodDetailCached(sourceId, vodId).catch(() => {});
}

function proxyPosterUrl(raw) {
  const s = (raw || '').trim();
  if (!s) return '';
  if (s.startsWith('data:') || s.startsWith('blob:') || s.startsWith('http://127.0.0.1:')) {
    return s;
  }
  if (state.relayBaseUrl && /^https?:\/\//i.test(s)) {
    return `${state.relayBaseUrl}/img?url=${encodeURIComponent(s)}`;
  }
  return s.split('@')[0];
}

const $ = (id) => document.getElementById(id);

function showToast(msg, duration = 3200) {
  const box = $('toast-container');
  const el = document.createElement('div');
  el.className = 'toast';
  el.textContent = msg;
  box.appendChild(el);
  setTimeout(() => el.remove(), duration);
}

function fmtTime(secs) {
  if (!Number.isFinite(secs) || secs < 0) return '00:00';
  const s = Math.floor(secs);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  if (h > 0) {
    return `${h}:${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
  }
  return `${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
}

function fmtBytes(bytes) {
  if (!bytes) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let idx = 0;
  let val = bytes;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val.toFixed(idx === 0 ? 0 : 1)} ${units[idx]}`;
}

function applyTheme(theme) {
  const savedPrism = (localStorage.getItem('solis_desktop_prism_theme') || '').trim();
  if (savedPrism && typeof window.__reapplyPrismStateIfActive === 'function') {
    window.__reapplyPrismStateIfActive();
    return;
  }
  const resolved = theme === 'system'
    ? (window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark')
    : (theme || 'dark');
  document.documentElement.setAttribute('data-theme', resolved);
}

const SETTINGS_TAB_LABELS = {
  appearance: '外观与主题',
  layout: '首页与排版',
  playback: '播放与播控',
  sources: '订阅与源',
  runtimes: '蜘蛛组件',
  tools: '网盘与工具',
  about: '关于',
};

const VIEW_LABELS = {
  home: '首页',
  search: '搜索',
  quark: '夸克网盘',
  live: '直播',
  library: '片库',
  history: '历史',
  detail: '详情',
  settings: '设置',
};

function getCurrentSettingsTab() {
  return document.querySelector('.settings-tab.active')?.dataset?.settingsTab || 'appearance';
}

function getCurrentLibraryTab() {
  return document.querySelector('#view-library .tab-pill.active')?.dataset?.tab || 'favorites';
}

function getCurrentNavSnapshot() {
  const view = state.currentView || 'home';
  const snap = {
    view,
    navKey: view === 'library' ? (state.currentNavKey || 'library') : view,
  };
  if (view === 'settings') {
    snap.settingsTab = getCurrentSettingsTab();
  } else if (view === 'library') {
    snap.libraryTab = getCurrentLibraryTab();
    snap.navKey = snap.libraryTab === 'history' ? 'history' : 'library';
  } else if (view === 'detail' && state.detail) {
    snap.detail = {
      source_id: state.detail.source_id,
      vod_id: state.detail.vod_id,
      vod_name: state.detail.vod_name,
      vod_pic: state.detail.vod_pic,
      vod_remarks: state.detail.vod_remarks,
      source_name: state.detail.source_name,
    };
  }
  return snap;
}

function sameNavSnapshot(a, b) {
  if (!a || !b) return false;
  if (a.view !== b.view || a.navKey !== b.navKey) return false;
  if (a.view === 'settings' && a.settingsTab !== b.settingsTab) return false;
  if (a.view === 'library' && a.libraryTab !== b.libraryTab) return false;
  if (a.view === 'detail') {
    return a.detail?.source_id === b.detail?.source_id && a.detail?.vod_id === b.detail?.vod_id;
  }
  return true;
}

function pushNavHistory(snap) {
  if (!snap || snap.view === 'player') return;
  const top = state.navHistory[state.navHistory.length - 1];
  if (sameNavSnapshot(top, snap)) return;
  state.navHistory.push(snap);
  if (state.navHistory.length > 30) {
    state.navHistory.shift();
  }
}

function describeNavSnapshot(snap) {
  if (!snap) return '首页';
  if (snap.view === 'settings') {
    const sub = SETTINGS_TAB_LABELS[snap.settingsTab] || '';
    return sub ? `设置 · ${sub}` : '设置';
  }
  if (snap.view === 'library') {
    return snap.libraryTab === 'history' ? '历史' : '片库';
  }
  return VIEW_LABELS[snap.view] || '上一级';
}

function syncHomeFolderBreadcrumb() {
  const grid = $('home-poster-grid');
  if (!grid || !grid.parentElement) return;
  let bar = $('home-folder-breadcrumb');
  const stack = Array.isArray(state.folderStack) ? state.folderStack : [];
  if (stack.length === 0) {
    if (bar) bar.classList.add('hidden');
    return;
  }
  if (!bar) {
    bar = document.createElement('div');
    bar.id = 'home-folder-breadcrumb';
    bar.style.cssText = 'display:flex;align-items:center;gap:10px;padding:8px 12px;margin:0 0 10px 0;border-radius:10px;background:rgba(255,255,255,0.06);font-size:13px;';
    grid.parentElement.insertBefore(bar, grid);
  }
  bar.classList.remove('hidden');
  const trail = stack.map((f) => f.title).filter(Boolean).join(' / ');
  bar.innerHTML = '';
  const backBtn = document.createElement('button');
  backBtn.type = 'button';
  backBtn.className = 'btn-secondary';
  backBtn.style.cssText = 'padding:4px 10px;font-size:12px;';
  backBtn.textContent = '← 返回上级';
  backBtn.addEventListener('click', () => popHomeFolderStep());
  const titleSpan = document.createElement('span');
  titleSpan.style.cssText = 'opacity:0.85;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;';
  titleSpan.textContent = `当前目录：${trail || '子目录'}`;
  bar.append(backBtn, titleSpan);
}

function popHomeFolderStep() {
  if (!Array.isArray(state.folderStack) || state.folderStack.length === 0) return false;
  const prev = state.folderStack.pop();
  state.homeCatSeq++;
  state.homeResolvedSourceId = prev.sourceId || state.homeResolvedSourceId;
  state.homeCategoryId = prev.catId || '';
  state.homeCurrentItems = Array.isArray(prev.items) ? prev.items : [];
  state.homePage = prev.page || 1;
  state.homeHasMore = Boolean(prev.hasMore);
  state.homeLoadingMore = false;
  syncHomeFolderBreadcrumb();
  syncHomeLoadMore();
  const grid = $('home-poster-grid');
  if (grid) {
    renderPosterGrid(grid, state.homeCurrentItems, '该目录下暂无内容', false);
  }
  updateGlobalBackBar();
  return true;
}

async function enterHomeFolder(item) {
  const sourceId = state.homeResolvedSourceId || item.source_id;
  const targetCatId = String(item.vod_id || '').trim();
  if (!sourceId || !targetCatId) return;
  const curItems = (Array.isArray(state.homeCurrentItems) && state.homeCurrentItems.length > 0)
    ? state.homeCurrentItems
    : (Array.isArray(state.homeRecommendList) ? state.homeRecommendList : []);
  state.folderStack.push({
    sourceId,
    catId: state.homeCategoryId || '',
    title: item.vod_name || '子目录',
    items: curItems,
    page: state.homePage || 1,
    hasMore: Boolean(state.homeHasMore),
  });
  state.homeResolvedSourceId = sourceId;
  state.homeCategoryId = targetCatId;
  syncHomeFolderBreadcrumb();
  updateGlobalBackBar();
  await loadHomeCategoryPage(sourceId, targetCatId, 1, false, true);
}

function updateGlobalBackBar() {
  const bar = $('global-nav-back-bar');
  if (!bar) return;
  const view = state.currentView || 'home';
  const inHomeFolder = view === 'home' && Array.isArray(state.folderStack) && state.folderStack.length > 0;
  const show = inHomeFolder || (view !== 'home' && view !== 'player' && view !== 'detail');
  bar.classList.toggle('hidden', !show);
  if (show) {
    if (inHomeFolder) {
      const topFolder = state.folderStack[state.folderStack.length - 1];
      const lbl = $('global-nav-back-label');
      const btn = $('btn-global-nav-back');
      if (lbl) lbl.textContent = '返回上级目录';
      if (btn) btn.title = `返回上级 (${topFolder?.title || '目录'}) [Esc]`;
      return;
    }
    const prev = state.navHistory[state.navHistory.length - 1];
    const targetName = describeNavSnapshot(prev);
    const btn = $('btn-global-nav-back');
    const lbl = $('global-nav-back-label');
    if (lbl) lbl.textContent = prev ? `返回 · ${targetName}` : '返回首页';
    if (btn) btn.title = `返回上一级 (${targetName}) [Esc]`;
  }
}

function activateSettingsTab(tabName, recordHistory = false) {
  const target = String(tabName || 'appearance');
  const prevTab = getCurrentSettingsTab();
  if (recordHistory && state.currentView === 'settings' && prevTab !== target) {
    pushNavHistory({ view: 'settings', navKey: 'settings', settingsTab: prevTab });
  }
  const tabs = document.querySelectorAll('.settings-tab');
  const panes = document.querySelectorAll('[data-settings-pane]');
  const fxPool = ['view-fx-fade-up', 'view-fx-slide-left', 'view-fx-slide-right', 'view-fx-zoom-in'];
  tabs.forEach((t) => t.classList.toggle('active', (t.dataset.settingsTab || t.dataset.tab) === target));
  panes.forEach((p) => {
    p.classList.remove(...fxPool);
    const isTarget = p.dataset.settingsPane === target;
    p.classList.toggle('active', isTarget);
    if (isTarget) {
      const fx = fxPool[Math.floor(Math.random() * fxPool.length)];
      void p.offsetWidth;
      p.classList.add(fx);
    }
  });
  updateGlobalBackBar();
}

function navigateBackStep() {
  if (state.currentView === 'player') return false;
  if (state.currentView === 'home' && Array.isArray(state.folderStack) && state.folderStack.length > 0) {
    return popHomeFolderStep();
  }
  if (state.currentView === 'quark' && Array.isArray(state.quarkPath) && state.quarkPath.length > 1) {
    const parentCrumb = state.quarkPath[state.quarkPath.length - 2];
    if (parentCrumb && typeof loadQuarkDir === 'function') {
      loadQuarkDir(parentCrumb.fid, parentCrumb.name, true);
      updateGlobalBackBar();
      return true;
    }
  }
  const currentSnap = getCurrentNavSnapshot();
  while (state.navHistory.length > 0) {
    const target = state.navHistory.pop();
    if (sameNavSnapshot(target, currentSnap)) continue;
    if (target.view === 'detail' && target.detail && typeof openVodDetail === 'function') {
      switchView('detail', { fromBack: true });
      openVodDetail(target.detail.source_id, target.detail.vod_id, target.detail, { fromBack: true });
      updateGlobalBackBar();
      return true;
    }
    if (target.view === 'settings') {
      switchView('settings', { fromBack: true });
      activateSettingsTab(target.settingsTab || 'appearance', false);
      return true;
    }
    if (target.view === 'library') {
      switchView(target.libraryTab === 'history' ? 'history' : 'library', { fromBack: true });
      return true;
    }
    switchView(target.view || 'home', { fromBack: true });
    if (state.currentView === 'home') {
      state.navHistory = [];
    }
    updateGlobalBackBar();
    return true;
  }
  if (state.currentView !== 'home') {
    switchView('home', { fromBack: true });
    state.navHistory = [];
    updateGlobalBackBar();
    return true;
  }
  return false;
}

function switchView(viewName, opts = {}) {
  const fromBack = Boolean(opts && opts.fromBack);
  const resetHistory = Boolean(opts && opts.resetHistory);
  if (viewName !== 'player' && state.currentView === 'player') {
    if (state.bgMusicActive) {
      if (typeof minimizeMusicPlayerVisuals === 'function') minimizeMusicPlayerVisuals();
    } else {
      exitPlayerVisualMode();
    }
  }
  const actualView = viewName === 'history' ? 'library' : viewName;
  const prevSnap = getCurrentNavSnapshot();
  if (!fromBack) {
    if (resetHistory || actualView === 'home') {
      state.navHistory = [];
    } else if (
      actualView !== 'player'
      && prevSnap.view !== 'player'
      && (prevSnap.view !== actualView || (actualView === 'library' && prevSnap.navKey !== viewName) || actualView === 'detail')
    ) {
      pushNavHistory(prevSnap);
    }
  }
  if (actualView !== 'player') {
    state.previousView = actualView;
  }
  state.currentView = actualView;
  state.currentNavKey = viewName;

  const fxPool = [
    'view-fx-fade-up',
    'view-fx-fade-down',
    'view-fx-slide-left',
    'view-fx-slide-right',
    'view-fx-zoom-in',
    'view-fx-blur-in',
  ];
  document.querySelectorAll('.view').forEach((v) => {
    v.classList.remove('active', ...fxPool);
  });
  const nextEl = $(`view-${actualView}`);
  if (nextEl) {
    nextEl.classList.add('active');
    if (actualView !== 'player') {
      const candidates = fxPool.filter((c) => c !== state._lastViewFx);
      const picked = candidates[Math.floor(Math.random() * candidates.length)] || fxPool[0];
      state._lastViewFx = picked;
      void nextEl.offsetWidth;
      nextEl.classList.add(picked);
    }
  }

  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.view === viewName);
  });

  if (viewName === 'history' || viewName === 'library') {
    const targetTab = viewName === 'history' ? 'history' : 'favorites';
    document.querySelectorAll('#view-library .tab-pill').forEach((b) => {
      b.classList.toggle('active', b.dataset.tab === targetTab);
    });
    const isHist = targetTab === 'history';
    const histEl = $('library-history-list');
    const favEl = $('library-favorites-grid');
    histEl?.classList.toggle('hidden', !isHist);
    favEl?.classList.toggle('hidden', isHist);
    const activeLibEl = isHist ? histEl : favEl;
    if (activeLibEl) {
      activeLibEl.classList.remove('view-fx-slide-left', 'view-fx-slide-right');
      void activeLibEl.offsetWidth;
      activeLibEl.classList.add(isHist ? 'view-fx-slide-left' : 'view-fx-slide-right');
    }
    refreshLibrary();
  } else if (actualView === 'quark' && state.quarkItems.length === 0) {
    loadQuarkDir('0', '根目录', true);
  } else if (actualView === 'live' && state.liveChannels.length === 0) {
    loadLiveChannels();
  } else if (actualView === 'music') {
    if (typeof loadMusicHub === 'function') loadMusicHub();
  }
  updateGlobalBackBar();
}

async function enterPlayerVisualMode() {
  const isEmbedded = state.settings?.player_window_mode !== 'standalone';
  document.body.classList.toggle('player-embedded-active', isEmbedded);
  $('standalone-placeholder').classList.toggle('hidden', isEmbedded);
  switchView('player');
  wakePlayerHud();
  await new Promise((r) => requestAnimationFrame(r));
  await syncViewportToNative();
  setTimeout(() => syncViewportToNative(), 150);
  startTelemetryPolling();
}

function exitPlayerVisualMode() {
  clearPlayerHudTimer();
  exitMusicVisualMode();
  document.body.classList.remove('player-embedded-active', 'player-clean-hud', 'player-hud-hidden');
  stopTelemetryPolling();
  invoke('player_set_viewport', { x: 0, y: 0, w: 1, h: 1, visible: false, hudVisible: true }).catch(() => {}); invoke('window_set_fullscreen', { fullscreen: false }).catch(() => {}); if (document.fullscreenElement) { document.exitFullscreen().catch(() => {}); } document.body.style.cursor = ''; document.documentElement.style.cursor = '';
}

window.addEventListener('keydown', (e) => { if (state.currentView === 'player' || isPlayerInputFocused()) return; if (e.key === 'Escape') { invoke('window_set_fullscreen', { fullscreen: false }).catch(() => {}); if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); } else if (e.key === 'F11') { e.preventDefault(); toggleFullscreenSafe(); } }); let fullscreenToggleLocked = false; async function toggleFullscreenSafe() { if (fullscreenToggleLocked) return; fullscreenToggleLocked = true; try { if (document.fullscreenElement) { await document.exitFullscreen(); } else { await invoke('window_toggle_fullscreen'); } } catch {} requestAnimationFrame(() => syncViewportToNative()); setTimeout(() => syncViewportToNative(), 120); setTimeout(() => syncViewportToNative(), 320); setTimeout(() => { fullscreenToggleLocked = false; }, 350); } function clearPlayerHudTimer() {
  if (state.hudHideTimer) {
    clearTimeout(state.hudHideTimer);
    state.hudHideTimer = null;
  }
}

function isPlayerPopoverOpen() {
  const pop = $('player-popover');
  return Boolean(pop && !pop.classList.contains('hidden'));
}

function positionPlayerPopoverNearButton(btn) { const pop = $('player-popover'); if (!pop || !btn) return; const bar = btn.closest('.player-bottom-bar') || pop.parentElement; if (!bar) { pop.style.marginLeft = ''; return; } const barRect = bar.getBoundingClientRect(); const btnRect = btn.getBoundingClientRect(); const cs = getComputedStyle(bar); const padLeft = parseFloat(cs.paddingLeft) || 0; const padRight = parseFloat(cs.paddingRight) || 0; const popWidth = pop.offsetWidth || 320; const innerWidth = Math.max(0, barRect.width - padLeft - padRight); const btnRight = btnRect.right - barRect.left - padLeft; const left = Math.max(0, Math.min(Math.max(0, innerWidth - popWidth), btnRight - popWidth)); pop.style.marginLeft = `${Math.round(left)}px`; pop._anchorBtn = btn; } function closePlayerPopover() {
  const pop = $('player-popover');
  if (!pop || pop.classList.contains('hidden')) return;
  pop.classList.add('hidden');
  pop.dataset.panel = ''; pop.style.marginLeft = ''; pop._anchorBtn = null; $('view-player')?.classList.remove('player-popover-open'); $('btn-bar-ext-player')?.classList.remove('active'); $('btn-bar-external')?.classList.remove('active'); $('btn-bar-download')?.classList.remove('active'); $('popover-panel-ext-player')?.classList.add('hidden'); $('popover-panel-ext-downloader')?.classList.add('hidden'); if (typeof syncViewportToNative === 'function') { syncViewportToNative(); requestAnimationFrame(() => syncViewportToNative()); setTimeout(() => syncViewportToNative(), 60); }
  ['volume', 'sub', 'aspect', 'audio', 'speed', 'cast'].forEach((p) => {
    $('btn-bar-' + p)?.classList.remove('active');
  });
}

function isPlayerInputFocused() {
  const el = document.activeElement;
  if (!el || el.nodeType !== 1) return false;
  if (el.tagName === 'TEXTAREA') return true;
  if (el.tagName === 'INPUT') {
    const t = String(el.type || 'text').toLowerCase();
    return !['range', 'checkbox', 'radio', 'button', 'submit', 'reset'].includes(t);
  }
  return false;
}

function schedulePlayerHudAutoHide() {
  clearPlayerHudTimer();
  if (state.currentView !== 'player') return;
  if (state.drawerOpen || state.seeking || isPlayerInputFocused() || document.body.classList.contains('player-clean-hud')) return;
  state.hudHideTimer = setTimeout(() => {
    if (state.currentView !== 'player' || state.drawerOpen || state.seeking || isPlayerInputFocused()) return;
    closePlayerPopover();
    state.hudHiddenAt = Date.now(); document.body.classList.add('player-hud-hidden');
    requestAnimationFrame(() => syncViewportToNative());
  }, 5000);
}

function wakePlayerHud() {
  const wasHidden = document.body.classList.contains('player-hud-hidden') || document.body.classList.contains('player-clean-hud');
  document.body.classList.remove('player-clean-hud', 'player-hud-hidden');
  if (wasHidden) {
    requestAnimationFrame(() => syncViewportToNative());
  }
  schedulePlayerHudAutoHide();
}
function wakePlayerHudFromPointer(ev) { const isHidden = document.body.classList.contains('player-hud-hidden') || document.body.classList.contains('player-clean-hud'); const now = Date.now(); if (isHidden && now - (state.hudHiddenAt || 0) < 450) return; if (ev && typeof ev.screenX === 'number' && typeof ev.screenY === 'number') { if (typeof state.hudLastScreenX !== 'number' || typeof state.hudLastScreenY !== 'number') { state.hudLastScreenX = ev.screenX; state.hudLastScreenY = ev.screenY; if (isHidden) return; } else { if (Math.abs(ev.screenX - state.hudLastScreenX) < 4 && Math.abs(ev.screenY - state.hudLastScreenY) < 4) return; state.hudLastScreenX = ev.screenX; state.hudLastScreenY = ev.screenY; } } if (now - (state.hudPointerWakeAt || 0) < 150) return; state.hudPointerWakeAt = now; wakePlayerHud(); }

function isPlayerStatusOverlayVisible() {
  const err = $('sr-player-error-card');
  const loading = $('sr-player-loading-overlay');
  return (err && err.style.display === 'flex') || (loading && loading.style.display === 'flex');
}

function syncViewportToNative() {
  if (state.currentView !== 'player') return Promise.resolve();
  if (state.settings?.player_window_mode === 'standalone') return Promise.resolve();
  const vp = $('player-video-canvas') || $('player-viewport');
  if (!vp) return Promise.resolve();
  const rect = vp.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  const x = Math.round(rect.left * dpr);
  const y = Math.round(rect.top * dpr);
  const w = Math.max(1, Math.round(rect.width * dpr));
  const h = Math.max(1, Math.round(rect.height * dpr));
  const visible = !isPlayerStatusOverlayVisible() && !state.audioVisualMode && rect.width > 2 && rect.height > 2;
  const hudVisible = visible
    && !document.body.classList.contains('player-hud-hidden')
    && !document.body.classList.contains('player-clean-hud');
  return invoke('player_set_viewport', { x, y, w, h, visible, hudVisible }).catch(() => {});
}

async function refreshEngineStatus() {
  try {
    const st = await invoke('get_engine_status');
    state.engine = st;
    const pill = $('engine-pill');
    const txt = $('engine-pill-text');
    pill.classList.toggle('ready', st.loaded);
    pill.classList.toggle('missing', !st.loaded);
    txt.textContent = st.loaded
      ? `libmpv 就绪 · ${st.interpolation_240hz ? '240Hz插值' : '原帧'} · ${st.hwdec}`
      : '缺少 libmpv-2.dll (点击安装)';

    $('mpv-missing-banner').classList.toggle('hidden', st.loaded);
    if (!st.loaded) {
      $('mpv-missing-desc').textContent = st.message;
    }
  } catch (err) {
    console.error(err);
  }
}

async function loadInitialData() {
  state.relayBaseUrl = await invoke('get_relay_base_url').catch(() => '');
  state.settings = await invoke('get_settings');
  applyTheme(state.settings.theme);
  syncSettingsForm();
  await refreshEngineStatus();
  await refreshSources();
  await refreshLibrary();
  renderHeroBanner();
  await loadHomeGrid();
}

function syncSettingsForm() {
  const s = state.settings;
  if (!s) return;
  $('set-hwdec').value = s.hwdec;
  $('set-interp').checked = s.interpolation_240hz;
  $('set-window-mode').value = s.player_window_mode;
  $('set-cache-mb').value = s.cache_max_mb;
  $('set-readahead').value = s.readahead_secs;
  $('set-skip-intro').value = s.skip_intro_secs;
  $('set-skip-outro').value = s.skip_outro_secs;
  $('set-auto-next').checked = s.auto_next;
  $('quark-cookie-input').value = s.quark_cookie || '';

  if ($('volume-slider')) $('volume-slider').value = s.default_volume ?? 100;
  if ($('volume-label')) $('volume-label').textContent = `${Math.round(s.default_volume ?? 100)}%`;
  if ($('drawer-vol-val')) $('drawer-vol-val').textContent = `${Math.round(s.default_volume ?? 100)}%`;
  if ($('drawer-interp-toggle')) $('drawer-interp-toggle').checked = s.interpolation_240hz;
  updateInterpChip(s.interpolation_240hz);
  syncSpeedUi(s.default_speed ?? 1.0);
}

function updateInterpChip(enabled) {
  const chip = $('btn-quick-interp');
  if (!chip) return;
  chip.classList.toggle('active', enabled);
  chip.textContent = `240Hz:${enabled ? '开' : '关'}`;
}

function syncSpeedUi(speed) {
  const spd = Number(speed || 1);
  const spdLabel = `${spd.toFixed(2).replace(/\.?0+$/, '')}x`;
  const barBtn = $('btn-bar-speed');
  if (barBtn) {
    barBtn.title = `播放倍速 (${spdLabel})`;
    barBtn.classList.toggle('active', Math.abs(spd - 1.0) > 0.05);
    const lbl = barBtn.querySelector('.hud-label');
    if (lbl) lbl.textContent = Math.abs(spd - 1.0) > 0.05 ? spdLabel : '倍速';
  }
  document.querySelectorAll('#drawer-speed-pills [data-speed]').forEach((b) => {
    b.classList.toggle('active', Math.abs(Number(b.dataset.speed) - spd) < 0.02);
  });
}

function getSourceTypeMeta(sourceType) {
  switch ((sourceType || '').trim()) {
    case 'spider_jar':
      return { label: 'JAR', cls: 'jar' };
    case 'spider_py':
      return { label: 'PY', cls: 'py' };
    case 'spider_js':
    case 'spider_catvod':
      return { label: 'JS', cls: 'js' };
    case 'spider_catpaw':
      return { label: 'CAT', cls: 'js' };
    case 'tvbox_t4':
      return { label: 'T4', cls: 't4' };
    default:
      return { label: 'CMS', cls: 'cms' };
  }
}

const SOURCE_TYPE_TABS = [
  { key: 'all', label: '全部类型' },
  { key: 'jar', label: 'JAR 蜘蛛' },
  { key: 'js', label: 'JS / 猫爪' },
  { key: 'py', label: 'Python 源' },
  { key: 'cms', label: '采集 / T4' },
];

function getSourceTypeBucket(sourceType) {
  switch ((sourceType || '').trim()) {
    case 'spider_jar':
      return 'jar';
    case 'spider_js':
    case 'spider_catvod':
    case 'spider_catpaw':
      return 'js';
    case 'spider_py':
      return 'py';
    default:
      return 'cms';
  }
}

function renderSourceTypeTabs(container, sources, activeType, onSelect) {
  if (!container) return;
  container.innerHTML = '';
  const counts = { all: sources.length, jar: 0, js: 0, py: 0, cms: 0 };
  sources.forEach((s) => {
    const bucket = getSourceTypeBucket(s.source_type);
    counts[bucket] = (counts[bucket] || 0) + 1;
  });
  SOURCE_TYPE_TABS.forEach((tab) => {
    const cnt = counts[tab.key] || 0;
    if (tab.key !== 'all' && cnt === 0) return;
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = `source-type-tab ${activeType === tab.key ? 'active' : ''}`;
    btn.innerHTML = `<span>${tab.label}</span><span class="source-type-tab-count">${cnt}</span>`;
    btn.addEventListener('click', () => onSelect(tab.key));
    container.appendChild(btn);
  });
}

function getSourceGroupName(source) {
  const custom = (source?.group_name || '').trim();
  if (custom) return custom;
  const base = (source?.base_url || '').trim();
  if (base) {
    try {
      const url = new URL(base);
      const seg = url.pathname.split('/').filter(Boolean).pop() || url.hostname;
      return seg.replace(/\.(json5?|txt)$/i, '') || url.hostname;
    } catch {
      const cleaned = base.split(/[\\/]/).filter(Boolean).pop() || base;
      return cleaned.replace(/\.(json5?|txt)$/i, '') || '在线订阅';
    }
  }
  const st = (source?.source_type || '').trim();
  if (st === 'spider_py') return 'Python 本地源';
  if (st === 'spider_js' || st === 'spider_catvod') return 'JS 本地源';
  if (st === 'spider_catpaw') return '猫爪源';
  if (st === 'spider_jar') return 'JAR 本地源';
  return '独立订阅';
}

function buildSourceGroupCounts(sources) {
  const map = new Map();
  sources.forEach((s) => {
    const g = getSourceGroupName(s);
    map.set(g, (map.get(g) || 0) + 1);
  });
  return ['全部', ...Array.from(map.keys())];
}

function renderGroupPills(container, groups, activeGroup, onSelect, allGroupsForReorder = null) {
  if (!container) return;
  container.innerHTML = '';
  const pillsWrap = document.createElement('div');
  pillsWrap.className = 'site-group-pills-row';
  const visibleRealGroups = groups.filter((g) => g !== '全部');
  const orderGroups = Array.isArray(allGroupsForReorder) && allGroupsForReorder.length > 0
    ? allGroupsForReorder.filter((g) => g !== '全部')
    : visibleRealGroups;
  let draggedGroup = null;
  async function applyGroupOrder(nextOrder) {
    state.sources = await invoke('reorder_source_groups', { groups: nextOrder });
    renderSitePickerModal();
    renderSettingsSourcesList();
  }
  groups.forEach((g) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = `site-group-pill ${activeGroup === g ? 'active' : ''}`;
    btn.textContent = g;
    btn.addEventListener('click', () => onSelect(g));
    if (g !== '全部') {
      btn.draggable = true;
      btn.title = '拖动可调整分组顺序';
      btn.addEventListener('dragstart', (e) => {
        draggedGroup = g;
        if (e.dataTransfer) { e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', g); }
      });
      btn.addEventListener('dragover', (e) => {
        e.preventDefault();
        if (e.dataTransfer) e.dataTransfer.dropEffect = 'move';
      });
      btn.addEventListener('drop', (e) => {
        e.preventDefault();
        const fromGroup = draggedGroup || (e.dataTransfer ? e.dataTransfer.getData('text/plain') : '');
        draggedGroup = null;
        if (!fromGroup || fromGroup === g) return;
        const fromIdx = orderGroups.indexOf(fromGroup);
        const toIdx = orderGroups.indexOf(g);
        if (fromIdx === -1 || toIdx === -1) return;
        const nextOrder = [...orderGroups];
        nextOrder.splice(fromIdx, 1);
        nextOrder.splice(toIdx, 0, fromGroup);
        applyGroupOrder(nextOrder);
      });
    }
    pillsWrap.appendChild(btn);
  });
  container.appendChild(pillsWrap);

  if (activeGroup && activeGroup !== '全部' && orderGroups.length > 1) {
    const idx = orderGroups.indexOf(activeGroup);
    if (idx !== -1) {
      const reorderBar = document.createElement('div');
      reorderBar.className = 'group-reorder-bar';
      const labelEl = document.createElement('span');
      labelEl.className = 'group-reorder-label';
      labelEl.textContent = `分组排序 · ${activeGroup}`;
      reorderBar.appendChild(labelEl);

      const btnsWrap = document.createElement('div');
      btnsWrap.className = 'group-reorder-actions';
      const addActionBtn = (label, disabled, onClick) => {
        const actionBtn = document.createElement('button');
        actionBtn.type = 'button';
        actionBtn.className = 'group-reorder-btn';
        actionBtn.textContent = label;
        actionBtn.disabled = disabled;
        if (!disabled) actionBtn.addEventListener('click', onClick);
        btnsWrap.appendChild(actionBtn);
      };
      addActionBtn('← 前移', idx === 0, () => {
        const nextOrder = [...orderGroups];
        [nextOrder[idx - 1], nextOrder[idx]] = [nextOrder[idx], nextOrder[idx - 1]];
        applyGroupOrder(nextOrder);
      });
      addActionBtn('后移 →', idx === orderGroups.length - 1, () => {
        const nextOrder = [...orderGroups];
        [nextOrder[idx], nextOrder[idx + 1]] = [nextOrder[idx + 1], nextOrder[idx]];
        applyGroupOrder(nextOrder);
      });
      addActionBtn('置顶', idx === 0, () => {
        const nextOrder = [...orderGroups];
        nextOrder.splice(idx, 1);
        nextOrder.unshift(activeGroup);
        applyGroupOrder(nextOrder);
      });
      reorderBar.appendChild(btnsWrap);
      container.appendChild(reorderBar);
    }
  }
}


function updateHomeSiteTrigger(sources) {
  const select = $('home-source-select');
  const badge = $('home-source-badge');
  const label = $('home-source-label');
  if (!select || !badge || !label) return;
  const current = sources.find((s) => s.id === select.value);
  if (!current) {
    badge.className = 'site-type-pill';
    badge.textContent = '源';
    label.textContent = '暂无点播源 (点击设置导入)';
    return;
  }
  const meta = getSourceTypeMeta(current.source_type);
  badge.className = `site-type-pill ${meta.cls}`;
  badge.textContent = meta.label;
  label.textContent = current.name;
}

function getSourceHealthInfo(s) {
  const live = state.sourceHealthMap.get(s.id);
  if (live) return live;
  if (s.last_ok_at && (s.failure_count || 0) === 0 && (s.avg_latency_ms || 0) > 0) {
    return { status: 'ok', latency_ms: s.avg_latency_ms, error: '' };
  }
  return {
    status: 'untested',
    latency_ms: s.avg_latency_ms || 0,
    error: s.last_ok_at ? '上次可用 · 待重新体检' : '未检测',
  };
}

function renderHealthBadgeHtml(info) {
  if (info.status === 'probing') {
    return '<span class="health-badge probing">探测中...</span>';
  }
  if (info.status === 'ok') {
    const ms = info.latency_ms ? `${info.latency_ms}ms` : '可用';
    return `<span class="health-badge ok">${ms}</span>`;
  }
  if (info.status === 'fail') {
    const title = escapeHtml(info.error || '探测失败');
    return `<span class="health-badge fail" title="${title}">失效</span>`;
  }
  return '';
}

function renderSitePickerModal() {
  const countEl = $('site-picker-count');
  const groupsEl = $('site-picker-groups');
  const listEl = $('site-picker-list');
  const onlyOkBtn = $('btn-picker-only-ok');
  if (!listEl) return;

  if (onlyOkBtn) {
    onlyOkBtn.classList.toggle('active', !!state.pickerOnlyOk);
  }

  const videoSources = state.sources.filter((s) => !_isMusicSourceItem(s));
  const totalCount = videoSources.length;
  const enabledSources = videoSources.filter((s) => s.enabled);
  const failedCount = enabledSources.filter((s) => getSourceHealthInfo(s).status === 'fail').length;
  if (countEl) {
    countEl.textContent = failedCount > 0
      ? `${enabledSources.length - failedCount} 可用 / ${totalCount} 已导入`
      : `${enabledSources.length} 个可用 / ${totalCount} 已导入`;
  }

  const pickerTypeEl = $('site-picker-type-tabs');
  renderSourceTypeTabs(pickerTypeEl, enabledSources, state.pickerType, (t) => {
    state.pickerType = t;
    state.pickerGroup = '全部';
    state.pickerKbIndex = -1;
    renderSitePickerModal();
  });
  const typeScopedEnabled = state.pickerType === 'all'
    ? enabledSources
    : enabledSources.filter((s) => getSourceTypeBucket(s.source_type) === state.pickerType);
  const allGroupsOrder = buildSourceGroupCounts(videoSources);
  const groups = buildSourceGroupCounts(typeScopedEnabled);
  if (!groups.includes(state.pickerGroup)) {
    state.pickerGroup = '全部';
  }
  renderGroupPills(groupsEl, groups, state.pickerGroup, (g) => {
    state.pickerGroup = g;
    state.pickerKbIndex = -1;
    renderSitePickerModal();
  }, allGroupsOrder);

  const kw = (state.pickerSearch || '').trim().toLowerCase();
  const filtered = typeScopedEnabled.filter((s) => {
    if (state.pickerGroup !== '全部' && getSourceGroupName(s) !== state.pickerGroup) {
      return false;
    }
    if (state.pickerOnlyOk && getSourceHealthInfo(s).status === 'fail') {
      return false;
    }
    if (!kw) return true;
    return (
      (s.name || '').toLowerCase().includes(kw) ||
      (s.id || '').toLowerCase().includes(kw) ||
      (s.api || '').toLowerCase().includes(kw)
    );
  });
  state.pickerFiltered = filtered;
  if (state.pickerKbIndex >= filtered.length) {
    state.pickerKbIndex = filtered.length - 1;
  }

  const selectedId = $('home-source-select')?.value || '';
  listEl.innerHTML = '';
  if (filtered.length === 0) {
    listEl.innerHTML = '<div class="empty-state">暂无匹配的点播站点</div>';
    return;
  }

  filtered.forEach((s, idx) => {
    const meta = getSourceTypeMeta(s.source_type);
    const active = s.id === selectedId;
    const kbFocus = idx === state.pickerKbIndex;
    const health = getSourceHealthInfo(s);
    const card = document.createElement('div');
    card.className = `site-card-item ${active ? 'active' : ''} ${kbFocus ? 'kb-focus' : ''}`;
    card.dataset.pickerIdx = String(idx);
    card.innerHTML = `
      <span class="site-card-icon ${meta.cls}">${meta.label}</span>
      <div class="site-card-body">
        <div class="site-card-name"><span class="health-dot ${health.status}"></span>${escapeHtml(s.name)}${renderHealthBadgeHtml(health)}</div>
        <div class="site-card-sub">${meta.label} · ${escapeHtml(s.id)}</div>
      </div>
      ${active ? '<span class="site-card-check">✓</span>' : ''}
    `;
    card.addEventListener('click', async () => {
      $('home-source-select').value = s.id;
      try {
        localStorage.setItem('solis_last_source_id', s.id);
        localStorage.setItem('solisreel.lastPickerGroup', state.pickerGroup || '全部');
      } catch (_) {}
      state.homeCategoryId = '';
      updateHomeSiteTrigger(enabledSources);
      closeSitePickerModal();
      await loadHomeGrid();
    });
    listEl.appendChild(card);
  });
  if (state.pickerKbIndex >= 0) {
    listEl.querySelector(`[data-picker-idx="${state.pickerKbIndex}"]`)?.scrollIntoView({ block: 'nearest' });
  }
}

function openSitePickerModal() {
  const modal = $('site-picker-modal');
  if (!modal) return;
  state.pickerKbIndex = -1;
  renderSitePickerModal();
  modal.classList.remove('hidden');
  modal.setAttribute('aria-hidden', 'false');
  $('site-picker-search')?.focus();
}

function closeSitePickerModal() {
  const modal = $('site-picker-modal');
  if (!modal) return;
  modal.classList.add('hidden');
  modal.setAttribute('aria-hidden', 'true');
}

function syncBatchActionBar({ items, selectedSet, selectAllId, countId, deleteBtnId }) {
  const chkAll = $(selectAllId);
  const countEl = $(countId);
  const delBtn = $(deleteBtnId);
  const visibleIds = items.map((x) => x.id);
  const selectedVisible = visibleIds.filter((id) => selectedSet.has(id)).length;
  const totalSelected = selectedSet.size;

  if (chkAll) {
    chkAll.disabled = visibleIds.length === 0;
    chkAll.checked = visibleIds.length > 0 && selectedVisible === visibleIds.length;
    chkAll.indeterminate = selectedVisible > 0 && selectedVisible < visibleIds.length;
  }
  if (countEl) {
    countEl.textContent = `已选 ${totalSelected} 项`;
  }
  if (delBtn) {
    delBtn.disabled = totalSelected === 0;
    delBtn.textContent = totalSelected > 0 ? `批量删除 (${totalSelected})` : '批量删除';
  }
}

function syncHealthActionBar() {
  const probeBtn = $('btn-probe-sources');
  const cleanBtn = $('btn-clean-failed-sources');
  const failedInScope = (state.filteredSettingsSources || []).filter(
    (s) => state.sourceHealthMap.get(s.id)?.status === 'fail'
  );
  const allFailed = (state.sources || []).filter(
    (s) => state.sourceHealthMap.get(s.id)?.status === 'fail'
  );
  const cleanCount = failedInScope.length > 0 ? failedInScope.length : allFailed.length;

  if (probeBtn) {
    probeBtn.textContent = state.probeRunning ? '停止体检' : '体检当前列表';
    probeBtn.classList.toggle('btn-danger', !!state.probeRunning);
    probeBtn.classList.toggle('btn-glass', !state.probeRunning);
  }
  if (cleanBtn) {
    cleanBtn.disabled = state.probeRunning || cleanCount === 0;
    cleanBtn.textContent = cleanCount > 0 ? `一键清理失效源 (${cleanCount})` : '一键清理失效源';
  }
}

async function probeSingleSource(sourceId, silent = false) {
  state.sourceHealthMap.set(sourceId, { status: 'probing', latency_ms: 0, error: '' });
  renderSettingsSourcesList();
  try {
    const src = state.sources.find((x) => x.id === sourceId);
    const st = (src?.source_type || '').toLowerCase();
    const isSpider =
      st.startsWith('spider_') ||
      st.includes('jar') ||
      st.includes('js') ||
      st.includes('py') ||
      st.includes('catpaw');
    const timeoutSecs = isSpider ? 15 : 10;

    let res = await invoke('probe_source_health', { id: sourceId, timeoutSecs });
    if (!res.ok && /超时|timeout|timed out/i.test(res.error || '')) {
      res = await invoke('probe_source_health', { id: sourceId, timeoutSecs: 18 });
    }
    state.sourceHealthMap.set(sourceId, {
      status: res.ok ? 'ok' : 'fail',
      latency_ms: res.latency_ms || 0,
      item_count: res.item_count || 0,
      category_count: res.category_count || 0,
      error: res.error || '',
    });
    if (src) {
      src.avg_latency_ms = res.latency_ms || src.avg_latency_ms;
      if (res.ok) {
        src.failure_count = 0;
        src.last_ok_at = Math.floor(Date.now() / 1000);
      } else {
        src.failure_count = (src.failure_count || 0) + 1;
      }
    }
    if (!silent) {
      showToast(
        res.ok
          ? `探测可用 (${res.latency_ms}ms · ${res.category_count} 分类 / ${res.item_count} 片单)`
          : `探测失败: ${res.error || '无返回'}`,
        3200
      );
    }
    return res;
  } catch (err) {
    state.sourceHealthMap.set(sourceId, { status: 'fail', latency_ms: 0, error: String(err) });
    if (!silent) showToast(`探测异常: ${err}`, 3200);
    return { id: sourceId, ok: false, latency_ms: 0, error: String(err) };
  } finally {
    renderSettingsSourcesList();
  }
}

async function runBatchSourceProbe() {
  if (state.probeRunning) {
    state.probeAbortFlag = true;
    const progressEl = $('sources-probe-progress');
    if (progressEl) progressEl.textContent = '正在停止体检...';
    return;
  }
  const targets = [...(state.filteredSettingsSources || [])];
  if (targets.length === 0) {
    showToast('当前列表没有可体检的站点');
    return;
  }
  state.probeRunning = true;
  state.probeAbortFlag = false;
  syncHealthActionBar();

  const progressEl = $('sources-probe-progress');
  let done = 0;
  let okCount = 0;
  let failCount = 0;
  const total = targets.length;
  const hasSpiders = targets.some((s) => {
    const st = (s.source_type || '').toLowerCase();
    return (
      st.startsWith('spider_') ||
      st.includes('jar') ||
      st.includes('js') ||
      st.includes('py') ||
      st.includes('catpaw')
    );
  });
  const concurrency = hasSpiders ? 2 : 4;
  let cursor = 0;

  const updateProgress = () => {
    if (progressEl) {
      progressEl.textContent = state.probeRunning
        ? `体检中 ${done}/${total} · 可用 ${okCount} · 失效 ${failCount}`
        : `体检完成 ${done}/${total} · 可用 ${okCount} · 失效 ${failCount}`;
    }
  };
  updateProgress();

  const worker = async () => {
    while (!state.probeAbortFlag) {
      const idx = cursor++;
      if (idx >= total) break;
      const src = targets[idx];
      const res = await probeSingleSource(src.id, true);
      done++;
      if (res?.ok) okCount++;
      else failCount++;
      updateProgress();
    }
  };

  try {
    await Promise.all(Array.from({ length: Math.min(concurrency, total) }, () => worker()));
  } finally {
    state.probeRunning = false;
    updateProgress();
    syncHealthActionBar();
    renderSettingsSourcesList();
    if (!state.probeAbortFlag) {
      showToast(`源健康体检完成：可用 ${okCount}，失效 ${failCount}`, 4000);
    } else {
      showToast(`已停止体检（已完成 ${done}/${total}）`, 3000);
    }
  }
}

function renderSettingsSourcesList() {
  const listEl = $('sources-list');
  const groupsEl = $('settings-source-groups');
  const countEl = $('settings-sources-count');
  if (!listEl) return;

  const existingIds = new Set(state.sources.map((s) => s.id));
  for (const id of [...state.selectedSourceIds]) {
    if (!existingIds.has(id)) state.selectedSourceIds.delete(id);
  }

  const scope = state.settingsSourceScope === 'music' ? 'music' : 'video';
  const videoPool = state.sources.filter((s) => !_isMusicSourceItem(s));
  const musicPool = state.sources.filter((s) => _isMusicSourceItem(s));
  const scopedPool = scope === 'music' ? musicPool : videoPool;

  const badgeVideo = $('scope-count-video');
  const badgeMusic = $('scope-count-music');
  if (badgeVideo) badgeVideo.textContent = String(videoPool.length);
  if (badgeMusic) badgeMusic.textContent = String(musicPool.length);
  document.querySelectorAll('#settings-source-scope-tabs [data-source-scope]').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.sourceScope === scope);
  });
  const headingEl = $('settings-sources-heading');
  const descEl = $('settings-source-scope-desc');
  const listTitleEl = $('settings-sources-list-title');
  const subUrlInput = $('sub-url-input');
  const btnVideoLocal = $('sub-local-btns-video');
  const btnMusicLocal = $('sub-local-btns-music');
  const btnImportSub = $('btn-import-sub');
  if (scope === 'music') {
    if (headingEl) headingEl.textContent = '独立音乐音源管理（洛雪 .js）';
    if (descEl) descEl.textContent = '专用于「曜影音乐」专区，支持在线洛雪 .js 链接（每行一条批量导入）或本地 .js 文件，与影视源彻底隔离。';
    if (listTitleEl) listTitleEl.textContent = '音乐音源列表';
    if (subUrlInput) subUrlInput.placeholder = '粘贴一个或多个在线洛雪音源 .js 链接（每行一条），或本地 .js 文件路径...';
    if (btnImportSub) btnImportSub.textContent = '导入音乐音源';
    btnVideoLocal?.classList.add('hidden');
    btnMusicLocal?.classList.remove('hidden');
  } else {
    if (headingEl) headingEl.textContent = '影视订阅源管理';
    if (descEl) descEl.textContent = '管理 TVBox / MacCMS / 爬虫 / 直播源，与独立音乐音源完全隔离。';
    if (listTitleEl) listTitleEl.textContent = '影视点播源列表';
    if (subUrlInput) subUrlInput.placeholder = '粘贴 TVBox 在线接口（T4 / 多仓 / lives / parses）、MacCMS JSON/XML、M3U/TXT 链接，或本地文件路径（.json / .txt / .m3u / .js / .py / .jar / .zip)...';
    if (btnImportSub) btnImportSub.textContent = '导入订阅源';
    btnVideoLocal?.classList.remove('hidden');
    btnMusicLocal?.classList.add('hidden');
  }

  const enabledCount = scopedPool.filter((s) => s.enabled).length;
  if (countEl) {
    countEl.textContent = `${enabledCount} 个可用 / ${scopedPool.length} 已导入`;
  }

  const settingsTypeEl = $('settings-source-type-tabs');
  if (settingsTypeEl) settingsTypeEl.classList.toggle('hidden', scope === 'music');
  renderSourceTypeTabs(settingsTypeEl, scopedPool, state.settingsType, (t) => {
    state.settingsType = t;
    state.settingsGroup = '全部';
    renderSettingsSourcesList();
  });
  const typeScopedSources = (scope === 'music' || state.settingsType === 'all')
    ? scopedPool
    : scopedPool.filter((s) => getSourceTypeBucket(s.source_type) === state.settingsType);
  const allGroupsOrder = buildSourceGroupCounts(scopedPool);
  const groups = buildSourceGroupCounts(typeScopedSources);
  if (!groups.includes(state.settingsGroup)) {
    state.settingsGroup = '全部';
  }
  renderGroupPills(groupsEl, groups, state.settingsGroup, (g) => {
    state.settingsGroup = g;
    renderSettingsSourcesList();
  }, allGroupsOrder);

  document.querySelectorAll('#settings-health-pills [data-health-filter]').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.healthFilter === state.settingsHealthFilter);
  });

  const kw = (state.settingsSearch || '').trim().toLowerCase();
  const filtered = typeScopedSources.filter((s) => {
    if (state.settingsGroup !== '全部' && getSourceGroupName(s) !== state.settingsGroup) {
      return false;
    }
    if (state.settingsHealthFilter && state.settingsHealthFilter !== 'all') {
      const st = getSourceHealthInfo(s).status;
      if (state.settingsHealthFilter === 'ok' && st !== 'ok') return false;
      if (state.settingsHealthFilter === 'fail' && st !== 'fail') return false;
      if (state.settingsHealthFilter === 'untested' && st !== 'untested') return false;
    }
    if (!kw) return true;
    return (
      (s.name || '').toLowerCase().includes(kw) ||
      (s.id || '').toLowerCase().includes(kw) ||
      (s.api || '').toLowerCase().includes(kw)
    );
  });
  state.filteredSettingsSources = filtered;
  syncHealthActionBar();
  syncBatchActionBar({
    items: filtered,
    selectedSet: state.selectedSourceIds,
    selectAllId: 'chk-select-all-sources',
    countId: 'sources-selected-count',
    deleteBtnId: 'btn-batch-delete-sources',
  });

  listEl.innerHTML = '';
  if (scopedPool.length === 0) {
    listEl.innerHTML = scope === 'music'
      ? '<div class="empty-state">尚未导入独立音乐音源，请在上方粘贴洛雪 .js 音源链接或选择本地 .js 文件。</div>'
      : '<div class="empty-state">尚未导入影视点播源，支持 TVBox 在线接口、MacCMS 与本地 JSON/JS/Python/JAR 文件。</div>';
    return;
  }
  if (filtered.length === 0) {
    listEl.innerHTML = '<div class="empty-state">当前分类、状态或搜索下无匹配站点</div>';
    return;
  }

  filtered.forEach((s) => {
    const meta = getSourceTypeMeta(s.source_type);
    const isChecked = state.selectedSourceIds.has(s.id);
    const health = getSourceHealthInfo(s);
    const healthSummary =
      health.status === 'probing'
        ? '探测中...'
        : health.status === 'ok'
        ? `可用 · ${health.latency_ms || s.avg_latency_ms || 0}ms`
        : health.status === 'fail'
        ? `失效${health.error ? ` · ${health.error.slice(0, 48)}` : ''}`
        : s.last_ok_at
        ? '上次可用 · 待体检'
        : '未检测';
    const row = document.createElement('div');
    row.className = 'site-card-item';
    row.style.cursor = 'default';
    row.innerHTML = `
      <input type="checkbox" class="batch-select-chk" data-select-source-id="${escapeHtml(s.id)}" ${isChecked ? 'checked' : ''} title="勾选以批量删除" />
      <span class="site-card-icon ${meta.cls}">${meta.label}</span>
      <div class="site-card-body">
        <div class="site-card-name"><span class="health-dot ${health.status}"></span>${escapeHtml(s.name)}${renderHealthBadgeHtml(health)}</div>
        <div class="site-card-sub" title="${escapeHtml(health.error || '')}">${meta.label} · ${escapeHtml(s.id)} · ${escapeHtml(healthSummary)}</div>
      </div>
      <div class="source-row-actions">
        <button class="btn-ghost btn-sm" data-probe-id="${escapeHtml(s.id)}" ${health.status === 'probing' ? 'disabled' : ''}>${health.status === 'probing' ? '探测中' : '测速'}</button>
        <input type="checkbox" ${s.enabled ? 'checked' : ''} data-toggle-id="${escapeHtml(s.id)}" title="启用/禁用该源" />
        <button class="btn-ghost btn-sm" data-remove-id="${escapeHtml(s.id)}">删除</button>
      </div>
    `;
    row.querySelector('[data-select-source-id]').addEventListener('change', (e) => {
      if (e.target.checked) state.selectedSourceIds.add(s.id);
      else state.selectedSourceIds.delete(s.id);
      syncBatchActionBar({
        items: state.filteredSettingsSources,
        selectedSet: state.selectedSourceIds,
        selectAllId: 'chk-select-all-sources',
        countId: 'sources-selected-count',
        deleteBtnId: 'btn-batch-delete-sources',
      });
    });
    row.querySelector('[data-probe-id]').addEventListener('click', () => {
      probeSingleSource(s.id, false);
    });
    row.querySelector('[data-toggle-id]').addEventListener('change', async (e) => {
      await invoke('toggle_source', { id: s.id, enabled: e.target.checked });
      await refreshSources();
    });
    row.querySelector('[data-remove-id]').addEventListener('click', async () => {
      state.selectedSourceIds.delete(s.id);
      state.sourceHealthMap.delete(s.id);
      await invoke('remove_source', { id: s.id });
      await refreshSources();
    });
    listEl.appendChild(row);
  });
}

async function refreshSources() {
  state.sources = await invoke('list_sources');
  state.lives = await invoke('list_lives').catch(() => []);
  const select = $('home-source-select');
  const prevSelected = select.value;
  select.innerHTML = '';
  const enabledSources = state.sources.filter((s) => s.enabled && !_isMusicSourceItem(s));
  if (enabledSources.length === 0) {
    const opt = document.createElement('option');
    opt.value = '';
    opt.textContent = '暂无点播源 (前往设置导入)';
    select.appendChild(opt);
  } else {
    enabledSources.forEach((s) => {
      const opt = document.createElement('option');
      opt.value = s.id;
      opt.textContent = `${s.name} (${s.avg_latency_ms}ms)`;
      select.appendChild(opt);
    });
    const savedHomeId = (() => { try { return localStorage.getItem('solis_last_source_id') || ''; } catch (_) { return ''; } })();
    if (prevSelected && enabledSources.some((s) => s.id === prevSelected)) {
      select.value = prevSelected;
    } else if (savedHomeId && enabledSources.some((s) => s.id === savedHomeId)) {
      select.value = savedHomeId;
    } else {
      const preferred =
        enabledSources.find((s) => s.source_type === 'maccms_v10' || s.source_type === 'maccms_xml' || s.source_type === 'maccms' || s.source_type === 'tvbox_t4')
        || enabledSources.find((s) => s.source_type === 'spider_py' || s.source_type === 'spider_js' || s.source_type === 'spider_catvod')
        || enabledSources.find((s) => s.searchable !== false && s.id !== 'push_agent')
        || enabledSources[0];
      if (preferred) {
        select.value = preferred.id;
      }
    }
  }
  updateHomeSiteTrigger(enabledSources);
  renderSettingsSourcesList();
  if (typeof renderMusicSourcesManagerList === 'function') {
    renderMusicSourcesManagerList();
  }

  // 渲染已导入的 IPTV 直播源（设置页 + 直播页下拉框）
  const liveSel = $('live-source-select');
  liveSel.innerHTML = '';
  const livesEl = $('lives-list');
  livesEl.innerHTML = '';
  const existingLiveIds = new Set(state.lives.map((l) => l.id));
  for (const id of [...state.selectedLiveIds]) {
    if (!existingLiveIds.has(id)) state.selectedLiveIds.delete(id);
  }
  syncBatchActionBar({
    items: state.lives,
    selectedSet: state.selectedLiveIds,
    selectAllId: 'chk-select-all-lives',
    countId: 'lives-selected-count',
    deleteBtnId: 'btn-batch-delete-lives',
  });

  if (state.lives.length === 0) {
    const opt = document.createElement('option');
    opt.value = '';
    opt.textContent = '暂无直播源 (前往设置导入)';
    liveSel.appendChild(opt);
    livesEl.innerHTML = '<div class="empty-state">尚未导入 IPTV 直播源</div>';
  } else {
    state.lives.forEach((l) => {
      const opt = document.createElement('option');
      opt.value = l.id;
      opt.textContent = l.name;
      liveSel.appendChild(opt);

      const isChecked = state.selectedLiveIds.has(l.id);
      const row = document.createElement('div');
      row.className = 'source-row';
      row.innerHTML = `
        <input type="checkbox" class="batch-select-chk" data-select-live-id="${escapeHtml(l.id)}" ${isChecked ? 'checked' : ''} title="勾选以批量删除" />
        <div class="source-meta">
          <div class="source-name">${escapeHtml(l.name)}</div>
          <div class="source-api">${escapeHtml(l.url)}</div>
        </div>
        <button class="btn-ghost btn-sm" data-rm-live="${escapeHtml(l.id)}">删除</button>
      `;
      row.querySelector('[data-select-live-id]').addEventListener('change', (e) => {
        if (e.target.checked) state.selectedLiveIds.add(l.id);
        else state.selectedLiveIds.delete(l.id);
        syncBatchActionBar({
          items: state.lives,
          selectedSet: state.selectedLiveIds,
          selectAllId: 'chk-select-all-lives',
          countId: 'lives-selected-count',
          deleteBtnId: 'btn-batch-delete-lives',
        });
      });
      row.querySelector('[data-rm-live]').addEventListener('click', async () => {
        state.selectedLiveIds.delete(l.id);
        await invoke('remove_live', { id: l.id });
        state.liveChannels = [];
        await refreshSources();
      });
      livesEl.appendChild(row);
    });
  }
}

async function loadLiveChannels() {
  const grid = $('live-channel-grid');
  const groupBox = $('live-group-pills');
  const liveId = $('live-source-select').value;
  if (!liveId) {
    groupBox.innerHTML = '';
    grid.innerHTML = '<div class="empty-state">暂无 IPTV 直播源，请前往「设置」导入在线接口或 M3U/TXT 链接。</div>';
    return;
  }
  grid.innerHTML = '<div class="empty-state">正在解析直播频道列表...</div>';
  try {
    state.liveChannels = await invoke('live_fetch_channels', { liveId });
    state.liveGroup = '全部';
    renderLiveChannels();
  } catch (err) {
    grid.innerHTML = `<div class="empty-state">拉取直播源失败: ${escapeHtml(String(err))}</div>`;
  }
}

function renderLiveChannels() {
  const groupBox = $('live-group-pills');
  const grid = $('live-channel-grid');
  const groups = ['全部', ...new Set(state.liveChannels.map((c) => c.group || '默认频道'))];

  groupBox.innerHTML = '';
  groups.forEach((g) => {
    const btn = document.createElement('button');
    btn.className = `tab-pill ${state.liveGroup === g ? 'active' : ''}`;
    btn.textContent = g;
    btn.addEventListener('click', () => {
      state.liveGroup = g;
      renderLiveChannels();
    });
    groupBox.appendChild(btn);
  });

  const filtered = state.liveGroup === '全部'
    ? state.liveChannels
    : state.liveChannels.filter((c) => (c.group || '默认频道') === state.liveGroup);

  grid.innerHTML = '';
  if (filtered.length === 0) {
    grid.innerHTML = '<div class="empty-state">当前分组暂无直播频道</div>';
    return;
  }

  const epPlaylist = filtered.map((c) => ({ name: c.name, url: c.url, ua: c.ua || '' }));
  filtered.forEach((ch, idx) => {
    const card = document.createElement('div');
    card.className = 'live-card';
    card.innerHTML = `
      <div class="live-name">${escapeHtml(ch.name)}</div>
      <div class="live-group">${escapeHtml(ch.group || '默认频道')}</div>
    `;
    card.addEventListener('click', () => {
      const effectiveUa = (ch.ua || state.settings?.live_user_agent || '').trim();
      const custom_headers = effectiveUa ? { 'User-Agent': effectiveUa } : {};
      startPlayback({
        key: `live:${ch.url}`,
        vod_id: ch.url,
        source_id: 'live',
        source_name: 'IPTV 直播',
        vod_name: ch.name,
        vod_pic: ch.logo || '',
        route_name: ch.group || '直播',
        episode_index: idx,
        episode_name: ch.name,
        url: ch.url,
        start_pos_secs: 0,
        custom_headers,
        use_relay: false,
      }, epPlaylist);
    });
    grid.appendChild(card);
  });
}

function renderHeroBanner() {
  if (!$('hero-banner') || !$('hero-badge')) return;
  const latest = state.history[0];
  if (!latest) {
    if ($('hero-badge')) $('hero-badge').textContent = '4K 240Hz OLED · 运动平滑就绪';
    if ($('hero-title')) $('hero-title').textContent = 'SolisReel 曜影影院';
    if ($('hero-meta')) $('hero-meta').textContent = '原生 libmpv (gpu-next + d3d11) · 8MB 首段秒开 · 32MB 双片预读中继';
    if ($('hero-backdrop')) $('hero-backdrop').style.backgroundImage = '';
    $('hero-progress-wrap')?.classList.add('hidden');
    if ($('btn-hero-play')) $('btn-hero-play').textContent = '▶ 一键 4K/HD 试映演示流';
    $('btn-hero-detail')?.classList.add('hidden');
    return;
  }

  if ($('hero-badge')) $('hero-badge').textContent = `继续观看 · ${latest.source_name}`;
  if ($('hero-title')) $('hero-title').textContent = latest.vod_name;
  if ($('hero-meta')) $('hero-meta').textContent = `${latest.route_name || '默认线路'} · ${latest.episode_name || '正片'}`;
  const heroPic = proxyPosterUrl(latest.vod_pic || '');
  if ($('hero-backdrop')) $('hero-backdrop').style.backgroundImage = heroPic ? `url("${heroPic}")` : '';
  const pct = latest.duration_secs > 1 ? Math.min(100, (latest.position_secs / latest.duration_secs) * 100) : 0;
  if ($('hero-progress-fill')) $('hero-progress-fill').style.width = `${pct.toFixed(1)}%`;
  if ($('hero-progress-text')) $('hero-progress-text').textContent = `${fmtTime(latest.position_secs)} / ${fmtTime(latest.duration_secs)}`;
  $('hero-progress-wrap')?.classList.remove('hidden');
  if ($('btn-hero-play')) $('btn-hero-play').textContent = `▶ 继续播放 ${latest.episode_name || ''}`;
  $('btn-hero-detail')?.classList.toggle('hidden', latest.is_quark || latest.source_id === 'direct' || latest.source_id === 'demo');
}

function getBlockedKeywordList() {
  const raw = state.settings?.blocked_keywords || '';
  return String(raw)
    .split(/[,，\n\r]+/)
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean);
}

function filterBlockedVodItems(items) {
  if (!Array.isArray(items) || items.length === 0) return items || [];
  const kws = getBlockedKeywordList();
  if (kws.length === 0) return items;
  return items.filter((item) => {
    const hay = `${item.vod_name || ''} ${item.vod_remarks || ''}`.toLowerCase();
    return !kws.some((kw) => hay.includes(kw));
  });
}

function cleanPosterUrl(raw) { return String(raw || '').split('@')[0].trim(); }
function renderPosterGrid(container, items, emptyText = '暂无内容', append = false) {
  if (!append) container.innerHTML = '';
  const visibleItems = filterBlockedVodItems(items);
  if (!visibleItems || visibleItems.length === 0) {
    if (!append) container.innerHTML = `<div class="empty-state">${escapeHtml(emptyText)}</div>`;
    return;
  }
  const fragment = document.createDocumentFragment(); visibleItems.forEach((item, idx) => {
    const card = document.createElement('div');
    card.className = 'poster-card';
card.style.setProperty('--card-idx', String(Math.min(idx, 14)));
    const picUrl = proxyPosterUrl(item.vod_pic || '');
    const isFolder = item.vod_tag === 'folder';
    const badgeText = item.vod_remarks || (isFolder ? '📁 目录' : '');
    card.innerHTML = `
      <img class="poster-thumb${picUrl ? '' : ' broken'}" loading="lazy" decoding="async" referrerpolicy="no-referrer" src="${escapeHtml(picUrl)}" alt="" onerror="this.classList.add('broken')" />
      ${badgeText ? `<span class="poster-badge">${escapeHtml(badgeText)}</span>` : ''}
      <div class="poster-body">
        <div class="poster-name">${escapeHtml(item.vod_name)}</div>
        <div class="poster-sub">${escapeHtml(item.source_name)}${item.latency_ms ? ` · ${item.latency_ms}ms` : ''}</div>
      </div>
    `;
    const vid = String(item.vod_id || '').trim();
    const act = String(item.action || '').trim();
    if (!isFolder && !act && vid && !/^msearch:/i.test(vid) && vid !== 'no_data' && !isConfigLikeSource(item.source_id, item)) {
      let hoverTimer = null;
      card.addEventListener('mouseenter', () => {
        clearTimeout(hoverTimer);
        hoverTimer = setTimeout(() => prefetchVodDetail(item.source_id, vid), 100);
      });
      card.addEventListener('mouseleave', () => {
        clearTimeout(hoverTimer);
        hoverTimer = null;
      });
    }
    card.addEventListener('click', async () => {
      const vname = String(item.vod_name || '').trim();
      if (isFolder) {
        await enterHomeFolder(item);
        return;
      }
      if (act) {
        if (card.dataset.actionBusy === '1') return;
        card.dataset.actionBusy = '1';
        card.style.opacity = '0.72';
        try {
          const res = await invoke('cms_spider_action', { sourceId: item.source_id, action: act });
          const msg = String(res?.toast || res?.result || '').trim();
          if (res?.dialog?.dialog_id) {
            openSpiderActionDialog(item.source_id, vname || act, res.dialog, msg);
          } else if (msg) {
            showToast(`${vname || '操作'}：${msg}`, 3600);
          } else {
            showToast(`已触发「${vname || act}」`, 2600);
          }
        } catch (err) {
          showToast(`执行「${vname || act}」失败: ${err}`, 4000);
        } finally {
          delete card.dataset.actionBusy;
          card.style.opacity = '';
        }
        return;
      }
      if (/^msearch:/i.test(vid) || vid === 'no_data') {
        if (vname) {
          const input = $('home-search-input');
          if (input) input.value = vname;
          showToast(`豆瓣推荐项，正在全网聚合搜索《${vname}》...`, 2200);
          runGlobalSearch(vname);
        }
        return;
      }
      openVodDetail(item.source_id, item.vod_id, item);
    });
    fragment.appendChild(card);
  }); container.appendChild(fragment);
}

function triggerAutoLoadMore() {
  if (state.currentView !== 'home' || !state.homeCategoryId || !state.homeHasMore || state.homeLoadingMore || !state.homeResolvedSourceId) {
    return;
  }
  loadHomeCategoryPage(state.homeResolvedSourceId, state.homeCategoryId, state.homePage + 1, true);
}

function checkHomeScrollLoadMore() {
  if (state.currentView !== 'home' || !state.homeCategoryId || !state.homeHasMore || state.homeLoadingMore) return;
  const wrap = $('home-load-more-wrap');
  if (!wrap || wrap.classList.contains('hidden')) return;
  const rect = wrap.getBoundingClientRect();
  if (rect.top <= (window.innerHeight || document.documentElement.clientHeight) + 450) {
    triggerAutoLoadMore();
  }
}

let homeInfiniteObserver = null;
function setupHomeInfiniteScroll() {
  if (homeInfiniteObserver) return;
  const wrap = $('home-load-more-wrap');
  if (wrap && typeof IntersectionObserver !== 'undefined') {
    homeInfiniteObserver = new IntersectionObserver(
      (entries) => {
        if (entries.some((en) => en.isIntersecting)) {
          triggerAutoLoadMore();
        }
      },
      { root: null, rootMargin: '450px 0px', threshold: 0 },
    );
    homeInfiniteObserver.observe(wrap);
  }
  let scrollTimer = null;
  const onScroll = () => {
    if (scrollTimer) return;
    scrollTimer = setTimeout(() => {
      scrollTimer = null;
      checkHomeScrollLoadMore();
    }, 80);
  };
  window.addEventListener('scroll', onScroll, { passive: true });
  document.querySelector('.main-content')?.addEventListener('scroll', onScroll, { passive: true });
}

function syncHomeLoadMore() {
  const wrap = $('home-load-more-wrap');
  const btn = $('btn-home-load-more');
  if (!wrap || !btn) return;
  const show = Boolean(state.homeCategoryId && state.homeHasMore);
  wrap.classList.toggle('hidden', !show);
  if (show) {
    btn.disabled = !!state.homeLoadingMore;
    btn.textContent = state.homeLoadingMore
      ? `正在自动加载第 ${state.homePage + 1} 页...`
      : `加载更多（第 ${state.homePage + 1} 页）`;
    requestAnimationFrame(() => checkHomeScrollLoadMore());
  }
}

function getCategoryFilterDefs(catId) {
  if (!catId || !state.homeFiltersMap || typeof state.homeFiltersMap !== 'object') return [];
  const defs = state.homeFiltersMap[String(catId)];
  return Array.isArray(defs) ? defs.filter((d) => d && d.key && Array.isArray(d.value) && d.value.length > 0) : [];
}

function renderHomeFilterPanel(sourceId) {
  const panel = $('home-filter-panel');
  const toggleBtn = $('btn-toggle-home-filters');
  if (!panel || !toggleBtn) return;

  const defs = getCategoryFilterDefs(state.homeCategoryId);
  if (defs.length === 0) {
    toggleBtn.classList.add('hidden');
    panel.classList.add('hidden');
    panel.innerHTML = '';
    return;
  }

  const activeCount = Object.values(state.homeFilterValues || {}).filter((v) => v !== '' && v != null).length;
  toggleBtn.classList.remove('hidden');
  toggleBtn.textContent = activeCount > 0
    ? `筛选 (${activeCount}) ${state.homeFiltersExpanded ? '▴' : '▾'}`
    : `筛选 ${state.homeFiltersExpanded ? '▴' : '▾'}`;
  toggleBtn.classList.toggle('active', activeCount > 0 || state.homeFiltersExpanded);

  if (!state.homeFiltersExpanded) {
    panel.classList.add('hidden');
    return;
  }

  panel.classList.remove('hidden');
  panel.innerHTML = '';

  defs.forEach((def) => {
    const row = document.createElement('div');
    row.className = 'home-filter-row';
    const currentVal = state.homeFilterValues[def.key] ?? '';
    row.innerHTML = `<span class="home-filter-label">${escapeHtml(def.name || def.key)}</span><div class="home-filter-options"></div>`;
    const optsEl = row.querySelector('.home-filter-options');
    def.value.forEach((opt) => {
      const val = opt?.v != null ? String(opt.v) : '';
      const label = opt?.n != null ? String(opt.n) : (val || '全部');
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `home-filter-pill ${currentVal === val ? 'active' : ''}`;
      btn.textContent = label;
      btn.addEventListener('click', async () => {
        if (val === '') delete state.homeFilterValues[def.key];
        else state.homeFilterValues[def.key] = val;
        renderHomeFilterPanel(sourceId);
        await loadHomeCategoryPage(sourceId, state.homeCategoryId, 1, false);
      });
      optsEl.appendChild(btn);
    });
    panel.appendChild(row);
  });

  if (activeCount > 0) {
    const footer = document.createElement('div');
    footer.className = 'home-filter-footer';
    const resetBtn = document.createElement('button');
    resetBtn.type = 'button';
    resetBtn.className = 'btn-ghost btn-sm';
    resetBtn.textContent = '重置筛选';
    resetBtn.addEventListener('click', async () => {
      state.homeFilterValues = {};
      renderHomeFilterPanel(sourceId);
      await loadHomeCategoryPage(sourceId, state.homeCategoryId, 1, false);
    });
    footer.appendChild(resetBtn);
    panel.appendChild(footer);
  }
}

async function loadHomeCategoryPage(sourceId, catId, page = 1, append = false, forceRefresh = false) {
  const grid = $('home-poster-grid');
  if (!sourceId || !catId) return;
  const extend = {};
  for (const [k, v] of Object.entries(state.homeFilterValues || {})) {
    if (v !== '' && v != null) extend[k] = String(v);
  }
  const hasExtend = Object.keys(extend).length > 0;
  const cacheKey = `${sourceId}|${catId}|${JSON.stringify(extend)}`;
  const myCatSeq = append ? state.homeCatSeq : ++state.homeCatSeq;

  if (!append) {
    state.homePage = 1;
    state.homeCurrentItems = [];
    state.homeHasMore = false;
    state.homeLoadingMore = false;
    if (!forceRefresh) {
      const cached = state.homeCategoryCache.get(cacheKey);
      if (cached && (Date.now() - cached.ts) < 8 * 60 * 1000) {
        state.homeCurrentItems = cached.list;
        state.homeHasMore = cached.list.length > 0;
        syncHomeLoadMore();
        renderPosterGrid(grid, cached.list, '该分类或筛选条件下暂无片单', false);
        return;
      }
    }
    grid.innerHTML = '<div class="empty-state">正在加载分类片单...</div>';
  } else {
    if (state.homeLoadingMore) return;
    state.homeLoadingMore = true;
  }
  syncHomeLoadMore();

  try {
    const items = await invoke('cms_category', {
      sourceId,
      typeId: catId,
      page,
      extend: hasExtend ? extend : null,
    });
    if (myCatSeq !== state.homeCatSeq || state.homeCategoryId !== catId || state.homeResolvedSourceId !== sourceId) {
      return;
    }
    const list = Array.isArray(items) ? items : [];
    state.homePage = page;
    if (append) {
      const seen = new Set(state.homeCurrentItems.map((x) => `${x.source_id}:${x.vod_id}`));
      const fresh = list.filter((x) => !seen.has(`${x.source_id}:${x.vod_id}`));
      state.homeCurrentItems = [...state.homeCurrentItems, ...fresh];
      state.homeHasMore = fresh.length > 0;
      renderPosterGrid(grid, fresh, '该分类或筛选条件下暂无片单', true);
    } else {
      state.homeCurrentItems = list;
      state.homeHasMore = list.length > 0;
      if (list.length > 0) {
        if (state.homeCategoryCache.size >= 60) {
          const oldest = state.homeCategoryCache.keys().next().value;
          if (oldest !== undefined) state.homeCategoryCache.delete(oldest);
        }
        state.homeCategoryCache.set(cacheKey, { list, ts: Date.now() });
      }
      renderPosterGrid(grid, state.homeCurrentItems, '该分类或筛选条件下暂无片单', false);
    }
  } catch (err) {
    if (myCatSeq !== state.homeCatSeq || state.homeCategoryId !== catId || state.homeResolvedSourceId !== sourceId) {
      return;
    }
    if (!append) {
      renderPosterGrid(grid, [], `加载分类失败: ${err}`);
      state.homeHasMore = false;
    } else {
      showToast(`加载更多失败: ${err}`);
    }
  } finally {
    if (myCatSeq === state.homeCatSeq) {
      state.homeLoadingMore = false;
      syncHomeLoadMore();
    }
  }
}

function renderHomeCategories(sourceId) {
  const bar = $('home-category-bar');
  if (!bar) return;
  const cats = Array.isArray(state.homeCategories) ? state.homeCategories : [];
  if (!cats.length) {
    bar.innerHTML = '';
    bar.classList.add('hidden');
    renderHomeFilterPanel(sourceId);
    syncHomeLoadMore();
    return;
  }
  bar.classList.remove('hidden');
  const allTabs = [{ type_id: '', type_name: '推荐' }, ...cats];
  bar.innerHTML = allTabs
    .map(
      (c) =>
        `<button type="button" class="home-cat-pill${state.homeCategoryId === String(c.type_id) ? ' active' : ''}" data-cat-id="${escapeHtml(String(c.type_id))}">${escapeHtml(c.type_name)}</button>`,
    )
    .join('');

  bar.querySelectorAll('[data-cat-id]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const catId = btn.getAttribute('data-cat-id') || '';
      const sameCat = catId === state.homeCategoryId;
      const inFolder = Array.isArray(state.folderStack) && state.folderStack.length > 0;
      const needRetryCurrent = sameCat && !inFolder && (!Array.isArray(state.homeCurrentItems) || state.homeCurrentItems.length === 0);
      if (sameCat && !inFolder && !needRetryCurrent) return;
      state.folderStack = [];
      syncHomeFolderBreadcrumb();
      updateGlobalBackBar();
      state.homeCategoryId = catId;
      state.homeFilterValues = {};
      state.homeFiltersExpanded = false;
      bar.querySelectorAll('[data-cat-id]').forEach((b) => {
        b.classList.toggle('active', b.getAttribute('data-cat-id') === catId);
      });
      renderHomeFilterPanel(sourceId);
      const grid = $('home-poster-grid');
      if (!catId) {
        state.homeHasMore = false;
        syncHomeLoadMore();
        renderPosterGrid(grid, state.homeRecommendList, '该源首页暂无片单');
        return;
      }
      await loadHomeCategoryPage(sourceId, catId, 1, false), needRetryCurrent;
    });
  });
  renderHomeFilterPanel(sourceId);
  syncHomeLoadMore();
}

async function loadHomeGrid(forceRefresh = false) {
  const grid = $('home-poster-grid');
  const mySeq = ++state.homeLoadSeq;
  state.homeCatSeq++;
  const enabledSources = state.sources.filter((s) => s.enabled);
  if (enabledSources.length === 0) {
    state.homeCategories = [];
    state.homeFiltersMap = {};
    state.homeFilterValues = {};
    state.homeFiltersExpanded = false;
    state.homeRecommendList = [];
    state.homeHasMore = false;
    state.homeLoadingMore = false;
    renderHomeCategories(null);
    renderPosterGrid(grid, [], '暂无影视订阅源。可点击上方「导入订阅源」，或直接在顶部搜索框粘贴 MP4 / M3U8 直链回车立即观影！');
    return;
  }

  const sid = $('home-source-select').value || null;
  const cacheKey = sid || '__default__';
  const currentSrc = enabledSources.find((s) => s.id === sid);
  const srcLabel = currentSrc?.name || '当前线路';

  if (forceRefresh) {
    const prefix = `${sid || '__default__'}|`;
    for (const k of Array.from(state.homeCategoryCache.keys())) {
      if (k.startsWith(prefix)) state.homeCategoryCache.delete(k);
    }
  }

  // 立即切换到当前线路视图，避免残留上一个线路的旧片单
  state.folderStack = [];
  syncHomeFolderBreadcrumb();
  updateGlobalBackBar();
  state.homeCategories = [];
  state.homeFiltersMap = {};
  state.homeFilterValues = {};
  state.homeFiltersExpanded = false;
  state.homeCategoryId = '';
  state.homePage = 1;
  state.homeHasMore = false;
  state.homeLoadingMore = false;

  const applyHomeFeed = async (feed) => {
    const cats = Array.isArray(feed?.classes) ? feed.classes : [];
    const list = Array.isArray(feed?.list) ? feed.list : [];
    const filtersMap = feed?.filters && typeof feed.filters === 'object' ? feed.filters : {};
    state.homeCategories = cats;
    state.homeFiltersMap = filtersMap;
    state.homeRecommendList = list;
    const resolvedSid = sid || (list[0]?.source_id) || '';
    state.homeResolvedSourceId = resolvedSid;
    if (list.length === 0 && cats.length > 0 && resolvedSid) {
      state.homeCategoryId = String(cats[0].type_id || '');
      renderHomeCategories(resolvedSid);
      await loadHomeCategoryPage(resolvedSid, state.homeCategoryId, 1, false, forceRefresh);
      return;
    }
    renderHomeCategories(resolvedSid);
    renderPosterGrid(grid, list, '该源首页暂无片单');
  };

  const cached = !forceRefresh ? state.homeFeedCache.get(cacheKey) : null;
  if (cached && (Date.now() - cached.ts) < 8 * 60 * 1000) {
    await applyHomeFeed(cached.feed);
    return;
  }

  renderHomeCategories(null);
  grid.innerHTML = `<div class="empty-state">正在加载「${escapeHtml(srcLabel)}」片单...</div>`;

  try {
    const feed = await invoke('cms_home_feed', { sourceId: sid, page: 1 });
    if (mySeq !== state.homeLoadSeq) return;
    const cats = Array.isArray(feed?.classes) ? feed.classes : [];
    const list = Array.isArray(feed?.list) ? feed.list : [];
    if (cats.length > 0 || list.length > 0) {
      state.homeFeedCache.set(cacheKey, { feed, ts: Date.now() });
    }
    state.homeFilterValues = {};
    state.homeFiltersExpanded = false;
    state.homeCategoryId = '';
    state.homePage = 1;
    state.homeHasMore = false;
    await applyHomeFeed(feed);
  } catch (err) {
    if (mySeq !== state.homeLoadSeq) return;
    state.homeCategories = [];
    state.homeFiltersMap = {};
    state.homeFilterValues = {};
    state.homeFiltersExpanded = false;
    state.homeRecommendList = [];
    state.homeHasMore = false;
    renderHomeCategories(null);
    renderPosterGrid(grid, [], `加载片单失败: ${err}`);
  }
}
function renderSearchPosterGrid(container, items, allItems, emptyText = '未找到相关内容') {
  const filtered = filterBlockedVodItems(items);
  if (!container) return;
  if (filtered.length === 0) {
    container.innerHTML = `<div class="empty-state">${escapeHtml(emptyText || '未找到相关内容')}</div>`;
    return;
  }

  const titleSourcesMap = new Map();
  for (const it of (allItems || filtered)) {
    const key = String(it.vod_name || '').trim().toLowerCase();
    if (!key) continue;
    if (!titleSourcesMap.has(key)) titleSourcesMap.set(key, new Set());
    if (it.source_id) titleSourcesMap.get(key).add(it.source_id);
  }

  const frag = document.createDocumentFragment();
  for (const item of filtered) {
    const card = document.createElement('div');
    card.className = 'search-card';
    const pic = proxyPosterUrl(item.vod_pic);
    const title = item.vod_name || '未命名';
    const firstChar = title.trim().charAt(0) || '影';
    const sourceName = item.source_name || item.source_id || '';
    const remarks = item.vod_remarks || '';
    const isFolder = item.vod_tag === 'folder';

    const titleKey = String(title).trim().toLowerCase();
    const srcSet = titleKey ? titleSourcesMap.get(titleKey) : null;
    let otherCount = 0;
    if (srcSet) {
      otherCount = srcSet.has(item.source_id) ? Math.max(0, srcSet.size - 1) : srcSet.size;
    }

    card.innerHTML = `
      <div class="search-card-poster">
        ${pic ? `<img src="${escapeHtml(pic)}" alt="${escapeHtml(title)}" loading="lazy" onerror="this.style.display='none'; if(this.nextElementSibling) this.nextElementSibling.style.display='flex';" />` : ''}
        <div class="search-card-monogram" style="${pic ? 'display:none;' : ''}">${escapeHtml(firstChar)}</div>
        ${sourceName ? `<span class="search-card-source">${escapeHtml(sourceName)}</span>` : ''}
        ${remarks ? `<span class="search-card-remarks">${escapeHtml(remarks)}</span>` : ''}
      </div>
      <div class="search-card-info">
        <div class="search-card-title" title="${escapeHtml(title)}">${escapeHtml(title)}</div>
        ${otherCount > 0 ? `<div class="search-card-more">● 另有 ${otherCount} 个源</div>` : ''}
      </div>
    `;

    card.addEventListener('click', async () => {
      if (isFolder) {
        await enterHomeFolder(item);
        return;
      }
      openVodDetail(item.source_id, item.vod_id, item);
    });
    frag.appendChild(card);
  }

  container.innerHTML = '';
  container.appendChild(frag);
}
async function runGlobalSearch(rawInput) {
  const q = rawInput.trim();
  if (!q) return;

  // 粘贴直链回车立即播放
  if (/^https?:\/\/.+/i.test(q)) {
    await playDirectUrl(q);
    return;
  }

  const pageInput = $('search-page-input');
  if (pageInput) pageInput.value = q;
  const pageClearBtn = $('btn-search-page-clear');
  if (pageClearBtn) pageClearBtn.classList.toggle('hidden', !q);

  switchView('search');
  const mySeq = (state.searchSeq = (state.searchSeq || 0) + 1);
  const activeSourceId = $('home-source-select')?.value || state.homeResolvedSourceId || '';
  const activeSrcObj = state.sources.find((s) => s.id === activeSourceId);
  const activeGroup = (activeSrcObj?.group_name || (state.pickerGroup && state.pickerGroup !== '全部' ? state.pickerGroup : '')).trim();
  const scopeLabel = activeGroup ? `「${activeGroup}」全部线路` : '全部线路';
  const excludeRe = /douban|mydrive|panconfig|fishconfig|csp_config|push|配置|设置|听书|直播/i;
  const allSearchable = (state.sources || []).filter((s) => {
    if (!s || s.enabled === false || s.searchable === false) return false;
    if (_isMusicSourceItem(s)) return false;
    const api = String(s.api || '');
    const name = String(s.name || '');
    return !excludeRe.test(api) && !excludeRe.test(name);
  });
  let candidates = activeGroup
    ? allSearchable.filter((s) => (s.group_name || '').trim() === activeGroup)
    : allSearchable;
  if (candidates.length === 0) candidates = allSearchable;
  const targetSources = candidates.slice(0, 60);

  const siteCountEl = $('search-site-count');
  if (siteCountEl) siteCountEl.textContent = `同时搜索 ${targetSources.length} 个站点`;
  const filterCardEl = $('search-filter-card');
  if (filterCardEl) { filterCardEl.classList.remove('hidden'); filterCardEl.style.display = ''; }

  const pillsEl = $('search-health-pills');
  const gridEl = $('search-results-grid');
  const statusTextEl = $('search-status-text');
  const statusMetaEl = $('search-status-meta');

  if (targetSources.length === 0) {
    if (pillsEl) pillsEl.innerHTML = '';
    if (statusTextEl) statusTextEl.textContent = `「${q}」找到 0 条结果`;
    if (statusMetaEl) statusMetaEl.textContent = '0 个源命中  0 个源无结果';
    renderSearchPosterGrid(gridEl, [], [], `在${scopeLabel}中未找到可用的搜索线路。`);
    return;
  }

  let cursor = 0;
  const seenKeys = new Set();
  const mergedItems = [];
  const sourceHits = new Map();
  let emptySources = 0;
  let selectedSourceId = null;
  let isSearchDone = false;

  const refreshSearchUI = (done = false) => {
    isSearchDone = done;
    const totalCount = mergedItems.length;
    if (statusTextEl) {
      if (!done) {
        statusTextEl.textContent = `「${q}」找到 ${totalCount} 条结果 · 搜索中`;
      } else if (emptySources > 0) {
        statusTextEl.textContent = `「${q}」找到 ${totalCount} 条结果 · 部分源无结果`;
      } else {
        statusTextEl.textContent = `「${q}」找到 ${totalCount} 条结果`;
      }
    }
    if (statusMetaEl) {
      statusMetaEl.textContent = `${sourceHits.size} 个源命中  ${emptySources} 个源无结果`;
    }

    if (pillsEl) {
      pillsEl.innerHTML = '';
      const allBtn = document.createElement('button');
      allBtn.type = 'button';
      allBtn.className = 'health-pill' + (selectedSourceId === null ? ' active' : '');
      allBtn.textContent = `✓ 全部 ${totalCount}`;
      allBtn.addEventListener('click', () => {
        selectedSourceId = null;
        refreshSearchUI(isSearchDone);
      });
      pillsEl.appendChild(allBtn);

      for (const hit of sourceHits.values()) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'health-pill ok' + (selectedSourceId === hit.id ? ' active' : '');
        btn.textContent = `${hit.name} ${hit.count}`;
        btn.addEventListener('click', () => {
          selectedSourceId = selectedSourceId === hit.id ? null : hit.id;
          refreshSearchUI(isSearchDone);
        });
        pillsEl.appendChild(btn);
      }
    }

    const visibleItems = selectedSourceId
      ? mergedItems.filter((it) => (it.source_id || '') === selectedSourceId)
      : mergedItems;

    if (!done && mergedItems.length === 0) {
      if (gridEl) {
        gridEl.innerHTML = `<div class="empty-state">正在${scopeLabel}中 24 路并发搜索「${escapeHtml(q)}」...</div>`;
      }
    } else {
      renderSearchPosterGrid(
        gridEl,
        visibleItems,
        mergedItems,
        `在${scopeLabel}中未找到「${q}」的相关结果。`
      );
    }
  };

  refreshSearchUI(false);

  const workerCount = Math.min(24, targetSources.length); let uiTimer = null;
  const workers = Array.from({ length: workerCount }, async () => {
    while (cursor < targetSources.length) {
      if (mySeq !== state.searchSeq) return;
      const src = targetSources[cursor++];
      try {
   const res = await Promise.race([invoke('cms_search', {
          keyword: q,
          sourceId: src.id,
          groupName: null,
        }), new Promise((_, reject) => setTimeout(() => reject(new Error('timeout')), 5500))]);
        if (mySeq !== state.searchSeq) return;

        const rawItems = Array.isArray(res?.items) ? res.items : [];
        let addedCount = 0;
        for (const item of rawItems) {
          const sid = item.source_id || src.id;
          const k = `${sid}::${item.vod_id}`;
          if (seenKeys.has(k)) continue;
          seenKeys.add(k);
          mergedItems.push(item);
          addedCount += 1;
        }

        if (rawItems.length > 0) {
          const srcInfo = Array.isArray(res?.sources) && res.sources[0] ? res.sources[0] : null;
          const hitId = srcInfo?.source_id || src.id;
          const hitName = srcInfo?.source_name || src.name || src.id;
          const prev = sourceHits.get(hitId);
          if (prev) {
            prev.count += addedCount;
          } else {
            sourceHits.set(hitId, { id: hitId, name: hitName, count: addedCount });
          }
        } else {
          emptySources += 1;
        }
      } catch (_err) {
        if (mySeq !== state.searchSeq) return;
        emptySources += 1;
      } finally {
        if (mySeq === state.searchSeq && !uiTimer) {
          uiTimer = setTimeout(() => { uiTimer = null; if (mySeq === state.searchSeq) refreshSearchUI(false); }, 120);
        }
      }
    }
  });

  await Promise.all(workers); if (uiTimer) { clearTimeout(uiTimer); uiTimer = null; }
  if (mySeq !== state.searchSeq) return;
  refreshSearchUI(true);
}

(function bindSearchPageControls() {
  const setup = () => {
    const backBtn = $('btn-search-back');
    const inputEl = $('search-page-input');
    const clearBtn = $('btn-search-page-clear');

    if (backBtn && !backBtn.dataset.bound) {
      backBtn.dataset.bound = '1';
      backBtn.addEventListener('click', () => {
        switchView('home');
      });
    }

    if (inputEl && !inputEl.dataset.bound) {
      inputEl.dataset.bound = '1';
      inputEl.addEventListener('input', () => {
        if (clearBtn) {
          clearBtn.classList.toggle('hidden', !inputEl.value.trim());
        }
      });
      inputEl.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
          e.preventDefault();
          runGlobalSearch(inputEl.value);
        }
      });
    }

    if (clearBtn && !clearBtn.dataset.bound) {
      clearBtn.dataset.bound = '1';
      clearBtn.addEventListener('click', () => {
        if (inputEl) {
          inputEl.value = '';
          inputEl.focus();
        }
        clearBtn.classList.add('hidden');
      });
    }
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', setup);
  } else {
    setup();
  }
})();





async function playDirectUrl(url) {
  const fileName = url.split('?')[0].split('/').pop() || '直链视频';
  await startPlayback({
    key: `direct:${url}`,
    vod_id: url,
    source_id: 'direct',
    source_name: '直链播放',
    vod_name: decodeURIComponent(fileName),
    vod_pic: '',
    route_name: 'URL 直连',
    episode_index: 0,
    episode_name: '正片',
    url,
    start_pos_secs: 0,
    use_relay: !url.includes('.m3u8'),
  }, [{ name: '正片', url }]);
}

function parsePersonTokens(raw) {
  return String(raw || '')
    .split(/[,，/、|]/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0 && s !== '未知' && s !== '暂无')
    .slice(0, 10);
}

async function openVodDetail(sourceId, vodId, fallbackItem = null, opts = {}) {
  const fromBack = Boolean(opts && opts.fromBack);
  const myDetailSeq = ++state.detailLoadSeq;
  const configLike = isConfigLikeSource(sourceId, fallbackItem);
  const srcObj = state.sources.find((s) => s.id === sourceId);
  const srcName = fallbackItem?.source_name || srcObj?.name || '影视源';

  if (!configLike && fallbackItem) {
    const previewPic = proxyPosterUrl(fallbackItem.vod_pic || '');
    $('detail-backdrop').style.backgroundImage = previewPic ? `url("${previewPic}")` : '';
    $('detail-poster').setAttribute('referrerpolicy', 'no-referrer');
    $('detail-poster').referrerPolicy = 'no-referrer';
    $('detail-poster').src = previewPic;
    $('detail-source-tag').textContent = `${srcName} · ${fallbackItem.vod_remarks || '加载中...'}`;
    $('detail-title').textContent = fallbackItem.vod_name || '正在加载...';
    const metaEl = $('detail-meta');
    if (fallbackItem.vod_remarks) {
      metaEl.innerHTML = `<div class="detail-meta-pills"><span class="detail-meta-pill">${escapeHtml(fallbackItem.vod_remarks)}</span></div>`;
    } else {
      metaEl.textContent = '';
    }
    const creditsEl = $('detail-credits');
    if (creditsEl) {
      creditsEl.classList.add('hidden');
      creditsEl.innerHTML = '';
    }
    state.detail = null;
    if ($('btn-detail-play')) $('btn-detail-play').textContent = '▶ 立即播放';
    $('detail-desc').textContent = '正在加载详情与播放线路...';
    $('detail-route-tabs').innerHTML = '';
    $('detail-episode-grid').innerHTML = '<div class="empty-state">正在加载播放线路...</div>';
    $('detail-ep-tools')?.classList.add('hidden');
    const castBox = $('detail-douban-cast');
    if (castBox) {
      castBox.classList.add('hidden');
      castBox.innerHTML = '';
    }
    const favKey = `${sourceId}:${vodId}`;
    const isFav = state.favorites.some((f) => f.key === favKey);
    $('btn-detail-fav').textContent = isFav ? '★ 已收藏' : '☆ 收藏';
    switchView('detail', { fromBack });
  }

  try {
    const detail = await fetchVodDetailCached(sourceId, vodId);
    if (myDetailSeq !== state.detailLoadSeq) return;
    if (detail?.dialog?.dialog_id) {
      if (state.currentView === 'detail') {
        navigateBackStep();
      }
      openSpiderActionDialog(
        sourceId,
        fallbackItem?.vod_name || detail.vod_name || '源配置',
        detail.dialog,
        detail.toast || '',
      );
      return;
    }
    if (configLike && (!detail?.routes || detail.routes.length === 0)) {
      if (detail?.toast) {
        showToast(detail.toast, 3600);
      } else {
        showToast(`已触发「${fallbackItem?.vod_name || detail?.vod_name || '配置项'}」`, 2600);
      }
      return;
    }
    if (fallbackItem) {
      if (!detail.vod_name) detail.vod_name = fallbackItem.vod_name || '';
      if (!detail.vod_pic) detail.vod_pic = fallbackItem.vod_pic || '';
      if (!detail.vod_remarks) detail.vod_remarks = fallbackItem.vod_remarks || '';
    }
    const searchTitle = (detail.vod_name || fallbackItem?.vod_name || '').trim();
    if (!configLike && searchTitle && isNonPlayableCatalogDetail(sourceId, detail)) {
      if (state.currentView === 'detail') {
        navigateBackStep();
      }
      const input = $('home-search-input');
      if (input) input.value = searchTitle;
      showToast(`推荐目录项，正在全网聚合搜索《${searchTitle}》...`, 2400);
      runGlobalSearch(searchTitle);
      return;
    }
    state.detail = detail;
    state.detailRouteIdx = 0;
    state.detailEpReverse = false;
    state.detailEpSearch = '';
    if ($('detail-ep-search')) $('detail-ep-search').value = '';

    const detailPic = proxyPosterUrl(detail.vod_pic || '');
    $('detail-backdrop').style.backgroundImage = detailPic ? `url("${detailPic}")` : '';
    $('detail-poster').setAttribute('referrerpolicy', 'no-referrer');
    $('detail-poster').referrerPolicy = 'no-referrer';
    $('detail-poster').src = detailPic;
    $('detail-source-tag').textContent = `${detail.source_name} · ${detail.vod_remarks || '高清'}`;
    $('detail-title').textContent = detail.vod_name;

    const metaEl = $('detail-meta');
    const metaBadges = [detail.vod_year, detail.vod_area, detail.vod_remarks].filter(Boolean);
    if (metaBadges.length > 0) {
      metaEl.innerHTML = `<div class="detail-meta-pills">${metaBadges
        .map((m) => `<span class="detail-meta-pill">${escapeHtml(m)}</span>`)
        .join('')}</div>`;
    } else {
      metaEl.textContent = '';
    }

    const creditsEl = $('detail-credits');
    if (creditsEl) {
      const directors = parsePersonTokens(detail.vod_director);
      const actors = parsePersonTokens(detail.vod_actor);
      if (directors.length > 0 || actors.length > 0) {
        creditsEl.classList.remove('hidden');
        creditsEl.innerHTML = '';
        const appendRow = (label, list) => {
          if (!list.length) return;
          const row = document.createElement('div');
          row.className = 'detail-credit-row';
          row.innerHTML = `<span class="detail-credit-label">${label}</span>`;
          list.forEach((person) => {
            const chip = document.createElement('button');
            chip.type = 'button';
            chip.className = 'detail-credit-chip';
            chip.textContent = person;
            chip.title = `搜索「${person}」相关作品`;
            chip.addEventListener('click', () => {
              const input = $('home-search-input');
              if (input) input.value = person;
              runGlobalSearch(person);
            });
            row.appendChild(chip);
          });
          creditsEl.appendChild(row);
        };
        appendRow('导演：', directors);
        appendRow('主演：', actors);
      } else {
        creditsEl.classList.add('hidden');
        creditsEl.innerHTML = '';
      }
    }

    $('detail-desc').textContent = (detail.vod_content || '暂无简介').replace(/<[^>]+>/g, '').trim();

    const favKey = `${detail.source_id}:${detail.vod_id}`;
    const isFav = state.favorites.some((f) => f.key === favKey);
    $('btn-detail-fav').textContent = isFav ? '★ 已收藏' : '☆ 收藏';

    const castBox = $('detail-douban-cast');
    if (castBox) {
      castBox.classList.add('hidden');
      castBox.innerHTML = '';
    }
    const doubanNonce = (state._doubanNonce = (state._doubanNonce || 0) + 1);
    const curVodTitle = detail.vod_name || '';

    renderDetailRoutes();
    if (state.currentView !== 'detail') {
      switchView('detail', { fromBack });
    }

    if (curVodTitle) {
      invoke('fetch_douban_meta', { title: curVodTitle }).then((meta) => {
        if (state._doubanNonce !== doubanNonce || !meta || typeof meta !== 'object') return;
        const rating = Number(meta.rating || 0);
        if (rating > 0) {
          let pills = metaEl.querySelector('.detail-meta-pills');
          if (!pills) {
            pills = document.createElement('div');
            pills.className = 'detail-meta-pills';
            metaEl.innerHTML = '';
            metaEl.appendChild(pills);
          }
          if (!pills.querySelector('.detail-douban-badge')) {
            const badge = document.createElement('span');
            badge.className = 'detail-douban-badge';
            badge.textContent = `★ 豆瓣 ${rating.toFixed(1)}`;
            pills.prepend(badge);
          }
        }
        const descEl = $('detail-desc');
        if (descEl && (!descEl.textContent || descEl.textContent === '暂无简介') && meta.summary) {
          descEl.textContent = String(meta.summary).trim();
        }
        const castList = Array.isArray(meta.cast) ? meta.cast : [];
        const box = $('detail-douban-cast');
        if (box && castList.length > 0) {
          box.classList.remove('hidden');
          box.innerHTML = '<div class="detail-cast-header">豆瓣演职员（点击头像或姓名全源搜索）</div>';
          const strip = document.createElement('div');
          strip.className = 'detail-cast-strip';
          castList.forEach((person) => {
            const name = (person?.name || '').trim();
            if (!name) return;
            const role = (person?.role || '').trim();
            const rawAvatar = (person?.avatar_url || '').trim();
            const avatarSrc = rawAvatar ? proxyPosterUrl(rawAvatar) : '';
            const card = document.createElement('button');
            card.type = 'button';
            card.className = 'detail-cast-card';
            card.title = `搜索「${name}」相关作品`;
            if (avatarSrc) {
              const img = document.createElement('img');
              img.className = 'detail-cast-avatar';
              img.setAttribute('referrerpolicy', 'no-referrer');
              img.referrerPolicy = 'no-referrer';
              img.loading = 'lazy';
              img.src = avatarSrc;
              img.alt = name;
              img.onerror = () => {
                const fb = document.createElement('div');
                fb.className = 'detail-cast-fallback';
                fb.textContent = name.slice(0, 1);
                img.replaceWith(fb);
              };
              card.appendChild(img);
            } else {
              const fb = document.createElement('div');
              fb.className = 'detail-cast-fallback';
              fb.textContent = name.slice(0, 1);
              card.appendChild(fb);
            }
            const nameEl = document.createElement('div');
            nameEl.className = 'detail-cast-name';
            nameEl.textContent = name;
            card.appendChild(nameEl);
            if (role) {
              const roleEl = document.createElement('div');
              roleEl.className = 'detail-cast-role';
              roleEl.textContent = role;
              card.appendChild(roleEl);
            }
            card.addEventListener('click', () => {
              const input = $('home-search-input');
              if (input) input.value = name;
              runGlobalSearch(name);
            });
            strip.appendChild(card);
          });
          box.appendChild(strip);
        }
      }).catch(() => {});
    }
  } catch (err) {
    if (myDetailSeq !== state.detailLoadSeq) return;
    if (!configLike && $('detail-episode-grid')) {
      $('detail-desc').textContent = `加载失败: ${err}`;
      $('detail-episode-grid').innerHTML = `<div class="empty-state">加载详情失败: ${escapeHtml(String(err))}</div>`;
    }
    showToast(`加载详情失败: ${err}`);
  }
}

function renderDetailRoutes() {
  const detail = state.detail;
  const tabsEl = $('detail-route-tabs');
  const epEl = $('detail-episode-grid');
  const toolsEl = $('detail-ep-tools');
  const countEl = $('detail-ep-count');
  const revBtn = $('btn-detail-ep-reverse');
  tabsEl.innerHTML = '';
  epEl.innerHTML = '';
if (!epEl.dataset.delegated) { epEl.dataset.delegated = '1'; epEl.addEventListener('click', (e) => { const btn = e.target.closest('button.ep-btn'); if (!btn || !epEl.contains(btn) || btn.dataset.routeIdx === undefined || btn.dataset.epIdx === undefined) return; const routeIdx = Number(btn.dataset.routeIdx); const epIdx = Number(btn.dataset.epIdx); if (Number.isInteger(routeIdx) && Number.isInteger(epIdx)) playDetailEpisode(routeIdx, epIdx, 0); }); }

  if (!epEl.dataset.marqueeBound) { epEl.dataset.marqueeBound = '1'; epEl.addEventListener('mouseover', (e) => { const btn = e.target.closest('.ep-btn'); if (!btn || !epEl.contains(btn) || (e.relatedTarget && btn.contains(e.relatedTarget))) return; const label = btn.querySelector('.episode-label'); if (!label) return; const style = getComputedStyle(btn); const visibleWidth = btn.clientWidth - (parseFloat(style.paddingLeft) || 0) - (parseFloat(style.paddingRight) || 0); const overflow = label.scrollWidth - visibleWidth; if (overflow > 2) { const dist = Math.ceil(overflow); const dur = Math.min(10, Math.max(2.4, dist / 42)); btn.style.setProperty('--marquee-dist', `-${dist}px`); btn.style.setProperty('--marquee-dur', `${dur.toFixed(2)}s`); btn.classList.add('is-marquee'); } else { btn.classList.remove('is-marquee'); } }); epEl.addEventListener('mouseout', (e) => { const btn = e.target.closest('.ep-btn'); if (!btn || !epEl.contains(btn) || (e.relatedTarget && btn.contains(e.relatedTarget))) return; btn.classList.remove('is-marquee'); }); }
  if( !detail?.routes?.length) {
    if ($('btn-detail-play')) $('btn-detail-play').textContent = '▶ 立即播放';
    toolsEl?.classList.add('hidden');
    const title = (detail?.vod_name || '').trim();
    epEl.innerHTML = '<div class="empty-state">暂无可播放线路</div>';
    if (title) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'btn-gold';
      btn.style.marginTop = '12px';
      btn.textContent = `全网聚合搜索《${title}》`;
      btn.addEventListener('click', () => {
        const input = $('home-search-input');
        if (input) input.value = title;
        runGlobalSearch(title);
      });
      epEl.appendChild(btn);
    }
    return;
  }

  detail.routes.forEach((route, idx) => {
    const btn = document.createElement('button');
    btn.className = `tab-pill ${idx === state.detailRouteIdx ? 'active' : ''}`;
    btn.textContent = `${route.name} (${route.episodes.length})`;
    btn.addEventListener('click', () => {
      state.detailRouteIdx = idx;
      Array.from(tabsEl.children).forEach((tab, tabIdx) => tab.classList.toggle('active', tabIdx === idx)); renderEpisodeArea();
    });
    tabsEl.appendChild(btn);
  });
const renderEpisodeArea = () => { epEl.innerHTML = ''; epEl._renderToken = (epEl._renderToken || 0) + 1; const token = epEl._renderToken;

  const activeRoute = detail.routes[state.detailRouteIdx];
  const indexed = activeRoute.episodes.map((ep, epIdx) => ({ ep, epIdx }));
  if (state.detailEpReverse) indexed.reverse();
  const kw = (state.detailEpSearch || '').trim().toLowerCase();
  const visible = kw ? indexed.filter((x) => (x.ep.name || '').toLowerCase().includes(kw)) : indexed;

  if (toolsEl) {
    toolsEl.classList.toggle('hidden', activeRoute.episodes.length <= 1);
  }
  if (countEl) {
    countEl.textContent = kw ? `${visible.length}/${activeRoute.episodes.length} 集` : `共 ${activeRoute.episodes.length} 集`;
  }
  if (revBtn) {
    revBtn.textContent = state.detailEpReverse ? '倒序 ⇅' : '正序 ⇅';
    revBtn.classList.toggle('active', !!state.detailEpReverse);
  }

  if (visible.length === 0) {
    epEl.innerHTML = '<div class="empty-state">没有匹配的集数</div>';
    return;
  }

  const detailKey = (detail.source_id && detail.vod_id) ? `${detail.source_id}:${detail.vod_id}` : '';
  const savedHist = detailKey ? (state.history || []).find((h) => h.key === detailKey) : null;
  const playBtn = $('btn-detail-play');
  if (playBtn) {
    if (savedHist && Number(savedHist.position_secs || 0) > 3) {
      playBtn.textContent = `▶ 继续播放 ${savedHist.episode_name || ''} (${fmtTime(savedHist.position_secs)})`.trim();
    } else {
      playBtn.textContent = '▶ 立即播放';
    }
  }

  const createEpBtn = ({ ep, epIdx }) => {
    const btn = document.createElement('button');
    const isLastWatched = Boolean(
      savedHist &&
      (!savedHist.route_name || savedHist.route_name === activeRoute.name) &&
      (savedHist.episode_index === epIdx || (savedHist.episode_name && savedHist.episode_name === ep.name))
    );
    btn.className = `ep-btn${isLastWatched ? ' active' : ''}`;
    btn.title = ep.name || ''; const label = document.createElement('span'); label.className = 'episode-label'; label.textContent = ep.name || ''; btn.appendChild(label);
    btn.dataset.routeIdx = String(state.detailRouteIdx); btn.dataset.epIdx = String(epIdx);
    return btn;
  };
const INITIAL_BATCH = 120; const CHUNK_SIZE = 120; const frag = document.createDocumentFragment();
visible.slice(0, INITIAL_BATCH).forEach((item) => frag.appendChild(createEpBtn(item))); epEl.appendChild(frag);
if (visible.length > INITIAL_BATCH) { let offset = INITIAL_BATCH; const appendNextBatch = () => { if (epEl._renderToken !== token) return; const batchFrag = document.createDocumentFragment(); const end = Math.min(offset + CHUNK_SIZE, visible.length); for (let i = offset; i < end; i++) batchFrag.appendChild(createEpBtn(visible[i])); epEl.appendChild(batchFrag); offset = end; if (offset < visible.length) requestAnimationFrame(appendNextBatch); }; requestAnimationFrame(appendNextBatch); }
}; renderEpisodeArea();
}

async function playDetailEpisode(routeIdx, epIdx, startPos = 0) {
  const detail = state.detail;
  if (!detail?.routes?.[routeIdx]?.episodes?.[epIdx]) return;
  const route = detail.routes[routeIdx];
  const ep = route.episodes[epIdx];
  let savedSkip = {};
  try {
    const allSkip = JSON.parse(localStorage.getItem('solis_desktop_series_skip') || '{}') || {};
    savedSkip = allSkip[(detail.vod_name || '').trim()] || {};
  } catch {}
  await startPlayback({
    key: `${detail.source_id}:${detail.vod_id}`,
    vod_id: detail.vod_id,
    source_id: detail.source_id,
    source_name: detail.source_name,
    vod_name: detail.vod_name,
    vod_pic: detail.vod_pic,
    route_name: route.name,
    episode_index: epIdx,
    episode_name: ep.name,
    url: ep.url,
    start_pos_secs: startPos,
    skip_intro_secs: Number(savedSkip.introSec || state.settings?.skip_intro_secs || 0),
    skip_outro_secs: Number(savedSkip.outroSec || state.settings?.skip_outro_secs || 0),
    use_relay: !ep.url.includes('.m3u8'),
  }, route.episodes);
}

async function startPlayback(req, episodeList = []) {
  try {
    state.autoNextTriggered = false;
    state.playbackStartedAt = Date.now();
    state.playbackSeenActive = false; state.abnormalStopStreak = 0;
    const prevCtx = state.playerContext;
    const matchedRoutes = (state.detail && state.detail.vod_id === req.vod_id && state.detail.source_id === req.source_id && Array.isArray(state.detail.routes) && state.detail.routes.length > 0)
      ? state.detail.routes
      : (prevCtx?.req?.vod_id === req.vod_id && prevCtx?.req?.source_id === req.source_id && Array.isArray(prevCtx?.routes) ? prevCtx.routes : []);
    state.playerContext = { req, episodeList, routes: matchedRoutes };

    $('player-title-text').textContent = req.vod_name;
    $('player-episode-text').textContent = `${req.route_name} · ${req.episode_name}`;
    $('drawer-skip-intro').value = req.skip_intro_secs || 0;
    $('drawer-skip-outro').value = req.skip_outro_secs || 0;
    requestAnimationFrame(() => renderDrawerEpisodes(episodeList, req.episode_index));

    if (window.solisDriveAuth && (await window.solisDriveAuth.ensureConfiguredForPlayback(req, episodeList))) return;
      const enterVisualPromise = enterPlayerVisualMode(); hidePlayerErrorCard(); showPlayerLoadingOverlay('正在解析/加载视频...');
    const playReq = { ...req, incognito: Boolean(state.incognitoPlay) };
    const [, playRes] = await Promise.all([enterVisualPromise, invoke('player_play', { req: playReq })]); if (playRes && (playRes.error || playRes.ok === false)) { window.solisDriveAuth?.handlePlaybackAuthError(req, episodeList, playRes.error || ''); showPlayerErrorCard('起播失败：' + (playRes.error || '未能解析有效播放地址')); return; } if (!String(req?.url || '').trim() && !(playRes && (playRes.effective_url || playRes.stream_url || playRes.relay_url))) { showPlayerErrorCard('未能解析到有效播放地址，请检查片源或切换线路'); return; }
    if (playRes && Number(playRes.start_pos_secs || 0) > 3 && req.source_id !== 'live') {
      showToast(`已自动续播至 ${fmtTime(playRes.start_pos_secs)}`, 2600);
    }
    if (playRes && (playRes.relay_url || playRes.effective_url || playRes.stream_url)) {
      state.playerContext.relayUrl = playRes.relay_url || playRes.effective_url || playRes.stream_url;
      state.playerContext.effectiveUrl = playRes.effective_url || playRes.stream_url || '';
    }
    state.currentPlayUrl = state.playerContext.relayUrl || state.playerContext.effectiveUrl || req.url || '';
    if (state.currentPlayUrl) state.lastPlayUrl = state.currentPlayUrl;
    const resolvedUrl = state.playerContext.relayUrl || req.url || '';
    if (isLikelyAudioRoute(req, resolvedUrl)) {
      enterMusicVisualMode(req);
    } else {
      exitMusicVisualMode();
    }
    void refreshLibrary().then(() => renderHeroBanner()).catch(() => {});
    renderHeroBanner();
  } catch (err) {
    window.solisDriveAuth?.handlePlaybackAuthError(req, episodeList, err?.message || String(err || ''));
      showPlayerErrorCard('起播失败：' + (err?.message || String(err || '未知错误'))); showToast(`播放失败: ${err}`);
    if (String(err).includes('libmpv')) {
      exitPlayerVisualMode();
      switchView('home');
      refreshEngineStatus();
    }
  }
}

function renderDrawerEpisodes(episodes, activeIdx, previewRouteName = null) {
  const routeBox = $('drawer-route-list');
  const ctx = state.playerContext;
  const routes = Array.isArray(ctx?.routes) ? ctx.routes.filter((r) => Array.isArray(r?.episodes) && r.episodes.length > 0) : [];
  const currentRouteName = ctx?.req?.route_name || '';
  const selectedRouteName = previewRouteName || currentRouteName || routes[0]?.name || '';
  const selectedRoute = routes.find((r) => r.name === selectedRouteName) || null;
  const displayEpisodes = selectedRoute ? selectedRoute.episodes : episodes;
  const isCurrentRoute = !selectedRoute || selectedRoute.name === currentRouteName;

  if (routeBox) {
    routeBox.innerHTML = '';
    if (routes.length > 0 && ctx?.req?.source_id !== 'live') {
      routeBox.classList.remove('hidden');
      const rFrag = document.createDocumentFragment();
      routes.forEach((r) => {
        const pill = document.createElement('button');
        pill.type = 'button';
        pill.className = `drawer-route-pill ${r.name === selectedRouteName ? 'active' : ''}`;
        pill.textContent = r.name || '默认线路';
        pill.addEventListener('click', () => {
          renderDrawerEpisodes(r.episodes, r.name === currentRouteName ? (ctx?.req?.episode_index ?? activeIdx) : -1, r.name);
        });
        rFrag.appendChild(pill);
      });
      routeBox.appendChild(rFrag);
    } else {
      routeBox.classList.add('hidden');
    }
  }

  const box = $('drawer-episode-list');
  box.innerHTML = '';
  if (!displayEpisodes || displayEpisodes.length === 0) {
    box.innerHTML = '<div style="grid-column:1/-1;color:#98A0B5;font-size:12px;">单集直链模式</div>';
    return;
  }
  const frag = document.createDocumentFragment();
  displayEpisodes.forEach((ep, idx) => {
    const btn = document.createElement('button');
    btn.className = `ep-btn ${isCurrentRoute && idx === activeIdx ? 'active' : ''}`;
    btn.textContent = ep.name;
    btn.addEventListener('click', async () => {
      if (state.playerContext?.req?.is_quark && ep.fid) {
        await playQuarkItem({ fid: ep.fid, file_name: ep.name }, displayEpisodes, idx);
      } else {
        const isLive = state.playerContext.req.source_id === 'live';
        const custom_headers = isLive
          ? (ep.ua ? { 'User-Agent': ep.ua } : {})
          : (state.playerContext.req.custom_headers || {});
        const nextReq = {
          ...state.playerContext.req,
          vod_name: isLive ? ep.name : state.playerContext.req.vod_name,
          route_name: selectedRoute ? selectedRoute.name : state.playerContext.req.route_name,
          episode_index: idx,
          episode_name: ep.name,
          url: ep.url,
          start_pos_secs: 0,
          custom_headers,
          use_relay: isLive ? false : !ep.url.includes('.m3u8'),
        };
        await startPlayback(nextReq, displayEpisodes);
      }
    });
    frag.appendChild(btn);
  });
  box.appendChild(frag);
}

async function playPrevEpisode() { if (!state.playerContext) return; const { req, episodeList } = state.playerContext; if (!episodeList || episodeList.length === 0) return; const curIdx = episodeList.findIndex((e) => (req.is_quark && e.fid ? e.fid === req.fid : e.url === req.url)); const prevIdx = (curIdx >= 0 ? curIdx : (req.episode_index || 0)) - 1; if (prevIdx < 0) { showToast('已经是第一集了'); return; } const ep = episodeList[prevIdx]; if (req.is_quark && ep.fid) { await playQuarkItem({ fid: ep.fid, file_name: ep.name }, episodeList, prevIdx); } else { const isLive = req.source_id === 'live'; const custom_headers = isLive ? (ep.ua ? { 'User-Agent': ep.ua } : {}) : (req.custom_headers || {}); await startPlayback({ ...req, vod_name: isLive ? ep.name : req.vod_name, episode_index: prevIdx, episode_name: ep.name, url: ep.url, start_pos_secs: 0, custom_headers, use_relay: isLive ? false : !ep.url.includes('.m3u8') }, episodeList); } }async function reloadCurrentPlayback() { if (!state.playerContext?.req) { showToast('当前没有正在播放的视频'); return; } const { req, episodeList } = state.playerContext; showToast('正在重载当前播放流...'); try { if (req.is_quark && req.fid) { await playQuarkItem({ fid: req.fid, file_name: req.episode_name || req.vod_name }, episodeList || [], req.episode_index || 0); } else { await startPlayback(req, episodeList || []); } } catch (err) { showToast(`重载失败: ${err}`); } }
async function playNextEpisode() {
  const ctx = state.playerContext;
  if (!ctx?.episodeList?.length) return;
  const nextIdx = ctx.req.episode_index + 1;
  if (nextIdx >= ctx.episodeList.length) {
    showToast('已经是最后一集了');
    return;
  }
  const ep = ctx.episodeList[nextIdx];
  if (ctx.req.is_quark && ep.fid) {
    await playQuarkItem({ fid: ep.fid, file_name: ep.name }, ctx.episodeList, nextIdx);
  } else {
    const isLive = ctx.req.source_id === 'live';
    const custom_headers = isLive
      ? (ep.ua ? { 'User-Agent': ep.ua } : {})
      : (ctx.req.custom_headers || {});
    const nextReq = {
      ...ctx.req,
      vod_name: isLive ? ep.name : ctx.req.vod_name,
      episode_index: nextIdx,
      episode_name: ep.name,
      url: ep.url,
      start_pos_secs: 0,
      custom_headers,
      use_relay: isLive ? false : !ep.url.includes('.m3u8'),
    };
    await startPlayback(nextReq, ctx.episodeList);
  }
}

// ---------- 夸克网盘 ----------

async function loadQuarkDir(fid, name, pushCrumb = false) {
  try {
    const acct = await invoke('quark_check_account', { cookie: null });
    $('quark-account-status').textContent = acct.logged_in
      ? `已登录夸克账号：${acct.nickname}`
      : acct.message || '未登录夸克账号';

    if (!acct.logged_in && !state.settings?.quark_cookie) {
      $('quark-file-list').innerHTML = '<div class="empty-state">请先在上方粘贴您的夸克网盘 Cookie 后点击「保存并校验」。</div>';
      return;
    }

    const dir = await invoke('quark_list_dir', { pdirFid: fid, page: 1 });
    state.quarkItems = dir.items;
    if (pushCrumb) {
      const existsIdx = state.quarkPath.findIndex((p) => p.fid === fid);
      if (existsIdx >= 0) {
        state.quarkPath = state.quarkPath.slice(0, existsIdx + 1);
      } else {
        state.quarkPath.push({ fid, name });
      }
    }
    renderQuarkBreadcrumb();
    renderQuarkList();
    updateGlobalBackBar();
  } catch (err) {
    $('quark-file-list').innerHTML = `<div class="empty-state">${escapeHtml(String(err))}</div>`;
  }
}

function renderQuarkBreadcrumb() {
  const box = $('quark-breadcrumb');
  box.innerHTML = '';
  state.quarkPath.forEach((crumb) => {
    const btn = document.createElement('button');
    btn.className = 'crumb-btn';
    btn.textContent = crumb.name;
    btn.addEventListener('click', () => loadQuarkDir(crumb.fid, crumb.name, true));
    box.appendChild(btn);
  });
}

function renderQuarkList() {
  const listEl = $('quark-file-list');
  listEl.innerHTML = '';
  if (!state.quarkItems.length) {
    listEl.innerHTML = '<div class="empty-state">当前目录为空</div>';
    return;
  }
  const videoPlaylist = state.quarkItems
    .filter((i) => i.is_video)
    .map((i) => ({ name: i.file_name, fid: i.fid, url: '' }));

  state.quarkItems.forEach((item) => {
    const row = document.createElement('div');
    row.className = 'quark-item';
    const icon = item.is_dir ? '📁' : item.is_video ? '🎬' : '📄';
    row.innerHTML = `
      <div class="quark-item-left">
        <span>${icon}</span>
        <span class="quark-item-name">${escapeHtml(item.file_name)}</span>
      </div>
      <span class="quark-item-meta">${item.is_dir ? '文件夹' : fmtBytes(item.size)}</span>
    `;
    row.addEventListener('click', () => {
      if (item.is_dir) {
        loadQuarkDir(item.fid, item.file_name, true);
      } else if (item.is_video) {
        const epIdx = videoPlaylist.findIndex((v) => v.fid === item.fid);
        playQuarkItem(item, videoPlaylist, Math.max(0, epIdx));
      } else {
        showToast('非视频文件暂不支持直接播放');
      }
    });
    listEl.appendChild(row);
  });
}

async function playQuarkItem(item, playlist, epIdx) {
  try {
    state.autoNextTriggered = false;
    state.playbackStartedAt = Date.now();
    state.playbackSeenActive = false;
    const req = {
      key: `quark:${item.fid}`,
      vod_id: item.fid,
      source_id: 'quark',
      source_name: '夸克网盘',
      vod_name: item.file_name,
      vod_pic: '',
      route_name: '夸克直连',
      episode_index: epIdx,
      episode_name: item.file_name,
      url: '',
      start_pos_secs: 0,
      skip_intro_secs: state.settings?.skip_intro_secs || 0,
      skip_outro_secs: state.settings?.skip_outro_secs || 0,
      is_quark: true,
      quark_fid: item.fid,
    };
    state.playerContext = { req, episodeList: playlist };
    $('player-title-text').textContent = item.file_name;
    $('player-episode-text').textContent = '夸克免转存直连 · 8MB+32MB 预读';
    renderDrawerEpisodes(playlist, epIdx);
    enterPlayerVisualMode();
    await invoke('quark_play_file', { fid: item.fid, fileName: item.file_name, startPosSecs: 0 });
  } catch (err) {
    showToast(`夸克直连播放失败: ${err}`);
  }
}

// ---------- 历史与收藏 ----------

async function refreshLibrary() {
  state.history = await invoke('list_history');
  state.favorites = await invoke('list_favorites');

  const histBox = $('library-history-list');
  histBox.innerHTML = '';
  if (state.history.length === 0) {
    histBox.innerHTML = '<div class="empty-state">暂无观看历史</div>';
  } else {
    state.history.forEach((h) => {
      const card = document.createElement('div');
      card.className = 'history-card';
      const histPic = proxyPosterUrl(h.vod_pic || '');
      card.innerHTML = `
        <img class="history-thumb${histPic ? '' : ' broken'}" referrerpolicy="no-referrer" src="${escapeHtml(histPic)}" alt="" onerror="this.classList.add('broken')" />
        <div class="history-info">
          <div>
            <div class="history-title">${escapeHtml(h.vod_name)}</div>
            <div class="history-sub">${escapeHtml(h.source_name)} · ${escapeHtml(h.episode_name)}</div>
          </div>
          <div class="history-sub">已看 ${fmtTime(h.position_secs)} / ${fmtTime(h.duration_secs)}</div>
        </div>
      `;
      card.addEventListener('click', () => resumeHistoryRecord(h));
      histBox.appendChild(card);
    });
  }

  renderPosterGrid($('library-favorites-grid'), state.favorites.map((f) => ({
    ...f,
    latency_ms: 0,
  })), '暂无收藏影视');
}

async function resumeHistoryRecord(rec) {
  if (rec.is_quark && rec.quark_fid) {
    await invoke('quark_play_file', {
      fid: rec.quark_fid,
      fileName: rec.vod_name,
      startPosSecs: rec.position_secs,
    }).then(() => {
      state.playerContext = { req: { ...rec, url: rec.play_url }, episodeList: [] };
      $('player-title-text').textContent = rec.vod_name;
      $('player-episode-text').textContent = rec.episode_name;
      enterPlayerVisualMode();
    }).catch((e) => showToast(`夸克续播失败: ${e}`));
    return;
  }

  await startPlayback({
    key: rec.key,
    vod_id: rec.vod_id,
    source_id: rec.source_id,
    source_name: rec.source_name,
    vod_name: rec.vod_name,
    vod_pic: rec.vod_pic,
    route_name: rec.route_name,
    episode_index: rec.episode_index,
    episode_name: rec.episode_name,
    url: rec.play_url,
    start_pos_secs: rec.position_secs,
    skip_intro_secs: rec.skip_intro_secs,
    skip_outro_secs: rec.skip_outro_secs,
    is_quark: false,
    custom_headers: rec.custom_headers || {},
    use_relay: !rec.play_url.includes('.m3u8'),
  }, []);
}

// ---------- 遥测轮询 ----------

function startTelemetryPolling() {
  stopTelemetryPolling();
  state.telemetryTimer = setInterval(async () => {
    if (state.currentView !== 'player') return;
    try {
      const t = await invoke('player_get_telemetry');
      renderTelemetry(t);
    } catch (_) {}
  }, 500);
}

function stopTelemetryPolling() {
  if (state.telemetryTimer) {
    clearInterval(state.telemetryTimer);
    state.telemetryTimer = null;
  }
}

function renderTelemetry(t) {
  const res = t.video_width > 0 ? `${t.video_width}×${t.video_height}` : '等待视频帧';
  const codec = t.video_codec || 'AUTO';
  const fps = t.estimated_vf_fps > 0 ? `${t.estimated_vf_fps.toFixed(1)}fps` : '--fps';
  const interp = t.interpolation_240hz ? '240Hz插值开' : '240Hz插值关';
  const speedStr = t.speed_mbps > 0.01 ? `${t.speed_mbps.toFixed(1)} MB/s` : '缓冲待机';
  const cacheStr = `预读命中 ${t.prefetch_hits}`;
  const demuxCache = t.demuxer_cache_duration > 0 ? ` · 缓冲 ${t.demuxer_cache_duration.toFixed(0)}s` : '';
  $('telemetry-capsule').textContent = `${res} ${codec} · ${fps} · ${interp} · ${speedStr} · ${cacheStr}${demuxCache}`;

  if ($('btn-play-pause')) $('btn-play-pause').textContent = t.paused ? '▶' : '⏸';
  if ($('btn-bar-play')) {
$('btn-bar-play').textContent = t.paused ? '播放' : '暂停';
  }
  if ($('btn-center-play')) $('btn-center-play').textContent = t.paused ? '▶' : '⏸';
  if (!state.seeking && t.duration > 0 && $('seek-slider')) {
    $('seek-slider').max = t.duration;
    $('seek-slider').value = t.time_pos;
  }
  if ($('time-current')) $('time-current').textContent = fmtTime(t.time_pos);
  if ($('time-duration')) $('time-duration').textContent = fmtTime(t.duration);
  if ($('volume-slider')) $('volume-slider').value = Math.round(t.volume);
  if ($('volume-label')) $('volume-label').textContent = `${Math.round(t.volume)}%`;
  if ($('drawer-vol-val')) $('drawer-vol-val').textContent = `${Math.round(t.volume)}%`;
  if ($('drawer-interp-toggle')) $('drawer-interp-toggle').checked = t.interpolation_240hz;
  updateInterpChip(t.interpolation_240hz);

  syncTrackSelect('drawer-audio-select', t.audio_tracks, '音轨', t.current_aid);
  syncTrackSelect('drawer-sub-select', t.subtitle_tracks, '字幕', t.current_sid, true);

  // 直播流禁止自动跳台；点播需确认已真正进入活跃播放或缓冲窗口已过后再响应片尾跳过/EOF连播
  updatePlayerStatusFromTelemetry(t);
  updateMusicVisualFromTelemetry(t);
  const isLive = state.playerContext?.req?.source_id === 'live';
  if (!t.eof && (t.playing || t.time_pos > 0.5 || t.video_width > 0)) {
    state.playbackSeenActive = true;
  }
  const outro = Number($('drawer-skip-outro').value || 0);
  const nearOutro = outro > 0 && t.duration > outro + 10 && t.time_pos >= t.duration - outro; const reachedNaturalEnd = Boolean(t.eof && Number(t.duration || 0) > 30 && Number(t.time_pos || 0) >= Number(t.duration || 0) - 15);
  const readyForAutoNext =
    !isLive && (state.playbackSeenActive || Date.now() - (state.playbackStartedAt || 0) > 4000);
  if (
    readyForAutoNext &&
    (reachedNaturalEnd || nearOutro) &&
    !state.autoNextTriggered &&
    (state.audioVisualMode
      ? state.playerContext?.episodeList?.length >= 1
      : (state.settings?.auto_next && state.playerContext?.episodeList?.length > 1))
  ) {
    state.autoNextTriggered = true;
    if (state.audioVisualMode && typeof playDesktopMusicAdjacent === 'function') {
      playDesktopMusicAdjacent(1, true);
    } else {
      playNextEpisode();
    }
  }
}

function syncTrackSelect(selectId, tracks, label, currentId, allowOff = false) {
  const sel = $(selectId);
  const sig = JSON.stringify(tracks.map((x) => [x.id, x.selected]));
  if (sel.dataset.sig === sig) return;
  sel.dataset.sig = sig;
  sel.innerHTML = '';
  if (allowOff) {
    const off = document.createElement('option');
    off.value = '0';
    off.textContent = `关闭${label}`;
    sel.appendChild(off);
  }
  if (!tracks || tracks.length === 0) {
    if (!allowOff) {
      const opt = document.createElement('option');
      opt.value = '0';
      opt.textContent = `无可选${label}`;
      sel.appendChild(opt);
    }
    return;
  }
  tracks.forEach((tr) => {
    const opt = document.createElement('option');
    opt.value = String(tr.id);
    opt.textContent = `${label} #${tr.id} ${tr.title || tr.lang || tr.codec || ''}`.trim();
    if (tr.selected || tr.id === currentId) opt.selected = true;
    sel.appendChild(opt);
  });
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function bindEvents() {
  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.addEventListener('click', () => {
      const targetView = btn.dataset.view;
      switchView(targetView, { resetHistory: targetView === 'home' });
    });
  });
  $('btn-global-nav-back')?.addEventListener('click', () => {
    navigateBackStep();
  });

  $('btn-theme-toggle').addEventListener('click', async () => {
    const nextTheme = document.documentElement.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
    applyTheme(nextTheme);
    if (state.settings) {
      state.settings.theme = nextTheme;
      await invoke('save_settings', { settings: state.settings }).catch(() => {});
    }
  });

  $('global-search-form')?.addEventListener('submit', (e) => {
    e.preventDefault();
    runGlobalSearch($('global-search-input')?.value || '');
  });

  $('btn-topbar-add-sub')?.addEventListener('click', () => {
    switchView('settings');
    activateSettingsTab('sources', false);
    setTimeout(() => $('sub-url-input')?.focus(), 60);
  });

  $('engine-pill').addEventListener('click', () => {
    if (!state.engine?.loaded) {
      $('mpv-missing-banner').classList.remove('hidden');
    } else {
      switchView('settings');
    }
  });

  $('btn-download-mpv').addEventListener('click', async () => {
    $('btn-download-mpv').disabled = true;
    $('mpv-download-progress').classList.remove('hidden');
    try {
      await invoke('download_libmpv');
      showToast('libmpv-2.dll 下载并加载成功！');
      await refreshEngineStatus();
    } catch (err) {
      showToast(`下载失败: ${err}`, 5000);
    } finally {
      $('btn-download-mpv').disabled = false;
    }
  });

  $('btn-reload-mpv').addEventListener('click', async () => {
    try {
      await invoke('reload_mpv_engine');
      await refreshEngineStatus();
      showToast('引擎状态已刷新');
    } catch (err) {
      showToast(`刷新失败: ${err}`);
    }
  });

  listenEvent('mpv-download-progress', (ev) => {
    const p = ev.payload;
    if (!p) return;
    $('mpv-progress-bar').style.width = `${p.percent.toFixed(0)}%`;
    $('mpv-progress-label').textContent = `${p.percent.toFixed(0)}% · ${p.message}`;
  });

  $('btn-hero-play')?.addEventListener('click', () => {
    const latest = state.history[0];
    if (latest) {
      resumeHistoryRecord(latest);
    } else {
      startPlayback(DEMO_TEST_STREAM, [{ name: '1080p/4K MP4', url: DEMO_TEST_STREAM.url }]);
    }
  });

  $('btn-hero-detail')?.addEventListener('click', () => {
    const latest = state.history[0];
    if (latest) openVodDetail(latest.source_id, latest.vod_id);
  });

  $('btn-hero-sources')?.addEventListener('click', () => switchView('settings'));
  $('home-source-select').addEventListener('change', () => {
    try { localStorage.setItem('solis_last_source_id', $('home-source-select').value || ''); } catch (_) {}
    updateHomeSiteTrigger(state.sources.filter((s) => s.enabled));
    loadHomeGrid();
  });
  $('btn-open-site-picker')?.addEventListener('click', () => openSitePickerModal());
  $('btn-close-site-picker')?.addEventListener('click', () => closeSitePickerModal());
  $('site-picker-backdrop')?.addEventListener('click', () => closeSitePickerModal());
  $('site-picker-search')?.addEventListener('input', (e) => {
    state.pickerSearch = e.target.value || '';
    state.pickerKbIndex = -1;
    renderSitePickerModal();
  });
  $('btn-picker-only-ok')?.addEventListener('click', () => {
    state.pickerOnlyOk = !state.pickerOnlyOk;
    state.pickerKbIndex = -1;
    renderSitePickerModal();
  });
  $('site-picker-modal')?.addEventListener('keydown', async (e) => {
    const modal = $('site-picker-modal');
    if (!modal || modal.classList.contains('hidden')) return;
    if (e.key === 'Escape') {
      e.preventDefault();
      closeSitePickerModal();
      return;
    }
    const items = state.pickerFiltered || [];
    if (items.length === 0) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      state.pickerKbIndex = (state.pickerKbIndex + 1) % items.length;
      renderSitePickerModal();
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      state.pickerKbIndex = state.pickerKbIndex <= 0 ? items.length - 1 : state.pickerKbIndex - 1;
      renderSitePickerModal();
    } else if (e.key === 'Enter') {
      const target = items[state.pickerKbIndex >= 0 ? state.pickerKbIndex : 0];
      if (!target) return;
      e.preventDefault();
      $('home-source-select').value = target.id;
      try {
        localStorage.setItem('solis_last_source_id', target.id);
        localStorage.setItem('solisreel.lastPickerGroup', state.pickerGroup || '全部');
      } catch (_) {}
      state.homeCategoryId = '';
      updateHomeSiteTrigger(state.sources.filter((s) => s.enabled));
      closeSitePickerModal();
      await loadHomeGrid();
    }
  });
  $('settings-source-search')?.addEventListener('input', (e) => {
    state.settingsSearch = e.target.value || '';
    renderSettingsSourcesList();
  });
  document.querySelectorAll('#settings-health-pills [data-health-filter]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.settingsHealthFilter = btn.dataset.healthFilter || 'all';
      renderSettingsSourcesList();
    });
  });
  $('btn-probe-sources')?.addEventListener('click', () => runBatchSourceProbe());
  $('btn-clean-failed-sources')?.addEventListener('click', async () => {
    const failedInScope = (state.filteredSettingsSources || []).filter(
      (s) => state.sourceHealthMap.get(s.id)?.status === 'fail'
    );
    const targets = failedInScope.length > 0
      ? failedInScope
      : (state.sources || []).filter((s) => state.sourceHealthMap.get(s.id)?.status === 'fail');
    if (targets.length === 0) {
      showToast('请先执行源体检，仅清理本次体检确认失效的源');
      return;
    }
    if (!window.confirm(`确认清理本次体检失败的 ${targets.length} 个源吗？`)) {
      return;
    }
    const ids = targets.map((s) => s.id);
    await invoke('remove_sources_batch', { ids });
    ids.forEach((id) => {
      state.selectedSourceIds.delete(id);
      state.sourceHealthMap.delete(id);
    });
    await refreshSources();
    showToast(`已一键清理 ${ids.length} 个失效点播源`, 3600);
  });
  $('chk-select-all-sources')?.addEventListener('change', (e) => {
    const list = state.filteredSettingsSources || [];
    for (const s of list) {
      if (e.target.checked) state.selectedSourceIds.add(s.id);
      else state.selectedSourceIds.delete(s.id);
    }
    renderSettingsSourcesList();
  });
  $('btn-batch-delete-sources')?.addEventListener('click', async () => {
    const ids = [...state.selectedSourceIds];
    if (ids.length === 0) return;
    await invoke('remove_sources_batch', { ids });
    state.selectedSourceIds.clear();
    await refreshSources();
    showToast(`已批量删除 ${ids.length} 个点播源`);
  });
  $('chk-select-all-lives')?.addEventListener('change', (e) => {
    for (const l of state.lives || []) {
      if (e.target.checked) state.selectedLiveIds.add(l.id);
      else state.selectedLiveIds.delete(l.id);
    }
    refreshSources();
  });
  $('btn-batch-delete-lives')?.addEventListener('click', async () => {
    const ids = [...state.selectedLiveIds];
    if (ids.length === 0) return;
    await invoke('remove_lives_batch', { ids });
    state.selectedLiveIds.clear();
    state.liveChannels = [];
    await refreshSources();
    showToast(`已批量删除 ${ids.length} 个直播源`);
  });
  $('btn-refresh-home').addEventListener('click', () => loadHomeGrid(true));
  $('btn-toggle-home-filters')?.addEventListener('click', () => {
    state.homeFiltersExpanded = !state.homeFiltersExpanded;
    renderHomeFilterPanel(state.homeResolvedSourceId);
  });
  $('btn-home-load-more')?.addEventListener('click', () => {
    if (!state.homeCategoryId || state.homeLoadingMore) return;
    loadHomeCategoryPage(state.homeResolvedSourceId, state.homeCategoryId, state.homePage + 1, true);
  });
  setupHomeInfiniteScroll();
  $('btn-detail-cross-search')?.addEventListener('click', () => {
    const title = (state.detail?.vod_name || '').trim();
    if (!title) return;
    const input = $('home-search-input');
    if (input) input.value = title;
    runGlobalSearch(title);
  });
  $('btn-detail-ep-reverse')?.addEventListener('click', () => {
    state.detailEpReverse = !state.detailEpReverse;
    renderDetailRoutes();
  });
  $('detail-ep-search')?.addEventListener('input', (e) => {
    state.detailEpSearch = e.target.value || '';
    renderDetailRoutes();
  });

  // 夸克
  $('btn-save-quark-cookie').addEventListener('click', async () => {
    state.settings.quark_cookie = $('quark-cookie-input').value.trim();
    await invoke('save_settings', { settings: state.settings });
    state.quarkPath = [{ fid: '0', name: '根目录' }];
    await loadQuarkDir('0', '根目录', false);
  });
  $('btn-quark-refresh').addEventListener('click', () => {
    const cur = state.quarkPath[state.quarkPath.length - 1] || { fid: '0', name: '根目录' };
    loadQuarkDir(cur.fid, cur.name, false);
  });

  // 历史收藏标签
  document.querySelectorAll('#view-library .tab-pill').forEach((btn) => {
    btn.addEventListener('click', () => {
      const prevTab = getCurrentLibraryTab();
      const nextTab = btn.dataset.tab === 'history' ? 'history' : 'favorites';
      if (state.currentView === 'library' && prevTab !== nextTab) {
        pushNavHistory({ view: 'library', navKey: prevTab === 'history' ? 'history' : 'library', libraryTab: prevTab });
      }
      document.querySelectorAll('#view-library .tab-pill').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      const isHist = nextTab === 'history';
      state.currentNavKey = isHist ? 'history' : 'library';
      const histEl = $('library-history-list');
      const favEl = $('library-favorites-grid');
      histEl.classList.toggle('hidden', !isHist);
      favEl.classList.toggle('hidden', isHist);
      const activeLibEl = isHist ? histEl : favEl;
      if (activeLibEl) {
        activeLibEl.classList.remove('view-fx-slide-left', 'view-fx-slide-right');
        void activeLibEl.offsetWidth;
        activeLibEl.classList.add(isHist ? 'view-fx-slide-left' : 'view-fx-slide-right');
      }
      document.querySelectorAll('.nav-item').forEach((nav) => {
        nav.classList.toggle('active', nav.dataset.view === state.currentNavKey);
      });
      updateGlobalBackBar();
    });
  });

  $('btn-clear-history').addEventListener('click', async () => {
    await invoke('clear_history');
    await refreshLibrary();
    renderHeroBanner();
  });

  // 详情页
  $('btn-detail-back').addEventListener('click', () => navigateBackStep());
  $('btn-detail-play').addEventListener('click', () => {
    const d = state.detail;
    if (!d?.routes?.length) return;
    const savedHist = (d.source_id && d.vod_id) ? (state.history || []).find((h) => h.key === `${d.source_id}:${d.vod_id}`) : null;
    if (savedHist) {
      let rIdx = state.detailRouteIdx;
      if (savedHist.route_name) {
        const foundR = d.routes.findIndex((r) => r.name === savedHist.route_name);
        if (foundR >= 0) rIdx = foundR;
      }
      const route = d.routes[rIdx] || d.routes[0];
      let eIdx = Number(savedHist.episode_index || 0);
      if (eIdx < 0 || eIdx >= (route?.episodes?.length || 0)) {
        const foundE = (route?.episodes || []).findIndex((e) => e.name === savedHist.episode_name);
        eIdx = foundE >= 0 ? foundE : 0;
      }
      playDetailEpisode(rIdx, eIdx, 0);
      return;
    }
    playDetailEpisode(state.detailRouteIdx, 0, 0);
  });
  $('btn-detail-fav').addEventListener('click', async () => {
    const d = state.detail;
    if (!d) return;
    const [added] = await invoke('toggle_favorite', {
      favorite: {
        key: `${d.source_id}:${d.vod_id}`,
        vod_id: d.vod_id,
        source_id: d.source_id,
        source_name: d.source_name,
        vod_name: d.vod_name,
        vod_pic: d.vod_pic,
        vod_remarks: d.vod_remarks,
        added_at: 0,
      },
    });
    $('btn-detail-fav').textContent = added ? '★ 已收藏' : '☆ 收藏';
    await refreshLibrary();
  });

  // 播放页控制
  $('btn-player-back').addEventListener('click', async () => {
    const isMusicMode = Boolean(state.audioVisualMode || state.playerContext?.req?.is_music_hub);
    if (isMusicMode) {
      state.bgMusicActive = true;
      if (typeof minimizeMusicPlayerVisuals === 'function') minimizeMusicPlayerVisuals();
      if (typeof showMusicMiniBar === 'function') showMusicMiniBar();
      const targetView = (state.previousView && state.previousView !== 'player') ? state.previousView : 'music';
      switchView(targetView, { fromBack: true });
      return;
    }
    state.bgMusicActive = false;
    if (typeof hideMusicMiniBar === 'function') hideMusicMiniBar();
    await invoke('player_stop').catch(() => {});
    exitPlayerVisualMode();
    await refreshLibrary();
    renderHeroBanner();
    const targetView = state.previousView === 'player' ? 'home' : state.previousView;
    switchView(targetView, { fromBack: true });
    if (targetView === 'detail' && state.detail) {
      renderDetailRoutes();
    }
  });

  $('btn-clean-hud')?.addEventListener('click', () => toggleCleanHud());
  $('btn-toggle-drawer')?.addEventListener('click', () => toggleDrawer());
  $('btn-quick-drawer')?.addEventListener('click', () => toggleDrawer());
  $('btn-close-drawer')?.addEventListener('click', () => toggleDrawer(false));

  $('btn-toggle-telemetry')?.addEventListener('click', () => {
    const cap = $('telemetry-capsule');
    if (!cap) return;
    const shown = cap.classList.toggle('hidden');
    $('btn-toggle-telemetry').classList.toggle('active', !shown);
    wakePlayerHud();
    requestAnimationFrame(() => syncViewportToNative());
  });

  const openDrawerAndFocus = (focusId) => {
    toggleDrawer(true);
    setTimeout(() => $(focusId)?.focus(), 60);
  };
  $('btn-bar-sub')?.addEventListener('click', () => openDrawerAndFocus('drawer-sub-select'));
  $('btn-load-ext-sub')?.addEventListener('click', async () => {
    try {
      const picked = await invoke('player_load_external_subtitle', { path: null });
      if (picked) {
        const name = picked.split(/[\\/]/).pop() || picked;
        showToast(`已加载外挂字幕：${name}`, 3200);
      }
    } catch (err) {
      showToast(`加载外挂字幕失败: ${err}`, 4000);
    }
  });
  document.querySelectorAll('#drawer-aspect-pills [data-aspect]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const mode = btn.dataset.aspect || 'auto';
      try {
        const applied = await invoke('player_set_aspect_mode', { mode });
        document.querySelectorAll('#drawer-aspect-pills [data-aspect]').forEach((b) => {
          b.classList.toggle('active', b.dataset.aspect === applied);
        });
        const aspectLabel = $('btn-bar-aspect')?.querySelector('.hud-label');
        if (aspectLabel) {
          aspectLabel.textContent = applied === 'auto' ? '比例' : btn.textContent;
        }
        showToast(`画面比例已切换为：${btn.textContent}`, 2000);
      } catch (err) {
        showToast(`切换比例失败: ${err}`, 3000);
      }
    });
  });
  $('btn-bar-external')?.addEventListener('click', async () => {
    const url = state.playerContext?.relayUrl || state.playerContext?.effectiveUrl || state.playerContext?.req?.url || state.currentPlayUrl || state.lastPlayUrl || '';
    if (!url) {
      showToast('当前没有正在播放的视频流');
      return;
    }
    try {
      const playerName = await invoke('open_in_external_player', {
        url,
        customPath: state.settings?.external_player_path || null,
      });
      showToast(`已调用外部播放器：${playerName}`, 3200);
    } catch (err) {
      showToast(`外部播放失败: ${err}`, 4500);
    }
  });
  $('btn-pick-external-player')?.addEventListener('click', async () => {
    try {
      const picked = await invoke('pick_local_source_file', { kind: 'exe' });
      if (picked && $('set-external-player')) {
        $('set-external-player').value = picked;
      }
    } catch (err) {
      showToast(`选择播放器失败: ${err}`, 3500);
    }
  });
  $('btn-pick-external-downloader')?.addEventListener('click', async () => {
    try {
      const picked = await invoke('pick_local_source_file', { kind: 'exe' });
      if (picked && $('set-external-downloader')) {
        $('set-external-downloader').value = picked;
      }
    } catch (err) {
      showToast(`选择下载软件失败: ${err}`, 3500);
    }
  });
  $('btn-bar-intro')?.addEventListener('click', () => openDrawerAndFocus('drawer-skip-intro'));
  $('btn-bar-outro')?.addEventListener('click', () => openDrawerAndFocus('drawer-skip-outro'));
  $('btn-bar-fullscreen')?.addEventListener('click', () => {
    toggleFullscreenSafe();
  });
  $('player-video-canvas')?.addEventListener('dblclick', () => {
    toggleFullscreenSafe();
  });
  $('btn-bar-speed')?.addEventListener('click', async () => {
    const presets = [1.0, 1.25, 1.5, 2.0, 0.75];
    const cur = Number(state.settings?.default_speed || 1.0);
    const idx = presets.findIndex((x) => Math.abs(x - cur) < 0.05);
    const next = presets[(idx + 1) % presets.length];
    const applied = await invoke('player_set_speed', { speed: next }).catch(() => next);
    if (state.settings) state.settings.default_speed = applied;
    syncSpeedUi(applied);
    wakePlayerHud();
  });

  const vp = $('player-viewport');
  vp?.addEventListener('mousemove', (ev) => wakePlayerHudFromPointer(ev));
  vp?.addEventListener('mousedown', () => wakePlayerHud());

  $('btn-player-fullscreen')?.addEventListener('click', () => {
    toggleFullscreenSafe();
  });

  $('btn-play-pause')?.addEventListener('click', () => invoke('player_toggle_pause').catch(() => {}));
  $('btn-seek-back')?.addEventListener('click', () => invoke('player_seek_relative', { delta: -10 }).catch(() => {}));
  $('btn-seek-fwd')?.addEventListener('click', () => invoke('player_seek_relative', { delta: 10 }).catch(() => {}));
  $('btn-next-ep')?.addEventListener('click', () => playNextEpisode());

  $('seek-slider')?.addEventListener('input', () => {
    state.seeking = true;
    if ($('time-current')) $('time-current').textContent = fmtTime(Number($('seek-slider').value));
  });
  $('seek-slider')?.addEventListener('change', async (e) => {
    const pos = Number($('seek-slider').value);
    await invoke('player_seek', { position: pos }).catch(() => {});
    state.seeking = false;
    e.target?.blur?.();
  });
  $('seek-slider')?.addEventListener('pointerup', (e) => {
    setTimeout(() => e.target?.blur?.(), 0);
  });

  $('volume-slider')?.addEventListener('input', async (e) => {
    const v = Number(e.target.value);
    if ($('volume-label')) $('volume-label').textContent = `${v}%`;
    if ($('drawer-vol-val')) $('drawer-vol-val').textContent = `${v}%`;
    await invoke('player_set_volume', { volume: v }).catch(() => {});
  });
  $('volume-slider')?.addEventListener('change', (e) => e.target?.blur?.());
  $('volume-slider')?.addEventListener('pointerup', (e) => {
    setTimeout(() => e.target?.blur?.(), 0);
  });

  $('btn-mute')?.addEventListener('click', async () => {
    const cur = Number($('volume-slider')?.value || 100);
    const next = cur > 0 ? 0 : 100;
    if ($('volume-slider')) $('volume-slider').value = next;
    if ($('volume-label')) $('volume-label').textContent = `${next}%`;
    await invoke('player_set_volume', { volume: next }).catch(() => {});
  });

  const toggleInterp = async (val) => {
    const res = await invoke('player_set_interpolation', { enabled: val });
    state.settings.interpolation_240hz = res;
    updateInterpChip(res);
    if ($('drawer-interp-toggle')) $('drawer-interp-toggle').checked = res;
    if ($('set-interp')) $('set-interp').checked = res;
    await refreshEngineStatus();
  };
  $('btn-quick-interp')?.addEventListener('click', () => toggleInterp(!state.settings.interpolation_240hz));
  $('drawer-interp-toggle')?.addEventListener('change', (e) => toggleInterp(e.target.checked));

  document.querySelectorAll('#drawer-speed-pills [data-speed]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const spd = Number(btn.dataset.speed);
      const applied = await invoke('player_set_speed', { speed: spd }).catch(() => spd);
      if (state.settings) state.settings.default_speed = applied;
      syncSpeedUi(applied);
    });
  });

  $('btn-save-skip').addEventListener('click', async () => {
    const intro = Number($('drawer-skip-intro').value || 0);
    const outro = Number($('drawer-skip-outro').value || 0);
    await invoke('player_update_skip_times', { skipIntroSecs: intro, skipOutroSecs: outro });
    showToast('已更新本剧片头/片尾跳过时间');
  });

  $('drawer-audio-select').addEventListener('change', (e) => {
    invoke('player_set_audio_track', { aid: Number(e.target.value) }).catch(() => {});
  });
  $('drawer-sub-select').addEventListener('change', (e) => {
    invoke('player_set_subtitle_track', { sid: Number(e.target.value) }).catch(() => {});
  });

  // 设置保存与订阅导入
  $('btn-save-settings').addEventListener('click', async () => {
    const updated = {
      ...state.settings,
      hwdec: $('set-hwdec').value,
      interpolation_240hz: $('set-interp').checked,
      player_window_mode: $('set-window-mode').value,
      cache_max_mb: Number($('set-cache-mb').value || 256),
      readahead_secs: Number($('set-readahead').value || 60),
      skip_intro_secs: Number($('set-skip-intro').value || 0),
      skip_outro_secs: Number($('set-skip-outro').value || 0),
      auto_next: $('set-auto-next').checked,
    };
    state.settings = await invoke('save_settings', { settings: updated });
    await refreshEngineStatus();
    showToast('设置已保存并实时应用到渲染引擎');
  });

  const showImportDiag = (ok, text) => {
    const el = $('import-diag-banner');
    if (!el) return;
    el.classList.remove('hidden', 'ok', 'err');
    el.classList.add(ok ? 'ok' : 'err');
    el.textContent = text;
  };

  const importAndRefresh = async (input, customName) => {
    const beforeCount = state.sources.length;
    const rawLines = String(input || '').split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    const isMultiUrlBatch = rawLines.length > 1 && rawLines.every((l) => /^https?:\/\//i.test(l));
    let lastSummary = null;
    if (isMultiUrlBatch) {
      let okCnt = 0;
      let failCnt = 0;
      for (const line of rawLines) {
        try {
          lastSummary = await invoke('import_subscription', { input: line, customName: null });
          okCnt++;
        } catch (_) {
          failCnt++;
        }
      }
      lastSummary = { message: `批量导入完成：成功 ${okCnt} 条${failCnt > 0 ? `，失败 ${failCnt} 条` : ''}` };
    } else {
      lastSummary = await invoke('import_subscription', { input, customName });
    }
    $('sub-url-input').value = '';
    $('sub-name-input').value = '';
    state.liveChannels = [];
    await refreshSources();
    if (state.settingsSourceScope === 'music') {
      if (typeof loadMusicHub === 'function') await loadMusicHub(true);
    } else {
      await loadHomeGrid();
    }
    const afterCount = state.sources.length;
    const delta = afterCount - beforeCount;
    const msg = lastSummary?.message || '订阅源导入成功';
    const label = state.settingsSourceScope === 'music' ? '音乐音源' : '点播源';
    showImportDiag(true, `导入诊断：${msg}（总源数 ${afterCount}，本次净增 ${delta >= 0 ? delta : 0} 个${label}）`);
    showToast(msg, 5200);
  };

  $('btn-import-sub').addEventListener('click', async () => {
    const input = $('sub-url-input').value.trim();
    const customName = $('sub-name-input').value.trim() || null;
    if (!input) return;
    try {
      await importAndRefresh(input, customName);
    } catch (err) {
      showImportDiag(false, `导入诊断失败：${err}`);
      showToast(`导入失败: ${err}`, 4500);
    }
  });

  document.querySelectorAll('[data-local-source-kind]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const kind = btn.dataset.localSourceKind || 'all';
      try {
        const picked = await invoke('pick_local_source_file', { kind });
        if (!picked) return;
        $('sub-url-input').value = picked;
        const customName = $('sub-name-input').value.trim() || null;
        await importAndRefresh(picked, customName);
      } catch (err) {
        showToast(`导入本地源失败: ${err}`, 4500);
      }
    });
  });

  $('live-source-select').addEventListener('change', () => loadLiveChannels());
  $('btn-refresh-live').addEventListener('click', () => loadLiveChannels());

  const handlePlayerKeyDown = async (code, key, opts = {}) => {
    const prevent = () => { opts.preventDefault?.(); opts.stopPropagation?.(); };
    const isSpace = code === 'Space' || key === ' ';
    const isEnter = code === 'Enter' || key === 'Enter';
    const isEscape = code === 'Escape' || key === 'Escape';
    if (state.currentView !== 'player') return;
    wakePlayerHud();
    if (isSpace) {
      prevent();
      if ($('btn-bar-play')) $('btn-bar-play').click();
      else invoke('player_toggle_pause').catch(() => {});
    } else if (isEnter) {
      prevent();
      toggleFullscreenSafe();
    } else if (code === 'ArrowLeft') {
      prevent();
      invoke('player_seek_relative', { delta: -10 }).catch(() => {});
    } else if (code === 'ArrowRight') {
      prevent();
      if (opts.repeat) return;
      if (!state._rightHoldTimer && !state._tempBoostActive) {
        state._rightDownAt = Date.now();
        state._rightHoldTimer = setTimeout(() => {
          state._rightHoldTimer = null;
          state._tempBoostActive = true;
          state._prevSpeedBeforeBoost = Number(state.settings?.default_speed || 1.0);
          invoke('player_set_speed', { speed: 2.0 }).catch(() => {});
          if ($('btn-bar-speed')) { $('btn-bar-speed').title = '临时 2.0x 快进中'; $('btn-bar-speed').classList.add('active'); }
          showToast('⏩ 2.0x 临时倍速中（松开恢复）', 1800);
        }, 320);
      }
    } else if (code === 'ArrowUp') {
      prevent();
      const v = Math.min(200, Number($('volume-slider').value) + 10);
      $('volume-slider').value = v;
      $('volume-label').textContent = `${v}%`;
      invoke('player_set_volume', { volume: v }).catch(() => {});
    } else if (code === 'ArrowDown') {
      prevent();
      const v = Math.max(0, Number($('volume-slider').value) - 10);
      $('volume-slider').value = v;
      $('volume-label').textContent = `${v}%`;
      invoke('player_set_volume', { volume: v }).catch(() => {});
    } else if (key === 'f' || key === 'F' || code === 'KeyF') {
      prevent();
      toggleFullscreenSafe();
    } else if (key === 'm' || key === 'M' || code === 'KeyM') {
      prevent();
      $('btn-mute')?.click();
    } else if (key === 'h' || key === 'H' || code === 'KeyH') {
      prevent();
      toggleCleanHud();
    } else if (isEscape) {
      prevent();
      let inFullscreen = Boolean(document.fullscreenElement);
      if (!inFullscreen) {
        try {
          const win = window.__TAURI__?.window?.getCurrentWindow?.();
          if (win?.isFullscreen) inFullscreen = Boolean(await win.isFullscreen());
        } catch {}
      }
      if (inFullscreen) {
        if (document.fullscreenElement) {
          document.exitFullscreen().catch(() => {});
        } else {
          try {
            const win = window.__TAURI__?.window?.getCurrentWindow?.();
            if (win?.setFullscreen) await toggleFullscreenSafe();
            else await toggleFullscreenSafe();
          } catch {
            toggleFullscreenSafe();
          }
        }
        return;
      }
      if (document.body.classList.contains('player-clean-hud')) {
        toggleCleanHud(false);
      } else if (state.drawerOpen) {
        toggleDrawer(false);
      } else {
        $('btn-player-back')?.click();
      }
    }
  };
  const handlePlayerKeyUp = (code) => {
    if (code !== 'ArrowRight' || state.currentView !== 'player') return;
    if (state._rightHoldTimer) {
      clearTimeout(state._rightHoldTimer);
      state._rightHoldTimer = null;
      invoke('player_seek_relative', { delta: 10 }).catch(() => {});
    } else if (state._tempBoostActive) {
      state._tempBoostActive = false;
      const restore = state._prevSpeedBeforeBoost || 1.0;
      invoke('player_set_speed', { speed: restore }).catch(() => {});
      if ($('btn-bar-speed')) { $('btn-bar-speed').title = `播放倍速 (${restore}x)`; $('btn-bar-speed').classList.toggle('active', Math.abs(restore - 1.0) > 0.05); }
    }
  };
  window.__solisHandlePlayerKeyDown = handlePlayerKeyDown;
  window.__solisHandlePlayerKeyUp = handlePlayerKeyUp;

  // 键盘快捷键
  window.addEventListener('keydown', async (e) => {
    const target = e.target;
    const active = document.activeElement;
    const isTextInputEl = (el) => {
      if (!el || el.nodeType !== 1) return false;
      if (el.isContentEditable) return true;
      if (el.tagName === 'TEXTAREA') return true;
      if (el.tagName === 'INPUT') {
        const t = String(el.type || 'text').toLowerCase();
        return !['range', 'checkbox', 'radio', 'button', 'submit', 'reset', 'color', 'file'].includes(t);
      }
      return false;
    };
    const isSelectEl = (el) => Boolean(el && el.nodeType === 1 && el.tagName === 'SELECT');
    const inEditable = isTextInputEl(target) || isTextInputEl(active);
    const inSelect = !inEditable && (isSelectEl(target) || isSelectEl(active));
    const isSpace = e.code === 'Space' || e.key === ' ';
    const isEnter = e.code === 'Enter' || e.key === 'Enter';
    const isEscape = e.code === 'Escape' || e.key === 'Escape';
    if (inEditable || inSelect) {
      if (isSpace || isEnter) return;
      if (isEscape) {
        if (typeof target?.blur === 'function') target.blur();
        if (typeof active?.blur === 'function') active.blur();
        if (inEditable && state.currentView !== 'player') {
          const hasModal = Boolean(
            ($('drive-qr-modal') && !$('drive-qr-modal').classList.contains('hidden'))
            || document.querySelector('.modal:not(.hidden), .modal-overlay:not(.hidden), [id$="-modal"]:not(.hidden)')
          );
          if (!hasModal) {
            e.preventDefault();
            return;
          }
        }
      } else {
        return;
      }
    }
    if (state.currentView !== 'player') {
      if (isEscape) {
        e.preventDefault();
        e.stopPropagation();
        if (state.drawerOpen) {
          toggleDrawer(false);
          return;
        }
        const qrModal = $('drive-qr-modal');
        if (qrModal && !qrModal.classList.contains('hidden')) {
          closeDriveQrModal();
          return;
        }
        const openModal = document.querySelector('.modal:not(.hidden), .modal-overlay:not(.hidden), [id$="-modal"]:not(.hidden)');
        if (openModal) {
          const closeBtn = openModal.querySelector('.modal-close, .close-btn, [data-close], [id$="-close"], [id*="close"]');
          if (closeBtn) closeBtn.click();
          else openModal.classList.add('hidden');
          return;
        }
        navigateBackStep();
      }
      return;
    }
    await handlePlayerKeyDown(e.code, e.key, {
      repeat: e.repeat,
      preventDefault: () => e.preventDefault(),
      stopPropagation: () => e.stopPropagation(),
    });
  }, true);

  const ro = new ResizeObserver(() => syncViewportToNative());
  ro.observe($('player-video-canvas') || $('player-viewport'));
  window.addEventListener('resize', () => syncViewportToNative());
}

function toggleCleanHud(force) {
  const next = typeof force === 'boolean'
    ? force
    : !document.body.classList.contains('player-clean-hud');
  document.body.classList.toggle('player-clean-hud', next);
  if (next) {
    clearPlayerHudTimer();
    showToast('已隐藏控制栏，按 H 或 Esc 恢复', 1800);
  } else {
    wakePlayerHud();
  }
  requestAnimationFrame(() => syncViewportToNative());
}

function toggleDrawer(force) {
  state.drawerOpen = typeof force === 'boolean' ? force : !state.drawerOpen;
  $('player-drawer').classList.toggle('open', state.drawerOpen);
  if (state.drawerOpen) {
    clearPlayerHudTimer();
    document.body.classList.remove('player-hud-hidden');
  } else {
    schedulePlayerHudAutoHide();
  }
  requestAnimationFrame(() => syncViewportToNative());
}
function initStep3SettingsTools() {
  const esc = (v) => String(v ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

  function downloadTextFile(filename, text) {
    const blob = new Blob([text || ''], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

    const runtimeInstallProgress = {};
  let runtimeInstallListenerBound = false;
  function updateRuntimeCardProgress(kind) { const container = $('runtime-components-list'); if (!container) return; const prog = runtimeInstallProgress[kind]; const btn = container.querySelector(`[data-install-kind="${kind}"]`); if (btn && prog) { btn.disabled = true; btn.textContent = `安装中 ${Math.round(prog.percent)}%`; } const detailEl = container.querySelector(`[data-runtime-detail="${kind}"]`); if (detailEl && prog?.message) { detailEl.textContent = prog.message; detailEl.style.display = ''; } const wrapEl = container.querySelector(`[data-runtime-progress-wrap="${kind}"]`); const barEl = container.querySelector(`[data-runtime-progress-bar="${kind}"]`); if (wrapEl && barEl) { if (prog) { wrapEl.style.display = ''; barEl.style.width = `${Math.max(0, Math.min(100, prog.percent))}%`; } else { wrapEl.style.display = 'none'; barEl.style.width = '0%'; } } }
  function ensureRuntimeInstallListener() { if (runtimeInstallListenerBound) return; const listen = window.__TAURI__?.event?.listen; if (typeof listen !== 'function') return; runtimeInstallListenerBound = true; listen('runtime-install-progress', (e) => { const payload = e?.payload || {}; const kind = payload.kind; if (!kind) return; const percent = Math.max(0, Math.min(100, Number(payload.percent ?? 0))); const message = String(payload.message || ''); runtimeInstallProgress[kind] = { percent, message }; updateRuntimeCardProgress(kind); if (percent >= 100) { setTimeout(() => { delete runtimeInstallProgress[kind]; refreshRuntimeComponents(); }, 800); } }); }
  async function refreshRuntimeComponents() { ensureRuntimeInstallListener(); const container = $('runtime-components-list'); if (!container) return; const list = await invoke('list_runtime_components'); const items = Array.isArray(list) ? list : []; const unidbgItem = items.find((it) => it.kind === 'unidbg'); const visibleItems = items.filter((it) => it.kind !== 'unidbg'); if (!visibleItems.length) { container.innerHTML = '<div class="muted">暂无运行组件</div>'; return; } container.innerHTML = visibleItems.map((item) => { const kind = item.kind || ''; const prog = runtimeInstallProgress[kind]; const statusCls = item.installed ? 'ok' : (item.required ? 'warn' : 'idle'); const statusText = item.installed ? '已安装' : (item.required ? '缺失(必需)' : '未安装'); const unidbgBadge = (kind === 'jvm' && unidbgItem) ? `<span class="status-badge ${unidbgItem.installed ? 'ok' : 'warn'}" title="${esc(unidbgItem.detail || '')}">含加固壳支持 (Unidbg)${unidbgItem.installed ? '' : ' · 未安装'}</span>` : ''; const detailText = (prog && prog.message) ? prog.message : (item.detail || ''); const btnText = prog ? `安装中 ${Math.round(prog.percent)}%` : (item.installed ? '重装' : '一键安装'); const btnDisabled = prog ? 'disabled' : ''; return `<div class="runtime-card" data-runtime-card="${esc(kind)}"><div class="runtime-card-main"><div class="runtime-card-title-row"><span class="runtime-card-title">${esc(item.name || kind)}</span><span class="status-badge ${statusCls}">${statusText}</span>${item.version ? `<span class="muted">v${esc(item.version)}</span>` : ''}${unidbgBadge}</div><div class="runtime-card-meta">${esc(item.description || '')}</div><div class="runtime-card-detail" data-runtime-detail="${esc(kind)}" style="${detailText ? '' : 'display:none;'}">${esc(detailText)}</div><div class="runtime-progress-track" data-runtime-progress-wrap="${esc(kind)}" style="height:3px;background:rgba(255,255,255,0.1);border-radius:999px;overflow:hidden;margin-top:6px;${prog ? '' : 'display:none;'}"><div data-runtime-progress-bar="${esc(kind)}" style="height:100%;width:${prog ? Math.max(0, Math.min(100, prog.percent)) : 0}%;background:var(--gold,#e0b050);transition:width 0.2s ease;"></div></div></div><div class="runtime-card-actions"><button type="button" class="btn btn-sm" data-install-kind="${esc(kind)}" data-runtime-name="${esc(item.name || kind)}" ${btnDisabled}>${btnText}</button></div></div>`; }).join(''); container.querySelectorAll('[data-install-kind]').forEach((btn) => { btn.addEventListener('click', async () => { const kind = btn.getAttribute('data-install-kind'); const name = btn.getAttribute('data-runtime-name') || kind; const origText = btn.textContent; btn.disabled = true; btn.textContent = '下载安装中...'; showToast(`正在下载安装 ${name}，请稍候...`, 5000); try { const res = await invoke('install_runtime_component', { kind }); delete runtimeInstallProgress[kind]; await refreshRuntimeComponents(); showToast(res?.message || '组件安装完成'); } catch (e) { delete runtimeInstallProgress[kind]; btn.disabled = false; btn.textContent = origText; updateRuntimeCardProgress(kind); showToast(`安装失败: ${e}`, 4500); } }); }); }
  const DRIVE_PROVIDERS = [
    {
      id: 'quark',
      name: '夸克网盘',
      loginUrl: 'https://' + 'pan.quark.cn/',
      hint: '粘贴 pan.quark.cn 完整 Cookie（含 _puus / __pus），保存后同步用于夸克页面和网盘蜘蛛源。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
    },
    {
      id: 'uc',
      name: 'UC 网盘',
      loginUrl: 'https://' + 'drive.uc.cn/',
      tvKey: 'uc_tv',
      hint: '粘贴 drive.uc.cn Cookie，或点击「TV 授权」填写 UC TV Token。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M6.5 18h11a4 4 0 0 0 .7-7.9A5.4 5.4 0 0 0 7.4 8.8 4 4 0 0 0 6.5 18z"/></svg>',
    },
    {
      id: 'baidu',
      name: '百度网盘',
      loginUrl: 'https://' + 'pan.' + 'baidu.com/',
      hint: '粘贴百度网盘完整 Cookie（含 BDUSS / STOKEN）。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/><path d="M9.5 13l1.7 1.7 3.3-3.4" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    },
    {
      id: 'pan115',
      name: '115 网盘',
      loginUrl: 'https://' + '115.com/',
      hint: '粘贴 115 网盘 Cookie（含 UID / CID / SEID / KID）。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M3 9h18"/><path d="M12 12l.8 1.6 1.7.2-1.2 1.2.3 1.7-1.6-.8-1.6.8.3-1.7-1.2-1.2 1.7-.2z" stroke-width="1.2"/></svg>',
    },
    {
      id: 'bilibili',
      name: '哔哩哔哩',
      loginUrl: 'https://' + 'www.bilibili.com/',
      hint: '粘贴 B 站 Cookie（含 SESSDATA / bili_jct / DedeUserID）用于高画质与大会员取流。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="6" width="18" height="13" rx="2.5"/><path d="M8 3l3 3M16 3l-3 3" stroke-linecap="round"/><path d="M10.5 10.5l4 2-4 2v-4z" fill="currentColor" stroke="none"/></svg>',
    },
    {
      id: 'xunlei',
      name: '迅雷云盘',
      loginUrl: 'https://' + 'pan.xunlei.com/',
      hint: '粘贴迅雷云盘 Cookie 或授权 Token。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M13 2L4 14h7l-1 8 10-12h-7l0-8z" stroke-linejoin="round"/></svg>',
    },
    {
      id: 'guangya',
      name: '光鸭云盘',
      loginUrl: 'https://www.guangyapan.com/',
      hint: '粘贴光鸭 / 123 云盘 Cookie 或 Token。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M12 4a8 8 0 0 1 7.4 5M20 4v5h-5M12 20a8 8 0 0 1-7.4-5M4 20v-5h5" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    }, 
    {
      id: '123pan',
      name: '123网盘',
      loginUrl: 'https://www.123pan.com/login',
      hint: '粘贴 123 云盘 Cookie 或 Token。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
      },
    {
      id: 'aliyun',
      name: '阿里云盘',
      loginUrl: 'https://' + 'www.alipan.com/',
      hint: '粘贴阿里云盘 Refresh Token（32位十六进制或 JWT 字符串）或 Cookie。',
      icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
    },
    {
      id: 'tianyi',
      name: '天翼云盘',
     loginUrl: 'https://cloud.189.cn/',
    hint: '粘贴天翼云盘 Cookie 或 Token。',
    icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
  },
  {
    id: 'yidong',
    name: '移动云盘',
    loginUrl: 'https://yun.139.com/',
    hint: '粘贴移动云盘 Cookie 或 Token。',
    icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
  },
  {
    id: 'pikpak',
    name: 'PikPak',
    loginUrl: 'https://mypikpak.com/',
    hint: '粘贴 PikPak Cookie 或 Token。',
    icon: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 8.7 4.2 4.2 0 0 0 7 18z"/></svg>',
  },
];
  let driveCookiesCache = {};
  let activeDriveModal = null;
  let activeQrState = null;

  function stopQrPolling() {
    if (activeQrState?.timer) {
      clearInterval(activeQrState.timer);
      activeQrState.timer = null;
    }
  }

  function closeDriveQrModal() {
    stopQrPolling();
    activeQrState = null;
    const modal = $('drive-qr-modal');
    if (!modal) return;
    modal.classList.add('hidden');
    modal.setAttribute('aria-hidden', 'true');
  }

  async function startQrSession(qrProvider, meta) {
    stopQrPolling();
    const isTv = qrProvider === 'uc_tv';
    if ($('drive-qr-title')) $('drive-qr-title').textContent = isTv ? `${meta.name} · TV 扫码授权` : `${meta.name} · 扫码登录`;
    if ($('drive-qr-hint')) $('drive-qr-hint').textContent = '正在获取二维码...';
    if ($('drive-qr-status')) $('drive-qr-status').textContent = '请稍候...';
    if ($('drive-qr-img')) $('drive-qr-img').src = '';
    if ($('btn-drive-qr-fallback')) $('btn-drive-qr-fallback').textContent = isTv ? '手动粘贴 Token' : '改为网页登录';

    try {
      const startRes = await invoke('drive_qr_start', { provider: qrProvider });
      if (!activeQrState || activeQrState.qrProvider !== qrProvider) return;
      if ($('drive-qr-img')) $('drive-qr-img').src = startRes.qr_image || '';
      if ($('drive-qr-hint')) $('drive-qr-hint').textContent = startRes.hint || '';
      if ($('drive-qr-status')) $('drive-qr-status').textContent = '等待手机扫码确认...';

      const sid = startRes.session_id;
      const pollOnce = async () => {
        if (!activeQrState || activeQrState.sessionId !== sid) return;
        try {
          const p = await invoke('drive_qr_poll', { sessionId: sid });
          if (!activeQrState || activeQrState.sessionId !== sid) return;
          if ($('drive-qr-status')) $('drive-qr-status').textContent = p.message || '';
          if (p.status === 'done') {
            stopQrPolling();
            if (p.save_key === 'quark' && p.value && state.settings) {
              state.settings.quark_cookie = p.value;
              if ($('quark-cookie-input')) $('quark-cookie-input').value = p.value;
            }
            await refreshDriveConfig();
            const onDoneCb = activeQrState?.onSuccess;
          closeDriveQrModal();
            showToast(`${meta.name}${isTv ? ' TV 授权' : ''}成功！`, 3500);
          if (typeof onDoneCb === 'function') setTimeout(() => onDoneCb(), 260);
          } else if (p.status === 'expired' || p.status === 'error') {
            stopQrPolling();
          }
        } catch (err) {
          if ($('drive-qr-status')) $('drive-qr-status').textContent = `状态检查异常: ${err}`;
        }
      };

      activeQrState.sessionId = sid;
      activeQrState.timer = setInterval(pollOnce, 1800);
    } catch (e) {
      if ($('drive-qr-status')) $('drive-qr-status').textContent = `获取二维码失败: ${e}`;
    }
  }

  function openDriveQrModal(qrProvider, meta, onSuccess = null) {
    const modal = $('drive-qr-modal');
    if (!modal) return;
    activeQrState = { qrProvider, meta, sessionId: null, timer: null , onSuccess};
    modal.classList.remove('hidden');
    modal.setAttribute('aria-hidden', 'false');
    startQrSession(qrProvider, meta);
  }
  window.solisDriveAuth = {
    detectProvider(req, errMsg = '') {
      const text = `${req?.route_name || ''} ${req?.url || ''} ${req?.source_name || ''} ${errMsg || ''}`.toLowerCase();
      if (/夸克|夸父|quark/.test(text)) return 'quark';
      if (/\buc\b|优汐|优视|uc网盘|uc原画|uc盘/.test(text)) return 'uc';
      if (/阿里|小雅|aliyun|alipan|aliyundrive/.test(text)) return 'aliyun';
      if (/百度|嘟嘟|baidu/.test(text)) return 'baidu';
      if (/115网盘|115盘|pan115|\b115\b/.test(text)) return 'pan115';
      if (/天翼|189云|cloud189/.test(text)) return 'tianyi';
      if (/移动云|139云|和彩云/.test(text)) return 'yidong';
      if (/123盘|123云盘|123pan/.test(text)) return '123pan';
      if (/迅雷|xunlei|thunder/.test(text)) return 'xunlei';
      if (/pikpak/.test(text)) return 'pikpak';
      return null;
    },
    isAuthError(errMsg = '') {
      return /未扫码|未登录|扫码登录|二次扫码|智能线路|uc_tv|tv授权|token.*失效|重新扫码|stoken|41016|cookie|token|未授权|授权已|登录失效|401|403/i.test(String(errMsg || ''));
    },
    hasCredential(providerId) {
      if (!providerId) return true;
      if (providerId === 'quark') return getSavedDriveValue('quark').length > 0 || String(state.settings?.quark_cookie || '').trim().length > 0;
      if (providerId === 'uc') return getSavedDriveValue('uc').length > 0 || getSavedDriveValue('uc_tv').length > 0;
      return getSavedDriveValue(providerId).length > 0;
    },
    promptLogin(providerId, tipText, onSuccess) {
      const meta = DRIVE_PROVIDERS.find((it) => it.id === providerId);
      if (!meta) return false;
      if (typeof hidePlayerLoadingOverlay === 'function') hidePlayerLoadingOverlay();
      showToast(tipText || `检测到 ${meta.name} 未登录授权，请扫码登录后自动续播`, 4200);
      if (providerId === 'quark' || providerId === 'uc') {
        openDriveQrModal(providerId, meta, onSuccess);
        return true;
      }
      openDriveCookieModal(meta);
      return true;
    },
    async ensureConfiguredForPlayback(req, episodeList) {
      if (!req || req.is_quark || req.source_id === 'live') return false;
      const rawUrl = String(req.url || '').trim().toLowerCase();
      if (/\.(m3u8|mp4|mkv|flv|ts)(\?|$)/i.test(rawUrl) && rawUrl.startsWith('http')) return false;
      const providerId = this.detectProvider(req, '');
      if (!providerId || (providerId !== 'quark' && providerId !== 'uc')) return false;
      if (Object.keys(driveCookiesCache).length === 0) {
        try { await refreshDriveConfig(); } catch (_) {}
      }
      if (this.hasCredential(providerId)) return false;
      const meta = DRIVE_PROVIDERS.find((it) => it.id === providerId);
      return this.promptLogin(
        providerId,
        `检测到 ${meta ? meta.name : providerId} 未配置 Cookie，请扫码授权（成功后自动播放）`,
        () => startPlayback(req, episodeList),
      );
    },
    handlePlaybackAuthError(req, episodeList, errText) {
      const providerId = this.detectProvider(req, errText);
      if (!providerId) return false;
      const authErr = this.isAuthError(errText);
      const routeText = `${req?.route_name || ''} ${errText || ''}`;
      const needsUcTv =
        providerId === 'uc' &&
        (/智能|二次扫码|\btv\b|token|uc_tv/i.test(routeText) ||
          (getSavedDriveValue('uc').length > 0 && getSavedDriveValue('uc_tv').length === 0));
      if (!authErr && !needsUcTv && this.hasCredential(providerId)) return false;
      const meta = DRIVE_PROVIDERS.find((it) => it.id === providerId);
      if (needsUcTv && meta?.tvKey) {
        if (typeof hidePlayerLoadingOverlay === 'function') hidePlayerLoadingOverlay();
        showToast('检测到 UC 智能线路需要 TV 二次扫码授权，请扫码确认（成功后自动续播）', 4500);
        openDriveQrModal(meta.tvKey, meta, () => startPlayback(req, episodeList));
        return true;
      }
      return this.promptLogin(
        providerId,
        `检测到 ${meta ? meta.name : providerId} 未登录或授权已失效，请扫码登录（成功后自动续播）`,
        () => startPlayback(req, episodeList),
      );
    },
  };

  function getSavedDriveValue(key) {
    const v = driveCookiesCache[key];
    return typeof v === 'string' ? v.trim() : ((v && v.cookie) || '').trim();
  }

  function openDriveCookieModal(providerMeta, overrideKey = null) {
    const key = overrideKey || providerMeta.id;
    const isTv = Boolean(overrideKey && overrideKey === providerMeta.tvKey);
    activeDriveModal = { key, meta: providerMeta, isTv };
    const modal = $('drive-cookie-modal');
    if (!modal) return;
    $('drive-modal-title').textContent = isTv ? `${providerMeta.name} · TV Token 授权` : `${providerMeta.name} · 手动 Cookie`;
    $('drive-modal-hint').textContent = isTv
      ? '粘贴 UC TV 客户端 Refresh Token 或认证凭据（保存于 uc_tv），保存后可一键切换为「TV 已授权」。'
      : providerMeta.hint;
    if ($('drive-modal-login-url')) $('drive-modal-login-url').value = providerMeta.loginUrl;
    if ($('drive-modal-input')) $('drive-modal-input').value = getSavedDriveValue(key);
    if ($('btn-drive-modal-login')) $('btn-drive-modal-login').classList.toggle('hidden', isTv);
    modal.classList.remove('hidden');
    modal.setAttribute('aria-hidden', 'false');
    setTimeout(() => $('drive-modal-input')?.focus(), 50);
  }

  function closeDriveCookieModal() {
    const modal = $('drive-cookie-modal');
    if (!modal) return;
    modal.classList.add('hidden');
    modal.setAttribute('aria-hidden', 'true');
    activeDriveModal = null;
  }

  function renderDriveAccountsList() {
    const container = $('drive-accounts-list');
    if (!container) return;
    container.innerHTML = DRIVE_PROVIDERS.map((p) => {
      const configured = getSavedDriveValue(p.id).length > 0;
      const tvConfigured = p.tvKey ? getSavedDriveValue(p.tvKey).length > 0 : false;
      return `
        <div class="drive-account-row">
          <div class="drive-row-left">
            <span class="drive-row-icon">${p.icon}</span>
            <span class="drive-row-name">${esc(p.name)}</span>
            <span class="drive-dot ${configured ? 'ok' : 'off'}" title="${configured ? '已配置' : '未配置'}"></span>
          </div>
          <div class="drive-row-actions">
            ${configured
              ? `<button type="button" class="drive-action-link" data-drive-logout="${esc(p.id)}" data-drive-name="${esc(p.name)}">退出</button>`
              : ''}
            ${p.tvKey
              ? `<button type="button" class="${tvConfigured ? 'drive-action-link' : 'drive-action-pill'}" data-drive-tv="${esc(p.id)}">${tvConfigured ? 'TV 已授权' : 'TV 授权'}</button>`
              : ''}
            <button type="button" class="${configured ? 'drive-action-link' : 'drive-action-pill'}" data-drive-login="${esc(p.id)}">${configured ? '重登' : '登录'}</button>
            <button type="button" class="drive-action-link" data-drive-manual="${esc(p.id)}">手动 Cookie</button>
          </div>
        </div>
      `;
    }).join('');

    container.querySelectorAll('[data-drive-logout]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const provider = btn.getAttribute('data-drive-logout');
        const name = btn.getAttribute('data-drive-name') || provider;
        try {
          await invoke('save_drive_cookie', { provider, cookie: '' });
          if (provider === 'quark' && state.settings) {
            state.settings.quark_cookie = '';
            if ($('quark-cookie-input')) $('quark-cookie-input').value = '';
          }
          await refreshDriveConfig();
          showToast(`已清除 ${name} 凭据`);
        } catch (e) {
          showToast(`清除失败: ${e}`);
        }
      });
    });

    container.querySelectorAll('[data-drive-tv]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const meta = DRIVE_PROVIDERS.find((it) => it.id === btn.getAttribute('data-drive-tv'));
        if (meta && meta.tvKey) openDriveQrModal(meta.tvKey, meta);
      });
    });

    container.querySelectorAll('[data-drive-login]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const meta = DRIVE_PROVIDERS.find((it) => it.id === btn.getAttribute('data-drive-login'));
        if (!meta) return;
        if (meta.id === 'quark' || meta.id === 'uc') {
          openDriveQrModal(meta.id, meta);
          return;
        }
        try {
          const msg = await invoke('open_drive_login_window', { provider: meta.id, loginUrl: meta.loginUrl });
          showToast(msg || `已打开 ${meta.name} 登录窗口，登录成功后自动保存`, 4500);
        } catch (e) {
          showToast(`打开登录窗口失败: ${e}`);
        }
      });
    });

    container.querySelectorAll('[data-drive-manual]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const meta = DRIVE_PROVIDERS.find((it) => it.id === btn.getAttribute('data-drive-manual'));
        if (meta) openDriveCookieModal(meta);
      });
    });
  }

  async function refreshDriveConfig() {
    const res = await invoke('get_drive_cookies');
    if (Array.isArray(res)) {
      driveCookiesCache = {};
      res.forEach((it) => { if (it && it.provider) driveCookiesCache[it.provider] = it; });
    } else if (res && typeof res === 'object') {
      driveCookiesCache = res.cookies && typeof res.cookies === 'object' ? res.cookies : res;
    } else {
      driveCookiesCache = {};
    }
    renderDriveAccountsList();
  }

  $('btn-refresh-runtimes')?.addEventListener('click', () => {
    refreshRuntimeComponents().catch((e) => showToast(`刷新运行组件失败: ${e}`));
  });

  $('btn-bind-bridge')?.addEventListener('click', async () => {
    try {
      const kind = $('rt-kind-select')?.value || '';
      const bridgeUrl = ($('rt-bridge-url')?.value || '').trim();
      await invoke('register_runtime_bridge', { kind, bridgeUrl });
      await refreshRuntimeComponents();
      showToast('Bridge 绑定已更新');
    } catch (e) {
      showToast(`绑定 Bridge 失败: ${e}`);
    }
  });

  $('drive-qr-backdrop')?.addEventListener('click', closeDriveQrModal);
  $('btn-close-drive-qr')?.addEventListener('click', closeDriveQrModal);
  $('btn-drive-qr-refresh')?.addEventListener('click', () => {
    if (activeQrState) startQrSession(activeQrState.qrProvider, activeQrState.meta);
  });
  $('btn-drive-qr-fallback')?.addEventListener('click', async () => {
    if (!activeQrState) return;
    const { qrProvider, meta } = activeQrState;
    closeDriveQrModal();
    if (qrProvider === 'uc_tv') {
      openDriveCookieModal(meta, meta.tvKey);
      return;
    }
    try {
      const msg = await invoke('open_drive_login_window', { provider: meta.id, loginUrl: meta.loginUrl });
      showToast(msg || `已打开 ${meta.name} 登录窗口`, 4000);
    } catch (e) {
      showToast(`打开登录窗口失败: ${e}`);
    }
  });

  listenEvent('drive-cookie-updated', async (ev) => {
    const provider = ev?.payload?.provider || '';
    await refreshDriveConfig();
    if (provider === 'quark') {
      const s = await invoke('get_settings').catch(() => null);
      if (s && state.settings) {
        state.settings.quark_cookie = s.quark_cookie || '';
        if ($('quark-cookie-input')) $('quark-cookie-input').value = state.settings.quark_cookie;
      }
    }
    const meta = DRIVE_PROVIDERS.find((it) => it.id === provider);
    showToast(`${meta ? meta.name : provider} 登录成功，凭据已自动保存！`, 3800);
  });

  $('drive-modal-backdrop')?.addEventListener('click', closeDriveCookieModal);
  $('btn-close-drive-modal')?.addEventListener('click', closeDriveCookieModal);
  $('btn-drive-modal-login')?.addEventListener('click', async () => {
    if (!activeDriveModal) return;
    const loginUrl = ($('drive-modal-login-url')?.value || '').trim() || activeDriveModal.meta.loginUrl;
    try {
      await invoke('open_drive_login_window', { provider: activeDriveModal.meta.id, loginUrl });
      showToast(`已打开 ${activeDriveModal.meta.name} 登录窗口`);
    } catch (e) {
      showToast(`打开登录窗口失败: ${e}`);
    }
  });
  $('btn-drive-modal-clear')?.addEventListener('click', () => {
    if ($('drive-modal-input')) $('drive-modal-input').value = '';
  });
  $('btn-drive-modal-save')?.addEventListener('click', async () => {
    if (!activeDriveModal) return;
    const { key, meta, isTv } = activeDriveModal;
    const cookie = ($('drive-modal-input')?.value || '').trim();
    try {
      await invoke('save_drive_cookie', { provider: key, cookie });
      if (key === 'quark' && state.settings) {
        state.settings.quark_cookie = cookie;
        if ($('quark-cookie-input')) $('quark-cookie-input').value = cookie;
      }
      await refreshDriveConfig();
      closeDriveCookieModal();
      showToast(cookie ? `${meta.name}${isTv ? ' TV Token' : ' Cookie'} 已保存` : `已清空 ${meta.name} 凭据`);
    } catch (e) {
      showToast(`保存失败: ${e}`);
    }
  });

  $('btn-export-logs')?.addEventListener('click', async () => {
    try {
      const res = await invoke('export_app_logs');
      downloadTextFile('SolisReel-runtime.log', res?.content || '');
      if ($('tools-status-msg')) {
        $('tools-status-msg').textContent = `日志已导出: ${res?.path || res?.file_path || '本地'}（${res?.lines ?? res?.line_count ?? 0} 行）`;
      }
      showToast('运行日志已导出');
    } catch (e) {
      showToast(`导出日志失败: ${e}`);
    }
  });

  $('btn-export-backup')?.addEventListener('click', async () => {
    try {
      const res = await invoke('export_backup_json');
      downloadTextFile('SolisReel-backup.json', res?.content || '');
      if ($('tools-status-msg')) {
        $('tools-status-msg').textContent = `备份已导出: ${res?.path || res?.file_path || '本地'}`;
      }
      showToast('配置备份已导出');
    } catch (e) {
      showToast(`导出备份失败: ${e}`);
    }
  });

  $('btn-import-backup-file')?.addEventListener('click', () => {
    $('backup-file-input')?.click();
  });

  $('backup-file-input')?.addEventListener('change', async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const raw = await file.text();
      await invoke('import_backup_json', { raw });
      state.settings = await invoke('get_settings');
      applyTheme(state.settings.theme);
      syncSettingsForm();
      await refreshSources();
      await refreshDriveConfig().catch(() => {});
      showToast('备份恢复成功');
    } catch (err) {
      showToast(`导入备份失败: ${err}`);
    } finally {
      e.target.value = '';
    }
  });

  listenEvent('runtime-components-updated', () => {
    refreshRuntimeComponents().catch(() => {});
  });
  refreshRuntimeComponents().catch(() => {});
  refreshDriveConfig().catch(() => {});
}
// Step 6
const VISUAL_LS_KEYS = {
  theme: 'solis_desktop_theme',
  fontScale: 'solis_desktop_font_scale',
  prismTheme: 'solis_desktop_prism_theme',
  bgData: 'solis_desktop_bg_data',
  bgAlpha: 'solis_desktop_bg_alpha',
};

function applySolisFontScale(rawScale, persist = false) {
  const scale = Math.min(165, Math.max(85, Math.round(Number(rawScale || 100))));
  const root = document.documentElement;
  root.style.setProperty('--ui-font-scale', String(scale / 100));
  root.style.fontSize = `${((16 * scale) / 100).toFixed(2)}px`;
  if ($('set-font-scale')) $('set-font-scale').value = String(scale);
  if ($('set-font-scale-val')) $('set-font-scale-val').textContent = `${scale}%`;
  if (persist) {
    try { localStorage.setItem(VISUAL_LS_KEYS.fontScale, String(scale)); } catch {}
  }
  return scale;
}

function applyAllVisualSettings(s = {}) {
 const root = document.documentElement;
 const savedPrism = (localStorage.getItem(VISUAL_LS_KEYS.prismTheme) || '').trim();
 const savedTheme = (localStorage.getItem(VISUAL_LS_KEYS.theme) || '').trim();
 const effectiveTheme = savedTheme || s.theme || 'dark';
 const theme = effectiveTheme === 'system'
 ? (window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark')
 : effectiveTheme;
 root.dataset.theme = theme;
 root.dataset.uiStyle = s.ui_style || 'glass';
 const storedScale = localStorage.getItem(VISUAL_LS_KEYS.fontScale);
 applySolisFontScale(storedScale !== null ? Number(storedScale) : Number(s.font_scale || 100), false);
 if (s.text_color_preset && s.text_color_preset !== 'auto') {
 root.dataset.textColor = s.text_color_preset;
 } else {
 delete root.dataset.textColor;
 }
 if (savedPrism && typeof window.__reapplyPrismStateIfActive === 'function') {
   window.__reapplyPrismStateIfActive();
 }
 $('home-search-bar')?.classList.toggle('hidden', s.show_home_search === false);
const cols = Number(s.poster_columns ?? 6);
if (cols >= 4 && cols <= 8) {
root.style.setProperty('--poster-cols', String(cols));
} else {
root.style.removeProperty('--poster-cols');
}
root.dataset.posterSize = s.poster_size || 'standard';
root.dataset.posterStyle = s.poster_style || 'rounded';
const btns = s.player_buttons || {};
const isBtnVisible = (key) => btns[key] !== false;
document.querySelectorAll('[data-btn-group]').forEach((el) => {
const key = el.dataset.btnGroup;
if (key) el.style.display = isBtnVisible(key) ? '' : 'none';
});
const btnIdMap = {
'btn-prev-ep': 'prev_next',
'btn-next-ep': 'prev_next',
'btn-skip-intro': 'skip_intro_outro',
'btn-skip-outro': 'skip_intro_outro',
'speed-select': 'speed',
'btn-speed': 'speed',
'volume-slider': 'volume_boost',
'btn-volume': 'volume_boost',
'btn-audio-track': 'tracks',
'btn-sub-track': 'tracks',
'btn-toggle-drawer': 'drawer',
'hud-telemetry': 'telemetry',
'btn-fullscreen': 'fullscreen',
'btn-clean-hud': 'clean_hud',
};
Object.entries(btnIdMap).forEach(([id, key]) => {
const el = $(id);
if (el) el.style.display = isBtnVisible(key) ? '' : 'none';
});
}
function initStep6AppearanceAndSettings() {
// 1. 6-tab switching
const tabs = document.querySelectorAll('.settings-tab');
tabs.forEach((tab) => {
tab.addEventListener('click', () => {
const target = tab.dataset.settingsTab || tab.dataset.tab;
activateSettingsTab(target, true);
});
});

// 2. Home top search bar -> global search
$('home-search-bar')?.addEventListener('submit', (e) => {
e.preventDefault();
const q = $('home-search-input')?.value?.trim() || '';
runGlobalSearch(q);
});

// 3. Collect & populate settings
const collectFormSettings = () => {
const base = { ...(state.settings || {}) };
const playerButtons = { ...(base.player_buttons || {}) };
document.querySelectorAll('[data-player-btn]').forEach((cb) => {
const key = cb.dataset.playerBtn;
if (key) playerButtons[key] = Boolean(cb.checked);
});
const renderMode = $('set-render-mode')?.value ?? base.render_mode ?? 'adaptive';
let interp = base.interpolation_240hz;
if (renderMode === 'adaptive' || renderMode === 'quality') interp = true;
else if (renderMode === 'balanced') interp = false;
const merged = {
...base,
theme: $('set-theme')?.value ?? base.theme ?? 'dark',
ui_style: $('set-ui-style')?.value ?? base.ui_style ?? 'glass',
font_scale: Number($('set-font-scale')?.value ?? base.font_scale ?? 100),
text_color_preset: $('set-text-color')?.value ?? base.text_color_preset ?? 'auto',
show_home_search: $('set-show-home-search') ? Boolean($('set-show-home-search').checked) : (base.show_home_search !== false),
poster_columns: Number($('set-poster-cols')?.value ?? base.poster_columns ?? 6),
poster_size: $('set-poster-size')?.value ?? base.poster_size ?? 'standard',
poster_style: $('set-poster-style')?.value ?? base.poster_style ?? 'rounded',
pagination_mode: $('set-pagination-mode')?.value ?? base.pagination_mode ?? 'button',
render_mode: renderMode,
interpolation_240hz: interp,
default_volume: Number($('set-default-volume')?.value ?? base.default_volume ?? 80),
default_speed: Number($('set-default-speed')?.value ?? base.default_speed ?? 1),
auto_resume: $('set-auto-resume') ? Boolean($('set-auto-resume').checked) : Boolean(base.auto_resume),
default_aspect_mode: $('set-default-aspect')?.value || base.default_aspect_mode || 'auto',
prevent_sleep: $('set-prevent-sleep') ? Boolean($('set-prevent-sleep').checked) : (base.prevent_sleep !== false),
external_player_path: ($('set-external-player')?.value || '').trim(),
boss_key_enabled: $('set-boss-key') ? Boolean($('set-boss-key').checked) : (base.boss_key_enabled !== false),
blocked_keywords: ($('set-blocked-keywords')?.value || '').trim(),
live_user_agent: ($('set-live-ua')?.value || '').trim(),
player_buttons: playerButtons,
};
const timeoutEl = $('set-search-timeout');
if (timeoutEl) {
const tVal = Number(timeoutEl.value);
if ('search_timeout_secs' in base) merged.search_timeout_secs = tVal;
else merged.search_timeout_ms = tVal;
}
return merged;
};

const populateForm = (s = {}) => {
const savedStdTheme = (localStorage.getItem(VISUAL_LS_KEYS.theme) || '').trim();
if ($('set-theme')) $('set-theme').value = savedStdTheme || s.theme || 'dark';
if ($('set-ui-style')) $('set-ui-style').value = s.ui_style || 'glass';
const storedScale = localStorage.getItem(VISUAL_LS_KEYS.fontScale);
const scale = applySolisFontScale(storedScale !== null ? Number(storedScale) : Number(s.font_scale || 100), false);
if ($('set-font-scale')) $('set-font-scale').value = String(scale);
if ($('set-font-scale-val')) $('set-font-scale-val').textContent = `${scale}%`;
if ($('set-text-color')) $('set-text-color').value = s.text_color_preset || 'auto';
if ($('set-show-home-search')) $('set-show-home-search').checked = s.show_home_search !== false;
if ($('set-poster-cols')) $('set-poster-cols').value = String(s.poster_columns ?? 6);
if ($('set-poster-size')) $('set-poster-size').value = s.poster_size || 'standard';
if ($('set-poster-style')) $('set-poster-style').value = s.poster_style || 'rounded';
if ($('set-pagination-mode')) $('set-pagination-mode').value = s.pagination_mode || 'button';
if ($('set-render-mode')) $('set-render-mode').value = s.render_mode || 'adaptive';
if ($('set-default-volume')) $('set-default-volume').value = String(s.default_volume ?? 80);
if ($('set-default-speed')) $('set-default-speed').value = String(s.default_speed ?? 1);
if ($('set-search-timeout')) $('set-search-timeout').value = String(s.search_timeout_secs ?? s.search_timeout_ms ?? 8000);
if ($('set-auto-resume')) $('set-auto-resume').checked = Boolean(s.auto_resume);
if ($('set-default-aspect')) $('set-default-aspect').value = s.default_aspect_mode || 'auto';
if ($('set-prevent-sleep')) $('set-prevent-sleep').checked = s.prevent_sleep !== false;
if ($('set-external-player')) $('set-external-player').value = s.external_player_path || '';
if ($('set-boss-key')) $('set-boss-key').checked = s.boss_key_enabled !== false;
if ($('set-blocked-keywords')) $('set-blocked-keywords').value = s.blocked_keywords || '';
if ($('set-live-ua')) $('set-live-ua').value = s.live_user_agent || '';
document.querySelectorAll('#drawer-aspect-pills [data-aspect]').forEach((b) => {
  b.classList.toggle('active', b.dataset.aspect === (s.default_aspect_mode || 'auto'));
});
const btns = s.player_buttons || {};
document.querySelectorAll('[data-player-btn]').forEach((cb) => {
const key = cb.dataset.playerBtn;
if (key) cb.checked = btns[key] !== false;
});
};

state.windowPrefs = { mode: 'remember', width: 1360, height: 840, maximized: false };
state.windowPrefsFormDirty = false;

const syncWindowSizeInputsState = () => {
  const mode = $('set-win-size-mode')?.value || 'remember';
  const isMax = mode === 'maximized';
  if ($('set-win-width')) $('set-win-width').disabled = isMax;
  if ($('set-win-height')) $('set-win-height').disabled = isMax;
  if ($('set-win-size-preset')) $('set-win-size-preset').disabled = isMax;
};

const populateWindowSizeForm = (prefs = {}) => {
  const mode = prefs.mode || 'remember';
  const width = Math.min(7680, Math.max(640, Math.round(Number(prefs.width || 1360))));
  const height = Math.min(4320, Math.max(480, Math.round(Number(prefs.height || 840))));
  state.windowPrefs = { mode, width, height, maximized: Boolean(prefs.maximized) };
  state.windowPrefsFormDirty = false;
  if ($('set-win-size-mode')) $('set-win-size-mode').value = mode;
  if ($('set-win-width')) $('set-win-width').value = String(width);
  if ($('set-win-height')) $('set-win-height').value = String(height);
  if ($('set-win-size-preset')) {
    const key = `${width}x${height}`;
    const hasOpt = Array.from($('set-win-size-preset').options).some((o) => o.value === key);
    $('set-win-size-preset').value = hasOpt ? key : '';
  }
  syncWindowSizeInputsState();
};

const collectWindowSizeForm = () => {
  const prev = state.windowPrefs || { mode: 'remember', width: 1360, height: 840, maximized: false };
  const mode = $('set-win-size-mode')?.value || prev.mode || 'remember';
  const rawW = Number($('set-win-width')?.value || prev.width || 1360);
  const rawH = Number($('set-win-height')?.value || prev.height || 840);
  const width = Math.min(7680, Math.max(640, Number.isFinite(rawW) ? Math.round(rawW) : 1360));
  const height = Math.min(4320, Math.max(480, Number.isFinite(rawH) ? Math.round(rawH) : 840));
  return {
    mode,
    width,
    height,
    maximized: mode === 'maximized' ? true : (mode === 'custom' ? false : Boolean(prev.maximized)),
  };
};

invoke('get_desktop_window_prefs').then((prefs) => {
  if (prefs) populateWindowSizeForm(prefs);
}).catch(() => {});

listenEvent('desktop-window-size-changed', (ev) => {
  const p = ev?.payload;
  if (!p) return;
  if (!state.windowPrefsFormDirty && ($('set-win-size-mode')?.value || 'remember') === 'remember') {
    populateWindowSizeForm(p);
  }
});

$('set-win-size-mode')?.addEventListener('change', () => {
  state.windowPrefsFormDirty = true;
  syncWindowSizeInputsState();
});
[$('set-win-width'), $('set-win-height')].forEach((el) => {
  el?.addEventListener('input', () => {
    state.windowPrefsFormDirty = true;
    if ($('set-win-size-preset')) {
      const key = `${Number($('set-win-width')?.value || 0)}x${Number($('set-win-height')?.value || 0)}`;
      const hasOpt = Array.from($('set-win-size-preset').options).some((o) => o.value === key);
      $('set-win-size-preset').value = hasOpt ? key : '';
    }
  });
});
$('set-win-size-preset')?.addEventListener('change', (e) => {
  const val = String(e.target?.value || '');
  const parts = val.split('x');
  if (parts.length === 2) {
    const w = Number(parts[0]);
    const h = Number(parts[1]);
    if (w >= 640 && h >= 480) {
      if ($('set-win-width')) $('set-win-width').value = String(w);
      if ($('set-win-height')) $('set-win-height').value = String(h);
      if ($('set-win-size-mode')?.value === 'maximized') {
        $('set-win-size-mode').value = 'custom';
      }
      state.windowPrefsFormDirty = true;
      syncWindowSizeInputsState();
    }
  }
});
$('btn-win-size-current')?.addEventListener('click', async () => {
  try {
    const cur = await invoke('get_current_window_size');
    if (cur) {
      if ($('set-win-width')) $('set-win-width').value = String(cur.width || 1360);
      if ($('set-win-height')) $('set-win-height').value = String(cur.height || 840);
      if ($('set-win-size-preset')) {
        const key = `${cur.width}x${cur.height}`;
        const hasOpt = Array.from($('set-win-size-preset').options).some((o) => o.value === key);
        $('set-win-size-preset').value = hasOpt ? key : '';
      }
      state.windowPrefsFormDirty = true;
      showToast(`已读取当前窗口尺寸：${cur.width} × ${cur.height}`);
    }
  } catch (err) {
    showToast(`读取窗口尺寸失败: ${err}`);
  }
});

invoke('get_settings').then((s) => {
if (!s) return;
const savedStdTheme = (localStorage.getItem(VISUAL_LS_KEYS.theme) || '').trim();
const savedScale = localStorage.getItem(VISUAL_LS_KEYS.fontScale);
if (savedStdTheme) s.theme = savedStdTheme;
if (savedScale !== null && Number.isFinite(Number(savedScale))) {
  s.font_scale = Math.min(165, Math.max(85, Number(savedScale)));
}
state.settings = s;
populateForm(s);
applyAllVisualSettings(s);
}).catch(() => {});

invoke('get_app_version').then((ver) => {
  const vStr = ver ? (String(ver).startsWith('v') ? String(ver) : `v${ver}`) : ''; if (vStr) { document.querySelectorAll('.solis-version-text').forEach((el) => { el.textContent = vStr; }); const aboutVer = $('solisAboutCard')?.querySelector('.solis-version-text'); if (aboutVer) aboutVer.textContent = vStr; } const badge = $('app-version-badge');
  if (badge && ver) badge.textContent = `SolisReel 曜影 ${ver}`;
}).catch(() => {});

// Live preview
$('set-font-scale')?.addEventListener('input', (e) => {
  const scale = applySolisFontScale(e.target.value, true);
  if (state.settings) state.settings.font_scale = scale;
});

$('set-theme')?.addEventListener('change', () => {
  const chosen = $('set-theme')?.value || 'dark';
  try { localStorage.setItem(VISUAL_LS_KEYS.theme, chosen); } catch {}
  if (typeof window.__clearPrismThemeOverride === 'function') {
    window.__clearPrismThemeOverride();
  }
  applyAllVisualSettings(collectFormSettings());
});

const previewIds = ['set-ui-style', 'set-text-color', 'set-show-home-search', 'set-poster-cols', 'set-poster-size', 'set-poster-style'];
previewIds.forEach((id) => {
$(id)?.addEventListener('change', () => applyAllVisualSettings(collectFormSettings()));
});
document.querySelectorAll('[data-player-btn]').forEach((cb) => {
cb.addEventListener('change', () => applyAllVisualSettings(collectFormSettings()));
});

// Unified save
const saveAll = async () => {
const merged = collectFormSettings();
const winPrefs = collectWindowSizeForm();
const prevWin = state.windowPrefs || {};
const applyResize = Boolean(
  state.windowPrefsFormDirty
  || winPrefs.mode !== prevWin.mode
  || winPrefs.width !== prevWin.width
  || winPrefs.height !== prevWin.height
);
try {
const savedSettings = await invoke('save_settings', { settings: merged });
state.settings = savedSettings || merged;
applyAllVisualSettings(state.settings);
const savedWin = await invoke('save_desktop_window_prefs', { prefs: winPrefs, applyResize });
if (savedWin) populateWindowSizeForm(savedWin);
showToast('全部设置已保存并生效');
} catch (e) {
showToast(`保存设置失败: ${e}`);
}
};
document.querySelectorAll('.btn-save-all-settings').forEach((btn) => {
btn.addEventListener('click', saveAll);
});
$('btn-save-settings')?.addEventListener('click', saveAll);

// 4. Infinite scroll pagination
let scrollLock = false;
window.addEventListener('scroll', () => {
if (state.settings?.pagination_mode !== 'infinite' || scrollLock) return;
if (state.currentView && state.currentView !== 'home') return;
const doc = document.documentElement;
const top = window.scrollY || doc.scrollTop || 0;
const h = window.innerHeight || doc.clientHeight || 0;
if (doc.scrollHeight > 0 && top + h >= doc.scrollHeight - 180) {
const nextBtn = $('btn-next-page') || $('home-next-page') || document.querySelector('[data-action="next-page"], .btn-next-page');
if (nextBtn && !nextBtn.disabled && nextBtn.offsetParent !== null) {
scrollLock = true;
nextBtn.click();
setTimeout(() => { scrollLock = false; }, 1000);
}
}
}, { passive: true });
}
function initDriveAutoRefresh() {
  window.addEventListener('focus', () => {
    if (typeof refreshDriveConfig === 'function') refreshDriveConfig().catch(() => {});
  });
}
function initMisaPlayerControls() {
  const wake = () => { if (typeof wakePlayerHud === 'function') wakePlayerHud(); };
  $('btn-bar-prev')?.addEventListener('click', () => { wake(); playPrevEpisode(); });
  $('btn-bar-play')?.addEventListener('click', () => { wake(); invoke('player_toggle_pause').catch(() => {}); });
  $('btn-bar-next')?.addEventListener('click', () => { wake(); playNextEpisode(); });
  $('btn-center-prev')?.addEventListener('click', () => { wake(); if (typeof playPrevEpisode === 'function') playPrevEpisode(); else $('btn-prev-ep')?.click(); });
  $('btn-center-play')?.addEventListener('click', () => { wake(); if ($('btn-play-pause')) $('btn-play-pause').click(); else invoke('player_toggle_pause').catch(() => {}); });
  $('btn-center-next')?.addEventListener('click', () => { wake(); if (typeof playNextEpisode === 'function') playNextEpisode(); else $('btn-next-ep')?.click(); });
  $('btn-player-reload')?.addEventListener('click', () => { wake(); if (typeof reloadCurrentPlayback === 'function') reloadCurrentPlayback(); });
  (() => { if (!document.getElementById('sr-player-bar-3col-style')) { const s = document.createElement('style'); s.id = 'sr-player-bar-3col-style'; s.textContent = `.player-icon-bar { display: flex !important; justify-content: space-between !important; align-items: center !important; width: 100% !important; gap: 10px !important; flex-wrap: nowrap !important; } .player-bar-left { display: flex; align-items: center; gap: 6px; justify-content: flex-start; flex: 0 0 auto; } .player-bar-right { display: flex; align-items: center; gap: 6px; justify-content: flex-end; flex: 1 1 auto; min-width: 0; overflow-x: auto; scrollbar-width: none; } .player-bar-right::-webkit-scrollbar { display: none; } .sr-player-loading-overlay { position: absolute; inset: 0; display: none; flex-direction: column; align-items: center; justify-content: center; gap: 14px; background: rgba(6, 9, 15, 0.58); backdrop-filter: blur(4px); z-index: 28; pointer-events: none; color: #f8fafc; } .sr-player-loading-spinner { width: 44px; height: 44px; border-radius: 999px; border: 3px solid rgba(255, 255, 255, 0.22); border-top-color: #38bdf8; animation: sr-spin 0.85s linear infinite; } @keyframes sr-spin { to { transform: rotate(360deg); } } .sr-player-loading-text { font-size: 14px; font-weight: 600; letter-spacing: 0.02em; color: rgba(248, 250, 252, 0.94); text-shadow: 0 2px 8px rgba(0,0,0,0.65); } .sr-player-error-card { position: absolute; top: 50%; left: 50%; transform: translate(-50%, -50%); display: none; flex-direction: column; align-items: center; text-align: center; gap: 12px; width: min(440px, calc(100% - 32px)); padding: 24px 22px; border-radius: 18px; background: rgba(15, 23, 42, 0.92); border: 1px solid rgba(248, 113, 113, 0.42); box-shadow: 0 20px 50px rgba(0, 0, 0, 0.55); backdrop-filter: blur(12px); z-index: 35; pointer-events: auto; color: #f8fafc; } .sr-player-error-badge { font-size: 13px; font-weight: 700; color: #fca5a5; letter-spacing: 0.04em; } .sr-player-error-title { font-size: 18px; font-weight: 700; color: #ffffff; } .sr-player-error-reason { font-size: 13px; line-height: 1.55; color: rgba(226, 232, 240, 0.88); word-break: break-word; } .sr-player-error-actions { display: flex; align-items: center; justify-content: center; gap: 12px; margin-top: 6px; } .sr-player-error-btn { height: 36px; padding: 0 18px; border-radius: 999px; border: 1px solid rgba(255,255,255,0.18); background: rgba(255,255,255,0.1); color: #f8fafc; font-size: 13px; font-weight: 600; cursor: pointer; } .sr-player-error-btn.primary { background: #0ea5e9; border-color: #38bdf8; color: #ffffff; }`; document.head.appendChild(s); } const bar = document.querySelector('.player-icon-bar'); if (bar) { const btnRefresh = $('btn-bar-refresh') || $('btn-player-reload'); const btnVolume = $('btn-bar-volume') || $('btn-bar-vol') || bar.querySelector('[id*="vol"], [title*="音量"], [aria-label*="音量"]'); const btnPrev = $('btn-bar-prev'); const btnPlay = $('btn-bar-play'); const btnNext = $('btn-bar-next'); $('sr-center-transport')?.remove(); const leftGroup = document.createElement('div'); leftGroup.className = 'player-bar-left'; const rightGroup = document.createElement('div'); rightGroup.className = 'player-bar-right'; const leftBtns = [btnRefresh, btnVolume].filter(Boolean); leftBtns.forEach(el => leftGroup.appendChild(el)); const excluded = new Set([btnPrev, btnPlay, btnNext, ...leftBtns].filter(Boolean)); Array.from(bar.children).forEach(el => { if (!excluded.has(el)) rightGroup.appendChild(el); }); bar.innerHTML = ''; bar.append(leftGroup, rightGroup); } window.ensurePlayerStatusOverlays = () => { const host = $('player-viewport') || $('view-player'); if (!host) return { loading: null, error: null }; let loading = $('sr-player-loading-overlay'); if (!loading) { loading = document.createElement('div'); loading.id = 'sr-player-loading-overlay'; loading.className = 'sr-player-loading-overlay'; loading.innerHTML = '<div class="sr-player-loading-spinner"></div><div id="sr-player-loading-text" class="sr-player-loading-text">正在解析/加载视频...</div>'; host.appendChild(loading); } let error = $('sr-player-error-card'); if (!error) { error = document.createElement('div'); error.id = 'sr-player-error-card'; error.className = 'sr-player-error-card'; error.innerHTML = '<div class="sr-player-error-badge">播放异常</div><div class="sr-player-error-title">视频加载失败</div><div id="sr-player-error-reason" class="sr-player-error-reason">请检查网络连接或切换线路重试</div><div class="sr-player-error-actions"><button id="sr-btn-retry-play" class="sr-player-error-btn primary" type="button">重试播放</button><button id="sr-btn-error-back" class="sr-player-error-btn" type="button">返回</button></div>'; host.appendChild(error); $('sr-btn-retry-play')?.addEventListener('click', () => { hidePlayerErrorCard(); showPlayerLoadingOverlay('正在重试播放...'); if (state.playerContext?.req && typeof startPlayback === 'function') { startPlayback(state.playerContext.req, state.playerContext.episodeList || []); } else if (typeof reloadCurrentPlayback === 'function') { reloadCurrentPlayback(); } }); $('sr-btn-error-back')?.addEventListener('click', () => { hidePlayerErrorCard(); hidePlayerLoadingOverlay(); if ($('btn-player-back')) $('btn-player-back').click(); else if (typeof exitPlayerVisualMode === 'function') { exitPlayerVisualMode(); switchView('home'); } }); } return { loading, error }; }; window.showPlayerLoadingOverlay = (text = '正在解析/加载视频...') => { const { loading, error } = ensurePlayerStatusOverlays(); if (error) error.style.display = 'none'; const textEl = $('sr-player-loading-text'); if (textEl) textEl.textContent = text; if (loading) loading.style.display = 'flex'; syncViewportToNative(); }; window.hidePlayerLoadingOverlay = () => { const loading = $('sr-player-loading-overlay'); if (loading) loading.style.display = 'none'; if (state.currentView === 'player' && !isPlayerStatusOverlayVisible()) syncViewportToNative(); }; window.showPlayerErrorCard = (reason = '播放遇到未知错误，请重试或返回') => { const loading = $('sr-player-loading-overlay'); if (loading) loading.style.display = 'none'; const { error } = ensurePlayerStatusOverlays(); const reasonEl = $('sr-player-error-reason'); if (reasonEl) reasonEl.textContent = String(reason || '播放遇到未知错误，请重试或返回'); if (error) error.style.display = 'flex'; syncViewportToNative(); }; window.hidePlayerErrorCard = () => { const error = $('sr-player-error-card'); if (error) error.style.display = 'none'; if (state.currentView === 'player' && !isPlayerStatusOverlayVisible()) syncViewportToNative(); }; window.updatePlayerStatusFromTelemetry = (t) => { if (!t) return; const isErr = t.state === 'error' || Boolean(t.error) || Boolean(t.error_message); if (isErr) { showPlayerErrorCard('播放失败：' + (t.error_message || t.error || '播放器内部错误')); return; } const isReady = !t.eof && (t.video_width > 0 || Number(t.time_pos || 0) > 0.2 || t.playing === true); if (isReady && t.state !== 'buffering' && !t.buffering) { state.abnormalStopStreak = 0; hidePlayerLoadingOverlay(); hidePlayerErrorCard(); return; } if (t.state === 'buffering' || t.buffering) { const errEl = $('sr-player-error-card'); const errVisible = Boolean(errEl && errEl.style.display === 'flex'); const alreadyActive = Boolean(state.playbackSeenActive || t.video_width > 0 || Number(t.time_pos || 0) > 0.5); if (!alreadyActive && !errVisible) { showPlayerLoadingOverlay('正在缓冲...'); } return; } const elapsed = Date.now() - (state.playbackStartedAt || 0); const abnormalStop = ((t.state === 'stopped' && elapsed > 1500) || (t.state === 'idle' && elapsed > 4000) || (t.eof && !state.playbackSeenActive && elapsed > 1500)) && state.playerContext && !state.autoNextTriggered && (Number(t.duration || 0) <= 0 || Number(t.time_pos || 0) < Math.max(1, Number(t.duration || 0) - 2)); if (abnormalStop) { state.abnormalStopStreak = (state.abnormalStopStreak || 0) + 1; if (state.abnormalStopStreak >= 3) { showPlayerErrorCard('播放器异常停止，未能继续播放'); } } else { state.abnormalStopStreak = 0; } }; ensurePlayerStatusOverlays(); })();
  listenEvent('mpv-canvas-mousemove', () => {
    if (state.currentView === 'player')if (Date.now() - (state.hudHiddenAt || 0) > 450)  wakePlayerHud();
  });
  listenEvent('mpv-transport-click', (ev) => {
    if (state.currentView !== 'player') return;
    const cmd = String(ev?.payload ?? ev ?? '');
    wake();
    if (cmd === 'prev') playPrevEpisode();
    else if (cmd === 'toggle') invoke('player_toggle_pause').catch(() => {});
    else if (cmd === 'next') playNextEpisode();
  });
  listenEvent('mpv-canvas-click', () => {
    if (state.currentView !== 'player') return;
    if (isPlayerPopoverOpen()) {
      const pop = $('player-popover');
      if (pop) {
        pop.classList.add('hidden');
        pop.dataset.panel = '';
      }
      ['volume', 'sub', 'audio', 'aspect', 'intro', 'outro', 'speed'].forEach((p) => {
        $('btn-bar-' + p)?.classList.remove('active');
      });
      requestAnimationFrame(() => syncViewportToNative());
      schedulePlayerHudAutoHide();
      return;
    }
    const isHidden = document.body.classList.contains('player-hud-hidden') || document.body.classList.contains('player-clean-hud');
    if (isHidden) {
      wakePlayerHud();
    } else if (!state.drawerOpen && !state.seeking) {
      clearPlayerHudTimer();
      state.hudHiddenAt = Date.now(); document.body.classList.add('player-hud-hidden');
      requestAnimationFrame(() => syncViewportToNative());
    }
  });
  listenEvent('mpv-canvas-dblclick', () => {
    if (state.currentView === 'player') {
      toggleFullscreenSafe();
    }
  });
  $('btn-fullscreen')?.addEventListener('click', () => {
    toggleFullscreenSafe();
  });
  $('btn-bar-danmaku')?.addEventListener('click', async () => {
    state._danmakuOn = !state._danmakuOn;
    $('btn-bar-danmaku')?.classList.toggle('active', !!state._danmakuOn);
    if (!state._danmakuOn) {
      await invoke('player_set_subtitle_track', { sid: 0 }).catch(() => {});
      showToast('弹幕已关闭', 2000);
      return;
    }
    const title = state.playerContext?.req?.vod_name || '';
    const epName = state.playerContext?.req?.episode_name || '';
    const dUrl = state.playerContext?.req?.danmaku || null;
    showToast(`正在匹配《${title}》弹幕...`, 2000);
    try {
      const res = await invoke('player_fetch_danmaku', { danmakuUrl: dUrl, title, episodeName: epName });
      if (res && res.count > 0) {
        showToast(`弹幕已加载：${res.count} 条（来源：${res.source}）`, 3200);
      } else {
        state._danmakuOn = false;
        $('btn-bar-danmaku')?.classList.remove('active');
        showToast('未匹配到当前剧集的弹幕', 2800);
      }
    } catch (err) {
      state._danmakuOn = false;
      $('btn-bar-danmaku')?.classList.remove('active');
      showToast(`加载弹幕失败: ${err}`, 3200);
    }
  });
  $('btn-cast-external')?.addEventListener('click', async () => {
    const url = state.playerContext?.relayUrl || state.playerContext?.effectiveUrl || state.playerContext?.req?.url || state.currentPlayUrl || state.lastPlayUrl || '';
    if (!url) { showToast('当前没有正在播放的视频流'); return; }
    try {
      const playerName = await invoke('open_in_external_player', {
        url,
        customPath: state.settings?.external_player_path || null,
      });
      showToast(`已调用外部播放器：${playerName}`, 3200);
    } catch (err) {
      showToast(`外部播放失败: ${err}`, 4500);
    }
  });
  const runOnlineSubSearch = async () => {
    const input = $('online-sub-input');
    const q = (input?.value || state.playerContext?.req?.vod_name || '').trim();
    if (!q) { showToast('请输入片名搜索字幕'); return; }
    if (input && !input.value) input.value = q;
    const box = $('online-sub-results');
    if (box) box.innerHTML = '<span class="popover-title">搜索中...</span>';
    try {
      const list = await invoke('subtitle_search_online', { keyword: q });
      if (!box) return;
      box.innerHTML = '';
      if (!list || list.length === 0) {
        box.innerHTML = '<span class="popover-title">未找到在线字幕</span>';
        return;
      }
      list.slice(0, 8).forEach((item) => {
        const b = document.createElement('button');
        b.className = 'pill-btn';
        b.title = `${item.title} (${item.source})`;
        b.textContent = `[${item.lang}] ${item.title.slice(0, 22)}`;
        b.addEventListener('click', async () => {
          showToast(`正在下载挂载字幕：${item.title.slice(0, 24)}...`, 2200);
          try {
            await invoke('subtitle_download_and_load', { url: item.download_url });
            showToast('在线字幕已挂载生效！', 2800);
          } catch (err) {
            showToast(`挂载在线字幕失败: ${err}`, 3600);
          }
        });
        box.appendChild(b);
      });
      requestAnimationFrame(() => syncViewportToNative());
    } catch (err) {
      if (box) box.innerHTML = `<span class="popover-title">搜索失败: ${err}</span>`;
    }
  };
  $('btn-search-online-sub')?.addEventListener('click', runOnlineSubSearch);
  $('online-sub-input')?.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); e.stopPropagation(); runOnlineSubSearch(); }
  });

  const scanDlnaDevices = async () => {
    const box = $('dlna-device-list');
    if (box) box.innerHTML = '<span class="popover-title">正在局域网扫描电视/盒子...</span>';
    try {
      const devs = await invoke('dlna_discover');
      if (!box) return;
      box.innerHTML = '';
      if (!devs || devs.length === 0) {
        box.innerHTML = '<span class="popover-title">未发现局域网 DLNA 设备（请确保电视与电脑在同一 Wi-Fi）</span>';
        return;
      }
      devs.forEach((d) => {
        const b = document.createElement('button');
        b.className = 'pill-btn';
        b.textContent = `📺 ${d.name} (${d.host})`;
        b.addEventListener('click', async () => {
          const mediaUrl = state.playerContext?.relayUrl || state.playerContext?.req?.url || '';
          const title = state.playerContext?.req?.vod_name || 'SolisReel 视频';
          if (!mediaUrl) { showToast('当前没有可投屏的视频流'); return; }
          showToast(`正在投屏至「${d.name}」...`, 2400);
          try {
            await invoke('dlna_cast', { controlUrl: d.control_url, mediaUrl, title });
            showToast(`已成功投屏至「${d.name}」！`, 3500);
          } catch (err) {
            showToast(`投屏失败: ${err}`, 4000);
          }
        });
        box.appendChild(b);
      });
      requestAnimationFrame(() => syncViewportToNative());
    } catch (err) {
      if (box) box.innerHTML = `<span class="popover-title">扫描失败: ${err}</span>`;
    }
  };
  $('btn-dlna-scan')?.addEventListener('click', scanDlnaDevices);

  const panels = ['sleep', 'volume', 'sub', 'aspect', 'audio', 'speed', 'cast'];
  const openPlayerPopoverPanel = (name) => {
    const pop = $('player-popover');
    if (!pop) return;
    pop.classList.remove('hidden');
    pop.dataset.panel = name;
    panels.forEach((p) => {
      if (p !== 'sleep') $('btn-bar-' + p)?.classList.toggle('active', p === name);
    });
    pop.querySelectorAll('.popover-panel').forEach((el) => {
      el.classList.toggle('hidden', el.id !== 'popover-panel-' + name);
    });
    $('popover-panel-ext-player')?.classList.add('hidden'); $('btn-bar-ext-player')?.classList.remove('active'); requestAnimationFrame(() => { positionPlayerPopoverNearButton($('btn-bar-' + name) || $('btn-top-' + name)); syncViewportToNative(); });
  };

  // 鼠标滚轮调节音量（视频画布 + 播放页控制栏均支持，全屏下自动弹出底部音量百分比横条）
  const stepVolumeByWheel = async (dir) => {
    if (state.currentView !== 'player') return;
    wake();
    const slider = $('volume-slider');
    const cur = Number(slider?.value ?? state.settings?.default_volume ?? 100);
    const next = Math.max(0, Math.min(200, Math.round(cur + dir * 5)));
    if (slider) slider.value = String(next);
    if ($('volume-label')) $('volume-label').textContent = `${next}%`;
    if (state.settings) state.settings.default_volume = next;
    openPlayerPopoverPanel('volume');
    await invoke('player_set_volume', { volume: next }).catch(() => {});
    schedulePlayerHudAutoHide();
  };
  listenEvent('mpv-canvas-wheel', (ev) => {
    const dir = Number(ev?.payload || 0);
    if (dir !== 0) stepVolumeByWheel(dir > 0 ? 1 : -1);
  });
  $('view-player')?.addEventListener('wheel', (e) => {
    if (state.currentView !== 'player') return;
    if (e.target && e.target.closest && e.target.closest('#player-drawer, #online-sub-results, #dlna-device-list')) return;
    e.preventDefault();
    stepVolumeByWheel(e.deltaY < 0 ? 1 : -1);
  }, { passive: false });

  const handleDownloadCurrentVideo = async () => {
    wake();
    const url = state.playerContext?.req?.url || '';
    if (!url) { showToast('当前没有正在播放的视频流'); return; }
    try {
      await navigator.clipboard.writeText(url);
      showToast('已复制视频直链到剪贴板，可粘贴至下载器或浏览器下载', 3600);
    } catch (_) {
      showToast(`视频直链：${url.slice(0, 60)}...`, 3600);
    }
  };
  $('btn-bar-download')?.addEventListener('click', handleDownloadCurrentVideo);
  $('btn-settings-download')?.addEventListener('click', handleDownloadCurrentVideo);

  $('btn-bar-incognito')?.addEventListener('click', () => {
    wake();
    state.incognitoPlay = !state.incognitoPlay;
    $('btn-bar-incognito')?.classList.toggle('active', !!state.incognitoPlay);
    showToast(state.incognitoPlay ? '已开启无痕播放（本次不写入历史和断点）' : '已关闭无痕播放', 2600);
  });
  $('chk-incognito-play')?.addEventListener('change', (e) => {
    state.incognitoPlay = Boolean(e.target.checked);
    $('btn-bar-incognito')?.classList.toggle('active', !!state.incognitoPlay);
    showToast(state.incognitoPlay ? '已开启无痕播放（本次不写入历史和断点）' : '已关闭无痕播放', 2600);
  });
  $('btn-bar-orientation')?.addEventListener('click', () => {
    state._portraitAspect = !state._portraitAspect;
    $('btn-bar-orientation')?.classList.toggle('active', !!state._portraitAspect);
    const mode = state._portraitAspect ? 'fill' : 'auto';
    invoke('player_set_aspect_mode', { mode }).catch(() => {});
    showToast(state._portraitAspect ? '已切换铺满/竖屏适配视图' : '已恢复原始横屏比例', 2000);
  });
  document.querySelectorAll('#drawer-sleep-pills [data-sleep]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const mins = Number(btn.dataset.sleep || 0);
      if (state._sleepTimer) {
        clearTimeout(state._sleepTimer);
        state._sleepTimer = null;
      }
      state._sleepAfterEpisode = false;
      document.querySelectorAll('#drawer-sleep-pills [data-sleep]').forEach((b) => {
        b.classList.toggle('active', b === btn);
      });
      if (mins === 0) {
        $('btn-bar-sleep')?.classList.remove('active');
        showToast('已关闭睡眠定时', 2000);
      } else if (mins === -1) {
        state._sleepAfterEpisode = true;
        $('btn-bar-sleep')?.classList.add('active');
        showToast('已开启睡眠定时：本集播完后自动暂停', 2600);
      } else {
        $('btn-bar-sleep')?.classList.add('active');
        state._sleepTimer = setTimeout(() => {
          state._sleepTimer = null;
          $('btn-bar-sleep')?.classList.remove('active');
          invoke('player_toggle_pause').catch(() => {});
          showToast(`睡眠定时（${mins}分钟）已到，已自动暂停播放`, 4000);
        }, mins * 60 * 1000);
        showToast(`已开启睡眠定时：${mins} 分钟后自动暂停`, 2600);
      }
    });
  });

  const saveSeriesSkip = (introSec, outroSec) => {
    const title = (state.playerContext?.req?.vod_name || '').trim();
    if (!title) return;
    try {
      const m = JSON.parse(localStorage.getItem('solis_desktop_series_skip') || '{}') || {};
      m[title] = { introSec: Number(introSec || 0), outroSec: Number(outroSec || 0) };
      localStorage.setItem('solis_desktop_series_skip', JSON.stringify(m));
    } catch {}
  };

  const bindSkipButton = (btnId, onRecord, onClear) => {
    const btn = $(btnId);
    if (!btn) return;
    let holdTimer = null;
    let longPressed = false;
    const cancelHold = () => {
      if (holdTimer) {
        clearTimeout(holdTimer);
        holdTimer = null;
      }
    };
    btn.addEventListener('pointerdown', (e) => {
      if (e.pointerType === 'mouse' && e.button !== 0) return;
      longPressed = false;
      cancelHold();
      holdTimer = setTimeout(() => {
        holdTimer = null;
        longPressed = true;
        wake();
        Promise.resolve(onClear()).catch(() => {});
      }, 550);
    }, { capture: true });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach((evt) => {
      btn.addEventListener(evt, cancelHold, { capture: true });
    });
    btn.addEventListener('click', async (e) => {
      e.stopImmediatePropagation();
      cancelHold();
      wake();
      if (longPressed) {
        longPressed = false;
        return;
      }
      await onRecord();
    }, { capture: true });
  };

  bindSkipButton(
    'btn-bar-intro',
    async () => {
      const cur = Math.max(0, Math.round(Number($('seek-slider')?.value || 0)));
      if (cur <= 0) {
        showToast('请先播放到片头结束位置再点击', 2600);
        return;
      }
      const prevOutro = Number(state.playerContext?.req?.skip_outro_secs || $('drawer-skip-outro')?.value || 0);
      if ($('drawer-skip-intro')) $('drawer-skip-intro').value = String(cur);
      if (state.playerContext?.req) state.playerContext.req.skip_intro_secs = cur;
      $('btn-bar-intro')?.classList.add('active');
      if ($('btn-bar-intro')) $('btn-bar-intro').title = `跳过片头 (${fmtTime(cur)}) · 单击更新 / 长按取消`;
      saveSeriesSkip(cur, prevOutro);
      await invoke('player_update_skip_times', { skipIntroSecs: cur, skipOutroSecs: prevOutro }).catch(() => {});
      showToast(`已记录本剧跳过片头：${fmtTime(cur)}（${cur}秒，长按取消）`, 2800);
    },
    async () => {
      const prevIntro = Number(state.playerContext?.req?.skip_intro_secs || $('drawer-skip-intro')?.value || 0);
      if (prevIntro <= 0) {
        showToast('当前未设置片头跳过', 2400);
        return;
      }
      const prevOutro = Number(state.playerContext?.req?.skip_outro_secs || $('drawer-skip-outro')?.value || 0);
      if ($('drawer-skip-intro')) $('drawer-skip-intro').value = '0';
      if (state.playerContext?.req) state.playerContext.req.skip_intro_secs = 0;
      $('btn-bar-intro')?.classList.remove('active');
      if ($('btn-bar-intro')) $('btn-bar-intro').title = '跳过片头（点击记录当前位置，长按取消）';
      saveSeriesSkip(0, prevOutro);
      await invoke('player_update_skip_times', { skipIntroSecs: 0, skipOutroSecs: prevOutro }).catch(() => {});
      showToast('已取消本剧跳过片头记录', 2800);
    }
  );

  bindSkipButton(
    'btn-bar-outro',
    async () => {
      const cur = Math.max(0, Math.round(Number($('seek-slider')?.value || 0)));
      const dur = Math.max(0, Math.round(Number($('seek-slider')?.max || 0)));
      const rem = dur > cur ? (dur - cur) : 0;
      if (dur <= 0 || rem <= 0) {
        showToast('请先播放到片尾开始位置再点击', 2600);
        return;
      }
      const prevIntro = Number(state.playerContext?.req?.skip_intro_secs || $('drawer-skip-intro')?.value || 0);
      if ($('drawer-skip-outro')) $('drawer-skip-outro').value = String(rem);
      if (state.playerContext?.req) state.playerContext.req.skip_outro_secs = rem;
      $('btn-bar-outro')?.classList.add('active');
      if ($('btn-bar-outro')) $('btn-bar-outro').title = `跳过片尾 (最后 ${fmtTime(rem)}) · 单击更新 / 长按取消`;
      saveSeriesSkip(prevIntro, rem);
      await invoke('player_update_skip_times', { skipIntroSecs: prevIntro, skipOutroSecs: rem }).catch(() => {});
      showToast(`已记录本剧跳过片尾：最后 ${fmtTime(rem)}（${rem}秒，长按取消）`, 2800);
    },
    async () => {
      const prevOutro = Number(state.playerContext?.req?.skip_outro_secs || $('drawer-skip-outro')?.value || 0);
      if (prevOutro <= 0) {
        showToast('当前未设置片尾跳过', 2400);
        return;
      }
      const prevIntro = Number(state.playerContext?.req?.skip_intro_secs || $('drawer-skip-intro')?.value || 0);
      if ($('drawer-skip-outro')) $('drawer-skip-outro').value = '0';
      if (state.playerContext?.req) state.playerContext.req.skip_outro_secs = 0;
      $('btn-bar-outro')?.classList.remove('active');
      if ($('btn-bar-outro')) $('btn-bar-outro').title = '跳过片尾（点击记录剩余时长，长按取消）';
      saveSeriesSkip(prevIntro, 0);
      await invoke('player_update_skip_times', { skipIntroSecs: prevIntro, skipOutroSecs: 0 }).catch(() => {});
      showToast('已取消本剧跳过片尾记录', 2800);
    }
  );

  panels.forEach((name) => {
    const btn = $('btn-bar-' + name);
    if (!btn) return;
    btn.addEventListener('click', (e) => {
      const pop = $('player-popover');
      if (!pop) return;
      e.stopImmediatePropagation();
      wake();
      const targetPanel = name;
      const same = !pop.classList.contains('hidden') && pop.dataset.panel === name;
      pop.classList.toggle('hidden', same);
      pop.dataset.panel = same ? '' : name; $('view-player')?.classList.toggle('player-popover-open', !same); $('btn-bar-ext-player')?.classList.remove('active'); $('btn-bar-external')?.classList.remove('active'); $('btn-bar-download')?.classList.remove('active'); $('popover-panel-ext-player')?.classList.add('hidden'); $('popover-panel-ext-downloader')?.classList.add('hidden');
      panels.forEach((p) => {
        if (p !== 'sleep') $('btn-bar-' + p)?.classList.toggle('active', !same && p === name);
      });
      pop.querySelectorAll('.popover-panel').forEach((el) => {
        const match = el.id === 'popover-panel-' + targetPanel;
        el.classList.toggle('hidden', same || !match);
      });
      if (!same && name === 'cast') scanDlnaDevices();
      if (!same && name === 'sub' && $('online-sub-input') && !$('online-sub-input').value) {
        $('online-sub-input').value = state.playerContext?.req?.vod_name || '';
      }
      if (!same) { positionPlayerPopoverNearButton(btn); syncViewportToNative(); requestAnimationFrame(() => { positionPlayerPopoverNearButton(btn); syncViewportToNative(); }); setTimeout(() => { positionPlayerPopoverNearButton(btn); syncViewportToNative(); }, 60); } else { pop.style.marginLeft = ''; pop._anchorBtn = null; syncViewportToNative(); requestAnimationFrame(() => syncViewportToNative()); }
      setTimeout(() => syncViewportToNative(), 60);
      schedulePlayerHudAutoHide();
    }, { capture: true });
  });
  ['player-wake-strip', 'view-player'].forEach((id) => { const el = $(id); if (!el) return; ['click', 'pointermove', 'mousemove'].forEach((evt) => { el.addEventListener(evt, evt === 'click' ? wake : wakePlayerHudFromPointer, { passive: true }); }); });
  const canvasVkMap = {
    0x20: ['Space', ' '],
    0x0D: ['Enter', 'Enter'],
    0x1B: ['Escape', 'Escape'],
    0x25: ['ArrowLeft', 'ArrowLeft'],
    0x26: ['ArrowUp', 'ArrowUp'],
    0x27: ['ArrowRight', 'ArrowRight'],
    0x28: ['ArrowDown', 'ArrowDown'],
    0x46: ['KeyF', 'f'],
    0x48: ['KeyH', 'h'],
    0x4D: ['KeyM', 'm'],
  };
  listenEvent('mpv-canvas-keydown', (ev) => {
    const vk = Number(ev?.payload ?? ev);
    const mapped = canvasVkMap[vk];
    if (mapped && window.__solisHandlePlayerKeyDown) {
      window.__solisHandlePlayerKeyDown(mapped[0], mapped[1], {});
    }
  });
  listenEvent('mpv-canvas-keyup', (ev) => {
    const vk = Number(ev?.payload ?? ev);
    const mapped = canvasVkMap[vk];
    if (mapped && window.__solisHandlePlayerKeyUp) {
      window.__solisHandlePlayerKeyUp(mapped[0]);
    }
  });
  window.addEventListener('keyup', (e) => {
    if (window.__solisHandlePlayerKeyUp) window.__solisHandlePlayerKeyUp(e.code);
  });
  window.addEventListener('keydown', (e) => {
    if (e.altKey && (e.code === 'KeyQ' || e.key === 'q' || e.key === 'Q')) {
      if (state.settings?.boss_key_enabled !== false) {
        e.preventDefault();
        invoke('trigger_boss_key').catch(() => {});
      }
    }
  });
  $('btn-save-tools-settings')?.addEventListener('click', () => {
    $('btn-save-settings')?.click();
  });
  $('btn-clear-caches')?.addEventListener('click', async () => {
    const statusEl = $('tools-status-msg');
    try {
      const res = await invoke('clear_app_caches');
      const mb = ((res?.freed_bytes || 0) / (1024 * 1024)).toFixed(2);
      const msg = `已清理 ${res?.deleted_files || 0} 个缓存文件，释放 ${mb} MB（订阅/收藏/历史均未受影响）`;
      if (statusEl) statusEl.textContent = msg;
      showToast(msg, 4000);
    } catch (err) {
      if (statusEl) statusEl.textContent = `清理缓存失败: ${err}`;
      showToast(`清理缓存失败: ${err}`, 4000);
    }
  });
}

window.addEventListener('DOMContentLoaded', () => {
  const safeInit = (fn) => {
    try { fn(); } catch (err) { console.error(err); showToast(`界面初始化警告: ${err?.message || err}`, 4000); }
  };
  safeInit(bindEvents);
  safeInit(initStep3SettingsTools);
  safeInit(initStep6AppearanceAndSettings);
  safeInit(initDriveAutoRefresh);
  safeInit(initMisaPlayerControls);
  loadInitialData().catch((e) => showToast(`初始化失败: ${e}`));
});
// multi external players
function initMultiExternalPlayers() { const KEY = 'solis_external_players'; const getEl = (id) => document.getElementById(id); const readList = () => { try { const arr = JSON.parse(localStorage.getItem(KEY) || '[]'); return Array.isArray(arr) ? arr.filter((p) => p && typeof p.path === 'string' && p.path.trim()) : []; } catch { return []; } }; const writeList = (list) => { try { localStorage.setItem(KEY, JSON.stringify(list)); } catch {} }; const ensureMigrated = () => { let list = readList(); if (!list.length) { const p = (getEl('set-external-player')?.value || state?.settings?.external_player_path || '').trim(); if (p) { const n = p.split(/[\\/]/).pop()?.replace(/\.[^.]+$/, '') || '默认外置播放器'; list = [{ id: 'ext_' + Date.now(), name: n, path: p, isDefault: true }]; writeList(list); } } return list; };
                                     const getPlayUrl = () => { const relayUrl = String(state?.playerContext?.relayUrl || '').trim(); const effUrl = String(state?.playerContext?.effectiveUrl || '').trim(); const reqUrl = String(state?.playerContext?.req?.url || '').trim(); const v = getEl('video-player') || document.querySelector('video'); return relayUrl || effUrl || reqUrl || state?.currentPlayUrl || state?.lastPlayUrl || state?.currentStreamUrl || v?.currentSrc || v?.src || ''; }; const pausePlayer = () => { try { const v = getEl('video-player') || document.querySelector('video'); if (v && typeof v.pause === 'function' && !v.paused) v.pause(); invoke('player_set_pause', { paused: true }).catch(() => {}); if (state?.playerContext) state.playerContext.paused = true; } catch {} }; const launchExternal = async (customPath) => { const url = getPlayUrl(); if (!url) { showToast?.('当前没有可播放的视频直链', 2500); return; } try { const launched = await invoke('open_in_external_player', { url, customPath: customPath || null }); pausePlayer(); showToast?.(`已调用外置播放器：${launched || '外部播放器'}`, 2800); } catch (err) { showToast?.(`启动外置播放器失败：${err || '请前往设置页添加本地外置播放器'}`, 3500); } }; const showMenu = (btn, list) => { const popover = getEl('player-popover'); const view = getEl('view-player') || getEl('player-view'); const inBar = !!(btn && btn.closest?.('.player-bottom-hud, .player-bottom-bar, .player-icon-bar, .player-bar-right')); if (popover && view && inBar) { let panel = getEl('popover-panel-ext-player'); if (!panel) { panel = document.createElement('div'); panel.id = 'popover-panel-ext-player'; popover.appendChild(panel); } panel.className = 'popover-panel popover-panel-ext-player hidden'; document.querySelectorAll('.player-bar-btn.active, .player-top-btn.active, .hud-svg-btn.active').forEach((b) => b.classList.remove('active')); popover.querySelectorAll('.popover-panel').forEach((el) => { if (el !== panel) el.classList.add('hidden'); }); document.querySelectorAll('[id^="btn-bar-"].active, [id^="btn-top-"].active').forEach((b) => b.classList.remove('active')); panel.innerHTML = ''; const title = document.createElement('span'); title.className = 'popover-title'; title.textContent = '外置播放器'; panel.appendChild(title); const wrap = document.createElement('div'); wrap.className = 'pill-group'; Object.assign(wrap.style, { display: 'flex', flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: '6px' }); list.forEach((item) => { const opt = document.createElement('button'); opt.type = 'button'; opt.className = 'pill-btn' + (item.isDefault ? ' active' : ''); opt.textContent = item.isDefault ? `${item.name} (默认)` : item.name; opt.onclick = () => { if (typeof closePlayerPopover === 'function') closePlayerPopover(); launchExternal(item.path); }; wrap.appendChild(opt); }); getEl('popover-panel-ext-downloader')?.classList.add('hidden'); panel.appendChild(wrap); panel.classList.remove('hidden'); if (btn) btn.classList.add('active'); popover.classList.remove('hidden'); popover.dataset.panel = 'ext-player'; view.classList.add('player-popover-open'); const syncPos = () => { if (typeof positionPlayerPopoverNearButton === 'function') positionPlayerPopoverNearButton(btn); if (typeof syncViewportToNative === 'function') syncViewportToNative(); }; syncPos(); requestAnimationFrame(syncPos); setTimeout(syncPos, 60); return; } getEl('sr-ext-player-menu')?.remove(); const menu = document.createElement('div'); menu.id = 'sr-ext-player-menu'; const rect = btn.getBoundingClientRect(); Object.assign(menu.style, { position: 'fixed', zIndex: '99999', bottom: `${Math.max(12, window.innerHeight - rect.top + 8)}px`, right: `${Math.max(12, window.innerWidth - rect.right)}px`, minWidth: '180px', padding: '6px', borderRadius: '10px', background: 'rgba(24,24,28,0.96)', border: '1px solid rgba(255,255,255,0.14)', boxShadow: '0 10px 30px rgba(0,0,0,0.45)', backdropFilter: 'blur(12px)', display: 'flex', flexDirection: 'column', gap: '4px' }); list.forEach((item) => { const opt = document.createElement('button'); opt.type = 'button'; opt.textContent = item.isDefault ? `${item.name} (默认)` : item.name; Object.assign(opt.style, { textAlign: 'left', padding: '7px 10px', borderRadius: '6px', border: 'none', background: 'transparent', color: '#fff', cursor: 'pointer', fontSize: '13px' }); opt.onmouseenter = () => { opt.style.background = 'rgba(255,255,255,0.12)'; }; opt.onmouseleave = () => { opt.style.background = 'transparent'; }; opt.onclick = () => { menu.remove(); launchExternal(item.path); }; menu.appendChild(opt); }); document.body.appendChild(menu); const onDocClick = (ev) => { if (!menu.contains(ev.target) && ev.target !== btn) { menu.remove(); document.removeEventListener('click', onDocClick, true); } }; setTimeout(() => { document.addEventListener('click', onDocClick, true); }, 0); }; const onExtBtnClick = (e) => { e.preventDefault(); e.stopImmediatePropagation(); const popover = getEl('player-popover'); const panel = getEl('popover-panel-ext-player'); if (popover && panel && !popover.classList.contains('hidden') && !panel.classList.contains('hidden')) { if (typeof closePlayerPopover === 'function') closePlayerPopover(); return; } const prev = getEl('sr-ext-player-menu'); if (prev) { prev.remove(); return; } const list = ensureMigrated(); if (list.length > 1) { showMenu(e.currentTarget, list); } else if (list.length === 1) { launchExternal(list[0].path); } else { launchExternal(state?.settings?.external_player_path || null); } };
                                     const renderSettingsBox = () => { const extInput = getEl('set-external-player'); const row = extInput?.closest('.setting-row'); if (!row) return; let box = getEl('sr-multi-ext-players'); if (!box) { box = document.createElement('div'); box.id = 'sr-multi-ext-players'; Object.assign(box.style, { marginTop: '10px', padding: '12px', borderRadius: '10px', background: 'rgba(255,255,255,0.04)', border: '1px solid rgba(255,255,255,0.08)' }); box.innerHTML = '<div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;"><input id="sr-ext-player-name" type="text" placeholder="播放器名称（如 PotPlayer / MPV / IINA）" style="flex:1;min-width:160px;" /><button id="sr-ext-player-add" type="button" class="btn-secondary">添加到列表</button></div><div id="sr-ext-player-list" style="margin-top:8px;display:flex;flex-direction:column;gap:6px;"></div>'; row.insertAdjacentElement('afterend', box); getEl('sr-ext-player-add').onclick = () => { const nameEl = getEl('sr-ext-player-name'); const path = (getEl('set-external-player')?.value || '').trim(); if (!path) { showToast?.('请先在上方选择或输入外置播放器路径', 2500); return; } const name = (nameEl?.value || '').trim() || path.split(/[\\/]/).pop()?.replace(/\.[^.]+$/, '') || '外置播放器'; const list = ensureMigrated(); list.push({ id: 'ext_' + Date.now() + '_' + Math.random().toString(36).slice(2, 6), name, path, isDefault: list.length === 0 }); writeList(list); if (nameEl) nameEl.value = ''; renderList(); showToast?.('已添加到外置播放器列表', 2000); }; } renderList(); }; const renderList = () => { const listEl = getEl('sr-ext-player-list'); if (!listEl) return; const list = ensureMigrated(); listEl.innerHTML = ''; if (!list.length) { const empty = document.createElement('div'); empty.textContent = '暂无已添加的外置播放器，可在上方选择路径后输入名称添加到列表。'; Object.assign(empty.style, { fontSize: '12px', opacity: '0.7' }); listEl.appendChild(empty); return; } list.forEach((item) => { const itemRow = document.createElement('div'); Object.assign(itemRow.style, { display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', padding: '6px 8px', borderRadius: '6px', background: 'rgba(255,255,255,0.03)' }); const info = document.createElement('div'); Object.assign(info.style, { flex: '1', minWidth: '0', overflow: 'hidden' }); const title = document.createElement('div'); title.textContent = item.isDefault ? `${item.name} [默认]` : item.name; Object.assign(title.style, { fontSize: '13px', fontWeight: '600' }); const pathDiv = document.createElement('div'); pathDiv.textContent = item.path; Object.assign(pathDiv.style, { fontSize: '11px', opacity: '0.7', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }); info.append(title, pathDiv); const actions = document.createElement('div'); Object.assign(actions.style, { display: 'flex', gap: '6px', flexShrink: '0' }); const defBtn = document.createElement('button'); defBtn.type = 'button'; defBtn.className = 'btn-secondary'; defBtn.textContent = item.isDefault ? '当前默认' : '设为默认'; defBtn.disabled = !!item.isDefault; defBtn.onclick = () => { const next = ensureMigrated().map((p) => ({ ...p, isDefault: p.id === item.id })); writeList(next); const extInput = getEl('set-external-player'); if (extInput) extInput.value = item.path; if (state?.settings) state.settings.external_player_path = item.path; renderList(); }; const delBtn = document.createElement('button'); delBtn.type = 'button'; delBtn.className = 'btn-secondary'; delBtn.textContent = '删除'; delBtn.onclick = () => { let next = ensureMigrated().filter((p) => p.id !== item.id); if (next.length && !next.some((p) => p.isDefault)) next[0].isDefault = true; writeList(next); renderList(); }; actions.append(defBtn, delBtn); itemRow.append(info, actions); listEl.appendChild(itemRow); }); };
                                     const bindButtons = () => { const barRight = document.querySelector('.player-bar-right'); if (barRight) { let barBtn = getEl('btn-bar-external') || getEl('btn-bar-ext-player'); if (!barBtn) { barBtn = document.createElement('button'); barBtn.id = 'btn-bar-ext-player'; barBtn.type = 'button'; barBtn.className = 'player-bar-btn'; barBtn.textContent = '外置播放器'; barRight.appendChild(barBtn); } if (!barBtn.dataset.srExtBound) { barBtn.dataset.srExtBound = '1'; barBtn.addEventListener('click', onExtBtnClick, true); } } const errActions = document.querySelector('#sr-player-error-card .sr-player-error-actions'); if (errActions) { let errBtn = getEl('sr-error-ext-player'); if (!errBtn) { errBtn = document.createElement('button'); errBtn.id = 'sr-error-ext-player'; errBtn.type = 'button'; errBtn.className = 'btn-secondary'; errBtn.textContent = '外置播放器'; errActions.appendChild(errBtn); } if (!errBtn.dataset.srExtBound) { errBtn.dataset.srExtBound = '1'; errBtn.addEventListener('click', onExtBtnClick, true); } } }; const run = () => { renderSettingsBox(); bindButtons(); setTimeout(renderList, 1200); if (document.body && !document.body.dataset.srExtObs) { document.body.dataset.srExtObs = '1'; new MutationObserver(() => { if (getEl('set-external-player') && !getEl('sr-multi-ext-players')) renderSettingsBox(); bindButtons(); }).observe(document.body, { childList: true, subtree: true }); } }; if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', run, { once: true }); } else { run(); } } initMultiExternalPlayers();
function initMultiExternalDownloaders() {
  const KEY = 'solis_external_downloaders';
  const getEl = (id) => document.getElementById(id);
  const readList = () => {
    try {
      const arr = JSON.parse(localStorage.getItem(KEY) || '[]');
      return Array.isArray(arr) ? arr.filter((p) => p && typeof p.path === 'string' && p.path.trim()) : [];
    } catch {
      return [];
    }
  };
  const writeList = (list) => {
    try { localStorage.setItem(KEY, JSON.stringify(list)); } catch {}
  };
  const getDownloadUrl = () => {
    const relayUrl = String(state?.playerContext?.relayUrl || '').trim();
    const reqUrl = String(state?.playerContext?.req?.url || '').trim();
    if (relayUrl && !/127\.0\.0\.1|localhost/i.test(relayUrl)) return relayUrl;
    if (reqUrl && /^https?:\/\//i.test(reqUrl) && !/127\.0\.0\.1|localhost/i.test(reqUrl)) return reqUrl;
    return relayUrl || reqUrl || state?.currentPlayUrl || state?.lastPlayUrl || '';
  };
  const copyFallback = async (url, prefix = '') => {
    try {
      await navigator.clipboard.writeText(url);
      showToast(`${prefix}已复制视频直链到剪贴板`, 3500);
    } catch (_) {
      showToast(`视频直链：${url.slice(0, 60)}...`, 3500);
    }
  };
  const launchDownloader = async (customPath) => {
    const url = getDownloadUrl();
    if (!url) { showToast?.('当前没有可下载的视频直链', 2500); return; }
    try {
      const name = await invoke('open_in_external_downloader', { url, customPath: customPath || null });
      showToast?.(`已调用下载软件：${name}`, 3200);
    } catch (err) {
      await copyFallback(url, '未检测到下载软件，');
    }
  };
  const showMenu = (btn, list) => {
    const popover = getEl('player-popover'); const view = getEl('view-player') || getEl('player-view'); const inBar = !!(btn && btn.closest?.('.player-bottom-hud, .player-bottom-bar, .player-icon-bar, .player-bar-right')); if (popover && view && inBar) { let panel = getEl('popover-panel-ext-downloader'); if (!panel) { panel = document.createElement('div'); panel.id = 'popover-panel-ext-downloader'; popover.appendChild(panel); } panel.className = 'popover-panel popover-panel-ext-downloader hidden'; document.querySelectorAll('.player-bar-btn.active, .player-top-btn.active, .hud-svg-btn.active').forEach((b) => b.classList.remove('active')); popover.querySelectorAll('.popover-panel').forEach((el) => { if (el !== panel) el.classList.add('hidden'); }); document.querySelectorAll('[id^="btn-bar-"].active, [id^="btn-top-"].active').forEach((b) => b.classList.remove('active')); getEl('popover-panel-ext-player')?.classList.add('hidden'); panel.innerHTML = ''; const title = document.createElement('span'); title.className = 'popover-title'; title.textContent = '下载视频'; panel.appendChild(title); const wrap = document.createElement('div'); wrap.className = 'pill-group'; Object.assign(wrap.style, { display: 'flex', flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: '6px' }); list.forEach((item) => { const opt = document.createElement('button'); opt.type = 'button'; opt.className = 'pill-btn' + (item.isDefault ? ' active' : ''); opt.textContent = item.isDefault ? `${item.name} (默认)` : item.name; opt.onclick = () => { if (typeof closePlayerPopover === 'function') closePlayerPopover(); launchDownloader(item.path); }; wrap.appendChild(opt); }); const copyOpt = document.createElement('button'); copyOpt.type = 'button'; copyOpt.className = 'pill-btn'; copyOpt.textContent = '仅复制直链'; copyOpt.onclick = () => { if (typeof closePlayerPopover === 'function') closePlayerPopover(); const u = getDownloadUrl(); if (u) copyFallback(u); }; wrap.appendChild(copyOpt); panel.appendChild(wrap); panel.classList.remove('hidden'); if (btn) btn.classList.add('active'); popover.classList.remove('hidden'); popover.dataset.panel = 'ext-downloader'; view.classList.add('player-popover-open'); const syncPos = () => { if (typeof positionPlayerPopoverNearButton === 'function') positionPlayerPopoverNearButton(btn); if (typeof syncViewportToNative === 'function') syncViewportToNative(); }; syncPos(); requestAnimationFrame(syncPos); setTimeout(syncPos, 60); return; } getEl('sr-ext-downloader-menu')?.remove();
    const menu = document.createElement('div');
    menu.id = 'sr-ext-downloader-menu';
    const rect = btn.getBoundingClientRect();
    Object.assign(menu.style, {
      position: 'fixed', zIndex: '99999',
      bottom: `${Math.max(12, window.innerHeight - rect.top + 8)}px`,
      right: `${Math.max(12, window.innerWidth - rect.right)}px`,
      minWidth: '200px', padding: '6px', borderRadius: '10px',
      background: 'rgba(24,24,28,0.96)', border: '1px solid rgba(255,255,255,0.14)',
      boxShadow: '0 10px 30px rgba(0,0,0,0.45)', backdropFilter: 'blur(12px)',
      display: 'flex', flexDirection: 'column', gap: '4px',
    });
    list.forEach((item) => {
      const opt = document.createElement('button');
      opt.type = 'button';
      opt.textContent = item.isDefault ? `${item.name} (默认)` : item.name;
      Object.assign(opt.style, { textAlign: 'left', padding: '7px 10px', borderRadius: '6px', border: 'none', background: 'transparent', color: '#fff', cursor: 'pointer', fontSize: '13px' });
      opt.onmouseenter = () => { opt.style.background = 'rgba(255,255,255,0.12)'; };
      opt.onmouseleave = () => { opt.style.background = 'transparent'; };
      opt.onclick = () => { menu.remove(); launchDownloader(item.path); };
      menu.appendChild(opt);
    });
    const copyOpt = document.createElement('button');
    copyOpt.type = 'button';
    copyOpt.textContent = '仅复制视频直链';
    Object.assign(copyOpt.style, { textAlign: 'left', padding: '7px 10px', borderRadius: '6px', border: 'none', borderTop: '1px solid rgba(255,255,255,0.1)', background: 'transparent', color: '#94a3b8', cursor: 'pointer', fontSize: '12px' });
    copyOpt.onclick = () => { menu.remove(); const u = getDownloadUrl(); if (u) copyFallback(u); };
    menu.appendChild(copyOpt);
    document.body.appendChild(menu);
    const onDocClick = (ev) => { if (!menu.contains(ev.target) && ev.target !== btn) { menu.remove(); document.removeEventListener('click', onDocClick, true); } };
    setTimeout(() => { document.addEventListener('click', onDocClick, true); }, 0);
  };
  const onDlBtnClick = (e) => {
    e.preventDefault();
    e.stopImmediatePropagation();
    const popover = getEl('player-popover'); const panel = getEl('popover-panel-ext-downloader'); if (e.currentTarget?.closest?.('.player-bottom-hud, .player-bottom-bar, .player-icon-bar, .player-bar-right') && popover && panel && !popover.classList.contains('hidden') && !panel.classList.contains('hidden')) { if (typeof closePlayerPopover === 'function') closePlayerPopover(); return; } const prev = getEl('sr-ext-downloader-menu');
    if (prev) { prev.remove(); return; }
    const list = readList();
    if (list.length > 1) {
      showMenu(e.currentTarget, list);
    } else if (list.length === 1) {
      launchDownloader(list[0].path);
    } else {
      const manualPath = (getEl('set-external-downloader')?.value || '').trim();
      launchDownloader(manualPath || null);
    }
  };
  const renderList = () => {
    const listEl = getEl('sr-ext-downloader-list');
    if (!listEl) return;
    const list = readList();
    listEl.innerHTML = '';
    if (!list.length) {
      const empty = document.createElement('div');
      empty.textContent = '暂无已添加的第三方下载软件，可在上方选择 .exe 后输入名称添加到列表。';
      Object.assign(empty.style, { fontSize: '12px', opacity: '0.7' });
      listEl.appendChild(empty);
      return;
    }
    list.forEach((item) => {
      const itemRow = document.createElement('div');
      Object.assign(itemRow.style, { display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', padding: '6px 8px', borderRadius: '6px', background: 'rgba(255,255,255,0.03)' });
      const info = document.createElement('div');
      Object.assign(info.style, { flex: '1', minWidth: '0', overflow: 'hidden' });
      const title = document.createElement('div');
      title.textContent = item.isDefault ? `${item.name} [默认]` : item.name;
      Object.assign(title.style, { fontSize: '13px', fontWeight: '600' });
      const pathDiv = document.createElement('div');
      pathDiv.textContent = item.path;
      Object.assign(pathDiv.style, { fontSize: '11px', opacity: '0.7', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' });
      info.append(title, pathDiv);
      const actions = document.createElement('div');
      Object.assign(actions.style, { display: 'flex', gap: '6px', flexShrink: '0' });
      const defBtn = document.createElement('button');
      defBtn.type = 'button';
      defBtn.className = 'btn-secondary';
      defBtn.textContent = item.isDefault ? '当前默认' : '设为默认';
      defBtn.disabled = !!item.isDefault;
      defBtn.onclick = () => {
        const next = readList().map((p) => ({ ...p, isDefault: p.id === item.id }));
        writeList(next);
        if (getEl('set-external-downloader')) getEl('set-external-downloader').value = item.path;
        renderList();
      };
      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'btn-secondary';
      delBtn.textContent = '删除';
      delBtn.onclick = () => {
        const next = readList().filter((p) => p.id !== item.id);
        if (next.length && !next.some((p) => p.isDefault)) next[0].isDefault = true;
        writeList(next);
        renderList();
      };
      actions.append(defBtn, delBtn);
      itemRow.append(info, actions);
      listEl.appendChild(itemRow);
    });
  };
  const renderSettingsBox = () => {
    const dlInput = getEl('set-external-downloader');
    const row = dlInput?.closest('.setting-row');
    if (!row) return;
    const def = readList().find((p) => p.isDefault) || readList()[0];
    if (def && !dlInput.value.trim()) dlInput.value = def.path;
    let box = getEl('sr-multi-ext-downloaders');
    if (!box) {
      box = document.createElement('div');
      box.id = 'sr-multi-ext-downloaders';
      Object.assign(box.style, { marginTop: '10px', padding: '12px', borderRadius: '10px', background: 'rgba(255,255,255,0.04)', border: '1px solid rgba(255,255,255,0.08)' });
      box.innerHTML = '<div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;"><input id="sr-ext-downloader-name" type="text" placeholder="下载器名称（如 IDM / 迅雷 / Motrix / FDM）" style="flex:1;min-width:160px;" /><button id="sr-ext-downloader-add" type="button" class="btn-secondary">添加到列表</button></div><div id="sr-ext-downloader-list" style="margin-top:8px;display:flex;flex-direction:column;gap:6px;"></div>';
      row.insertAdjacentElement('afterend', box);
      getEl('sr-ext-downloader-add').onclick = () => {
        const nameEl = getEl('sr-ext-downloader-name');
        const path = (getEl('set-external-downloader')?.value || '').trim();
        if (!path) { showToast?.('请先在上方选择或输入下载软件路径', 2500); return; }
        const name = (nameEl?.value || '').trim() || path.split(/[\\/]/).pop()?.replace(/\.[^.]+$/, '') || '第三方下载器';
        const list = readList();
        list.push({ id: 'dl_' + Date.now() + '_' + Math.random().toString(36).slice(2, 6), name, path, isDefault: list.length === 0 });
        writeList(list);
        if (nameEl) nameEl.value = '';
        renderList();
        showToast?.('已添加到第三方下载软件列表', 2000);
      };
    }
    renderList();
  };
  const bindButtons = () => {
    ['btn-bar-download', 'btn-settings-download'].forEach((id) => {
      const btn = getEl(id);
      if (btn && !btn.dataset.srDlBound) {
        btn.dataset.srDlBound = '1';
        btn.addEventListener('click', onDlBtnClick, true);
      }
    });
  };
  const run = () => {
    renderSettingsBox();
    bindButtons();
    setTimeout(renderList, 1200);
    if (document.body && !document.body.dataset.srDlObs) {
      document.body.dataset.srDlObs = '1';
      new MutationObserver(() => {
        if (getEl('set-external-downloader') && !getEl('sr-multi-ext-downloaders')) renderSettingsBox();
        bindButtons();
      }).observe(document.body, { childList: true, subtree: true });
    }
  };
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', run, { once: true });
  } else {
    run();
  }
}
initMultiExternalDownloaders();
function initSolisDesktopSyncUpgrades() {
  if (!document.body) {
    document.addEventListener('DOMContentLoaded', initSolisDesktopSyncUpgrades, { once: true });
    return;
  }
  if (window.__solisDesktopSyncUpgradesInit) return;
  window.__solisDesktopSyncUpgradesInit = true;

  const PRISM_THEMES = {
    frost: { name: '晨雾琉璃', mode: 'light', dot: '#38bdf8', bg: '#f0f7ff', surface: '#ffffff', card: 'rgba(255,255,255,0.84)', glass: 'rgba(255,255,255,0.76)', elevated: 'rgba(14,165,233,0.08)', text: '#0f172a', muted: '#475569', accent: '#0284c7', border: 'rgba(148,163,184,0.32)', a1: 'rgba(56,189,248,0.34)', a2: 'rgba(167,139,250,0.26)' },
    mint: { name: '晴空薄荷', mode: 'light', dot: '#10b981', bg: '#effcf6', surface: '#ffffff', card: 'rgba(255,255,255,0.84)', glass: 'rgba(240,253,244,0.78)', elevated: 'rgba(16,185,129,0.08)', text: '#064e3b', muted: '#4b5563', accent: '#059669', border: 'rgba(16,185,129,0.28)', a1: 'rgba(16,185,129,0.30)', a2: 'rgba(56,189,248,0.24)' },
    linen: { name: '暖阳米白', mode: 'light', dot: '#f59e0b', bg: '#fdf8f0', surface: '#fffdf8', card: 'rgba(255,252,245,0.86)', glass: 'rgba(255,250,240,0.80)', elevated: 'rgba(217,119,6,0.08)', text: '#292524', muted: '#57534e', accent: '#d97706', border: 'rgba(217,119,6,0.22)', a1: 'rgba(251,191,36,0.30)', a2: 'rgba(249,115,22,0.20)' },
    iris: { name: '樱云浅紫', mode: 'light', dot: '#a855f7', bg: '#faf5ff', surface: '#ffffff', card: 'rgba(255,255,255,0.84)', glass: 'rgba(250,245,255,0.78)', elevated: 'rgba(168,85,247,0.08)', text: '#1e1b4b', muted: '#6b7280', accent: '#9333ea', border: 'rgba(192,132,252,0.30)', a1: 'rgba(168,85,247,0.28)', a2: 'rgba(244,114,182,0.22)' },
    paper: { name: '极简纯白', mode: 'light', dot: '#64748b', bg: '#f8fafc', surface: '#ffffff', card: 'rgba(255,255,255,0.92)', glass: 'rgba(255,255,255,0.86)', elevated: 'rgba(15,23,42,0.05)', text: '#0f172a', muted: '#64748b', accent: '#334155', border: 'rgba(203,213,225,0.6)', a1: 'rgba(148,163,184,0.20)', a2: 'rgba(203,213,225,0.20)' },
    obsidian: { name: '曜石金辉', mode: 'dark', dot: '#fbbf24', bg: '#0b0f17', surface: '#111827', card: 'rgba(17,24,39,0.78)', glass: 'rgba(15,23,42,0.72)', elevated: 'rgba(255,255,255,0.06)', text: '#f8fafc', muted: '#94a3b8', accent: '#f59e0b', border: 'rgba(251,191,36,0.22)', a1: 'rgba(245,158,11,0.24)', a2: 'rgba(99,102,241,0.20)' },
    abyss: { name: '深海极光', mode: 'dark', dot: '#22d3ee', bg: '#06111c', surface: '#0a1929', card: 'rgba(10,25,41,0.78)', glass: 'rgba(8,21,36,0.74)', elevated: 'rgba(34,211,238,0.07)', text: '#e2e8f0', muted: '#94a3b8', accent: '#22d3ee', border: 'rgba(34,211,238,0.22)', a1: 'rgba(34,211,238,0.26)', a2: 'rgba(16,185,129,0.20)' },
  };
  const BG_KEY = 'solis_desktop_bg_data';
  const THEME_KEY = 'solis_desktop_prism_theme';
  const ALPHA_KEY = 'solis_desktop_bg_alpha';

  if (!document.getElementById('solis-prism-desktop-style')) {
    const st = document.createElement('style');
    st.id = 'solis-prism-desktop-style';
    st.textContent = `html,body{transition:background-color .35s ease,color .35s ease;}#solis-prism-backdrop{position:fixed;inset:0;z-index:0;pointer-events:none;overflow:hidden;background-color:var(--bg-root,#090A0E);background-size:cover;background-position:center;transition:background-color .4s ease,opacity .4s ease;}#app-shell{position:relative;z-index:1;background:transparent;}body.player-embedded-active #solis-prism-backdrop{display:none!important;}#solis-prism-backdrop::before,#solis-prism-backdrop::after{content:'';position:absolute;inset:-25%;pointer-events:none;border-radius:50%;filter:blur(72px);will-change:transform,opacity;animation:solisPrismAurora 14s ease-in-out infinite alternate;}#solis-prism-backdrop::before{background:radial-gradient(circle at 28% 30%,var(--prism-aurora-1,rgba(34,211,238,.20)),transparent 60%);}#solis-prism-backdrop::after{background:radial-gradient(circle at 75% 70%,var(--prism-aurora-2,rgba(168,85,247,.16)),transparent 60%);animation-delay:-7s;}#solis-prism-backdrop.has-wallpaper::before,#solis-prism-backdrop.has-wallpaper::after{display:none;}#solis-prism-backdrop .solis-prism-scrim{position:absolute;inset:0;background:var(--bg-root,#090A0E);opacity:var(--prism-scrim-alpha,0);transition:opacity .3s ease;}@keyframes solisPrismAurora{0%{transform:translate3d(-3%,-2%,0) scale(1);opacity:.78;}100%{transform:translate3d(4%,3%,0) scale(1.1);opacity:1;}}.solis-prism-panel{margin:14px 0 4px;padding:12px 14px;border-radius:12px;border:1px solid var(--border-subtle,rgba(148,163,184,.25));background:var(--bg-elevated,rgba(148,163,184,.08));}.solis-prism-row{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-top:8px;}.solis-prism-pill{display:inline-flex;align-items:center;gap:6px;padding:5px 11px;border-radius:999px;border:1px solid var(--border-subtle,rgba(148,163,184,.3));background:var(--bg-card,transparent);color:var(--text-primary,#e2e8f0);cursor:pointer;font-size:calc(12px * var(--ui-font-scale, 1));transition:all .2s;}.solis-prism-pill.active{border-color:var(--accent-gold,#38bdf8);box-shadow:0 0 0 1px var(--accent-gold,#38bdf8);font-weight:600;}.solis-prism-dot{width:10px;height:10px;border-radius:50%;display:inline-block;flex-shrink:0;}.solis-ep-pager{display:flex;flex-wrap:wrap;gap:6px;margin:8px 0 10px;}.solis-ep-page-btn,.solis-chip-toggle-btn{padding:4px 10px;border-radius:999px;border:1px solid var(--border-subtle,rgba(148,163,184,.3));background:var(--bg-elevated,rgba(148,163,184,.12));color:var(--text-primary,inherit);cursor:pointer;font-size:calc(12px * var(--ui-font-scale, 1));}.solis-ep-page-btn.active{background:var(--accent-gold,#38bdf8);color:#fff;border-color:transparent;}.solis-ep-hidden,.solis-chip-collapsed{display:none!important;}`;
    document.head.appendChild(st);
  }

  let backdrop = document.getElementById('solis-prism-backdrop');
  if (!backdrop) {
    backdrop = document.createElement('div');
    backdrop.id = 'solis-prism-backdrop';
    backdrop.innerHTML = '<div class="solis-prism-scrim"></div>';
    document.body.prepend(backdrop);
  }

  const PRISM_VAR_NAMES = ['--bg-root', '--bg-surface', '--bg-card', '--bg-glass', '--bg-elevated', '--text-primary', '--text-secondary', '--accent-gold', '--border-subtle', '--bg', '--surface', '--surface-2', '--text', '--muted', '--accent', '--border', '--prism-aurora-1', '--prism-aurora-2'];

  const clearPrismVars = () => {
    const root = document.documentElement;
    root.removeAttribute('data-prism-theme');
    PRISM_VAR_NAMES.forEach((k) => root.style.removeProperty(k));
  };

  const applyWallpaperState = () => {
    const root = document.documentElement;
    const bgData = localStorage.getItem(BG_KEY) || '';
    const alpha = parseFloat(localStorage.getItem(ALPHA_KEY) || '0.76');
    if (bgData) {
      backdrop.classList.add('has-wallpaper');
      backdrop.style.backgroundImage = `url(${bgData})`;
      root.style.setProperty('--prism-scrim-alpha', String((alpha * 0.65).toFixed(2)));
    } else {
      backdrop.classList.remove('has-wallpaper');
      backdrop.style.backgroundImage = '';
      root.style.setProperty('--prism-scrim-alpha', '0');
    }
    document.body.style.background = 'transparent';
  };

  const applyPrismState = () => {
    const tid = (localStorage.getItem(THEME_KEY) || '').trim();
    const root = document.documentElement;
    if (tid && PRISM_THEMES[tid]) {
      const t = PRISM_THEMES[tid];
      root.setAttribute('data-theme', t.mode);
      root.setAttribute('data-prism-theme', tid);
      root.style.setProperty('--bg-root', t.bg);
      root.style.setProperty('--bg-surface', t.surface);
      root.style.setProperty('--bg-card', t.card);
      root.style.setProperty('--bg-glass', t.glass);
      root.style.setProperty('--bg-elevated', t.elevated);
      root.style.setProperty('--text-primary', t.text);
      root.style.setProperty('--text-secondary', t.muted);
      root.style.setProperty('--accent-gold', t.accent);
      root.style.setProperty('--border-subtle', t.border);
      root.style.setProperty('--bg', t.bg);
      root.style.setProperty('--surface', t.card);
      root.style.setProperty('--surface-2', t.elevated);
      root.style.setProperty('--text', t.text);
      root.style.setProperty('--muted', t.muted);
      root.style.setProperty('--accent', t.accent);
      root.style.setProperty('--border', t.border);
      root.style.setProperty('--prism-aurora-1', t.a1);
      root.style.setProperty('--prism-aurora-2', t.a2);
    } else {
      clearPrismVars();
    }
    applyWallpaperState();
  };

  window.__reapplyPrismStateIfActive = applyPrismState;
  window.__clearPrismThemeOverride = () => {
    try { localStorage.removeItem(THEME_KEY); } catch {}
    clearPrismVars();
    document.querySelectorAll('#solis-prism-theme-pills [data-prism-id]').forEach((b) => b.classList.remove('active'));
    applyWallpaperState();
  };

  const storedScale = localStorage.getItem('solis_desktop_font_scale');
  if (storedScale !== null && typeof applySolisFontScale === 'function') {
    applySolisFontScale(Number(storedScale), false);
  }
  const storedStdTheme = (localStorage.getItem('solis_desktop_theme') || '').trim();
  if (storedStdTheme && !(localStorage.getItem(THEME_KEY) || '').trim()) {
    applyTheme(storedStdTheme);
  }

  const ensurePrismSettingsPanel = () => {
    const host = document.querySelector('.settings-pane[data-settings-pane="appearance"] .settings-card');
    if (!host) return;
    let panel = document.getElementById('solis-prism-settings-panel');
    if (panel) {
      if (panel.parentElement !== host) {
        const actions = host.querySelector('.setting-actions');
        if (actions) host.insertBefore(panel, actions);
        else host.appendChild(panel);
      }
      return;
    }
    panel = document.createElement('div');
    panel.id = 'solis-prism-settings-panel';
    panel.className = 'solis-prism-panel';
    const curT = (localStorage.getItem(THEME_KEY) || '').trim();
    const curA = localStorage.getItem(ALPHA_KEY) || '0.76';
    panel.innerHTML = `<div style="font-size:calc(13px * var(--ui-font-scale, 1));font-weight:600;">日光棱镜主题 (5 浅色 / 2 深色)</div><div class="solis-prism-row" id="solis-prism-theme-pills">${Object.entries(PRISM_THEMES).map(([id, v]) => `<button type="button" class="solis-prism-pill ${curT === id ? 'active' : ''}" data-prism-id="${id}"><span class="solis-prism-dot" style="background:${v.dot}"></span>${v.name}</button>`).join('')}</div><div class="solis-prism-row" style="margin-top:10px;"><label class="solis-prism-pill" style="cursor:pointer;">选择本地壁纸<input type="file" id="solis-prism-bg-input" accept="image/*" style="display:none;"></label><button type="button" class="solis-prism-pill" id="solis-prism-bg-clear">恢复动态极光</button><span style="font-size:calc(12px * var(--ui-font-scale, 1));opacity:.75;margin-left:4px;">通透度:</span>${[['通透', '0.58'], ['适中', '0.76'], ['柔和', '0.88']].map(([lbl, val]) => `<button type="button" class="solis-prism-pill ${curA === val ? 'active' : ''}" data-prism-alpha="${val}">${lbl}</button>`).join('')}</div>`;
    const actions = host.querySelector('.setting-actions');
    if (actions) host.insertBefore(panel, actions);
    else host.appendChild(panel);

    panel.querySelectorAll('[data-prism-id]').forEach((btn) => btn.addEventListener('click', () => {
      try {
        localStorage.setItem(THEME_KEY, btn.dataset.prismId);
        localStorage.removeItem('solis_desktop_theme');
      } catch {}
      panel.querySelectorAll('[data-prism-id]').forEach((b) => b.classList.toggle('active', b === btn));
      applyPrismState();
    }));
    panel.querySelectorAll('[data-prism-alpha]').forEach((btn) => btn.addEventListener('click', () => {
      try { localStorage.setItem(ALPHA_KEY, btn.dataset.prismAlpha); } catch {}
      panel.querySelectorAll('[data-prism-alpha]').forEach((b) => b.classList.toggle('active', b === btn));
      applyPrismState();
    }));
    document.getElementById('solis-prism-bg-clear')?.addEventListener('click', () => {
      try { localStorage.removeItem(BG_KEY); } catch {}
      applyPrismState();
      if (typeof showToast === 'function') showToast('已恢复动态极光背景');
    });
    document.getElementById('solis-prism-bg-input')?.addEventListener('change', (ev) => {
      const f = ev.target.files?.[0];
      if (!f) return;
      const rd = new FileReader();
      rd.onload = () => {
        const img = new Image();
        img.onload = () => {
          const maxSide = 1600;
          const scale = Math.min(1, maxSide / Math.max(img.width, img.height));
          const cw = Math.round(img.width * scale);
          const ch = Math.round(img.height * scale);
          const cv = document.createElement('canvas');
          cv.width = cw;
          cv.height = ch;
          cv.getContext('2d').drawImage(img, 0, 0, cw, ch);
          try {
            localStorage.setItem(BG_KEY, cv.toDataURL('image/jpeg', 0.84));
            applyPrismState();
            if (typeof showToast === 'function') showToast('自定义壁纸已应用');
          } catch (e) {
            if (typeof showToast === 'function') showToast('壁纸体积过大，请选择较小图片');
          }
        };
        img.src = rd.result;
      };
      rd.readAsDataURL(f);
      ev.target.value = '';
    });
  };

  const syncEpisodePagination = () => {
    const grid = document.getElementById('detail-episode-grid');
    if (!grid) return;
    const btns = Array.from(grid.children).filter((el) => el.tagName === 'BUTTON' || el.matches('a,.ep-btn,.episode-btn'));
    const prevPager = grid.previousElementSibling?.classList.contains('solis-ep-pager') ? grid.previousElementSibling : null;
    if (btns.length <= 50) {
      if (prevPager) prevPager.remove();
      btns.forEach((b) => b.classList.remove('solis-ep-hidden'));
      return;
    }
    const sig = `${btns.length}:${btns[0]?.textContent || ''}`;
    if (grid.dataset.solisPagerSig === sig && prevPager) return;
    grid.dataset.solisPagerSig = sig;
    if (prevPager) prevPager.remove();
    const pageCount = Math.ceil(btns.length / 50);
    let curPage = Math.max(0, Math.floor(Math.max(0, btns.findIndex((b) => b.classList.contains('active'))) / 50));
    const pager = document.createElement('div');
    pager.className = 'solis-ep-pager';
    const showPage = (p) => {
      curPage = p;
      btns.forEach((b, i) => b.classList.toggle('solis-ep-hidden', i < p * 50 || i >= (p + 1) * 50));
      Array.from(pager.children).forEach((pb, i) => pb.classList.toggle('active', i === p));
    };
    for (let p = 0; p < pageCount; p++) {
      const pb = document.createElement('button');
      pb.type = 'button';
      pb.className = 'solis-ep-page-btn';
      pb.textContent = `${p * 50 + 1}-${Math.min((p + 1) * 50, btns.length)}`;
      pb.addEventListener('click', () => showPage(p));
      pager.appendChild(pb);
    }
    grid.parentNode.insertBefore(pager, grid);
    showPage(curPage);
  };

  const syncCollapsibleChips = () => {
    const selectors = ['#detail-route-tabs', '#live-group-pills', '#live-source-pills', '#live-source-tabs'];
    selectors.forEach((sel) => {
      const box = document.querySelector(sel);
      if (!box) return;
      const items = Array.from(box.children).filter((el) => !el.classList.contains('solis-chip-toggle-btn'));
      let toggle = box.querySelector(':scope > .solis-chip-toggle-btn');
      if (items.length <= 6) {
        if (toggle) toggle.remove();
        items.forEach((el) => el.classList.remove('solis-chip-collapsed'));
        return;
      }
      const extra = items.length - 6;
      if (!toggle) {
        toggle = document.createElement('button');
        toggle.type = 'button';
        toggle.className = 'solis-chip-toggle-btn';
        toggle.dataset.expanded = '0';
        toggle.addEventListener('click', () => {
          const exp = toggle.dataset.expanded === '1' ? '0' : '1';
          toggle.dataset.expanded = exp;
          syncBox();
        });
        box.appendChild(toggle);
      }
      const syncBox = () => {
        const exp = toggle.dataset.expanded === '1';
        items.forEach((el, idx) => el.classList.toggle('solis-chip-collapsed', !exp && idx >= 6));
        toggle.textContent = exp ? '收起 ▲' : `展开 (+${extra}) ▼`;
      };
      syncBox();
    });
  };

  applyPrismState();
  ensurePrismSettingsPanel();
  syncEpisodePagination();
  syncCollapsibleChips();
  let timer = null;
  const obs = new MutationObserver(() => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      ensurePrismSettingsPanel();
      syncEpisodePagination();
      syncCollapsibleChips();
    }, 120);
  });
  obs.observe(document.body, { childList: true, subtree: true });
}
initSolisDesktopSyncUpgrades();

let srSpiderDialogSession = null;

function ensureSpiderDialogModal() {
  if (!document.getElementById('sr-spider-dialog-style')) {
    const style = document.createElement('style');
    style.id = 'sr-spider-dialog-style';
    style.textContent = `
      #sr-spider-dialog-modal { z-index: 9500; }
      #sr-spider-dialog-modal .sr-sd-card {
        position: relative;
        z-index: 1;
        width: min(500px, 92vw);
        max-height: 86vh;
        display: flex;
        flex-direction: column;
        overflow: hidden;
      }
      #sr-spider-dialog-modal .sr-sd-body {
        display: flex;
        flex-direction: column;
        gap: 12px;
        overflow-y: auto;
        padding: 16px 20px;
      }
      #sr-spider-dialog-modal .sr-sd-status {
        padding: 8px 12px;
        border-radius: 10px;
        background: rgba(124, 58, 237, 0.12);
        color: var(--text-primary, #1f1635);
        font-size: 13px;
        line-height: 1.45;
      }
      #sr-spider-dialog-modal .sr-sd-msg {
        margin: 0;
        font-size: 14px;
        line-height: 1.55;
        white-space: pre-wrap;
        word-break: break-word;
        color: var(--text-secondary, #4b5563);
      }
      #sr-spider-dialog-modal .sr-sd-blocks {
        display: flex;
        flex-direction: column;
        gap: 10px;
      }
      #sr-spider-dialog-modal .sr-sd-block-text {
        font-size: 13px;
        line-height: 1.55;
        white-space: pre-wrap;
        word-break: break-word;
        color: var(--text-primary, #1f1635);
      }
      #sr-spider-dialog-modal .sr-sd-qr-wrap {
        display: flex;
        justify-content: center;
        padding: 12px;
        border-radius: 14px;
        background: #ffffff;
        border: 1px solid rgba(0, 0, 0, 0.08);
      }
      #sr-spider-dialog-modal .sr-sd-qr-wrap img {
        max-width: 240px;
        max-height: 240px;
        width: auto;
        height: auto;
        image-rendering: pixelated;
        display: block;
      }
      #sr-spider-dialog-modal .sr-sd-click-btn,
      #sr-spider-dialog-modal .sr-sd-list-btn {
        width: 100%;
        text-align: left;
        padding: 10px 14px;
        border-radius: 10px;
        border: 1px solid rgba(124, 58, 237, 0.22);
        background: rgba(124, 58, 237, 0.06);
        color: var(--text-primary, #1f1635);
        font-size: 13px;
        font-weight: 500;
        cursor: pointer;
        transition: background 0.15s ease, transform 0.12s ease;
      }
      #sr-spider-dialog-modal .sr-sd-click-btn:hover,
      #sr-spider-dialog-modal .sr-sd-list-btn:hover {
        background: rgba(124, 58, 237, 0.14);
      }
      #sr-spider-dialog-modal .sr-sd-inputs {
        display: flex;
        flex-direction: column;
        gap: 10px;
      }
      #sr-spider-dialog-modal .sr-sd-input {
        width: 100%;
        box-sizing: border-box;
        padding: 10px 12px;
        border-radius: 10px;
        border: 1px solid rgba(124, 58, 237, 0.28);
        background: rgba(255, 255, 255, 0.92);
        color: #1f1635;
        font-size: 13px;
        outline: none;
      }
      #sr-spider-dialog-modal .sr-sd-input:focus {
        border-color: #7c3aed;
        box-shadow: 0 0 0 3px rgba(124, 58, 237, 0.16);
      }
      #sr-spider-dialog-modal .sr-sd-choices {
        display: flex;
        flex-direction: column;
        gap: 8px;
      }
      #sr-spider-dialog-modal .sr-sd-choice-row {
        display: flex;
        align-items: center;
        gap: 10px;
        padding: 9px 12px;
        border-radius: 10px;
        border: 1px solid rgba(124, 58, 237, 0.18);
        background: rgba(124, 58, 237, 0.04);
        cursor: pointer;
        font-size: 13px;
        color: var(--text-primary, #1f1635);
      }
      #sr-spider-dialog-modal .sr-sd-choice-row input {
        accent-color: #7c3aed;
        width: 16px;
        height: 16px;
        margin: 0;
        flex: 0 0 auto;
      }
      #sr-spider-dialog-modal .sr-sd-footer {
        display: flex;
        justify-content: flex-end;
        align-items: center;
        gap: 10px;
        padding: 12px 20px 16px;
        border-top: 1px solid rgba(124, 58, 237, 0.12);
      }
      #sr-spider-dialog-modal .sr-sd-footer .sr-sd-neutral {
        margin-right: auto;
      }
      #sr-spider-dialog-modal .sr-sd-busy {
        opacity: 0.62;
        pointer-events: none;
      }
      body.dark-mode #sr-spider-dialog-modal .sr-sd-input {
        background: rgba(24, 24, 34, 0.92);
        color: #f4f4f6;
        border-color: rgba(167, 139, 250, 0.35);
      }
    `;
    document.head.appendChild(style);
  }
  let overlay = document.getElementById('sr-spider-dialog-modal');
  if (overlay) return overlay;
  overlay = document.createElement('div');
  overlay.id = 'sr-spider-dialog-modal';
  overlay.className = 'site-modal hidden';
  overlay.innerHTML = `
    <div class="site-modal-backdrop" id="sr-sd-backdrop"></div>
    <div class="site-modal-sheet drive-modal-sheet sr-sd-card" role="dialog" aria-modal="true" aria-labelledby="sr-sd-title">
      <div class="site-modal-header">
        <h3 id="sr-sd-title">源配置</h3>
        <button type="button" class="icon-btn-sm modal-close" id="sr-sd-close" title="关闭" aria-label="关闭">✕</button>
      </div>
      <div class="sr-sd-body" id="sr-sd-body"></div>
      <div class="sr-sd-footer" id="sr-sd-footer"></div>
    </div>
  `;
  document.body.appendChild(overlay);
  const closeBtn = overlay.querySelector('#sr-sd-close');
  const backdrop = overlay.querySelector('#sr-sd-backdrop');
  const handleDismiss = () => {
    if (srSpiderDialogSession?.cancel) srSpiderDialogSession.cancel();
    else overlay.classList.add('hidden');
  };
  closeBtn.addEventListener('click', handleDismiss);
  backdrop.addEventListener('click', handleDismiss);
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !overlay.classList.contains('hidden')) {
      e.preventDefault();
      handleDismiss();
    }
  });
  return overlay;
}

function openSpiderActionDialog(sourceId, fallbackTitle, initialDialog, initialToast = '') {
  const overlay = ensureSpiderDialogModal();
  const titleEl = overlay.querySelector('#sr-sd-title');
  const bodyEl = overlay.querySelector('#sr-sd-body');
  const footerEl = overlay.querySelector('#sr-sd-footer');

  let currentDialog = initialDialog;
  let inFlight = false;
  let polling = false;
  let pollTimer = null;
  let inputEls = {};

  const dialogSnapshot = (d) =>
    JSON.stringify({
      id: d?.dialog_id || '',
      t: d?.title || '',
      m: d?.message || '',
      b: d?.blocks || [],
      i: d?.items || [],
      cm: d?.choice_mode || '',
      ci: d?.checked_item ?? -1,
      btns: d?.buttons || {},
    });
  let lastSnap = dialogSnapshot(initialDialog);

  const shouldPollDialog = (d) => {
    if (!d?.dialog_id) return false;
    const blocks = Array.isArray(d.blocks) ? d.blocks : [];
    if (blocks.some((b) => b?.kind === 'image')) return true;
    const text = `${d.title || ''} ${d.message || ''} ${blocks.map((b) => b?.text || '').join(' ')}`;
    if (/二维码|扫码|请稍候|等待|登录|生成/i.test(text)) return true;
    return (!Array.isArray(d.inputs) || d.inputs.length === 0) && (!Array.isArray(d.items) || d.items.length === 0);
  };

  const stopPoll = () => {
    if (pollTimer) {
      clearTimeout(pollTimer);
      pollTimer = null;
    }
  };

  const schedulePoll = () => {
    stopPoll();
    if (!currentDialog || !shouldPollDialog(currentDialog) || overlay.classList.contains('hidden')) return;
    pollTimer = setTimeout(async () => {
      pollTimer = null;
      if (inFlight || polling || !currentDialog?.dialog_id || overlay.classList.contains('hidden')) {
        schedulePoll();
        return;
      }
      polling = true;
      try {
        const res = await invoke('cms_spider_dialog_reply', {
          sourceId,
          payload: { dialog_id: currentDialog.dialog_id, event_type: 'poll' },
        });
        const msg = String(res?.toast || '').trim();
        if (msg) showToast(msg, 3400);
        if (res?.closed) {
          closeModal();
          await refreshHomeIfNeeded();
          return;
        }
        if (res?.dialog?.dialog_id) {
          const nextSnap = dialogSnapshot(res.dialog);
          if (nextSnap !== lastSnap || msg) {
            renderDialog(res.dialog, msg);
          } else {
            currentDialog = res.dialog;
            schedulePoll();
          }
          return;
        }
      } catch (_) {
        // 轮询出错时继续下一轮
      } finally {
        polling = false;
      }
      schedulePoll();
    }, 900);
  };

  const collectInputs = () => {
    const map = {};
    for (const [id, el] of Object.entries(inputEls)) {
      map[id] = String(el?.value ?? '');
    }
    return map;
  };

  const setBusy = (busy) => {
    inFlight = busy;
    bodyEl.classList.toggle('sr-sd-busy', busy);
    footerEl.classList.toggle('sr-sd-busy', busy);
  };

  const refreshHomeIfNeeded = async () => {
    if (state.currentView !== 'home') return;
    const activeSid = $('home-source-select')?.value || '';
    if (activeSid !== sourceId) return;
    state.homeFeedCache.delete(sourceId || '__default__');
    const prefix = `${sourceId}|`;
    for (const k of Array.from(state.homeCategoryCache.keys())) {
      if (k.startsWith(prefix)) state.homeCategoryCache.delete(k);
    }
    try {
      if (state.homeCategoryId) {
        await loadHomeCategoryPage(sourceId, state.homeCategoryId, 1, false, true);
      } else {
        await loadHomeGrid(true);
      }
    } catch (_) {
      // 忽略刷新异常
    }
  };

  const closeModal = () => {
    stopPoll();
    srSpiderDialogSession = null;
    overlay.classList.add('hidden');
    bodyEl.innerHTML = '';
    footerEl.innerHTML = '';
    inputEls = {};
  };

  const sendReply = async (replyParams) => {
    if (inFlight || !currentDialog?.dialog_id) return;
    stopPoll();
    setBusy(true);
    try {
      const payload = {
        dialog_id: currentDialog.dialog_id,
        inputs: collectInputs(),
        ...replyParams,
      };
      const res = await invoke('cms_spider_dialog_reply', { sourceId, payload });
      const msg = String(res?.toast || '').trim();
      if (msg) showToast(msg, 3400);
      if (res?.dialog?.dialog_id && !res?.closed) {
        renderDialog(res.dialog, msg);
        return;
      }
      closeModal();
      await refreshHomeIfNeeded();
    } catch (err) {
      showToast(`提交弹窗操作失败: ${err}`, 3800);
      schedulePoll();
    } finally {
      setBusy(false);
    }
  };

  const cancelDialog = async () => {
    if (inFlight) return;
    stopPoll();
    if (!currentDialog?.dialog_id) {
      closeModal();
      return;
    }
    setBusy(true);
    try {
      const res = await invoke('cms_spider_dialog_reply', {
        sourceId,
        payload: { dialog_id: currentDialog.dialog_id, event_type: 'cancel', inputs: collectInputs() },
      });
      const msg = String(res?.toast || '').trim();
      if (msg) showToast(msg, 3200);
    } catch (_) {
      // 关闭弹窗时忽略取消异常
    } finally {
      setBusy(false);
      closeModal();
    }
  };

  const renderDialog = (dlg, statusMsg = '') => {
    currentDialog = dlg;
    lastSnap = dialogSnapshot(dlg);
    inputEls = {};
    titleEl.textContent = String(dlg?.title || fallbackTitle || '源配置');
    bodyEl.innerHTML = '';
    footerEl.innerHTML = '';

    if (statusMsg) {
      const st = document.createElement('div');
      st.className = 'sr-sd-status';
      st.textContent = statusMsg;
      bodyEl.appendChild(st);
    }

    const message = String(dlg?.message || '').trim();
    if (message) {
      const msgEl = document.createElement('p');
      msgEl.className = 'sr-sd-msg';
      msgEl.textContent = message;
      bodyEl.appendChild(msgEl);
    }

    const blocks = Array.isArray(dlg?.blocks) ? dlg.blocks : [];
    if (blocks.length > 0) {
      const blocksWrap = document.createElement('div');
      blocksWrap.className = 'sr-sd-blocks';
      for (const blk of blocks) {
        if (blk?.kind === 'image' && blk.data_url) {
          const qrWrap = document.createElement('div');
          qrWrap.className = 'sr-sd-qr-wrap';
          const img = document.createElement('img');
          img.src = blk.data_url;
          img.alt = '二维码';
          qrWrap.appendChild(img);
          blocksWrap.appendChild(qrWrap);
        } else if (blk?.kind === 'button' || (blk?.clickable && blk?.id)) {
          const btn = document.createElement('button');
          btn.type = 'button';
          btn.className = 'sr-sd-click-btn';
          btn.textContent = String(blk.text || '点击操作');
          btn.addEventListener('click', () => sendReply({ event_type: 'view_click', view_id: blk.id }));
          blocksWrap.appendChild(btn);
        } else if (blk?.text) {
          const txt = document.createElement('div');
          txt.className = 'sr-sd-block-text';
          txt.textContent = String(blk.text);
          blocksWrap.appendChild(txt);
        }
      }
      if (blocksWrap.childElementCount > 0) bodyEl.appendChild(blocksWrap);
    }

    const inputs = Array.isArray(dlg?.inputs) ? dlg.inputs : [];
    if (inputs.length > 0) {
      const inputsWrap = document.createElement('div');
      inputsWrap.className = 'sr-sd-inputs';
      for (const inp of inputs) {
        const el = document.createElement('input');
        const inputTypeVal = Number(inp?.input_type || 0);
        el.type = (inputTypeVal & 0x80) !== 0 ? 'password' : 'text';
        el.className = 'sr-sd-input';
        el.value = String(inp?.value ?? '');
        el.placeholder = String(inp?.hint || '请输入内容...');
        if (dlg?.buttons?.positive) {
          el.addEventListener('keydown', (ev) => {
            if (ev.key === 'Enter') {
              ev.preventDefault();
              sendReply({ event_type: 'button', which: -1 });
            }
          });
        }
        inputEls[String(inp.id)] = el;
        inputsWrap.appendChild(el);
      }
      bodyEl.appendChild(inputsWrap);
    }

    const items = Array.isArray(dlg?.items) ? dlg.items : [];
    const choiceMode = String(dlg?.choice_mode || 'none');
    if (items.length > 0) {
      const choicesWrap = document.createElement('div');
      choicesWrap.className = 'sr-sd-choices';
      if (choiceMode === 'single' || choiceMode === 'multi') {
        const radioName = `sr-sd-choice-${dlg.dialog_id}`;
        for (const it of items) {
          const idx = Number(it.index);
          const checked = Boolean(it.checked) || (choiceMode === 'single' && idx === Number(dlg?.checked_item ?? -1));
          const row = document.createElement('label');
          row.className = 'sr-sd-choice-row';
          const input = document.createElement('input');
          input.type = choiceMode === 'single' ? 'radio' : 'checkbox';
          if (choiceMode === 'single') input.name = radioName;
          input.checked = checked;
          input.addEventListener('change', () => {
            sendReply({ event_type: 'choice', which: idx, checked: Boolean(input.checked) });
          });
          const labelSpan = document.createElement('span');
          labelSpan.textContent = String(it.label ?? '');
          row.appendChild(input);
          row.appendChild(labelSpan);
          choicesWrap.appendChild(row);
        }
      } else {
        for (const it of items) {
          const btn = document.createElement('button');
          btn.type = 'button';
          btn.className = 'sr-sd-list-btn';
          btn.textContent = String(it.label ?? '');
          btn.addEventListener('click', () => sendReply({ event_type: 'item', which: Number(it.index) }));
          choicesWrap.appendChild(btn);
        }
      }
      bodyEl.appendChild(choicesWrap);
    }

    const btns = dlg?.buttons || {};
    let hasFooterBtn = false;
    if (btns.neutral) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'btn-ghost btn-sm sr-sd-neutral';
      b.textContent = String(btns.neutral);
      b.addEventListener('click', () => sendReply({ event_type: 'button', which: -3 }));
      footerEl.appendChild(b);
      hasFooterBtn = true;
    }
    if (btns.negative) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'btn-glass btn-sm';
      b.textContent = String(btns.negative);
      b.addEventListener('click', () => sendReply({ event_type: 'button', which: -2 }));
      footerEl.appendChild(b);
      hasFooterBtn = true;
    }
    if (btns.positive) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'btn-gold btn-sm';
      b.textContent = String(btns.positive);
      b.addEventListener('click', () => sendReply({ event_type: 'button', which: -1 }));
      footerEl.appendChild(b);
      hasFooterBtn = true;
    }
    if (!hasFooterBtn) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'btn-glass btn-sm';
      b.textContent = '关闭';
      b.addEventListener('click', () => cancelDialog());
      footerEl.appendChild(b);
    }

    const firstInput = Object.values(inputEls)[0];
    if (firstInput) {
      setTimeout(() => firstInput.focus(), 30);
    }
    schedulePoll();
  };

  srSpiderDialogSession = { cancel: cancelDialog };
  renderDialog(initialDialog, initialToast);
  overlay.classList.remove('hidden');
  schedulePoll();
}

(() => {
  const heicCache = new Map();
  const heicInflight = new Map();
  const heicQueue = [];
  let heicActive = 0;
  const HEIC_CONCURRENCY = 4;

  function extractHeicOriginalUrl(rawSrc) {
    const s = String(rawSrc || '').trim();
    if (!s || s.startsWith('data:') || s.startsWith('blob:')) return '';
    let candidate = s;
    const imgMatch = s.match(/\/img\?[^#]*?\burl=([^&#]+)/i);
    if (imgMatch) {
      try {
        candidate = decodeURIComponent(imgMatch[1]);
      } catch {
        candidate = imgMatch[1];
      }
    }
    return /(\.heic(\?|$|#)|fqnovelpic\.com)/i.test(candidate) ? candidate : '';
  }

  function pumpHeicQueue() {
    while (heicActive < HEIC_CONCURRENCY && heicQueue.length > 0) {
      const task = heicQueue.shift();
      heicActive++;
      task().finally(() => {
        heicActive--;
        pumpHeicQueue();
      });
    }
  }

  function resolveHeicDataUrl(url) {
    if (heicCache.has(url)) {
      return Promise.resolve(heicCache.get(url));
    }
    if (heicInflight.has(url)) {
      return heicInflight.get(url);
    }
    const p = new Promise((resolve, reject) => {
      heicQueue.push(async () => {
        try {
          const dataUrl = await invoke('decode_heic_to_data_url', { url });
          if (heicCache.size > 240) {
            heicCache.clear();
          }
          heicCache.set(url, dataUrl);
          resolve(dataUrl);
        } catch (err) {
          reject(err);
        } finally {
          heicInflight.delete(url);
        }
      });
      pumpHeicQueue();
    });
    heicInflight.set(url, p);
    return p;
  }

  document.addEventListener('error', (ev) => {
    const img = ev?.target;
    if (!img || img.tagName !== 'IMG') return;
    if (img.dataset.heicTried === '1') return;
    const origUrl = extractHeicOriginalUrl(img.currentSrc || img.getAttribute('src') || '');
    if (!origUrl) return;
    img.dataset.heicTried = '1';
    resolveHeicDataUrl(origUrl)
      .then((dataUrl) => {
        if (!dataUrl || !img.isConnected) return;
        img.src = dataUrl;
        img.classList.remove('broken');
      })
      .catch(() => {});
  }, true);
})();

// =========================================================
// 自动音频线路识别 + 高清专辑海报 + 同步滚动 LRC 歌词视觉模式
// =========================================================
const AUDIO_EXT_RE = /\.(mp3|flac|m4a|aac|wav|ogg|ape|wma)(?:$|[?#&])/i;
const AUDIO_HINT_RE = /(音乐|易听|酷我|网易云|qq音乐|酷狗|听书|有声|电台|戏曲|评书|相声|dj|music|audio)/i;
const VIDEO_OVERRIDE_RE = /(mv|演唱会|现场版视频|4k|1080p|蓝光|mkv|mp4)/i;

function isLikelyAudioRoute(req, resolvedUrl = '') {
  if (!req || req.source_id === 'live') return false;
  const url = String(resolvedUrl || req.url || '');
  const metaText = `${req.source_name || ''} ${req.route_name || ''} ${req.vod_name || ''} ${req.episode_name || ''}`;
  if (AUDIO_EXT_RE.test(url)) return true;
  if (VIDEO_OVERRIDE_RE.test(`${req.route_name || ''} ${req.episode_name || ''}`)) return false;
  return AUDIO_HINT_RE.test(`${req.source_name || ''} ${req.route_name || ''}`);
}

function setMusicPoster(url) {
  const posterImg = $('music-poster-img');
  const bgEl = $('music-visual-bg');
  const raw = String(url || '').trim();
  const safeSrc = raw ? (typeof imgProxyUrl === 'function' ? imgProxyUrl(raw) : raw) : '';
  if (posterImg) {
    if (safeSrc) {
      posterImg.src = safeSrc;
      posterImg.style.visibility = 'visible';
    } else {
      posterImg.removeAttribute('src');
      posterImg.style.visibility = 'hidden';
    }
  }
  if (bgEl) {
    bgEl.style.backgroundImage = safeSrc ? `url("${safeSrc.replace(/"/g, '%22')}")` : 'none';
  }
}

function renderMusicLyrics(lyrics, emptyMsg = '纯音乐 / 暂无匹配歌词，尽情聆听') {
  const box = $('music-lyrics-scroll');
  if (!box) return;
  state.musicLyrics = Array.isArray(lyrics) ? lyrics : [];
  state.musicActiveLyricIdx = -1;
  box.innerHTML = '';
  if (!state.musicLyrics.length) {
    const ph = document.createElement('div');
    ph.className = 'music-lyric-placeholder';
    ph.textContent = emptyMsg;
    box.appendChild(ph);
    return;
  }
  const frag = document.createDocumentFragment();
  state.musicLyrics.forEach((line, idx) => {
    const row = document.createElement('div');
    row.className = 'music-lyric-line';
    row.dataset.idx = String(idx);
    row.textContent = line.text || '';
    if (line.translation) {
      const tr = document.createElement('div');
      tr.className = 'music-lyric-trans';
      tr.textContent = line.translation;
      row.appendChild(tr);
    }
    row.addEventListener('click', () => {
      if (typeof line.time_secs === 'number' && Number.isFinite(line.time_secs)) {
        invoke('player_seek', { position: line.time_secs }).catch(() => {});
      }
    });
    frag.appendChild(row);
  });
  box.appendChild(frag);
}

function enterMusicVisualMode(req) {
  if (!req) return;
  const token = `${req.source_id || ''}:${req.vod_id || ''}:${req.episode_index || 0}:${req.episode_name || ''}`;
  const alreadySame = state.audioVisualMode && state.musicVisualToken === token;
  state.audioVisualMode = true;
  state.musicVisualToken = token;
  const stage = $('music-visual-stage');
  if (stage) stage.classList.remove('hidden');
  if (typeof startDesktopMusicViz === 'function') startDesktopMusicViz(req);
  if (typeof refreshDesktopMusicControls === 'function') refreshDesktopMusicControls();
  if (typeof _syncMusicFavButtons === 'function') _syncMusicFavButtons();
  syncViewportToNative();
  if (alreadySame) return;

  const titleEl = $('music-song-title');
  const artistEl = $('music-song-artist');
  const badgeEl = $('music-song-badge');
  if (titleEl) titleEl.textContent = req.episode_name || req.vod_name || '正在播放音频';
  if (artistEl) artistEl.textContent = req.vod_name || req.source_name || '';
  if (badgeEl) badgeEl.textContent = '音频模式 · 匹配歌词中';
  setMusicPoster(req.vod_pic || '');
  renderMusicLyrics([], '正在匹配专辑海报与同步歌词...');

  const fetchSeq = (state.musicFetchSeq = (state.musicFetchSeq || 0) + 1);
  invoke('player_fetch_music_visuals', {
    vodName: req.vod_name || '',
    episodeName: req.episode_name || '',
    fallbackPoster: req.vod_pic || '',
  })
    .then((res) => {
      if (fetchSeq !== state.musicFetchSeq || !state.audioVisualMode || !res) return;
      if (titleEl && res.song_name) titleEl.textContent = res.song_name;
      if (artistEl) {
        const meta = [res.artist, res.album].filter(Boolean).join(' · ');
        artistEl.textContent = meta || req.vod_name || '';
      }
      if (res.poster_url) setMusicPoster(res.poster_url);
      if (badgeEl) {
        badgeEl.textContent =
          res.lyrics && res.lyrics.length
            ? `音频模式 · ${res.source === 'netease' ? '网易云歌词' : '同步歌词'}`
            : '音频模式 · 纯音乐';
      }
      renderMusicLyrics(res.lyrics || []);
    })
    .catch(() => {
      if (fetchSeq !== state.musicFetchSeq || !state.audioVisualMode) return;
      if (badgeEl) badgeEl.textContent = '音频模式';
      renderMusicLyrics([], '暂无在线歌词，尽情聆听');
    });
}

function exitMusicVisualMode() {
  const wasActive = Boolean(state.audioVisualMode);
  state.audioVisualMode = false;
  state.musicVisualToken = '';
  state.musicLyrics = [];
  state.musicActiveLyricIdx = -1;
  const stage = $('music-visual-stage');
  if (stage) stage.classList.add('hidden');
  if (typeof stopDesktopMusicViz === 'function') stopDesktopMusicViz();
  if (wasActive && state.currentView === 'player') {
    syncViewportToNative();
  }
}

function updateMusicVisualFromTelemetry(t) {
  if (!t) return;
  if (state.currentView !== 'player') {
    if (state.bgMusicActive && typeof updateMusicMiniBarFromTelemetry === 'function') {
      updateMusicMiniBarFromTelemetry(t);
    }
    return;
  }
  const hasVideo = Number(t.video_width || 0) > 0 && Number(t.video_height || 0) > 0;
  if (hasVideo) {
    state.bgMusicActive = false;
    if (typeof hideMusicMiniBar === 'function') hideMusicMiniBar();
    if (state.audioVisualMode) exitMusicVisualMode();
    return;
  }
  const req = state.playerContext?.req;
  const isPureAudioTrack =
    !hasVideo &&
    !String(t.video_codec || '').trim() &&
    Number(t.duration || 0) > 5 &&
    Number(t.time_pos || 0) > 0.3 &&
    req &&
    req.source_id !== 'live';
  if (isPureAudioTrack && !state.audioVisualMode) {
    enterMusicVisualMode(req);
  }
  if (!state.audioVisualMode) return;

  const disc = $('music-disc-wrap');
  if (disc) disc.classList.toggle('paused', Boolean(t.paused));
  const iconPause = $('music-icon-pause');
  const iconPlay = $('music-icon-play');
  if (iconPause && iconPlay) {
    iconPause.classList.toggle('hidden', Boolean(t.paused));
    iconPlay.classList.toggle('hidden', !Boolean(t.paused));
  }

  const lyrics = state.musicLyrics;
  if (!lyrics || !lyrics.length) return;
  const pos = Number(t.time_pos || 0) + 0.15;
  let activeIdx = -1;
  for (let i = 0; i < lyrics.length; i++) {
    if (lyrics[i].time_secs <= pos) activeIdx = i;
    else break;
  }
  if (activeIdx !== state.musicActiveLyricIdx) {
    const box = $('music-lyrics-scroll');
    if (box) {
      const prev = box.querySelector('.music-lyric-line.active');
      if (prev) prev.classList.remove('active');
      if (activeIdx >= 0) {
        const cur = box.querySelector(`.music-lyric-line[data-idx="${activeIdx}"]`);
        if (cur) {
          cur.classList.add('active');
          cur.scrollIntoView({ behavior: 'smooth', block: 'center' });
        }
      }
    }
    state.musicActiveLyricIdx = activeIdx;
  }
}

(() => {
  $('music-btn-prev')?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (typeof playDesktopMusicAdjacent === 'function') playDesktopMusicAdjacent(-1, false);
    else if (typeof playPrevEpisode === 'function') playPrevEpisode();
    else $('btn-prev-ep')?.click();
  });
  $('music-btn-toggle')?.addEventListener('click', (e) => {
    e.stopPropagation();
    invoke('player_toggle_pause').catch(() => {});
  });
  $('music-btn-next')?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (typeof playDesktopMusicAdjacent === 'function') playDesktopMusicAdjacent(1, false);
    else if (typeof playNextEpisode === 'function') playNextEpisode();
    else $('btn-next-ep')?.click();
  });
})();

(() => {
  let latestUpdateInfo = null;
  let updateBusy = false;

  function formatUpdateNotesHtml(rawNotes) {
    const fallback = '包含最新功能优化与问题修复，更新过程会自动保留您的全部本地数据与订阅源。';
    const text = String(rawNotes || '').trim() || fallback;
    const lines = text.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    if (lines.length <= 1) {
      return `<div style="padding:2px 0;">${esc(lines[0] || fallback)}</div>`;
    }
    return lines
      .map((line) => `<div style="padding:3px 0;display:flex;gap:6px;align-items:flex-start;"><span>${esc(line)}</span></div>`)
      .join('');
  }

  function showUpdateModal(info) {
    if (!info || !info.has_update) return;
    let overlay = document.getElementById('solis-update-modal');
    if (!overlay) {
      overlay = document.createElement('div');
      overlay.id = 'solis-update-modal';
      overlay.style.cssText = 'position:fixed;inset:0;z-index:9999;background:rgba(0,0,0,0.62);backdrop-filter:blur(8px);display:flex;align-items:center;justify-content:center;padding:20px;';
      overlay.innerHTML = `
        <div style="width:min(480px,92vw);border-radius:16px;padding:22px 24px;background:var(--bg-elevated,#141d24);border:1px solid var(--border-subtle,rgba(255,255,255,0.14));box-shadow:0 24px 60px rgba(0,0,0,0.52);color:var(--text-primary,#f5f5f7);">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:6px;">
            <strong id="solis-upd-title" style="font-size:17px;letter-spacing:0.2px;">发现新版本</strong>
            <span id="solis-upd-ver" style="font-size:12px;padding:3px 9px;border-radius:999px;background:rgba(16,185,129,0.16);color:#6ee7b7;font-weight:600;"></span>
          </div>
          <div id="solis-upd-meta" style="font-size:11.5px;opacity:0.65;margin-bottom:12px;"></div>
          <div style="border-radius:12px;padding:12px 14px;background:rgba(255,255,255,0.04);border:1px solid rgba(255,255,255,0.08);margin-bottom:14px;">
            <div style="font-size:12px;font-weight:600;color:#7ee8c8;margin-bottom:6px;letter-spacing:0.4px;">更新简介</div>
            <div id="solis-upd-notes" style="font-size:13px;line-height:1.65;opacity:0.9;max-height:190px;overflow:auto;"></div>
          </div>
          <div style="font-size:11.5px;opacity:0.65;margin-bottom:12px;">更新采用多节点并发加速下载，并自动保留您的全部本地配置与订阅源。</div>
          <div id="solis-upd-prog-wrap" style="display:none;margin-bottom:14px;">
            <div style="height:6px;border-radius:999px;background:rgba(255,255,255,0.1);overflow:hidden;margin-bottom:6px;">
              <div id="solis-upd-bar" style="height:100%;width:2%;border-radius:999px;background:linear-gradient(90deg,#10b981,#34d399);transition:width 0.25s ease;"></div>
            </div>
            <div id="solis-upd-prog" style="font-size:12px;color:var(--accent-gold,#f6c453);"></div>
          </div>
          <div style="display:flex;justify-content:flex-end;gap:8px;flex-wrap:wrap;">
            <button id="solis-upd-later" type="button" class="btn-glass btn-sm">稍后再说</button>
            <button id="solis-upd-browser" type="button" class="btn-glass btn-sm">浏览器下载</button>
            <button id="solis-upd-now" type="button" class="btn-gold btn-sm">立即高速更新</button>
          </div>
        </div>
      `;
      document.body.appendChild(overlay);
      overlay.querySelector('#solis-upd-later')?.addEventListener('click', () => {
        if (!updateBusy) overlay.style.display = 'none';
      });
      overlay.querySelector('#solis-upd-browser')?.addEventListener('click', () => {
        if (latestUpdateInfo?.download_url) invoke('open_external_url', { url: latestUpdateInfo.download_url }).catch(() => {});
      });
      overlay.querySelector('#solis-upd-now')?.addEventListener('click', () => triggerOnlineUpdate());
    }
    const titleEl = overlay.querySelector('#solis-upd-title');
    const verEl = overlay.querySelector('#solis-upd-ver');
    const metaEl = overlay.querySelector('#solis-upd-meta');
    const notesEl = overlay.querySelector('#solis-upd-notes');
    if (titleEl) titleEl.textContent = `发现新版本 ${info.latest_version}`;
    if (verEl) verEl.textContent = `${info.current_version} → ${info.latest_version}`;
    if (metaEl) {
      const parts = [];
      if (info.updated_at) parts.push(`发布时间：${info.updated_at.replace('T', ' ').replace('Z', ' UTC')}`);
      if (info.commit) parts.push(`构建提交：${info.commit}`);
      metaEl.textContent = parts.join(' · ');
    }
    if (notesEl) notesEl.innerHTML = formatUpdateNotesHtml(info.notes);
    overlay.style.display = 'flex';
  }

  async function triggerOnlineUpdate() {
    if (updateBusy || !latestUpdateInfo?.download_url) return;
    updateBusy = true;
    const btn = $('btn-do-online-update');
    const progEl = $('about-update-progress');
    const modalBtn = document.getElementById('solis-upd-now');
    const modalProgWrap = document.getElementById('solis-upd-prog-wrap');
    const modalProg = document.getElementById('solis-upd-prog');
    const modalBar = document.getElementById('solis-upd-bar');
    if (btn) { btn.disabled = true; btn.textContent = '高速更新中...'; }
    if (modalBtn) { modalBtn.disabled = true; modalBtn.textContent = '高速更新中...'; }
    if (progEl) { progEl.style.display = 'block'; progEl.textContent = '正在测速选择最快更新节点...'; }
    if (modalProgWrap) modalProgWrap.style.display = 'block';
    if (modalBar) modalBar.style.width = '3%';
    if (modalProg) modalProg.textContent = '正在测速选择最快更新节点...';
    try {
      const res = await invoke('download_and_install_update', { downloadUrl: latestUpdateInfo.download_url });
      const txt = String(res || '即将重启完成更新...');
      if (progEl) progEl.textContent = txt;
      if (modalBar) modalBar.style.width = '100%';
      if (modalProg) modalProg.textContent = txt;
    } catch (err) {
      updateBusy = false;
      if (btn) { btn.disabled = false; btn.textContent = '立即高速更新'; }
      if (modalBtn) { modalBtn.disabled = false; modalBtn.textContent = '立即高速更新'; }
      const errTxt = `自动更新失败：${err}（可点击「浏览器下载」手动覆盖）`;
      if (progEl) progEl.textContent = errTxt;
      if (modalProg) modalProg.textContent = errTxt;
      if (typeof toast === 'function') toast(`在线更新失败：${err}`);
    }
  }

  async function runCheckAppUpdate(silent = false) {
    if (updateBusy) return;
    const statusEl = $('about-update-status');
    const panelEl = $('about-update-panel');
    const titleEl = $('about-update-title');
    const notesEl = $('about-update-notes');
    if (!silent && statusEl) statusEl.textContent = '正在检查最新版本...';
    try {
      const info = await invoke('check_app_update');
      latestUpdateInfo = info;
      if (info && info.has_update) {
        if (statusEl) statusEl.textContent = `发现新版本 ${info.latest_version}（当前 ${info.current_version}）`;
        if (titleEl) titleEl.textContent = `发现新版本 ${info.latest_version}${info.commit ? ` (${info.commit})` : ''} · 更新简介`;
        if (notesEl) notesEl.innerHTML = formatUpdateNotesHtml(info.notes);
        if (panelEl) panelEl.style.display = 'block';
        showUpdateModal(info);
      } else {
        if (panelEl) panelEl.style.display = 'none';
        const cur = info?.current_version || '';
        if (statusEl) statusEl.textContent = `当前已是最新版本 (${cur})`;
        if (!silent && typeof toast === 'function') toast(`当前已是最新版本 (${cur})`);
      }
    } catch (err) {
      const msg = String(err || '检查更新失败');
      if (!silent) {
        if (statusEl) statusEl.textContent = `检查失败：${msg}`;
        if (typeof toast === 'function') toast(`检查更新失败：${msg}`);
      }
    }
  }

  const checkBtn = $('btn-check-update');
  checkBtn?.addEventListener('click', () => runCheckAppUpdate(false));
  checkBtn?.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      runCheckAppUpdate(false);
    }
  });

  $('btn-do-online-update')?.addEventListener('click', () => triggerOnlineUpdate());
  $('btn-open-update-url')?.addEventListener('click', () => {
    const url = latestUpdateInfo?.download_url;
    if (url) invoke('open_external_url', { url }).catch(() => {});
  });
  $('btn-open-telegram-group')?.addEventListener('click', () => {
    invoke('open_external_url', { url: 'https://t.me/+Q-VmBQPgyOo1YWI1' }).catch(() => {});
  });
  
  if (window.__TAURI__?.event?.listen) {
    window.__TAURI__.event.listen('app-update-progress', (ev) => {
      const p = ev?.payload;
      if (!p) return;
      const pctNum = Number(p.percent);
      const pct = Number.isFinite(pctNum) ? ` (${pctNum}%)` : '';
      const txt = `${p.message || '正在更新...'}${pct}`;
      const progEl = $('about-update-progress');
      const modalProgWrap = document.getElementById('solis-upd-prog-wrap');
      const modalProg = document.getElementById('solis-upd-prog');
      const modalBar = document.getElementById('solis-upd-bar');
      if (progEl) { progEl.style.display = 'block'; progEl.textContent = txt; }
      if (modalProgWrap) modalProgWrap.style.display = 'block';
      if (modalBar && Number.isFinite(pctNum)) modalBar.style.width = `${Math.max(2, Math.min(100, pctNum))}%`;
      if (modalProg) modalProg.textContent = txt;
    }).catch(() => {});
  }

  setTimeout(() => runCheckAppUpdate(true), 3500);
})();
// === SolisReel Dynamic Cinema Effects Toggle ===
(() => {
const applyMotion = (enabled) => {
document.documentElement.dataset.motion = enabled ? 'on' : 'off';
};
const enabled = localStorage.getItem('solis_motion_enabled') !== '0';
applyMotion(enabled);
const el = document.getElementById('set-motion-enabled');
if (el) {
el.checked = enabled;
el.addEventListener('change', () => {
localStorage.setItem('solis_motion_enabled', el.checked ? '1' : '0');
applyMotion(el.checked);
});
}
})();


// === 桌面端独立音乐专区 & 4款 60fps 动态频谱特效 ===
const DESKTOP_MUSIC_VIZ_STYLES = [
  { id: 'bars', label: '律动' },
  { id: 'ring', label: '环波' },
  { id: 'wave', label: '波浪' },
  { id: 'particles', label: '星尘' },
  { id: 'off', label: '关' },
];

const _desktopMusicViz = {
  style: localStorage.getItem('solis_music_viz_style') || 'bars',
  rafId: 0,
  phase: 0,
  energy: 0,
  lastTs: 0,
  seed: 17,
  peaks: new Float32Array(36),
};

function _getDesktopVizObj() {
  return DESKTOP_MUSIC_VIZ_STYLES.find((s) => s.id === _desktopMusicViz.style) || DESKTOP_MUSIC_VIZ_STYLES[0];
}

function _updateDesktopVizButton() {
  const btn = $('btn-music-viz-toggle');
  if (!btn) return;
  const cur = _getDesktopVizObj();
  btn.textContent = `频谱·${cur.label}`;
  btn.classList.toggle('active', cur.id !== 'off');
}

function _vizBand(index, total, phase, seed) {
  const norm = index / Math.max(1, total);
  const s = (seed % 97) * 0.13;
  const bass = 0.55 + 0.45 * Math.sin(phase * 1.9 + norm * 3.1 + s);
  const mid = 0.5 + 0.5 * Math.sin(phase * 3.4 - norm * 7.8 + s * 1.7);
  const treble = 0.5 + 0.5 * Math.cos(phase * 5.2 + norm * 14.5 - s * 0.9);
  const env = 0.45 + 0.55 * Math.max(0.15, Math.sin(norm * Math.PI));
  return Math.max(0.08, Math.min(1, (bass * 0.48 + mid * 0.34 + treble * 0.18) * env));
}

function _renderDesktopMusicVizFrame(ts) {
  if (!state.audioVisualMode) {
    _desktopMusicViz.rafId = 0;
    return;
  }
  const dt = _desktopMusicViz.lastTs ? Math.min(0.05, Math.max(0.001, (ts - _desktopMusicViz.lastTs) / 1000)) : 0.016;
  _desktopMusicViz.lastTs = ts;
  const discWrap = $('music-disc-wrap');
  const isPaused = Boolean(discWrap && discWrap.classList.contains('paused'));
  const target = isPaused ? 0 : 1;
  _desktopMusicViz.energy += (target - _desktopMusicViz.energy) * Math.min(1, dt * 6);
  if (_desktopMusicViz.energy > 0.004) {
    _desktopMusicViz.phase += dt * (2.6 + 0.4 * _desktopMusicViz.energy);
  }

  const style = _desktopMusicViz.style;
  const bgCanvas = $('music-viz-canvas');
  const ringCanvas = $('music-ring-canvas');

  if (bgCanvas) {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const cw = Math.max(1, Math.floor(bgCanvas.clientWidth * dpr));
    const ch = Math.max(1, Math.floor(bgCanvas.clientHeight * dpr));
    if (bgCanvas.width !== cw || bgCanvas.height !== ch) {
      bgCanvas.width = cw;
      bgCanvas.height = ch;
    }
    const ctx = bgCanvas.getContext('2d');
    if (ctx) {
      ctx.clearRect(0, 0, cw, ch);
      const energy = _desktopMusicViz.energy;
      const phase = _desktopMusicViz.phase;
      const seed = _desktopMusicViz.seed;
      if (style === 'bars') {
        const count = 36;
        const areaH = ch * 0.24;
        const baseY = ch - 18 * dpr;
        const marginX = cw * 0.08;
        const usableW = cw - marginX * 2;
        const gap = 6 * dpr;
        const barW = Math.max(4 * dpr, (usableW - gap * (count - 1)) / count);
        for (let i = 0; i < count; i++) {
          const v = _vizBand(i, count, phase, seed) * energy;
          const h = Math.min(areaH, areaH * (0.08 + 0.88 * v));
          const prev = _desktopMusicViz.peaks[i] || 0;
          const nextPeak = h >= prev ? h : Math.max(h, prev - areaH * 0.02);
          _desktopMusicViz.peaks[i] = nextPeak;
          const x = marginX + i * (barW + gap);
          const y = baseY - h;
          const grad = ctx.createLinearGradient(0, y, 0, baseY);
          grad.addColorStop(0, 'rgba(255, 222, 125, 0.92)');
          grad.addColorStop(0.55, 'rgba(243, 184, 72, 0.72)');
          grad.addColorStop(1, 'rgba(243, 184, 72, 0.14)');
          ctx.fillStyle = grad;
          ctx.beginPath();
          ctx.roundRect(x, y, barW, h, barW / 2);
          ctx.fill();
          if (energy > 0.02) {
            ctx.fillStyle = 'rgba(255, 242, 194, 0.9)';
            ctx.beginPath();
            ctx.roundRect(x, Math.max(0, baseY - nextPeak - 5 * dpr), barW, 3 * dpr, 2 * dpr);
            ctx.fill();
          }
        }
      } else if (style === 'wave') {
        const layers = [
          ['rgba(245, 196, 99, 0.65)', 1.0, 0],
          ['rgba(255, 158, 68, 0.42)', 1.45, 1.8],
          ['rgba(255, 230, 153, 0.30)', 0.72, 3.5],
        ];
        const centerY = ch * 0.84;
        const ampMax = ch * 0.095 * energy;
        for (const [color, freq, off] of layers) {
          ctx.beginPath();
          const steps = 64;
          for (let i = 0; i <= steps; i++) {
            const t = i / steps;
            const x = t * cw;
            const fade = Math.sin(t * Math.PI);
            const y = centerY
              + Math.sin(t * 9.5 * freq + phase * 1.6 + off) * ampMax * fade * 0.65
              + Math.cos(t * 17 * freq - phase * 2.3 + off) * ampMax * fade * 0.35;
            if (i === 0) ctx.moveTo(x, y);
            else ctx.lineTo(x, y);
          }
          ctx.strokeStyle = color;
          ctx.lineWidth = 2.6 * dpr;
          ctx.lineCap = 'round';
          ctx.stroke();
        }
      } else if (style === 'particles') {
        const count = 32;
        const bandH = ch * 0.38;
        for (let i = 0; i < count; i++) {
          const frac = (i + 0.5) / count;
          const drift = (phase * (0.26 + (i % 5) * 0.06) + i * 0.37) % 1;
          const y = ch - drift * bandH;
          const sway = Math.sin(phase * 1.4 + i * 1.3) * 18 * dpr * energy;
          const x = Math.max(6, Math.min(cw - 6, frac * cw + sway));
          const pulse = _vizBand(i, count, phase, seed) * energy;
          const r = (2.4 + 4.2 * pulse) * dpr * (1 - drift * 0.55);
          const alpha = Math.max(0, Math.min(1, (1 - drift) * (0.22 + 0.78 * energy)));
          ctx.fillStyle = i % 3 === 0 ? `rgba(255, 231, 163, ${alpha})` : `rgba(243, 184, 72, ${alpha})`;
          ctx.beginPath();
          ctx.arc(x, y, r, 0, Math.PI * 2);
          ctx.fill();
        }
      }
    }
  }

  if (ringCanvas) {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const rw = Math.floor(340 * dpr);
    const rh = Math.floor(340 * dpr);
    if (ringCanvas.width !== rw || ringCanvas.height !== rh) {
      ringCanvas.width = rw;
      ringCanvas.height = rh;
    }
    const rctx = ringCanvas.getContext('2d');
    if (rctx) {
      rctx.clearRect(0, 0, rw, rh);
      if (style === 'ring') {
        const cx = rw / 2;
        const cy = rh / 2;
        const baseR = rw * 0.375;
        const maxLen = rw * 0.105;
        const count = 64;
        const energy = _desktopMusicViz.energy;
        const phase = _desktopMusicViz.phase;
        const seed = _desktopMusicViz.seed;
        rctx.lineCap = 'round';
        rctx.lineWidth = 2.6 * dpr;
        for (let i = 0; i < count; i++) {
          const angle = (i / count) * Math.PI * 2 - Math.PI / 2;
          const v = _vizBand(i, count, phase, seed) * energy;
          const len = 3 * dpr + maxLen * v;
          const ca = Math.cos(angle);
          const sa = Math.sin(angle);
          rctx.strokeStyle = i % 2 === 0
            ? `rgba(245, 196, 99, ${0.42 + 0.55 * v})`
            : `rgba(255, 158, 68, ${0.32 + 0.55 * v})`;
          rctx.beginPath();
          rctx.moveTo(cx + ca * baseR, cy + sa * baseR);
          rctx.lineTo(cx + ca * (baseR + len), cy + sa * (baseR + len));
          rctx.stroke();
        }
      }
    }
  }

  _desktopMusicViz.rafId = requestAnimationFrame(_renderDesktopMusicVizFrame);
}

function startDesktopMusicViz(req) {
  const key = String(req?.episode_name || req?.vod_name || 'solis');
  let h = 17;
  for (let i = 0; i < key.length; i++) h = (h * 31 + key.charCodeAt(i)) | 0;
  _desktopMusicViz.seed = Math.abs(h);
  _desktopMusicViz.lastTs = 0;
  _desktopMusicViz.peaks.fill(0);
  _updateDesktopVizButton();
  if (!_desktopMusicViz.rafId) {
    _desktopMusicViz.rafId = requestAnimationFrame(_renderDesktopMusicVizFrame);
  }
}

function stopDesktopMusicViz() {
  if (_desktopMusicViz.rafId) {
    cancelAnimationFrame(_desktopMusicViz.rafId);
    _desktopMusicViz.rafId = 0;
  }
}

function cycleDesktopMusicViz() {
  const idx = DESKTOP_MUSIC_VIZ_STYLES.findIndex((s) => s.id === _desktopMusicViz.style);
  const next = DESKTOP_MUSIC_VIZ_STYLES[(idx + 1) % DESKTOP_MUSIC_VIZ_STYLES.length];
  _desktopMusicViz.style = next.id;
  try { localStorage.setItem('solis_music_viz_style', next.id); } catch {}
  _updateDesktopVizButton();
  showToast(`已切换频谱特效：${next.label}`, 1600);
}

const _musicHubState = {
  sources: [],
  selectedSourceId: '',
  loaded: false,
  seq: 0,
};

function _isMusicSourceItem(src) {
  const t = String(src?.source_type || src?.type || '').trim().toLowerCase();
  const id = String(src?.id || '').trim().toLowerCase();
  const api = String(src?.api || '').trim().toLowerCase();
  const rawG = String(src?.group_name || src?.group || '').trim().toLowerCase();
  const cleanG = rawG.replace(/^\[[^\]]+\]\s*/, '').trim();
  if (t.includes('lx') || t === 'music' || t === 'audio' ||
      id.startsWith('lx_') || id.includes('_lx_') || id.includes('lx_music') || id.includes('solis_lx') ||
      api.includes('solis_lx_')) {
    return true;
  }
  if (cleanG === '音乐音源' || cleanG.startsWith('音乐·') || cleanG.startsWith('music·') || cleanG.includes('洛雪')) {
    return true;
  }
  return false;
}

const MUSIC_FAV_STORAGE_KEY = 'solis_desktop_music_favorites';
const MUSIC_LAST_SRC_KEY = 'solis_desktop_music_source_id';
const MUSIC_LAST_LINE_PREFIX = 'solis_desktop_music_line_id::';

function _getMusicFavorites() {
  try {
    const raw = localStorage.getItem(MUSIC_FAV_STORAGE_KEY);
    const parsed = raw ? JSON.parse(raw) : [];
    return Array.isArray(parsed) ? parsed : [];
  } catch (_) {
    return [];
  }
}

function _saveMusicFavorites(list) {
  try {
    localStorage.setItem(MUSIC_FAV_STORAGE_KEY, JSON.stringify(list || []));
  } catch (_) {}
}

function _musicFavKey(track) {
  if (!track) return '';
  const name = String(track.episode_name || track.name || track.vod_name || '').trim();
  const src = String(track.source_id || '').trim();
  const url = String(track.url || track.vod_id || '').trim();
  return `${src}::${name}::${url.slice(0, 80)}`;
}

function _isMusicFavorited(track) {
  const key = _musicFavKey(track);
  if (!key) return false;
  return _getMusicFavorites().some((it) => _musicFavKey(it) === key);
}

function _toggleMusicFavorite(track) {
  if (!track) return false;
  const list = _getMusicFavorites();
  const key = _musicFavKey(track);
  const idx = list.findIndex((it) => _musicFavKey(it) === key);
  let nowFav = false;
  if (idx >= 0) {
    list.splice(idx, 1);
    nowFav = false;
  } else {
    list.unshift({
      source_id: track.source_id || '',
      source_name: track.source_name || '',
      vod_id: track.vod_id || '',
      vod_name: track.vod_name || track.name || '',
      vod_pic: track.vod_pic || '',
      episode_name: track.episode_name || track.name || track.vod_name || '',
      route_name: track.route_name || '默认',
      url: track.url || '',
      savedAt: Date.now(),
    });
    nowFav = true;
  }
  _saveMusicFavorites(list);
  _syncMusicFavButtons();
  if (_musicHubState.activeTab === 'favorites') {
    renderMusicFavoritesPane();
  }
  return nowFav;
}

function _getCurrentPlayingMusicTrack() {
  const req = state.playerContext?.req;
  if (!req) return null;
  return {
    source_id: req.source_id || '',
    source_name: req.source_name || '',
    vod_id: req.vod_id || '',
    vod_name: req.vod_name || '',
    vod_pic: req.vod_pic || '',
    episode_name: req.episode_name || req.vod_name || '',
    route_name: req.route_name || '默认',
    url: req.url || '',
  };
}

function _syncMusicFavButtons() {
  const cur = _getCurrentPlayingMusicTrack();
  const fav = _isMusicFavorited(cur);
  const fullBtn = $('btn-music-fav');
  if (fullBtn) {
    fullBtn.textContent = fav ? '♥ 已收藏' : '♡ 收藏';
    fullBtn.classList.toggle('active', fav);
  }
  const miniBtn = $('music-mini-fav');
  if (miniBtn) {
    miniBtn.textContent = fav ? '♥' : '♡';
    miniBtn.classList.toggle('active', fav);
  }
}

function minimizeMusicPlayerVisuals() {
  clearPlayerHudTimer();
  const stage = $('music-visual-stage');
  if (stage) stage.classList.add('hidden');
  if (typeof stopDesktopMusicViz === 'function') stopDesktopMusicViz();
  document.body.classList.remove('player-embedded-active', 'player-clean-hud', 'player-hud-hidden');
  invoke('player_set_viewport', { x: 0, y: 0, w: 1, h: 1, visible: false, hudVisible: true }).catch(() => {});
  invoke('window_set_fullscreen', { fullscreen: false }).catch(() => {});
  if (document.fullscreenElement) {
    document.exitFullscreen().catch(() => {});
  }
  document.body.style.cursor = '';
  document.documentElement.style.cursor = '';
}

function showMusicMiniBar() {
  const bar = $('music-mini-bar');
  const req = state.playerContext?.req;
  if (!bar || !req) return;
  const titleEl = $('music-mini-title');
  const artistEl = $('music-mini-artist');
  const coverEl = $('music-mini-cover');
  if (titleEl) titleEl.textContent = $('music-song-title')?.textContent || req.episode_name || req.vod_name || '曜影音乐';
  if (artistEl) artistEl.textContent = $('music-song-artist')?.textContent || req.source_name || req.vod_name || '';
  const pic = $('music-poster-img')?.src || (proxyPosterUrl ? proxyPosterUrl(req.vod_pic) : (req.vod_pic || ''));
  if (coverEl && pic) coverEl.src = pic;
  _syncMusicFavButtons();
  bar.classList.remove('hidden');
}

function hideMusicMiniBar() {
  const bar = $('music-mini-bar');
  if (bar) bar.classList.add('hidden');
}

function updateMusicMiniBarFromTelemetry(t) {
  if (!t || !state.bgMusicActive) return;
  const toggleBtn = $('music-mini-toggle');
  if (toggleBtn) toggleBtn.textContent = t.paused ? '▶' : '⏸';
  const fill = $('music-mini-progress-fill');
  const dur = Number(t.duration || 0);
  const pos = Number(t.time_pos || 0);
  if (fill && dur > 0) {
    fill.style.width = `${Math.max(0, Math.min(100, (pos / dur) * 100))}%`;
  }
  if (t.eof && !state.autoNextTriggered && typeof playDesktopMusicAdjacent === 'function') {
    state.autoNextTriggered = true;
    playDesktopMusicAdjacent(1, true);
  }
}

function _setMusicHubTab(tabName) {
  const tab = ['discover', 'search', 'favorites', 'sources'].includes(tabName) ? tabName : 'discover';
  _musicHubState.activeTab = tab;
  document.querySelectorAll('#music-hub-tabs [data-music-tab]').forEach((b) => {
    b.classList.toggle('active', b.dataset.musicTab === tab);
  });
  $('music-pane-discover-controls')?.classList.toggle('hidden', tab !== 'discover');
  $('music-pane-search-controls')?.classList.toggle('hidden', tab !== 'search');
  $('music-hub-split')?.classList.toggle('hidden', tab !== 'discover' && tab !== 'search');
  $('music-hub-grid')?.classList.toggle('hidden', tab !== 'discover' && tab !== 'search');
  if (tab !== 'discover') $('music-hub-board-rail')?.classList.add('hidden');
  else if ((_musicHubState.boards || []).length > 0) $('music-hub-board-rail')?.classList.remove('hidden');
  $('music-hub-footer')?.classList.toggle('hidden', tab !== 'discover');
  $('music-pane-favorites')?.classList.toggle('hidden', tab !== 'favorites');
  $('music-pane-sources')?.classList.toggle('hidden', tab !== 'sources');
  if (tab === 'search') {
    _renderMusicHubArtistBar(_musicHubState.lastSearchKw || '');
    if (_musicHubState.lastSearchKw) {
      searchMusicHub();
    } else {
      const grid = $('music-hub-grid');
      if (grid) grid.innerHTML = '<div class="empty-state">输入歌名、歌手或点击上方热门标签开始搜歌</div>';
      _setMusicHubMoreVisible(false);
    }
  } else if (tab === 'favorites') {
    renderMusicFavoritesPane();
  } else if (tab === 'sources') {
    renderMusicSourcesManagerList();
  } else if (tab === 'discover') {
    if (_musicHubState.selectedSourceId) {
      const activeSrc = (_musicHubState.sources || []).find((s) => s.id === _musicHubState.selectedSourceId);
      if (!_musicHubState.loaded) {
        loadMusicHubFeed(_musicHubState.selectedSourceId, activeSrc?.name || _musicHubState.selectedSourceId, false);
        _musicHubState.loaded = true;
      }
    }
  }
}

function renderMusicFavoritesPane() {
  const listEl = $('music-fav-list');
  const cntEl = $('music-fav-count-label');
  if (!listEl) return;
  const favs = _getMusicFavorites();
  if (cntEl) cntEl.textContent = `已收藏 ${favs.length} 首曲目`;
  listEl.innerHTML = '';
  if (favs.length === 0) {
    listEl.innerHTML = '<div class="empty-state">暂无收藏曲目，在歌单列表或音乐播放器中点「♡」即可收藏</div>';
    return;
  }
  const playFavAt = (idx) => {
    const eps = favs.map((f) => ({ name: f.episode_name || f.vod_name, url: f.url }));
    const f = favs[idx];
    if (!f) return;
    state.bgMusicActive = true;
    hideMusicMiniBar();
    startPlayback({
      key: `${f.source_id}:${f.vod_id || f.episode_name}`,
      vod_id: f.vod_id || f.episode_name,
      source_id: f.source_id || 'music',
      source_name: f.source_name || '我喜欢的音乐',
      vod_name: f.vod_name || f.episode_name,
      vod_pic: f.vod_pic || '',
      route_name: f.route_name || '默认',
      episode_index: idx,
      episode_name: f.episode_name || f.vod_name,
      url: f.url,
      start_pos_secs: 0,
      skip_intro_secs: 0,
      skip_outro_secs: 0,
      is_music_hub: true,
      use_relay: !String(f.url || '').includes('.m3u8'),
    }, eps);
  };
  const playAllBtn = $('btn-music-fav-play-all');
  if (playAllBtn) playAllBtn.onclick = () => playFavAt(0);

  const frag = document.createDocumentFragment();
  favs.forEach((f, idx) => {
    const row = document.createElement('div');
    row.className = 'music-tree-row';
    const pic = proxyPosterUrl ? proxyPosterUrl(f.vod_pic) : (f.vod_pic || '');
    row.innerHTML = `
      <span class="music-tree-index">${String(idx + 1).padStart(2, '0')}</span>
      ${pic ? `<img class="music-tree-thumb" src="${escapeHtml(pic)}" alt="" loading="lazy" />` : '<div class="music-tree-thumb"></div>'}
      <div class="music-tree-info">
        <div class="music-tree-title">${escapeHtml(f.episode_name || f.vod_name || '未命名')}</div>
        <div class="music-tree-sub">${escapeHtml([f.vod_name, f.source_name].filter(Boolean).join(' · ') || '已收藏')}</div>
      </div>
      <button type="button" class="music-row-fav-btn active" title="取消收藏">♥</button>
      <span class="music-tree-arrow">▶</span>
    `;
    row.querySelector('.music-row-fav-btn').onclick = (e) => {
      e.stopPropagation();
      _toggleMusicFavorite(f);
    };
    row.onclick = () => playFavAt(idx);
    frag.appendChild(row);
  });
  listEl.appendChild(frag);
}

function renderMusicSourcesManagerList() {
  const listEl = $('music-sources-mgr-list');
  const cntEl = $('music-sources-mgr-count');
  if (!listEl) return;
  const musicPool = (state.sources || []).filter(_isMusicSourceItem);
  if (cntEl) cntEl.textContent = `${musicPool.filter((s) => s.enabled).length} 个启用 / ${musicPool.length} 已导入`;
  listEl.innerHTML = '';
  if (musicPool.length === 0) {
    listEl.innerHTML = '<div class="empty-state">暂未导入独立音乐音源，请在上方粘贴洛雪 .js 链接或选择本地 .js 文件</div>';
    return;
  }
  musicPool.forEach((s, idx) => {
    const health = getSourceHealthInfo(s);
    const row = document.createElement('div');
    row.className = 'music-tree-row';
    row.style.cursor = 'default';
    row.innerHTML = `
      <span class="music-tree-index">${String(idx + 1).padStart(2, '0')}</span>
      <div class="music-tree-info">
        <div class="music-tree-title"><span class="health-dot ${health.status}"></span>${escapeHtml(s.name || s.id)}</div>
        <div class="music-tree-sub">${escapeHtml(s.group_name || '音乐音源')} · ${escapeHtml(s.id)}</div>
      </div>
      <div class="source-row-actions">
        <button type="button" class="btn-ghost btn-sm" data-m-probe="${escapeHtml(s.id)}">测速</button>
        <input type="checkbox" ${s.enabled ? 'checked' : ''} data-m-toggle="${escapeHtml(s.id)}" title="启用/禁用" />
        <button type="button" class="btn-ghost btn-sm" data-m-rm="${escapeHtml(s.id)}">删除</button>
      </div>
    `;
    row.querySelector('[data-m-probe]').onclick = () => probeSingleSource(s.id, false);
    row.querySelector('[data-m-toggle]').onchange = async (e) => {
      await invoke('toggle_source', { id: s.id, enabled: e.target.checked });
      await refreshSources();
      await loadMusicHub(true);
    };
    row.querySelector('[data-m-rm]').onclick = async () => {
      await invoke('remove_source', { id: s.id });
      await refreshSources();
      await loadMusicHub(true);
    };
    listEl.appendChild(row);
  });
}

async function loadMusicHub(forceReload = false) {
  const statusEl = $('music-hub-status');
  const srcBar = $('music-hub-sources');
  const grid = $('music-hub-grid');
  if (!srcBar || !grid) return;

  if (!Array.isArray(state.sources) || state.sources.length === 0 || forceReload) {
    try {
      state.sources = await invoke('list_sources');
    } catch {}
  }
  const allSources = Array.isArray(state.sources) ? state.sources : [];
  const musicOnly = allSources.filter((s) => s.enabled !== false && _isMusicSourceItem(s));
  _musicHubState.sources = musicOnly;

  if (statusEl) {
    statusEl.textContent = musicOnly.length > 0
      ? `已加载 ${musicOnly.length} 个独立音乐音源（与影视订阅彻底隔离）`
      : '暂未导入独立音乐音源（点击右侧「+ 导入音源」导入洛雪 .js 音源）';
  }

  let savedId = '';
  try { savedId = localStorage.getItem(MUSIC_LAST_SRC_KEY) || ''; } catch {}
  if (!_musicHubState.selectedSourceId || !musicOnly.some((s) => s.id === _musicHubState.selectedSourceId)) {
    _musicHubState.selectedSourceId = (savedId && musicOnly.some((s) => s.id === savedId))
      ? savedId
      : (musicOnly[0]?.id || '');
  }

  srcBar.innerHTML = '';
  for (const s of musicOnly.slice(0, 32)) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'music-src-pill' + (s.id === _musicHubState.selectedSourceId ? ' active' : '');
    btn.textContent = s.name || s.id;
    btn.onclick = () => {
      if (_musicHubState.selectedSourceId === s.id && _musicHubState.loaded) return;
      _musicHubState.selectedSourceId = s.id;
      try { localStorage.setItem(MUSIC_LAST_SRC_KEY, s.id); } catch {}
      srcBar.querySelectorAll('.music-src-pill').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      _musicHubState.loaded = true;
      loadMusicHubFeed(s.id, s.name || s.id, true);
    };
    srcBar.appendChild(btn);
  }

  if (!_musicHubState.activeTab) _musicHubState.activeTab = 'discover';
  renderMusicSourcesManagerList();

  if (_musicHubState.selectedSourceId) {
    const activeSrc = musicOnly.find((s) => s.id === _musicHubState.selectedSourceId);
    if ((!_musicHubState.loaded || forceReload) && _musicHubState.activeTab === 'discover') {
      _musicHubState.loaded = true;
      await loadMusicHubFeed(_musicHubState.selectedSourceId, activeSrc?.name || _musicHubState.selectedSourceId, forceReload);
    }
  } else if (_musicHubState.activeTab === 'discover') {
    $('music-hub-categories')?.classList.add('hidden');
    grid.innerHTML = '<div class="empty-state">暂未导入独立音乐音源，点击右上角「+ 导入音源」即可导入洛雪 .js 音源</div>';
  }
}

const MUSIC_HUB_ARTIST_PRESETS = [
  '周杰伦', '林俊杰', '陈奕迅', '邓紫棋', '薛之谦', '毛不易', '张杰', '王菲',
  '华语', '粤语', '欧美', '日韩', '民谣', '摇滚', '轻音乐', 'DJ'
];

function _renderMusicHubArtistBar(activeArtist = '') {
  const bar = $('music-hub-artists');
  if (!bar) return;
  bar.innerHTML = '<span class="music-hub-subbar-label">歌手/曲风：</span>';
  for (const artist of MUSIC_HUB_ARTIST_PRESETS) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'music-artist-pill' + (artist === activeArtist ? ' active' : '');
    btn.textContent = artist;
    btn.onclick = () => {
      const inp = $('music-hub-search-input');
      if (inp) inp.value = artist;
      _renderMusicHubArtistBar(artist);
      searchMusicHub();
    };
    bar.appendChild(btn);
  }
}

function _renderMusicHubCategories(classes, sourceId, sourceName) {
  const bar = $('music-hub-categories');
  if (!bar) return;
  if (!Array.isArray(classes) || classes.length === 0) {
    bar.classList.add('hidden');
    bar.innerHTML = '';
    return;
  }
  bar.classList.remove('hidden');
  bar.innerHTML = '<span class="music-hub-subbar-label">平台线路：</span>';
  const allBtn = document.createElement('button');
  allBtn.type = 'button';
  allBtn.className = 'music-cat-pill' + (!_musicHubState.categoryId ? ' active' : '');
  allBtn.textContent = '综合推荐';
  allBtn.onclick = () => {
    _musicHubState.categoryId = '';
    _musicHubState.page = 1;
    try { localStorage.setItem(MUSIC_LAST_LINE_PREFIX + sourceId, ''); } catch {}
    bar.querySelectorAll('.music-cat-pill').forEach((b) => b.classList.remove('active'));
    allBtn.classList.add('active');
    loadMusicHubFeed(sourceId, sourceName, false, true);
  };
  bar.appendChild(allBtn);

  for (const cls of classes) {
    const cid = String(cls.type_id ?? cls.id ?? '');
    const cname = String(cls.type_name ?? cls.name ?? cid);
    if (!cid) continue;
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'music-cat-pill' + (_musicHubState.categoryId === cid ? ' active' : '');
    btn.textContent = cname;
    btn.onclick = () => {
      _musicHubState.categoryId = cid;
      _musicHubState.page = 1;
      try { localStorage.setItem(MUSIC_LAST_LINE_PREFIX + sourceId, cid); } catch {}
      bar.querySelectorAll('.music-cat-pill').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      loadMusicHubCategory(sourceId, sourceName, cid, 1, false);
    };
    bar.appendChild(btn);
  }
}

function _setMusicHubMoreVisible(show, loading = false) {
  const btn = $('btn-music-hub-more');
  if (!btn) return;
  btn.classList.toggle('hidden', !show);
  btn.disabled = loading;
  btn.textContent = loading ? '正在加载更多...' : '加载更多曲目';
}

function _renderMusicHubBreadcrumb(levels) {
  const bc = $('music-hub-breadcrumb');
  if (!bc) return;
  if (!Array.isArray(levels) || levels.length <= 1) {
    bc.classList.add('hidden');
    bc.innerHTML = '';
    return;
  }
  bc.classList.remove('hidden');
  bc.innerHTML = '';
  levels.forEach((lv, i) => {
    if (i > 0) {
      const sep = document.createElement('span');
      sep.className = 'music-crumb-sep';
      sep.textContent = '›';
      bc.appendChild(sep);
    }
    if (i < levels.length - 1 && typeof lv.onClick === 'function') {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'music-crumb-btn';
      btn.textContent = lv.label;
      btn.onclick = lv.onClick;
      bc.appendChild(btn);
    } else {
      const span = document.createElement('span');
      span.className = 'music-crumb-current';
      span.textContent = lv.label;
      bc.appendChild(span);
    }
  });
}

function _renderMusicBoardRail(boards, contextLabel = '', keepCurrentDetail = false) {
  const rail = $('music-hub-board-rail');
  const grid = $('music-hub-grid');
  if (!rail || !grid) return;
  if (!Array.isArray(boards) || boards.length === 0) {
    rail.classList.add('hidden');
    rail.innerHTML = '';
    grid.innerHTML = '<div class="empty-state">该线路暂无榜单，可切换上方平台线路或前往「搜歌」</div>';
    return;
  }
  const prevScrollTop = rail.scrollTop;
  rail.classList.remove('hidden');
  rail.innerHTML = '';
  const activeBoard = boards.find((b) => b.vod_id === _musicHubState.selectedBoardId) || boards[0];
  _musicHubState.selectedBoardId = activeBoard.vod_id;

  boards.forEach((b) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'music-board-rail-item' + (b.vod_id === _musicHubState.selectedBoardId ? ' active' : '');
    btn.textContent = b.vod_name || '未命名榜单';
    btn.onclick = () => {
      _musicHubState.selectedBoardId = b.vod_id;
      rail.querySelectorAll('.music-board-rail-item').forEach((el) => el.classList.remove('active'));
      btn.classList.add('active');
      openMusicHubDetailLevel(b, contextLabel);
    };
    rail.appendChild(btn);
  });

  rail.onscroll = () => {
    if (!_musicHubState.hasMoreBoards || _musicHubState.loadingMoreBoards) return;
    if (rail.scrollTop + rail.clientHeight >= rail.scrollHeight - 80) {
      _musicHubState.loadingMoreBoards = true;
      const src = (_musicHubState.sources || []).find((x) => x.id === _musicHubState.selectedSourceId);
      loadMusicHubCategory(_musicHubState.selectedSourceId, src?.name || _musicHubState.selectedSourceId, _musicHubState.categoryId, (_musicHubState.page || 1) + 1, true);
    }
  };
  if (keepCurrentDetail) {
    rail.scrollTop = prevScrollTop;
  } else {
    openMusicHubDetailLevel(activeBoard, contextLabel);
  }
}

function _renderMusicTreeItems(items, emptyText, append = false, contextLabel = '') {
  const container = $('music-hub-grid');
  if (!container) return;
  if (!append) container.innerHTML = '';
  if (!Array.isArray(items) || items.length === 0) {
    if (!append) {
      container.innerHTML = `<div class="empty-state">${escapeHtml(emptyText || '暂无曲目')}</div>`;
    }
    return;
  }
  const frag = document.createDocumentFragment();
  const baseCount = append ? container.querySelectorAll('.music-tree-row').length : 0;
  items.forEach((item, idx) => {
    const row = document.createElement('div');
    row.className = 'music-tree-row';
    const pic = proxyPosterUrl ? proxyPosterUrl(item.vod_pic) : (item.vod_pic || '');
    const title = item.vod_name || '未命名';
    const subParts = [item.vod_remarks, item.source_name].filter(Boolean);
    row.innerHTML = `
      <span class="music-tree-index">${String(baseCount + idx + 1).padStart(2, '0')}</span>
      ${pic ? `<img class="music-tree-thumb" src="${escapeHtml(pic)}" alt="" loading="lazy" />` : '<div class="music-tree-thumb"></div>'}
      <div class="music-tree-info">
        <div class="music-tree-title">${escapeHtml(title)}</div>
        <div class="music-tree-sub">${escapeHtml(subParts.join(' · ') || '点击展开全部曲目')}</div>
      </div>
      <span class="music-tree-arrow">›</span>
    `;
    row.onclick = () => openMusicHubDetailLevel(item, contextLabel);
    frag.appendChild(row);
  });
  container.appendChild(frag);
}

async function openMusicHubDetailLevel(item, prevLabel = '') {
  const container = $('music-hub-grid');
  if (!container || !item) return;
  const sourceId = item.source_id || _musicHubState.selectedSourceId;
  const sourceName = item.source_name || _musicHubState.sources.find((s) => s.id === sourceId)?.name || sourceId;
  const mySeq = ++_musicHubState.seq;
  _setMusicHubMoreVisible(false);

  const returnToList = () => {
    if (_musicHubState.activeTab === 'search' && _musicHubState.lastSearchKw) {
      const inp = $('music-hub-search-input');
      if (inp) inp.value = _musicHubState.lastSearchKw;
      searchMusicHub();
    } else if (_musicHubState.categoryId) {
      loadMusicHubCategory(sourceId, sourceName, _musicHubState.categoryId, 1, false);
    } else {
      loadMusicHubFeed(sourceId, sourceName, false, true);
    }
  };

  _renderMusicHubBreadcrumb([
    { label: sourceName, onClick: () => { _musicHubState.lastSearchKw = ''; loadMusicHubFeed(sourceId, sourceName, false, true); } },
    ...(prevLabel ? [{ label: prevLabel, onClick: returnToList }] : []),
    { label: item.vod_name || '曲目列表' },
  ]);

  container.innerHTML = `<div class="empty-state">正在展开「${escapeHtml(item.vod_name || '')}」完整曲目列表...</div>`;
  try {
    const detail = await invoke('cms_detail', { sourceId, vodId: item.vod_id });
    if (mySeq !== _musicHubState.seq) return;
    const routes = Array.isArray(detail?.routes) ? detail.routes.filter((r) => Array.isArray(r?.episodes) && r.episodes.length > 0) : [];
    if (routes.length === 0) {
      container.innerHTML = `<div class="empty-state">未解析到可播放曲目，请返回切换其他条目</div>`;
      return;
    }

    let activeRouteIdx = 0;
    const renderTrackList = () => {
      const route = routes[activeRouteIdx] || routes[0];
      const eps = route.episodes || [];
      container.innerHTML = '';

      const banner = document.createElement('div');
      banner.className = 'music-detail-banner';
      const cover = proxyPosterUrl ? proxyPosterUrl(detail.vod_pic || item.vod_pic) : (detail.vod_pic || item.vod_pic || '');
      banner.innerHTML = `
        ${cover ? `<img class="music-detail-cover" src="${escapeHtml(cover)}" alt="" />` : '<div class="music-detail-cover"></div>'}
        <div class="music-detail-meta">
          <h3>${escapeHtml(detail.vod_name || item.vod_name || '歌单')}</h3>
          <p>共 ${eps.length} 首曲目 · 当前音质/线路：${escapeHtml(route.name || '默认')}</p>
          <div class="music-detail-routes" id="music-detail-route-pills"></div>
        </div>
        <button id="btn-music-play-all" type="button" class="btn-gold btn-sm">▶ 播放全部</button>
      `;
      container.appendChild(banner);

      const pillBox = banner.querySelector('#music-detail-route-pills');
      routes.forEach((r, rIdx) => {
        const pBtn = document.createElement('button');
        pBtn.type = 'button';
        pBtn.className = 'music-cat-pill' + (rIdx === activeRouteIdx ? ' active' : '');
        pBtn.textContent = `${r.name} (${(r.episodes || []).length})`;
        pBtn.onclick = () => {
          activeRouteIdx = rIdx;
          renderTrackList();
        };
        pillBox.appendChild(pBtn);
      });

      const playTrackAt = (epIdx) => {
        const ep = eps[epIdx];
        if (!ep) return;
        state.bgMusicActive = true;
        hideMusicMiniBar();
        state.detail = { ...detail, source_id: sourceId, source_name: sourceName, vod_id: item.vod_id, routes };
        startPlayback({
          key: `${sourceId}:${item.vod_id}`,
          vod_id: item.vod_id,
          source_id: sourceId,
          source_name: sourceName,
          vod_name: detail.vod_name || item.vod_name || ep.name,
          vod_pic: detail.vod_pic || item.vod_pic || '',
          route_name: route.name || '默认',
          episode_index: epIdx,
          episode_name: ep.name,
          url: ep.url,
          start_pos_secs: 0,
          skip_intro_secs: 0,
          skip_outro_secs: 0,
          is_music_hub: true,
          use_relay: !String(ep.url || '').includes('.m3u8'),
        }, eps);
      };

      banner.querySelector('#btn-music-play-all').onclick = () => playTrackAt(0);

      const frag = document.createDocumentFragment();
      eps.forEach((ep, epIdx) => {
        const trackObj = {
          source_id: sourceId,
          source_name: sourceName,
          vod_id: item.vod_id,
          vod_name: detail.vod_name || item.vod_name || ep.name,
          vod_pic: detail.vod_pic || item.vod_pic || '',
          route_name: route.name || '默认',
          episode_name: ep.name,
          url: ep.url,
        };
        const isFav = _isMusicFavorited(trackObj);
        const row = document.createElement('div');
        row.className = 'music-tree-row';
        row.innerHTML = `
          <span class="music-tree-index">${String(epIdx + 1).padStart(2, '0')}</span>
          <div class="music-tree-info">
            <div class="music-tree-title">${escapeHtml(ep.name || `第 ${epIdx + 1} 首`)}</div>
            <div class="music-tree-sub">${escapeHtml(route.name || sourceName)}</div>
          </div>
          <button type="button" class="music-row-fav-btn ${isFav ? 'active' : ''}" title="${isFav ? '取消收藏' : '收藏'}">${isFav ? '♥' : '♡'}</button>
          <span class="music-tree-arrow">▶</span>
        `;
        const favBtn = row.querySelector('.music-row-fav-btn');
        favBtn.onclick = (e) => {
          e.stopPropagation();
          const nowFav = _toggleMusicFavorite(trackObj);
          favBtn.classList.toggle('active', nowFav);
          favBtn.textContent = nowFav ? '♥' : '♡';
          favBtn.title = nowFav ? '取消收藏' : '收藏';
        };
        row.onclick = () => playTrackAt(epIdx);
        frag.appendChild(row);
      });
      container.appendChild(frag);
    };

    renderTrackList();
  } catch (err) {
    if (mySeq !== _musicHubState.seq) return;
    container.innerHTML = `<div class="empty-state">展开曲目失败：${escapeHtml(String(err))}</div>`;
  }
}

async function loadMusicHubCategory(sourceId, sourceName, typeId, page = 1, append = false) {
  const grid = $('music-hub-grid');
  if (!grid) return;
  const mySeq = ++_musicHubState.seq;
  const clsObj = (_musicHubState.classes || []).find((c) => String(c.type_id ?? c.id ?? '') === String(typeId));
  const catLabel = clsObj ? String(clsObj.type_name ?? clsObj.name ?? typeId) : String(typeId);
  _renderMusicHubBreadcrumb([
    { label: sourceName, onClick: () => { _musicHubState.categoryId = ''; try { localStorage.setItem(MUSIC_LAST_LINE_PREFIX + sourceId, ''); } catch {} loadMusicHubFeed(sourceId, sourceName, false, true); } },
    { label: catLabel },
  ]);
  if (!append) {
    grid.innerHTML = `<div class="empty-state">正在加载「${escapeHtml(catLabel)}」榜单...</div>`;
    _setMusicHubMoreVisible(false);
  } else {
    _setMusicHubMoreVisible(true, true);
  }
  try {
    const raw = await invoke('cms_category', { sourceId, typeId, page, extend: null });
    if (mySeq !== _musicHubState.seq) return;
    const rawList = Array.isArray(raw) ? raw : (Array.isArray(raw?.list) ? raw.list : (Array.isArray(raw?.items) ? raw.items : []));
    const items = rawList.map((it) => ({
      ...it,
      source_id: it.source_id || sourceId,
      source_name: it.source_name || sourceName,
    }));
    if (append) {
      const existingIds = new Set((_musicHubState.boards || []).map((b) => b.vod_id));
      const added = items.filter((b) => !existingIds.has(b.vod_id));
      _musicHubState.boards = [...(_musicHubState.boards || []), ...added];
      _renderMusicBoardRail(_musicHubState.boards, catLabel, true);
    } else {
      _musicHubState.boards = items;
      _renderMusicBoardRail(items, catLabel, false);
    }
    _musicHubState.page = page;
    _musicHubState.hasMoreBoards = typeId === 'singers:hot' && items.length >= 20;
    _musicHubState.loadingMoreBoards = false;
    _setMusicHubMoreVisible(false, false);
  } catch (err) {
    if (mySeq !== _musicHubState.seq) return;
    if (!append) grid.innerHTML = `<div class="empty-state">加载线路失败：${escapeHtml(String(err))}</div>`;
    _setMusicHubMoreVisible(false);
  }
}

async function loadMusicHubFeed(sourceId, sourceName, restoreSavedLine = true, skipSavedLine = false) {
  const grid = $('music-hub-grid');
  if (!grid) return;
  const mySeq = ++_musicHubState.seq;
  _renderMusicHubBreadcrumb([{ label: sourceName }]);
  if (restoreSavedLine) {
    _musicHubState.page = 1;
  }
  grid.innerHTML = `<div class="empty-state">正在加载「${escapeHtml(sourceName)}」平台线路与榜单...</div>`;
  _setMusicHubMoreVisible(false);
  try {
    const feed = await invoke('cms_home_feed', { sourceId, page: 1 });
    if (mySeq !== _musicHubState.seq) return;
    const classes = Array.isArray(feed?.classes) ? feed.classes : [];
    _musicHubState.classes = classes;

    let savedLine = '';
    if (!skipSavedLine) {
      try { savedLine = localStorage.getItem(MUSIC_LAST_LINE_PREFIX + sourceId) || ''; } catch {}
    }
    if (savedLine && classes.some((c) => String(c.type_id ?? c.id ?? '') === savedLine)) {
      _musicHubState.categoryId = savedLine;
      _renderMusicHubCategories(classes, sourceId, sourceName);
      loadMusicHubCategory(sourceId, sourceName, savedLine, 1, false);
      return;
    }

    _musicHubState.categoryId = '';
    _renderMusicHubCategories(classes, sourceId, sourceName);
    const items = (Array.isArray(feed?.list) ? feed.list : []).map((it) => ({
      ...it,
      source_id: it.source_id || sourceId,
      source_name: it.source_name || sourceName,
    }));
    if (classes.length > 0 && items.length === 0) {
      const firstId = String(classes[0].type_id ?? classes[0].id ?? '');
      if (firstId) {
        _musicHubState.categoryId = firstId;
        try { localStorage.setItem(MUSIC_LAST_LINE_PREFIX + sourceId, firstId); } catch {}
        _renderMusicHubCategories(classes, sourceId, sourceName);
        loadMusicHubCategory(sourceId, sourceName, firstId, 1, false);
        return;
      }
    }
    _musicHubState.boards = items;
    _renderMusicBoardRail(items, '综合推荐');
    _setMusicHubMoreVisible(false);
  } catch (err) {
    if (mySeq !== _musicHubState.seq) return;
    grid.innerHTML = `<div class="empty-state">加载失败：${escapeHtml(String(err))}</div>`;
  }
}

async function searchMusicHub() {
  const input = $('music-hub-search-input');
  const grid = $('music-hub-grid');
  const kw = (input?.value || '').trim();
  if (!kw) {
    _musicHubState.lastSearchKw = '';
    if (grid) grid.innerHTML = '<div class="empty-state">请输入歌名、歌手或专辑名进行搜索</div>';
    return;
  }
  const scopeMode = $('music-search-scope')?.value || 'current';
  const pool = _musicHubState.sources || [];
  const targets = scopeMode === 'all'
    ? pool.slice(0, 12)
    : pool.filter((s) => s.id === _musicHubState.selectedSourceId);
  if (targets.length === 0 || !grid) {
    if (grid) grid.innerHTML = '<div class="empty-state">请先导入并选择一个独立音乐音源</div>';
    return;
  }
  const mySeq = ++_musicHubState.seq;
  _musicHubState.lastSearchKw = kw;
  _setMusicHubMoreVisible(false);
  const scopeText = scopeMode === 'all' ? `全部 ${targets.length} 个音源` : (targets[0].name || targets[0].id);
  grid.innerHTML = `<div class="empty-state">正在「${escapeHtml(scopeText)}」中搜索「${escapeHtml(kw)}」...</div>`;
  try {
    const settled = await Promise.all(
      targets.map(async (src) => {
        try {
          const res = await invoke('cms_search', { keyword: kw, sourceId: src.id, groupName: null });
          const rawList = Array.isArray(res)
            ? res
            : (Array.isArray(res?.items) ? res.items : (Array.isArray(res?.list) ? res.list : []));
          return rawList.map((it) => ({
            ...it,
            source_id: it.source_id || src.id,
            source_name: it.source_name || src.name || src.id,
          }));
        } catch (_) {
          return [];
        }
      })
    );
    if (mySeq !== _musicHubState.seq) return;
    const merged = settled.flat();
    _renderMusicTreeItems(merged, `未在「${scopeText}」找到「${kw}」`, false, `搜索：${kw}`);
  } catch (err) {
    if (mySeq !== _musicHubState.seq) return;
    grid.innerHTML = `<div class="empty-state">搜索失败：${escapeHtml(String(err))}</div>`;
  }
}

async function _handleMusicHubImport(input, customName) {
  const statusEl = $('music-import-status');
  const setStatus = (ok, msg) => {
    if (!statusEl) return;
    statusEl.classList.remove('hidden', 'ok', 'err');
    statusEl.classList.add(ok ? 'ok' : 'err');
    statusEl.textContent = msg;
  };
  const rawLines = String(input || '').split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
  if (rawLines.length === 0) return;
  setStatus(true, `正在导入 ${rawLines.length} 条音乐音源...`);
  let okCnt = 0;
  let failCnt = 0;
  let lastErr = '';
  for (const line of rawLines) {
    try {
      await invoke('import_subscription', { input: line, customName: rawLines.length === 1 ? (customName || null) : null });
      okCnt++;
    } catch (e) {
      failCnt++;
      lastErr = String(e);
    }
  }
  await refreshSources();
  await loadMusicHub(true);
  if (okCnt > 0) {
    if ($('music-import-url')) $('music-import-url').value = '';
    if ($('music-import-name')) $('music-import-name').value = '';
    const msg = `音乐音源导入完成：成功 ${okCnt} 条${failCnt > 0 ? `，失败 ${failCnt} 条` : ''}`;
    setStatus(true, msg);
    showToast(msg, 4200);
  } else {
    setStatus(false, `导入失败：${lastErr || '请检查链接或文件格式'}`);
    showToast(`音乐音源导入失败：${lastErr}`, 4200);
  }
}

function initDesktopMusicEnhancements() {
  // 设置页「影视订阅源 / 音乐音源」隔离切换
  document.querySelectorAll('#settings-source-scope-tabs [data-source-scope]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.settingsSourceScope = btn.dataset.sourceScope === 'music' ? 'music' : 'video';
      state.settingsType = 'all';
      state.settingsGroup = '全部';
      renderSettingsSourcesList();
    });
  });

  // 音乐专区 4 栏切换
  document.querySelectorAll('#music-hub-tabs [data-music-tab]').forEach((btn) => {
    btn.addEventListener('click', () => _setMusicHubTab(btn.dataset.musicTab));
  });

  $('btn-music-hub-import')?.addEventListener('click', () => _setMusicHubTab('sources'));
  $('btn-music-import-submit')?.addEventListener('click', () => {
    _handleMusicHubImport($('music-import-url')?.value || '', $('music-import-name')?.value?.trim() || '');
  });
  $('btn-music-import-local')?.addEventListener('click', async () => {
    try {
      const picked = await invoke('pick_local_source_file', { kind: 'js' });
      if (!picked) return;
      await _handleMusicHubImport(picked, $('music-import-name')?.value?.trim() || '');
    } catch (err) {
      showToast(`导入本地音乐音源失败: ${err}`, 4200);
    }
  });

  $('btn-music-viz-toggle')?.addEventListener('click', cycleDesktopMusicViz);
  $('btn-music-hub-search')?.addEventListener('click', searchMusicHub);
  $('btn-music-hub-refresh')?.addEventListener('click', () => loadMusicHub(true));
  $('btn-music-hub-more')?.addEventListener('click', () => {
    if (_musicHubState.selectedSourceId && _musicHubState.categoryId) {
      const s = (_musicHubState.sources || []).find((x) => x.id === _musicHubState.selectedSourceId);
      loadMusicHubCategory(_musicHubState.selectedSourceId, s?.name || _musicHubState.selectedSourceId, _musicHubState.categoryId, (_musicHubState.page || 1) + 1, true);
    }
  });
  $('music-hub-search-input')?.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      searchMusicHub();
    }
  });

  // 全屏音乐播放器：收藏 & 收起到后台
  $('btn-music-fav')?.addEventListener('click', () => {
    const cur = _getCurrentPlayingMusicTrack();
    if (!cur) return;
    const nowFav = _toggleMusicFavorite(cur);
    showToast(nowFav ? '已加入「我喜欢的音乐」' : '已取消收藏', 2000);
  });
  $('btn-music-minimize')?.addEventListener('click', () => {
    state.bgMusicActive = true;
    minimizeMusicPlayerVisuals();
    showMusicMiniBar();
    const targetView = (state.previousView && state.previousView !== 'player') ? state.previousView : 'music';
    switchView(targetView, { fromBack: true });
  });

  // 悬浮迷你播放条控制
  $('music-mini-open')?.addEventListener('click', () => {
    if (!state.playerContext?.req) return;
    hideMusicMiniBar();
    switchView('player');
    enterMusicVisualMode(state.playerContext.req);
  });
  $('music-mini-fav')?.addEventListener('click', (e) => {
    e.stopPropagation();
    const cur = _getCurrentPlayingMusicTrack();
    if (!cur) return;
    const nowFav = _toggleMusicFavorite(cur);
    showToast(nowFav ? '已加入「我喜欢的音乐」' : '已取消收藏', 2000);
  });
  $('music-mini-prev')?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (typeof playDesktopMusicAdjacent === 'function') playDesktopMusicAdjacent(-1, false);
  });
  $('music-mini-next')?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (typeof playDesktopMusicAdjacent === 'function') playDesktopMusicAdjacent(1, false);
  });
  $('music-mini-toggle')?.addEventListener('click', (e) => {
    e.stopPropagation();
    invoke('player_toggle_pause').catch(() => {});
  });
  $('music-mini-close')?.addEventListener('click', async (e) => {
    e.stopPropagation();
    state.bgMusicActive = false;
    hideMusicMiniBar();
    stopTelemetryPolling();
    await invoke('player_stop').catch(() => {});
  });

  _updateDesktopVizButton();
}
if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', initDesktopMusicEnhancements, { once: true });
} else {
  initDesktopMusicEnhancements();
}


// === 桌面端音乐播放顺序（顺序/单曲/随机）与音质线路切换 ===
const DESKTOP_MUSIC_PLAY_MODES = [
  { id: 'list', label: '顺序' },
  { id: 'single', label: '单曲' },
  { id: 'shuffle', label: '随机' },
];
let _desktopMusicPlayMode = localStorage.getItem('solis_music_play_mode') || 'list';
if (!DESKTOP_MUSIC_PLAY_MODES.some((m) => m.id === _desktopMusicPlayMode)) {
  _desktopMusicPlayMode = 'list';
}

function _updateDesktopPlayModeBtn() {
  const btn = $('btn-music-play-mode');
  if (!btn) return;
  const cur = DESKTOP_MUSIC_PLAY_MODES.find((m) => m.id === _desktopMusicPlayMode) || DESKTOP_MUSIC_PLAY_MODES[0];
  btn.textContent = cur.label;
  btn.classList.toggle('active', cur.id !== 'list');
}

function cycleDesktopMusicPlayMode() {
  const idx = DESKTOP_MUSIC_PLAY_MODES.findIndex((m) => m.id === _desktopMusicPlayMode);
  const next = DESKTOP_MUSIC_PLAY_MODES[(idx + 1) % DESKTOP_MUSIC_PLAY_MODES.length];
  _desktopMusicPlayMode = next.id;
  try { localStorage.setItem('solis_music_play_mode', next.id); } catch {}
  _updateDesktopPlayModeBtn();
  showToast(`播放顺序：${next.label}`, 1500);
}

function playDesktopMusicAdjacent(dir = 1, isAutoEnd = false) {
  const ctx = state.playerContext;
  const list = Array.isArray(ctx?.episodeList) ? ctx.episodeList : [];
  if (!ctx?.req || list.length === 0) return;
  const curIdx = Math.max(0, Number(ctx.req.episode_index || 0));
  let targetIdx = curIdx;

  if (isAutoEnd && _desktopMusicPlayMode === 'single') {
    targetIdx = curIdx;
  } else if (_desktopMusicPlayMode === 'shuffle' && list.length > 1) {
    let pick = curIdx;
    for (let tries = 0; tries < 6 && pick === curIdx; tries++) {
      pick = Math.floor(Math.random() * list.length);
    }
    if (pick === curIdx) pick = (curIdx + 1) % list.length;
    targetIdx = pick;
  } else {
    targetIdx = (curIdx + (dir >= 0 ? 1 : -1) + list.length) % list.length;
  }

  const ep = list[targetIdx];
  if (!ep) return;
  const nextReq = {
    ...ctx.req,
    episode_index: targetIdx,
    episode_name: ep.name,
    url: ep.url,
    start_pos_secs: 0,
    use_relay: !String(ep.url || '').includes('.m3u8'),
  };
  startPlayback(nextReq, list);
}

function refreshDesktopMusicControls() {
  _updateDesktopPlayModeBtn();
  const listBtn = $('btn-music-queue');
  if (listBtn) {
    const eps = Array.isArray(state.playerContext?.episodeList) ? state.playerContext.episodeList : [];
    const cur = Math.max(0, Number(state.playerContext?.req?.episode_index || 0)) + 1;
    listBtn.textContent = eps.length > 0 ? `列表 (${cur}/${eps.length})` : '列表';
  }
  const qBtn = $('btn-music-quality');
  if (!qBtn) return;
  const ctx = state.playerContext;
  const routes = Array.isArray(ctx?.routes) ? ctx.routes.filter((r) => Array.isArray(r?.episodes) && r.episodes.length > 0) : [];
  const curRoute = String(ctx?.req?.route_name || routes[0]?.name || '').trim();
  if (!curRoute && routes.length === 0) {
    qBtn.classList.add('hidden');
    return;
  }
  qBtn.classList.remove('hidden');
  qBtn.textContent = routes.length > 1 ? `音质·${curRoute} ▾` : `音质·${curRoute}`;
  qBtn.classList.toggle('active', routes.length > 1);
}

function toggleDesktopMusicQualityMenu(anchorBtn) {
  const existing = document.getElementById('sr-music-quality-menu');
  if (existing) {
    existing.remove();
    return;
  }
  const ctx = state.playerContext;
  const routes = Array.isArray(ctx?.routes) ? ctx.routes.filter((r) => Array.isArray(r?.episodes) && r.episodes.length > 0) : [];
  if (routes.length <= 1) {
    showToast('当前曲目暂无其他可选音质/线路', 1800);
    return;
  }
  const curRouteName = String(ctx?.req?.route_name || '').trim();
  const curEpName = String(ctx?.req?.episode_name || '').trim();
  const curEpIdx = Math.max(0, Number(ctx?.req?.episode_index || 0));

  const menu = document.createElement('div');
  menu.id = 'sr-music-quality-menu';
  menu.className = 'music-quality-menu';
  const rect = anchorBtn.getBoundingClientRect();
  menu.style.left = `${Math.max(12, Math.min(window.innerWidth - 180, rect.left))}px`;
  menu.style.bottom = `${Math.max(12, window.innerHeight - rect.top + 8)}px`;

  routes.forEach((route) => {
    const opt = document.createElement('button');
    opt.type = 'button';
    opt.className = 'music-quality-opt' + (route.name === curRouteName ? ' active' : '');
    opt.textContent = route.name === curRouteName ? `${route.name}（当前）` : route.name;
    opt.onclick = () => {
      menu.remove();
      if (route.name === curRouteName) return;
      const eps = route.episodes || [];
      let nextIdx = eps.findIndex((e) => String(e.name || '').trim() === curEpName);
      if (nextIdx < 0) nextIdx = Math.min(curEpIdx, Math.max(0, eps.length - 1));
      const ep = eps[nextIdx];
      if (!ep) return;
      const nextReq = {
        ...ctx.req,
        route_name: route.name,
        episode_index: nextIdx,
        episode_name: ep.name,
        url: ep.url,
        start_pos_secs: 0,
        use_relay: !String(ep.url || '').includes('.m3u8'),
      };
      showToast(`已切换音质/线路：${route.name}`, 1800);
      startPlayback(nextReq, eps);
    };
    menu.appendChild(opt);
  });

  document.body.appendChild(menu);
  const closeOnOutside = (ev) => {
    if (!menu.contains(ev.target) && ev.target !== anchorBtn) {
      menu.remove();
      document.removeEventListener('click', closeOnOutside, true);
    }
  };
  setTimeout(() => document.addEventListener('click', closeOnOutside, true), 0);
}

(() => {
  const bind = () => {
    $('btn-music-play-mode')?.addEventListener('click', (e) => {
      e.stopPropagation();
      cycleDesktopMusicPlayMode();
    });
    $('btn-music-quality')?.addEventListener('click', (e) => {
      e.stopPropagation();
      toggleDesktopMusicQualityMenu(e.currentTarget);
    });
    _updateDesktopPlayModeBtn();
  };
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', bind, { once: true });
  } else {
    bind();
  }
})();
