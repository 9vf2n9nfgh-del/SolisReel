#!/usr/bin/env python3
"""Zero-dependency Python 3 TVBox spider HTTP bridge."""

import argparse
import gzip
import hashlib
import http.cookiejar
import importlib.util
import inspect
import json
import os
import ssl
import sys
sys.dont_write_bytecode = True
import tempfile
import threading
import types
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
DEFAULT_UA = "okhttp/3.15"
_BRIDGE_PORT = 19803
_SPIDER_CACHE = {}
_SPIDER_BY_SITE_KEY = {}
_LAST_SPIDER = None
_SPIDER_LOCK = threading.Lock()
_CACHE_DIR = os.path.join(tempfile.gettempdir(), "solisreel_py_spiders")


def _make_unverified_ssl_context():
    ctx = ssl._create_unverified_context()
    ctx.options |= getattr(ssl, "OP_IGNORE_UNEXPECTED_EOF", 0x4)
    return ctx


def _safe_url(url):
    raw = str(url or "").strip()
    if not raw or all(ord(ch) < 128 for ch in raw):
        return raw
    parts = urllib.parse.urlsplit(raw)
    path = urllib.parse.quote(parts.path, safe="/%:@&=+$,;~")
    query = urllib.parse.quote(parts.query, safe="=&%+@/:,;?")
    frag = urllib.parse.quote(parts.fragment, safe="/%:@&=+$,;?")
    return urllib.parse.urlunsplit((parts.scheme, parts.netloc, path, query, frag))


def _ensure_site_packages_on_path():
    exe_dir = os.path.dirname(os.path.abspath(sys.executable))
    for cand in (
        os.path.join(exe_dir, "Lib", "site-packages"),
        os.path.join(exe_dir, "site-packages"),
    ):
        if os.path.isdir(cand) and cand not in sys.path:
            sys.path.insert(0, cand)


_ensure_site_packages_on_path()

def _build_requests_session():
    try:
        import requests
        from requests.adapters import HTTPAdapter
        sess = requests.Session()
        adapter = HTTPAdapter(pool_connections=32, pool_maxsize=32)
        sess.mount("http://", adapter)
        sess.mount("https://", adapter)
        return sess
    except Exception:
        return None
_SHARED_SESSION = None


class BaseSpider:
    def getDependence(self):
        return []

    def init(self, extend=""):
        pass

    def homeContent(self, filter=False):
        return {}

    def categoryContent(self, tid, pg, filter, extend):
        return {}

    def detailContent(self, ids):
        return {}

    def searchContent(self, key, quick=False, pg="1"):
        return {}

    def playerContent(self, flag, id, vipFlags=None):
        return {}

    def localProxy(self, param):
        return [200, "video/MP2T", "", {}]

    def getProxyUrl(self, local=True):
        sk = getattr(self, "_solis_site_key", "")
        base = f"http://127.0.0.1:{_BRIDGE_PORT}/proxy?do=py"
        if sk:
            base += "&siteKey=" + urllib.parse.quote(str(sk), safe="")
        return base

    def fetch(self, url, headers=None, method="GET", data=None, timeout=15):
        req_headers = {"User-Agent": DEFAULT_UA}
        if headers:
            req_headers.update(headers)
        body = None
        if data is not None:
            body = data.encode("utf-8") if isinstance(data, str) else data
        if _SHARED_SESSION is not None:
            try:
                resp = _SHARED_SESSION.request(method, _safe_url(url), data=body, headers=req_headers, timeout=timeout)
                return resp.text
            except Exception as exc:
                if "SSL" in str(exc).upper() or isinstance(exc, ssl.SSLError):
                    resp = _SHARED_SESSION.request(method, _safe_url(url), data=body, headers=req_headers, timeout=timeout, verify=False)
                    return resp.text
                raise    
        req = urllib.request.Request(_safe_url(url), data=body, headers=req_headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode("utf-8", errors="replace")
        except Exception as exc:
            if "SSL" in str(exc).upper() or isinstance(exc, ssl.SSLError):
                opener = urllib.request.build_opener(
                    urllib.request.HTTPSHandler(context=_make_unverified_ssl_context())
                )
                with opener.open(req, timeout=timeout) as resp:
                    return resp.read().decode("utf-8", errors="replace")
            raise


def _inject_base_spider_module():
    base_pkg = sys.modules.get("base")
    if base_pkg is None:
        base_pkg = types.ModuleType("base")
        sys.modules["base"] = base_pkg
    spider_mod = types.ModuleType("base.spider")
    spider_mod.Spider = BaseSpider
    base_pkg.spider = spider_mod
    sys.modules["base.spider"] = spider_mod


_inject_base_spider_module()


def _install_requests_fallback_if_missing():
    if "requests" in sys.modules or importlib.util.find_spec("requests") is not None:
        return

    mod = types.ModuleType("requests")

    class RequestException(Exception):
        pass

    class HTTPError(RequestException):
        def __init__(self, message="", response=None):
            super().__init__(message)
            self.response = response

    class _CookieJar(dict):
        def get_dict(self):
            return dict(self)

    class _NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None

    class Response:
        def __init__(self, status_code, content, headers, url, cookies=None):
            self.status_code = status_code
            self.content = content
            self.headers = headers or {}
            self.url = url
            self.cookies = cookies if cookies is not None else _CookieJar()
            self.encoding = None

        @property
        def ok(self):
            return 200 <= self.status_code < 400

        @property
        def apparent_encoding(self):
            return "utf-8"

        @property
        def text(self):
            enc = self.encoding or "utf-8"
            return self.content.decode(enc, errors="replace")

        def json(self, **kwargs):
            return json.loads(self.text, **kwargs)

        def raise_for_status(self):
            if 400 <= self.status_code < 600:
                raise HTTPError(f"{self.status_code} Error for url: {self.url}", response=self)

    def _do_request(
        method,
        url,
        params=None,
        data=None,
        json_data=None,
        headers=None,
        cookies=None,
        timeout=15,
        allow_redirects=True,
        verify=True,
        session_cookies=None,
        **kwargs,
    ):
        if params:
            parsed = urllib.parse.urlsplit(url)
            q_items = urllib.parse.parse_qsl(parsed.query, keep_blank_values=True)
            if isinstance(params, dict):
                for k, v in params.items():
                    if v is not None:
                        q_items.append((str(k), str(v)))
            else:
                q_items.extend(params)
            new_query = urllib.parse.urlencode(q_items)
            url = urllib.parse.urlunsplit((parsed.scheme, parsed.netloc, parsed.path, new_query, parsed.fragment))

        req_headers = {"User-Agent": DEFAULT_UA}
        if headers:
            for k, v in headers.items():
                if v is not None:
                    req_headers[str(k)] = str(v)

        merged_cookies = _CookieJar()
        if session_cookies:
            merged_cookies.update(session_cookies)
        if cookies:
            merged_cookies.update(cookies)
        if merged_cookies and "Cookie" not in req_headers and "cookie" not in req_headers:
            req_headers["Cookie"] = "; ".join(f"{k}={v}" for k, v in merged_cookies.items())

        body = None
        if json_data is not None:
            body = json.dumps(json_data, ensure_ascii=False).encode("utf-8")
            req_headers.setdefault("Content-Type", "application/json; charset=utf-8")
        elif data is not None:
            if isinstance(data, dict):
                body = urllib.parse.urlencode(data).encode("utf-8")
                req_headers.setdefault("Content-Type", "application/x-www-form-urlencoded")
            elif isinstance(data, str):
                body = data.encode("utf-8")
            else:
                body = data

        if isinstance(timeout, (tuple, list)):
            eff_timeout = max(float(x) for x in timeout if x) if any(timeout) else 15.0
        else:
            eff_timeout = float(timeout) if timeout else 15.0

        req = urllib.request.Request(_safe_url(url), data=body, headers=req_headers, method=method.upper())
        handlers = []
        if not verify:
            handlers.append(urllib.request.HTTPSHandler(context=_make_unverified_ssl_context()))
        if not allow_redirects:
            handlers.append(_NoRedirect())
        cj = http.cookiejar.CookieJar()
        handlers.append(urllib.request.HTTPCookieProcessor(cj))
        opener = urllib.request.build_opener(*handlers)

        try:
            with opener.open(req, timeout=eff_timeout) as resp:
                raw = resp.read()
                resp_headers = dict(resp.info().items())
                status = resp.getcode()
                final_url = resp.geturl()
        except urllib.error.HTTPError as he:
            raw = he.read()
            resp_headers = dict(he.headers.items()) if he.headers else {}
            status = he.code
            final_url = he.geturl() or url
        except Exception as exc:
            if verify and ("SSL" in str(exc).upper() or isinstance(exc, ssl.SSLError)):
                fb_handlers = [urllib.request.HTTPSHandler(context=_make_unverified_ssl_context())]
                if not allow_redirects:
                    fb_handlers.append(_NoRedirect())
                fb_handlers.append(urllib.request.HTTPCookieProcessor(cj))
                fb_opener = urllib.request.build_opener(*fb_handlers)
                try:
                    with fb_opener.open(req, timeout=eff_timeout) as resp:
                        raw = resp.read()
                        resp_headers = dict(resp.info().items())
                        status = resp.getcode()
                        final_url = resp.geturl()
                except urllib.error.HTTPError as he:
                    raw = he.read()
                    resp_headers = dict(he.headers.items()) if he.headers else {}
                    status = he.code
                    final_url = he.geturl() or url
                except Exception as exc2:
                    raise RequestException(str(exc2)) from exc2
            else:
                raise RequestException(str(exc)) from exc

        if resp_headers.get("Content-Encoding", "").lower() == "gzip" or (len(raw) >= 2 and raw[:2] == b"\x1f\x8b"):
            try:
                raw = gzip.decompress(raw)
            except Exception:
                pass

        resp_cookies = _CookieJar(merged_cookies)
        for c in cj:
            resp_cookies[c.name] = c.value
        if session_cookies is not None:
            session_cookies.update(resp_cookies)

        return Response(status, raw, resp_headers, final_url, resp_cookies)

    class Session:
        def __init__(self):
            self.headers = {}
            self.cookies = _CookieJar()
            self.proxies = {}
            self.verify = True

        def __enter__(self):
            return self

        def __exit__(self, *args):
            self.close()

        def close(self):
            pass

        def request(self, method, url, **kwargs):
            h = dict(self.headers)
            if kwargs.get("headers"):
                h.update(kwargs["headers"])
            kwargs["headers"] = h
            kwargs.setdefault("verify", self.verify)
            json_data = kwargs.pop("json", None)
            return _do_request(method, url, json_data=json_data, session_cookies=self.cookies, **kwargs)

        def get(self, url, **kwargs):
            return self.request("GET", url, **kwargs)

        def post(self, url, data=None, json=None, **kwargs):
            return self.request("POST", url, data=data, json=json, **kwargs)

        def put(self, url, data=None, **kwargs):
            return self.request("PUT", url, data=data, **kwargs)

        def delete(self, url, **kwargs):
            return self.request("DELETE", url, **kwargs)

        def head(self, url, **kwargs):
            kwargs.setdefault("allow_redirects", False)
            return self.request("HEAD", url, **kwargs)

    def _request_fn(method, url, **kwargs):
        json_data = kwargs.pop("json", None)
        return _do_request(method, url, json_data=json_data, **kwargs)

    mod.Response = Response
    mod.Session = Session
    mod.session = Session
    mod.RequestException = RequestException
    mod.HTTPError = HTTPError
    mod.request = _request_fn
    mod.get = lambda url, **kw: _request_fn("GET", url, **kw)
    mod.post = lambda url, data=None, json=None, **kw: _request_fn("POST", url, data=data, json=json, **kw)
    mod.put = lambda url, data=None, **kw: _request_fn("PUT", url, data=data, **kw)
    mod.delete = lambda url, **kw: _request_fn("DELETE", url, **kw)
    mod.head = lambda url, **kw: _request_fn("HEAD", url, allow_redirects=kw.pop("allow_redirects", False), **kw)
    sys.modules["requests"] = mod


_install_requests_fallback_if_missing()
_SHARED_SESSION = _build_requests_session()
_REQUESTS_TLS = threading.local()


def _get_thread_requests_session():
    sess = getattr(_REQUESTS_TLS, "session", None)
    if sess is None:
        sess = _build_requests_session()
        _REQUESTS_TLS.session = sess
        return sess

if _SHARED_SESSION is not None:
    try:
        import requests as _real_requests
        import requests.api as _real_requests_api

        def _pooled_requests_api(method, url, **kwargs):
            sess = _get_thread_requests_session()
            if sess is None:
                return _real_requests.Session().request(method=method, url=url, **kwargs)
            sess.cookies.clear()
            try:
                return sess.request(method=method, url=url, **kwargs)
            finally:
                sess.cookies.clear()

        _real_requests_api.request = _pooled_requests_api
        _real_requests.request = _pooled_requests_api
    except Exception:
        pass


def _resolve_spider_path(api):
    if api.startswith("http://") or api.startswith("https://"):
        os.makedirs(_CACHE_DIR, exist_ok=True)
        digest = hashlib.sha256(api.encode("utf-8")).hexdigest()[:24]
        cached_path = os.path.join(_CACHE_DIR, f"{digest}.py")
        if not os.path.exists(cached_path):
            req = urllib.request.Request(_safe_url(api), headers={"User-Agent": DEFAULT_UA})
            try:
                with urllib.request.urlopen(req, timeout=20) as resp:
                    content = resp.read()
            except Exception as exc:
                if "SSL" in str(exc).upper() or isinstance(exc, ssl.SSLError):
                    ctx = _make_unverified_ssl_context()
                    opener = urllib.request.build_opener(urllib.request.HTTPSHandler(context=ctx))
                    with opener.open(req, timeout=20) as resp:
                        content = resp.read()
                else:
                    raise
            with open(cached_path, "wb") as f:
                f.write(content)
        return cached_path
    if api.startswith("/data/user/") and not os.path.exists(api):
        fname = api.rsplit("/", 1)[-1].strip()
        if fname:
            base_py_dir = os.path.dirname(os.path.abspath(__file__))
            exe_dir = os.path.dirname(os.path.abspath(sys.executable))
            candidates = []
            env_data_dir = os.environ.get("SOLISREEL_DATA_DIR", "").strip()
            if env_data_dir:
                candidates.append(os.path.join(env_data_dir, "local_sources", fname))
            candidates.extend([
                os.path.abspath(os.path.join(base_py_dir, "..", "..", "local_sources", fname)),
                os.path.abspath(os.path.join(base_py_dir, "..", "..", "solis_data", "local_sources", fname)),
                os.path.abspath(os.path.join(base_py_dir, "..", "..", "..", "local_sources", fname)),
                os.path.abspath(os.path.join(exe_dir, "..", "..", "local_sources", fname)),
                os.path.abspath(os.path.join(exe_dir, "..", "..", "solis_data", "local_sources", fname)),
                os.path.join(os.getcwd(), "solis_data", "local_sources", fname),
                os.path.join(os.getcwd(), "local_sources", fname),
            ])
            appdata = os.environ.get("APPDATA")
            if appdata:
                candidates.append(os.path.join(appdata, "SolisReel", "local_sources", fname))
            for cand in candidates:
                if os.path.isfile(cand):
                    return cand
        raise FileNotFoundError(
            f"该 Python 源指向安卓本地路径且 Windows 本地未找到同名脚本 ({fname}): {api}"
        )
    return api


def _load_spider_instance(site_id, api, ext):
    global _LAST_SPIDER
    cache_key = f"{site_id}::{api}"
    site_key = str(site_id or "").strip() or os.path.basename(str(api or ""))
    with _SPIDER_LOCK:
        if cache_key in _SPIDER_CACHE:
            inst = _SPIDER_CACHE[cache_key]
            _LAST_SPIDER = inst
            if site_key:
                _SPIDER_BY_SITE_KEY[site_key] = inst
            return inst
    
        file_path = _resolve_spider_path(api)
        script_dir = os.path.dirname(os.path.abspath(file_path))
        if script_dir and script_dir not in sys.path:
            sys.path.insert(0, script_dir)
        mod_name = "spider_" + hashlib.sha256(cache_key.encode("utf-8")).hexdigest()[:16]
        spec = importlib.util.spec_from_file_location(mod_name, file_path)
        if spec is None or spec.loader is None:
            raise RuntimeError(f"Failed to load spider spec from {file_path}")
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
    
        spider_cls = None
        for _, obj in inspect.getmembers(mod, inspect.isclass):
            if issubclass(obj, BaseSpider) and obj is not BaseSpider:
                spider_cls = obj
                break
        if spider_cls is None:
            raise RuntimeError(f"No Spider subclass found in {api}")
    
        inst = spider_cls()
        inst._solis_site_key = site_key
        inst.init(ext or "")
        _SPIDER_CACHE[cache_key] = inst
        if site_key:
            _SPIDER_BY_SITE_KEY[site_key] = inst
        _LAST_SPIDER = inst
        return inst


def _normalize_result(res):
    if res is None:
        return {}
    if isinstance(res, dict):
        return res
    if isinstance(res, str):
        text = res.strip()
        if not text:
            return {}
        return json.loads(text)
    return {"data": res}


def _prewarm_local_stream(url):
    """Pre-warm local 127.0.0.1 decrypted stream URLs (e.g. Hongguo CENC MP4 proxy)
    so mpv gets instant 206 bytes on first open instead of hitting lazy-download 404/timeout."""
    if not isinstance(url, str):
        return True
    low = url.strip().lower()
    if not (low.startswith("http://127.0.0.1:") or low.startswith("http://localhost:")):
        return True
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    req = urllib.request.Request(url.strip(), headers={"Range": "bytes=0-0"})
    try:
        with opener.open(req, timeout=25) as resp:
            status = getattr(resp, "status", 200)
            resp.read(1)
            return 200 <= int(status) < 400
    except Exception:
        return False


def _invoke_spider(payload):
    action = payload.get("action", "")
    site_id = str(payload.get("site_id", ""))
    api = str(payload.get("api", ""))
    ext = payload.get("ext", "")
    params = payload.get("params") or {}

    if not api:
        raise ValueError("Missing 'api' field")

    inst = _load_spider_instance(site_id, api, ext)

    if action in ("home", "homeContent"):
        res = _normalize_result(inst.homeContent(True))
        if not res.get("list"):
            if hasattr(inst, "homeVideoContent") and callable(getattr(inst, "homeVideoContent")):
                hv = _normalize_result(inst.homeVideoContent())
                if isinstance(hv, dict) and hv.get("list"):
                    res["list"] = hv["list"]
            if not res.get("list") and isinstance(res.get("class"), list) and res["class"]:
                first_tid = res["class"][0].get("type_id") if isinstance(res["class"][0], dict) else None
                if first_tid:
                    cat = _normalize_result(inst.categoryContent(str(first_tid), "1", False, {}))
                    if isinstance(cat, dict) and cat.get("list"):
                        res["list"] = cat["list"]
        return res
    elif action in ("category", "categoryContent"):
        tid = str(params.get("tid") or params.get("t") or "")
        pg = str(params.get("pg") or "1")
        flt = bool(params.get("filter", True))
        extend = params.get("extend", {})
        res = inst.categoryContent(tid, pg, flt, extend)
    elif action in ("detail", "detailContent"):
        ids = params.get("ids") or params.get("vod_id") or params.get("id") or ""
        id_list = [str(x) for x in ids] if isinstance(ids, list) else [str(ids)]
        res = inst.detailContent(id_list)
    elif action in ("search", "searchContent"):
        wd = str(params.get("wd") or params.get("keyword") or params.get("key") or "")
        quick = bool(params.get("quick", False))
        res = inst.searchContent(wd, quick)
    elif action in ("play", "player", "playerContent"):
        flag = str(params.get("flag") or params.get("route_name") or "")
        vid = str(params.get("id") or params.get("url") or "")
        vip_flags = params.get("vipFlags") or []
        norm = {}
        for _attempt in range(3):
            res = inst.playerContent(flag, vid, vip_flags)
            norm = _normalize_result(res)
            play_url = str(norm.get("url") or "").strip() if isinstance(norm, dict) else ""
            if play_url and _prewarm_local_stream(play_url):
                return norm
        return norm
    else:
        raise ValueError(f"Unsupported action: {action}")

    return _normalize_result(res)


class BridgeHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format, *args):
        return
        
    def _send_json(self, status_code, data):
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _handle_local_proxy(self, parsed):
        qs = urllib.parse.parse_qs(parsed.query, keep_blank_values=True)
        params = {k: (v[0] if isinstance(v, list) and v else "") for k, v in qs.items()}
        site_key = (params.get("siteKey") or params.get("site_key") or "").strip()
        with _SPIDER_LOCK:
            inst = _SPIDER_BY_SITE_KEY.get(site_key) if site_key else None
            if inst is None:
                inst = _LAST_SPIDER
        if inst is None:
            self._send_json(404, {"error": "No active Python spider for localProxy"})
            return
        try:
            res = inst.localProxy(params)
        except Exception as e:
            self._send_json(500, {"error": f"localProxy failed: {type(e).__name__}: {e}"})
            return

        status = 200
        ctype = "application/octet-stream"
        data = b""
        extra_headers = {}
        if isinstance(res, (list, tuple)) and len(res) >= 3:
            try:
                status = int(res[0])
            except Exception:
                status = 200
            if res[1]:
                ctype = str(res[1])
            raw_data = res[2]
            if isinstance(raw_data, (bytes, bytearray)):
                data = bytes(raw_data)
            elif raw_data is not None:
                data = str(raw_data).encode("utf-8")
            if len(res) >= 4 and isinstance(res[3], dict):
                extra_headers = res[3]
        elif isinstance(res, (bytes, bytearray)):
            data = bytes(res)
        elif isinstance(res, str):
            ctype = "text/plain; charset=utf-8"
            data = res.encode("utf-8")

        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Access-Control-Allow-Origin", "*")
        if ctype.lower().startswith("image/"):
            self.send_header("Cache-Control", "public, max-age=3600")
        for hk, hv in extra_headers.items():
            lk = str(hk).lower()
            if lk in ("content-length", "transfer-encoding", "connection", "content-type"):
                continue
            self.send_header(str(hk), str(hv))
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        if data:
            self.wfile.write(data)

    def do_GET(self):
        parsed = urllib.parse.urlsplit(self.path)
        if parsed.path == "/health":
            self._send_json(
                200,
                {
                    "ok": True,
                    "kind": "python",
                    "version": sys.version.split()[0],
                },
            )
        elif parsed.path == "/proxy":
            self._handle_local_proxy(parsed)
        else:
            self._send_json(404, {"error": "Not found"})

    def do_POST(self):
        if self.path != "/spider/invoke":
            self._send_json(404, {"error": "Not found"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            payload = json.loads(raw.decode("utf-8"))
            result = _invoke_spider(payload)
            self._send_json(200, result)
        except Exception as e:
            self._send_json(500, {"error": f"{type(e).__name__}: {e}"})


def main():
    global _BRIDGE_PORT
    parser = argparse.ArgumentParser(description="Python TVBox Spider Bridge")
    parser.add_argument("--port", type=int, default=19803, help="Listen port")
    args = parser.parse_args()
    _BRIDGE_PORT = args.port
    server = ThreadingHTTPServer(("127.0.0.1", args.port), BridgeHandler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
