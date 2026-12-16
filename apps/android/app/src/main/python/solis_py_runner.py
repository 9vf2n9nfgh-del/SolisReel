import hashlib
import importlib.util
import json
import os
import re
import sys
sys.dont_write_bytecode = True
import tempfile
import threading
import time
import types
from urllib.parse import urljoin

import requests
from requests.adapters import HTTPAdapter


def _make_session():
    session = requests.Session()
    adapter = HTTPAdapter(pool_connections=32, pool_maxsize=32)
    session.mount("http://", adapter)
    session.mount("https://", adapter)
    return session


_HTTP_SESSION = _make_session()
_REQUESTS_TLS = threading.local()


def _get_thread_session():
    sess = getattr(_REQUESTS_TLS, "session", None)
    if sess is None:
        sess = _make_session()
        _REQUESTS_TLS.session = sess
    return sess


def _pooled_requests_api(method, url, **kwargs):
    sess = _get_thread_session()
    sess.cookies.clear()
    try:
        return sess.request(method=method, url=url, **kwargs)
    finally:
        sess.cookies.clear()


try:
    import requests.api as _requests_api
    _requests_api.request = _pooled_requests_api
    requests.request = _pooled_requests_api
except Exception:
    pass
_SCRIPT_CACHE_DIR = os.path.join(tempfile.gettempdir(), "solisreel_py_scripts")
_REMOTE_SCRIPT_TTL = 12 * 3600

class Spider:
    def __init__(self):
        self._session = _make_session()
        self._cache = {}
        self._lock = threading.Lock()

    def init(self, extend=""):
        return None

    def getName(self):
        return self.__class__.__name__

    def isVideoFormat(self, url):
        return False

    def manualVideoCheck(self):
        return False

    def homeContent(self, filter):
        return {}

    def homeVideoContent(self):
        return {}

    def categoryContent(self, tid, pg, filter, extend):
        return {}

    def detailContent(self, ids):
        return {}

    def searchContent(self, key, quick, pg="1"):
        return {}

    def playerContent(self, flag, id, vipFlags):
        return {}

    def localProxy(self, param):
        return [200, "video/MP2T", "", {}]

    def fetch(self, url, params=None, headers=None, cookies=None, timeout=15, **kwargs):
        return self._session.get(
            url, params=params, headers=headers, cookies=cookies, timeout=timeout, **kwargs
        )

    def post(self, url, data=None, json=None, headers=None, cookies=None, timeout=15, **kwargs):
        return self._session.post(
            url, data=data, json=json, headers=headers, cookies=cookies, timeout=timeout, **kwargs
        )

    def getCache(self, key):
        with self._lock:
            return self._cache.get(key)

    def setCache(self, key, value):
        with self._lock:
            self._cache[key] = value

    def delCache(self, key):
        with self._lock:
            self._cache.pop(key, None)

    def regStr(self, pattern, src, group=1):
        if not src:
            return ""
        m = re.search(pattern, str(src), re.S)
        if not m:
            return ""
        try:
            return m.group(group) or ""
        except IndexError:
            return m.group(0) or ""

    def cleanText(self, src):
        if not src:
            return ""
        text = re.sub(r"<[^>]+>", "", str(src))
        return re.sub(r"\s+", " ", text).strip()

_base_mod = types.ModuleType("base")
_spider_mod = types.ModuleType("base.spider")
_spider_mod.Spider = Spider
_base_mod.spider = _spider_mod
_base_mod.Spider = Spider
sys.modules["base"] = _base_mod
sys.modules["base.spider"] = _spider_mod

_SCRIPT_CACHE = {}
_SPIDER_CACHE = {}
_RUNNER_LOCK = threading.Lock()


def _resolve_script_target(api, base_url):
    api = (api or "").strip()
    if not api:
        raise ValueError("Missing 'api' script path or URL")
    if os.path.isfile(api):
        return ("local", os.path.abspath(api))
    if api.startswith(("http://", "https://")):
        return ("remote", api)
    if base_url:
        if base_url.startswith(("http://", "https://")):
            return ("remote", urljoin(base_url, api))
        candidate = os.path.abspath(os.path.join(base_url, api))
        if os.path.isfile(candidate):
            return ("local", candidate)
    raise FileNotFoundError(f"Spider script not found: {api}")


def _load_spider_class(kind, target):
    with _RUNNER_LOCK:
        cached = _SCRIPT_CACHE.get(target)
        if cached is not None:
            return cached

    mod_name = f"solis_spider_{abs(hash(target))}"
    if kind == "local":
        spec = importlib.util.spec_from_file_location(mod_name, target)
        if spec is None or spec.loader is None:
            raise ImportError(f"Failed to load local spider: {target}")
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
    else:
            digest = hashlib.sha256(target.encode("utf-8")).hexdigest()[:24]
            cache_path = os.path.join(_SCRIPT_CACHE_DIR, f"{digest}.py")
            source_text = None
            if os.path.isfile(cache_path) and (time.time() - os.path.getmtime(cache_path)) < _REMOTE_SCRIPT_TTL:
                try:
                    with open(cache_path, "r", encoding="utf-8") as f:
                        source_text = f.read()
                except Exception:
                    source_text = None
            if source_text is None:
                resp = _HTTP_SESSION.get(target, timeout=15)
                resp.raise_for_status()
                resp.encoding = resp.encoding or "utf-8"
                source_text = resp.text
                try:
                    os.makedirs(_SCRIPT_CACHE_DIR, exist_ok=True)
                    with open(cache_path, "w", encoding="utf-8") as f:
                        f.write(source_text)
                except Exception:
                    pass
            module = types.ModuleType(mod_name)
            module.__file__ = target
            code = compile(source_text, target, "exec")
            exec(code, module.__dict__)

    spider_cls = None
    for attr in vars(module).values():
        if isinstance(attr, type) and issubclass(attr, Spider) and attr is not Spider:
            spider_cls = attr
            break

    if spider_cls is None:
        raise ValueError(f"No Spider subclass found in {target}")

    with _RUNNER_LOCK:
        _SCRIPT_CACHE[target] = spider_cls
    return spider_cls


def _get_spider_instance(site_id, api, ext, base_url):
    kind, target = _resolve_script_target(api, base_url)
    ext_key = (
        json.dumps(ext, sort_keys=True, ensure_ascii=False)
        if isinstance(ext, (dict, list))
        else str(ext or "")
    )
    cache_key = (str(site_id or ""), target, ext_key)

    with _RUNNER_LOCK:
        instance = _SPIDER_CACHE.get(cache_key)
        if instance is not None:
            return instance

    spider_cls = _load_spider_class(kind, target)
    instance = spider_cls()
    try:
        instance.init(ext if ext is not None else "")
    except TypeError:
        instance.init()

    with _RUNNER_LOCK:
        _SPIDER_CACHE[cache_key] = instance
    return instance


def _normalize_result(result):
    if isinstance(result, str):
        try:
            result = json.loads(result)
        except Exception:
            return {"ok": True, "data": result}
    if isinstance(result, dict):
        return result
    if result is None:
        return {}
    return {"ok": True, "data": result}


def invoke_spider(payload_json: str) -> str:
    try:
        payload = json.loads(payload_json) if isinstance(payload_json, str) else (payload_json or {})
        site_id = payload.get("site_id", "")
        api = payload.get("api", "")
        ext = payload.get("ext", "")
        base_url = payload.get("base_url", "")
        action = (payload.get("action") or "").strip().lower()
        params = payload.get("params") or {}
        if isinstance(params, str):
            params = json.loads(params) if params.strip() else {}

        spider = _get_spider_instance(site_id, api, ext, base_url)

        if action == "home":
            hc = _normalize_result(spider.homeContent(True))
            hv = _normalize_result(spider.homeVideoContent())
            res = dict(hc)
            if isinstance(hv, dict):
                for k, v in hv.items():
                    if k == "list" and isinstance(res.get("list"), list) and isinstance(v, list):
                        if v:
                            res["list"] = res["list"] + v
                    elif k not in res or not res[k]:
                        res[k] = v
        elif action == "category":
            tid = str(params.get("tid") or params.get("t") or params.get("type_id") or "")
            pg = str(params.get("pg") or params.get("page") or "1")
            flt = params.get("filter", True)
            extend = params.get("extend") if params.get("extend") is not None else params.get("ext", {})
            res = _normalize_result(spider.categoryContent(tid, pg, flt, extend))
        elif action == "detail":
            raw_ids = params.get("ids")
            if raw_ids is None:
                single_id = params.get("vod_id") or params.get("vodId") or params.get("id")
                raw_ids = [str(single_id)] if single_id is not None else []
            elif not isinstance(raw_ids, list):
                raw_ids = [str(raw_ids)]
            else:
                raw_ids = [str(i) for i in raw_ids]
            res = _normalize_result(spider.detailContent(raw_ids))
        elif action == "search":
            key = str(params.get("key") or params.get("wd") or params.get("keyword") or "")
            quick = bool(params.get("quick", False))
            pg = str(params.get("pg") or params.get("page") or "1")
            try:
                res = _normalize_result(spider.searchContent(key, quick, pg))
            except TypeError:
                res = _normalize_result(spider.searchContent(key, quick))
        elif action == "play":
            flag = str(params.get("flag") or params.get("route_name") or "")
            play_id = str(params.get("id") or params.get("url") or params.get("episode_url") or "")
            vip_flags = params.get("vipFlags") or params.get("vip_flags") or []
            res = _normalize_result(spider.playerContent(flag, play_id, vip_flags))
        else:
            raise ValueError(f"Unsupported action: {action}")

        return json.dumps(res, ensure_ascii=False)
    except Exception as exc:
        return json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False)

