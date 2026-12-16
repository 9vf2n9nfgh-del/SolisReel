package com.solisreel.bridge;

import android.app.Application;
import android.content.Context;
import com.github.catvod.crawler.Spider;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class BridgeServer {
    private static final int DEFAULT_PORT = 19801;
    private static final int TVBOX_PROXY_PORT = 9978;
    private static volatile int bridgeListenPort = DEFAULT_PORT;
    private static final Map<String, String> BAIDU_M3U8_CACHE = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, String>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 32;
                }
            }
    );
    private static final Map<String, List<String>> BAIDU_SEG_URLS = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, List<String>>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
                    return size() > 32;
                }
            }
    );
    private static final Map<String, java.util.concurrent.CompletableFuture<byte[]>> BAIDU_SEG_DATA = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, java.util.concurrent.CompletableFuture<byte[]>>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, java.util.concurrent.CompletableFuture<byte[]>> eldest) {
                    return size() > 24;
                }
            }
    );
    private static final Map<String, String> BAIDU_CONCAT_CACHE = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, String>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 32;
                }
            }
    );
    private static final Map<String, Integer> BAIDU_LATEST_DEMAND_IDX = new ConcurrentHashMap<>();
    private static volatile String activeBaiduTokId = "";
    private static final java.util.Set<String> BAIDU_DEMAND_INFLIGHT = ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.atomic.AtomicInteger BAIDU_ACTIVE_DEMANDS = new java.util.concurrent.atomic.AtomicInteger(0);
    private static final java.util.concurrent.ExecutorService BAIDU_PREFETCH_POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "baidu-prefetch");
        t.setDaemon(true);
        return t;
    });
    private static final java.util.concurrent.ExecutorService BAIDU_RANGE_POOL = Executors.newFixedThreadPool(32, r -> {
        Thread t = new Thread(r, "baidu-range");
        t.setDaemon(true);
        return t;
    });
    private static final int RANGE_BLOCK_SIZE = 65536;  // 64 KB per Range block (~1.0s latency on UC non-VIP)
    private static final int RANGE_WINDOW = 64;         // 64 concurrent Range requests (~2500-3500 KB/s on UC non-VIP)
    private static final java.util.concurrent.ExecutorService RANGE_PROXY_POOL = Executors.newFixedThreadPool(96, r -> {
        Thread t = new Thread(r, "range-proxy");
        t.setDaemon(true);
        return t;
    });
    private static final class RangeProxySession {
        final String url;
        final String cookie;
        final String referer;
        final String userAgent;
        final long totalSize;
        final String contentType;
        final Map<Long, java.util.concurrent.CompletableFuture<byte[]>> blockCache = java.util.Collections.synchronizedMap(
                new LinkedHashMap<Long, java.util.concurrent.CompletableFuture<byte[]>>(384, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<Long, java.util.concurrent.CompletableFuture<byte[]>> eldest) {
                        return size() > 320; // ~20 MB max per session (320 * 64 KB)
                    }
                }
        );

        RangeProxySession(String url, String cookie, String referer, String userAgent, long totalSize, String contentType) {
            this.url = url;
            this.cookie = cookie;
            this.referer = referer;
            this.userAgent = userAgent;
            this.totalSize = totalSize;
            this.contentType = contentType;
        }
    }
    private static final Map<String, RangeProxySession> RANGE_PROXY_SESSIONS = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, RangeProxySession>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, RangeProxySession> eldest) {
                    return size() > 6;
                }
            }
    );
    private static volatile String lastUcTvRaw = "";
    private static volatile String lastUcTvDeviceId = "";
    private static final Map<String, Spider> SPIDER_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, URLClassLoader> LOADER_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, File> JAR_ASSETS_DIR_MAP = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> LOADER_LOCKS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> SPIDER_LOCKS = new ConcurrentHashMap<>(); 
    private static final Map<String, String> CLASS_INIT_ERRORS = new ConcurrentHashMap<>();
    private static volatile URLClassLoader lastActiveLoader = null;
    private static long lastBiliCategoryAtMs = 0L;
    private static volatile String cachedBiliGuestCookie = "";
    private static volatile long cachedBiliGuestCookieAtMs = 0L;
    private static File cacheDir = new File(System.getProperty("java.io.tmpdir"), "solisreel-jvm-cache");

    private static void registerBouncyCastleProvider() {
        try {
            if (java.security.Security.getProvider("BC") != null) {
                return;
            }
            Class<?> cls = Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider", true, BridgeServer.class.getClassLoader());
            Object provider = cls.getDeclaredConstructor().newInstance();
            if (provider instanceof java.security.Provider) {
                java.security.Security.addProvider((java.security.Provider) provider);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("http.keepAlive", "true");
        System.setProperty("http.maxConnections", "128");
        registerBouncyCastleProvider();
        int port = DEFAULT_PORT;
        for (int i = 0; i < args.length; i++) {
            if ("--port".equals(args[i]) && i + 1 < args.length) {
                port = Integer.parseInt(args[++i]);
            } else if ("--cache".equals(args[i]) && i + 1 < args.length) {
                cacheDir = new File(args[++i]);
            }
        }
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            throw new IOException("Failed to create cache directory: " + cacheDir.getAbsolutePath());
        }

        bridgeListenPort = port;
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/health", BridgeServer::handleHealth);
        server.createContext("/spider/invoke", BridgeServer::handleInvoke);
        server.createContext("/proxy", BridgeServer::handleTvBoxProxy);
        server.createContext("/baidu_m3u8", BridgeServer::handleBaiduM3u8);
        server.createContext("/baidu_seg", BridgeServer::handleBaiduSeg);
        server.createContext("/baidu_concat/", BridgeServer::handleBaiduConcat);
        server.createContext("/range_proxy", BridgeServer::handleRangeProxy);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        startTvBoxProxyListener();
        System.out.println("SolisReel JVM BridgeServer listening on 127.0.0.1:" + port);
    }

    private static void startTvBoxProxyListener() {
        try {
            HttpServer proxyServer = HttpServer.create(new InetSocketAddress("127.0.0.1", TVBOX_PROXY_PORT), 0);
            proxyServer.createContext("/proxy", BridgeServer::handleTvBoxProxy);
            proxyServer.createContext("/file/", BridgeServer::handleTvBoxFile);
            proxyServer.setExecutor(Executors.newCachedThreadPool());
            proxyServer.start();
            System.err.println("[BridgeServer] TVBox local /proxy & /file listening on 127.0.0.1:" + TVBOX_PROXY_PORT);
        } catch (Throwable t) {
            System.err.println("[BridgeServer] TVBox /proxy port " + TVBOX_PROXY_PORT + " busy or unavailable: " + t.getMessage());
        }
    }

    private static byte[] downloadBaiduSegRangeChunk(String segUrl, long start, long end) {
        int expected = (int) (end - start + 1);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(segUrl).openConnection();
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "netdisk;13.35.7;");
                conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                int code = conn.getResponseCode();
                if (code == 206 || code == 200) {
                    try (InputStream is = conn.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream(expected)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            bos.write(buf, 0, n);
                        }
                        byte[] out = bos.toByteArray();
                        if (out.length == expected) {
                            return out;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static byte[] downloadBaiduSegBytes(String segUrl) {
        return downloadBaiduSegBytes(segUrl, 8);
    }

    private static byte[] downloadBaiduSegBytes(String segUrl, int rangeThreads) {
        // Baidu DLNA segments support HTTP 206 Range: 12-thread Range accelerates a 4 MB 4K segment
        // from ~12.3s (315 KB/s) down to ~0.8-1.2s (3,300-4,900 KB/s)!
        if (rangeThreads > 1) {
            try {
                java.net.HttpURLConnection probe = (java.net.HttpURLConnection) new URL(segUrl).openConnection();
                probe.setRequestMethod("GET");
                probe.setInstanceFollowRedirects(true);
                probe.setConnectTimeout(6000);
                probe.setReadTimeout(8000);
                probe.setRequestProperty("User-Agent", "netdisk;13.35.7;");
                // Baidu ignores bytes=0-0 (returns full 200!), but honors bytes=0-1023 with HTTP 206!
                probe.setRequestProperty("Range", "bytes=0-1023");
                int pcode = probe.getResponseCode();
                String cr = probe.getHeaderField("Content-Range");
                long total = -1L;
                if (cr != null) {
                    int slash = cr.lastIndexOf('/');
                    if (slash >= 0 && slash + 1 < cr.length()) {
                        try { total = Long.parseLong(cr.substring(slash + 1).trim()); } catch (NumberFormatException ignored) {}
                    }
                }
                if (total <= 0 && pcode == 200) {
                    total = probe.getContentLengthLong();
                }
                if (pcode == 206) {
                    try (InputStream pis = probe.getInputStream()) {
                        byte[] tmp = new byte[1024];
                        while (pis.read(tmp) != -1) {}
                    } catch (Throwable ignored) {}
                } else {
                    try { probe.disconnect(); } catch (Throwable ignored) {}
                }
                if (pcode == 206 && total > 262144L && total < 64_000_000L) {
                    int nt = Math.min(rangeThreads, (int) Math.max(2L, (total + 262143L) / 262144L));
                    long chunk = (total + nt - 1L) / nt;
                    List<java.util.concurrent.CompletableFuture<byte[]>> futs = new ArrayList<>(nt);
                    for (int i = 0; i < nt; i++) {
                        final long s = i * chunk;
                        final long e = Math.min(total - 1L, s + chunk - 1L);
                        if (s > e) break;
                        futs.add(java.util.concurrent.CompletableFuture.supplyAsync(
                                () -> downloadBaiduSegRangeChunk(segUrl, s, e),
                                BAIDU_RANGE_POOL
                        ));
                    }
                    ByteArrayOutputStream merged = new ByteArrayOutputStream((int) total);
                    boolean allOk = true;
                    for (java.util.concurrent.CompletableFuture<byte[]> f : futs) {
                        byte[] part = f.get(25, java.util.concurrent.TimeUnit.SECONDS);
                        if (part == null) {
                            allOk = false;
                            break;
                        }
                        merged.write(part);
                    }
                    if (allOk && merged.size() == total) {
                        return merged.toByteArray();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(segUrl).openConnection();
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(25000);
                conn.setRequestProperty("User-Agent", "netdisk;13.35.7;");
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    try (InputStream is = conn.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            bos.write(buf, 0, n);
                        }
                        byte[] out = bos.toByteArray();
                        if (out.length > 0) {
                            return out;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static java.util.concurrent.CompletableFuture<byte[]> getOrFetchBaiduSeg(String tokId, int idx, boolean highPriority) {
        List<String> urls = BAIDU_SEG_URLS.get(tokId);
        if (urls == null || idx < 0 || idx >= urls.size()) {
            return null;
        }
        final String key = tokId + ":" + idx;
        final String segUrl = urls.get(idx);
        synchronized (BAIDU_SEG_DATA) {
            java.util.concurrent.CompletableFuture<byte[]> existing = BAIDU_SEG_DATA.get(key);
            if (existing != null && !existing.isCompletedExceptionally()) {
                if (existing.isDone()) {
                    if (existing.getNow(null) != null) {
                        return existing;
                    }
                } else if (!highPriority || BAIDU_DEMAND_INFLIGHT.contains(key)) {
                    // For highPriority demand requests, NEVER wait behind a queued background prefetch!
                    return existing;
                }
            }
            java.util.concurrent.CompletableFuture<byte[]> fut;
            if (highPriority) {
                fut = new java.util.concurrent.CompletableFuture<>();
                BAIDU_SEG_DATA.put(key, fut);
                BAIDU_DEMAND_INFLIGHT.add(key);
                new Thread(() -> {
                    BAIDU_ACTIVE_DEMANDS.incrementAndGet();
                    try {
                        byte[] res = downloadBaiduSegBytes(segUrl, 8);
                        if (res == null) BAIDU_SEG_DATA.remove(key);
                        fut.complete(res);
                    } catch (Throwable t) {
                        BAIDU_SEG_DATA.remove(key);
                        fut.complete(null);
                    } finally {
                        BAIDU_DEMAND_INFLIGHT.remove(key);
                        BAIDU_ACTIVE_DEMANDS.decrementAndGet();
                    }
                }, "baidu-seg-demand-" + idx).start();
            } else {
                fut = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    // Abort immediately if user switched to another video!
                    if (!tokId.equals(activeBaiduTokId)) {
                        BAIDU_SEG_DATA.remove(key);
                        return null;
                    }
                    // Yield briefly to active demand play/seek so Baidu connection quota is never contended
                    for (int w = 0; w < 60 && BAIDU_ACTIVE_DEMANDS.get() > 0; w++) {
                        if (!tokId.equals(activeBaiduTokId)) {
                            BAIDU_SEG_DATA.remove(key);
                            return null;
                        }
                        try { Thread.sleep(50); } catch (InterruptedException ignored) { break; }
                    }
                    if (!tokId.equals(activeBaiduTokId)) {
                        BAIDU_SEG_DATA.remove(key);
                        return null;
                    }
                    Integer latest = BAIDU_LATEST_DEMAND_IDX.get(tokId);
                    if (latest != null && (idx < latest || idx > latest + 6)) {
                        BAIDU_SEG_DATA.remove(key);
                        return null;
                    }
                    // If a demand thread already took over this key while we were queued, skip!
                    if (BAIDU_DEMAND_INFLIGHT.contains(key)) {
                        return null;
                    }
                    byte[] res = downloadBaiduSegBytes(segUrl, 6);
                    if (res == null) {
                        BAIDU_SEG_DATA.remove(key);
                    }
                    return res;
                }, BAIDU_PREFETCH_POOL);
                BAIDU_SEG_DATA.put(key, fut);
            }
            return fut;
        }
    }

    private static void handleBaiduSeg(HttpExchange exchange) throws IOException {
        try {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String id = "";
            int idx = -1;
            if (rawQuery != null) {
                for (String pair : rawQuery.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) continue;
                    String k = pair.substring(0, eq);
                    String v = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    if ("id".equals(k)) id = v;
                    else if ("i".equals(k)) {
                        try { idx = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
                    }
                }
            }
            List<String> urls = BAIDU_SEG_URLS.get(id);
            if (urls == null || idx < 0 || idx >= urls.size()) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            BAIDU_LATEST_DEMAND_IDX.put(id, idx);
            // Prefetch next 8 segments in parallel in background pool
            for (int ahead = 1; ahead <= 8; ahead++) {
                getOrFetchBaiduSeg(id, idx + ahead, false);
            }
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Content-Type", "video/mp2t");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            final String key = id + ":" + idx;
            java.util.concurrent.CompletableFuture<byte[]> existing = BAIDU_SEG_DATA.get(key);
            byte[] cached = null;
            if (existing != null && !existing.isCompletedExceptionally()) {
                try {
                    // If already cached or nearly finished in background (<1.5s), serve from RAM immediately
                    cached = existing.isDone()
                            ? existing.getNow(null)
                            : existing.get(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (Throwable ignored) {
                }
            }
            if (cached != null && cached.length > 0) {
                exchange.getResponseHeaders().set("Content-Type", "video/mp2t");
                exchange.sendResponseHeaders(200, cached.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(cached);
                }
                return;
            }
            // Progressive streaming for cold/seek segments: send HTTP 200 & first bytes in ~0.2s
            // so mpv NEVER hits network-timeout or stalls on 4-5 MB 4K segments!
            String segUrl = urls.get(idx);
            java.net.HttpURLConnection conn = null;
            int code = -1;
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    conn = (java.net.HttpURLConnection) new URL(segUrl).openConnection();
                    conn.setRequestMethod("GET");
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(25000);
                    conn.setRequestProperty("User-Agent", "netdisk;13.35.7;");
                    code = conn.getResponseCode();
                    if (code >= 200 && code < 300) {
                        break;
                    }
                    conn.disconnect();
                    conn = null;
                } catch (Throwable ignored) {
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Throwable ignore2) {}
                        conn = null;
                    }
                }
            }
            if (conn == null) {
                exchange.sendResponseHeaders(502, -1);
                exchange.close();
                return;
            }
            long cl = conn.getContentLengthLong();
            exchange.getResponseHeaders().set("Content-Type", "video/mp2t");
            exchange.sendResponseHeaders(200, cl > 0 ? cl : 0L);
            ByteArrayOutputStream cacheBuf = new ByteArrayOutputStream(cl > 0 && cl < 16_000_000 ? (int) cl : 65536);
            boolean completed = false;
            try (InputStream is = conn.getInputStream(); OutputStream os = exchange.getResponseBody()) {
                byte[] buf = new byte[16384];
                int n;
                int chunks = 0;
                while ((n = is.read(buf)) != -1) {
                    os.write(buf, 0, n);
                    if (chunks < 4) {
                        os.flush();
                    }
                    chunks++;
                    if (cacheBuf.size() < 16_000_000) {
                        cacheBuf.write(buf, 0, n);
                    }
                }
                os.flush();
                completed = true;
            } catch (IOException clientClosed) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            } finally {
                if (completed && cacheBuf.size() > 0 && (cl <= 0 || cacheBuf.size() == cl)) {
                    BAIDU_SEG_DATA.put(key, java.util.concurrent.CompletableFuture.completedFuture(cacheBuf.toByteArray()));
                }
            }
        } catch (Throwable t) {
            try {
                exchange.sendResponseHeaders(502, -1);
                exchange.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String buildBaiduFfconcat(String tokId, String rawM3u8) {
        List<String> segUrls = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        sb.append("ffconcat version 1.0\n");
        String curDur = "10";
        for (String line : rawM3u8.split("\r?\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#EXTINF:")) {
                String rest = trimmed.substring(8);
                int comma = rest.indexOf(',');
                String durPart = (comma >= 0 ? rest.substring(0, comma) : rest).trim();
                if (!durPart.isEmpty()) {
                    curDur = durPart;
                }
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                int segIdx = segUrls.size();
                segUrls.add(trimmed);
                sb.append("file seg_").append(segIdx).append(".mp4\n");
                sb.append("duration ").append(curDur).append('\n');
                curDur = "10";
            }
        }
        BAIDU_SEG_URLS.put(tokId, segUrls);
        activeBaiduTokId = tokId;
        BAIDU_LATEST_DEMAND_IDX.put(tokId, 0);
        // Pre-warm seg_0 on a dedicated demand thread so startup never queues behind old videos!
        if (!segUrls.isEmpty()) {
            getOrFetchBaiduSeg(tokId, 0, true);
        }
        return sb.toString();
    }

    private static void handleBaiduConcat(HttpExchange exchange) throws IOException {
        try {
            // Path format: /baidu_concat/<tokId>/index.ffconcat OR /baidu_concat/<tokId>/seg_<idx>.mp4
            String rawPath = exchange.getRequestURI().getPath();
            if (rawPath == null || !rawPath.startsWith("/baidu_concat/")) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            String rel = rawPath.substring("/baidu_concat/".length());
            int slash = rel.indexOf('/');
            if (slash <= 0 || slash + 1 >= rel.length()) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            String tokId = rel.substring(0, slash);
            String file = rel.substring(slash + 1);
            if ("index.ffconcat".equals(file)) {
                String body = BAIDU_CONCAT_CACHE.get(tokId);
                if (body == null) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                    exchange.getResponseHeaders().set("Content-Length", String.valueOf(data.length));
                    exchange.sendResponseHeaders(200, -1);
                    exchange.close();
                    return;
                }
                exchange.sendResponseHeaders(200, data.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(data);
                }
                return;
            }
            if (file.startsWith("seg_") && file.endsWith(".mp4")) {
                int idx = -1;
                try {
                    idx = Integer.parseInt(file.substring(4, file.length() - 4));
                } catch (NumberFormatException ignored) {}
                List<String> urls = BAIDU_SEG_URLS.get(tokId);
                if (urls == null || idx < 0 || idx >= urls.size()) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                activeBaiduTokId = tokId;
                BAIDU_LATEST_DEMAND_IDX.put(tokId, idx);
                // Fetch demanded segment with 8-thread parallel Range (~0.8-1.2s for 4 MB 4K segment!)
                java.util.concurrent.CompletableFuture<byte[]> curFut = getOrFetchBaiduSeg(tokId, idx, true);
                // Prefetch next 4 segments in background
                for (int ahead = 1; ahead <= 4; ahead++) {
                    getOrFetchBaiduSeg(tokId, idx + ahead, false);
                }
                byte[] data = curFut != null ? curFut.get(30, java.util.concurrent.TimeUnit.SECONDS) : null;
                if (data == null || data.length == 0) {
                    BAIDU_SEG_DATA.remove(tokId + ":" + idx);
                    exchange.sendResponseHeaders(502, -1);
                    exchange.close();
                    return;
                }
                int total = data.length;
                int start = 0;
                int end = total - 1;
                boolean hasRange = false;
                String rangeHdr = exchange.getRequestHeaders().getFirst("Range");
                if (rangeHdr != null && rangeHdr.toLowerCase(java.util.Locale.ROOT).startsWith("bytes=")) {
                    hasRange = true;
                    String spec = rangeHdr.substring(6).trim();
                    int comma = spec.indexOf(',');
                    if (comma > 0) spec = spec.substring(0, comma).trim();
                    int dash = spec.indexOf('-');
                    if (dash >= 0) {
                        String sPart = spec.substring(0, dash).trim();
                        String ePart = spec.substring(dash + 1).trim();
                        if (!sPart.isEmpty()) {
                            start = Integer.parseInt(sPart);
                            if (!ePart.isEmpty()) {
                                end = Math.min(total - 1, Integer.parseInt(ePart));
                            }
                        } else if (!ePart.isEmpty()) {
                            int suffix = Integer.parseInt(ePart);
                            start = Math.max(0, total - suffix);
                        }
                    }
                }
                if (start < 0 || start >= total || end < start) {
                    exchange.getResponseHeaders().set("Content-Range", "bytes */" + total);
                    exchange.sendResponseHeaders(416, -1);
                    exchange.close();
                    return;
                }
                int len = end - start + 1;
                exchange.getResponseHeaders().set("Content-Type", "video/mp4");
                exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
                if (hasRange) {
                    exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + end + "/" + total);
                }
                if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                    exchange.getResponseHeaders().set("Content-Length", String.valueOf(len));
                    exchange.sendResponseHeaders(hasRange ? 206 : 200, -1);
                    exchange.close();
                    return;
                }
                exchange.sendResponseHeaders(hasRange ? 206 : 200, len);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(data, start, len);
                }
                return;
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        } catch (Throwable t) {
            try {
                exchange.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String rewriteBaiduM3u8ForPrefetch(String tokId, String rawM3u8) {
        List<String> segUrls = new ArrayList<>();
        StringBuilder sb = new StringBuilder(rawM3u8.length());
        for (String line : rawM3u8.split("\r?\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                int segIdx = segUrls.size();
                segUrls.add(trimmed);
                sb.append("http://127.0.0.1:").append(bridgeListenPort)
                        .append("/baidu_seg?id=").append(tokId)
                        .append("&i=").append(segIdx).append('\n');
            } else {
                sb.append(line).append('\n');
            }
        }
        BAIDU_SEG_URLS.put(tokId, segUrls);
        // Lightly warm only first 2 segments so skip-intro seeks never compete with stale prefetches
        for (int i = 0; i < Math.min(2, segUrls.size()); i++) {
            getOrFetchBaiduSeg(tokId, i, false);
        }
        return sb.toString();
    }

    private static String registerRangeProxySession(String url, String cookie, String referer, String userAgent) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("Range", "bytes=0-0");
            if (userAgent != null && !userAgent.isEmpty()) conn.setRequestProperty("User-Agent", userAgent);
            if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
            if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
            int code = conn.getResponseCode();
            long totalSize = -1L;
            String cr = conn.getHeaderField("Content-Range");
            if (cr != null) {
                int slash = cr.lastIndexOf('/');
                if (slash >= 0 && slash + 1 < cr.length()) {
                    String tot = cr.substring(slash + 1).trim();
                    if (!"*".equals(tot)) {
                        try { totalSize = Long.parseLong(tot); } catch (NumberFormatException ignored) {}
                    }
                }
            }
            if (totalSize <= 0 && code == 200) {
                totalSize = conn.getContentLengthLong();
            }
            String ct = conn.getContentType();
            if (ct == null || ct.isEmpty()) ct = "application/octet-stream";
            try (InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream()) {
                if (is != null) {
                    byte[] tmp = new byte[256];
                    while (is.read(tmp) != -1) {}
                }
            } catch (Throwable ignored) {}
            if (code != 206 || totalSize <= 0) {
                return null;
            }
            String tokId = sha256Hex(url + "|" + System.nanoTime()).substring(0, 16);
            RANGE_PROXY_SESSIONS.put(tokId, new RangeProxySession(url, cookie, referer, userAgent, totalSize, ct));
            System.err.println("[RangeProxy] Registered session " + tokId + " totalSize=" + totalSize + " ct=" + ct);
            return "http://127.0.0.1:" + bridgeListenPort + "/range_proxy?id=" + tokId;
        } catch (Throwable t) {
            System.err.println("[RangeProxy] Probe failed: " + t.getMessage());
            return null;
        }
    }

    private static byte[] downloadRangeBlock(
            RangeProxySession sess,
            long startByte,
            long endByte,
            java.util.concurrent.atomic.AtomicBoolean cancelled,
            java.util.Set<java.net.HttpURLConnection> activeConns) {
        int expectedLen = (int) (endByte - startByte + 1);
        for (int attempt = 0; attempt < 3; attempt++) {
            if (cancelled != null && cancelled.get()) {
                return null;
            }
            java.net.HttpURLConnection conn = null;
            try {
                conn = (java.net.HttpURLConnection) new URL(sess.url).openConnection();
                if (activeConns != null) activeConns.add(conn);
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("Range", "bytes=" + startByte + "-" + endByte);
                if (sess.userAgent != null && !sess.userAgent.isEmpty()) conn.setRequestProperty("User-Agent", sess.userAgent);
                if (sess.referer != null && !sess.referer.isEmpty()) conn.setRequestProperty("Referer", sess.referer);
                if (sess.cookie != null && !sess.cookie.isEmpty()) conn.setRequestProperty("Cookie", sess.cookie);
                int code = conn.getResponseCode();
                if (code == 206 || code == 200) {
                    try (InputStream is = conn.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream(expectedLen)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            if (cancelled != null && cancelled.get()) {
                                return null;
                            }
                            bos.write(buf, 0, n);
                        }
                        byte[] out = bos.toByteArray();
                        if (out.length == expectedLen) {
                            return out;
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null && activeConns != null) {
                    activeConns.remove(conn);
                }
            }
        }
        return null;
    }

    private static java.util.concurrent.CompletableFuture<byte[]> getOrFetchRangeBlock(
            RangeProxySession sess,
            long blockIdx,
            java.util.concurrent.atomic.AtomicBoolean cancelled,
            java.util.Set<java.net.HttpURLConnection> activeConns) {
        long startByte = blockIdx * (long) RANGE_BLOCK_SIZE;
        if (startByte >= sess.totalSize) {
            return null;
        }
        long endByte = Math.min(sess.totalSize - 1, startByte + RANGE_BLOCK_SIZE - 1);
        synchronized (sess.blockCache) {
            java.util.concurrent.CompletableFuture<byte[]> existing = sess.blockCache.get(blockIdx);
            if (existing != null && !existing.isCompletedExceptionally()) {
                if (!existing.isDone() || existing.getNow(null) != null) {
                    return existing;
                }
            }
            java.util.concurrent.CompletableFuture<byte[]> fut = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                byte[] data = downloadRangeBlock(sess, startByte, endByte, cancelled, activeConns);
                if (data == null) {
                    sess.blockCache.remove(blockIdx);
                }
                return data;
            }, RANGE_PROXY_POOL);
            sess.blockCache.put(blockIdx, fut);
            return fut;
        }
    }

    private static void abortActiveConns(java.util.Set<java.net.HttpURLConnection> activeConns) {
        for (java.net.HttpURLConnection c : activeConns) {
            try { c.disconnect(); } catch (Throwable ignored) {}
        }
        activeConns.clear();
    }

    private static void handleRangeProxy(HttpExchange exchange) throws IOException {
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.Set<java.net.HttpURLConnection> activeConns = ConcurrentHashMap.newKeySet();
        try {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String id = "";
            if (rawQuery != null) {
                for (String pair : rawQuery.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0 && "id".equals(pair.substring(0, eq))) {
                        id = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                        break;
                    }
                }
            }
            RangeProxySession sess = id.isEmpty() ? null : RANGE_PROXY_SESSIONS.get(id);
            if (sess == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            long total = sess.totalSize;
            long reqStart = 0L;
            long reqEnd = total - 1L;
            boolean hasRange = false;
            String rangeHdr = exchange.getRequestHeaders().getFirst("Range");
            if (rangeHdr != null && rangeHdr.toLowerCase(java.util.Locale.ROOT).startsWith("bytes=")) {
                hasRange = true;
                String spec = rangeHdr.substring(6).trim();
                int comma = spec.indexOf(',');
                if (comma > 0) spec = spec.substring(0, comma).trim();
                int dash = spec.indexOf('-');
                if (dash >= 0) {
                    String sPart = spec.substring(0, dash).trim();
                    String ePart = spec.substring(dash + 1).trim();
                    if (!sPart.isEmpty()) {
                        reqStart = Long.parseLong(sPart);
                        if (!ePart.isEmpty()) {
                            reqEnd = Math.min(total - 1L, Long.parseLong(ePart));
                        }
                    } else if (!ePart.isEmpty()) {
                        long suffix = Long.parseLong(ePart);
                        reqStart = Math.max(0L, total - suffix);
                    }
                }
            }
            if (reqStart < 0 || reqStart >= total || reqEnd < reqStart) {
                exchange.getResponseHeaders().set("Content-Range", "bytes */" + total);
                exchange.sendResponseHeaders(416, -1);
                exchange.close();
                return;
            }
            long contentLen = reqEnd - reqStart + 1L;
            exchange.getResponseHeaders().set("Content-Type", sess.contentType);
            exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
            if (hasRange) {
                exchange.getResponseHeaders().set("Content-Range", "bytes " + reqStart + "-" + reqEnd + "/" + total);
            }
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(contentLen));
                exchange.sendResponseHeaders(hasRange ? 206 : 200, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(hasRange ? 206 : 200, contentLen);
            long startBlock = reqStart / RANGE_BLOCK_SIZE;
            long endBlock = reqEnd / RANGE_BLOCK_SIZE;
            try (OutputStream os = exchange.getResponseBody()) {
                long nextToSchedule = startBlock;
                // Ramp up window: 4 blocks for block 0 (avoids wasting 64 threads on mpv 64KB header probes!),
                // then 16 -> 32 -> 64 concurrent blocks once client proves it is streaming.
                long initialLimit = Math.min(endBlock, startBlock + 3L);
                while (nextToSchedule <= initialLimit) {
                    getOrFetchRangeBlock(sess, nextToSchedule, cancelled, activeConns);
                    nextToSchedule++;
                }
                for (long b = startBlock; b <= endBlock; b++) {
                    long blocksDelivered = b - startBlock;
                    int curWin = blocksDelivered == 0 ? 4
                            : (blocksDelivered == 1 ? 16
                            : (blocksDelivered < 4 ? 32 : RANGE_WINDOW));
                    while (nextToSchedule <= endBlock && nextToSchedule <= b + curWin - 1L) {
                        getOrFetchRangeBlock(sess, nextToSchedule, cancelled, activeConns);
                        nextToSchedule++;
                    }
                    java.util.concurrent.CompletableFuture<byte[]> fut = getOrFetchRangeBlock(sess, b, cancelled, activeConns);
                    byte[] block = null;
                    if (fut != null) {
                        try {
                            block = fut.get(2500, java.util.concurrent.TimeUnit.MILLISECONDS);
                        } catch (java.util.concurrent.TimeoutException te) {
                            // Hedged retry: if one UC TCP connection stalls >2.5s, race a second connection!
                            final long bStartH = b * (long) RANGE_BLOCK_SIZE;
                            final long bEndH = Math.min(total - 1L, bStartH + RANGE_BLOCK_SIZE - 1L);
                            java.util.concurrent.CompletableFuture<byte[]> hedge = java.util.concurrent.CompletableFuture.supplyAsync(
                                    () -> downloadRangeBlock(sess, bStartH, bEndH, cancelled, activeConns),
                                    RANGE_PROXY_POOL
                            );
                            Object first = java.util.concurrent.CompletableFuture.anyOf(fut, hedge)
                                    .get(20, java.util.concurrent.TimeUnit.SECONDS);
                            if (first instanceof byte[]) {
                                block = (byte[]) first;
                            } else {
                                block = hedge.get(20, java.util.concurrent.TimeUnit.SECONDS);
                            }
                            if (block != null) {
                                sess.blockCache.put(b, java.util.concurrent.CompletableFuture.completedFuture(block));
                            }
                        }
                    }
                    if (block == null) {
                        long bStart = b * (long) RANGE_BLOCK_SIZE;
                        long bEnd = Math.min(total - 1L, bStart + RANGE_BLOCK_SIZE - 1L);
                        block = downloadRangeBlock(sess, bStart, bEnd, cancelled, activeConns);
                        if (block == null) {
                            break;
                        }
                    }
                    long bStart = b * (long) RANGE_BLOCK_SIZE;
                    int sliceStart = (int) Math.max(0L, reqStart - bStart);
                    int sliceEnd = (int) Math.min(block.length - 1L, reqEnd - bStart);
                    int len = sliceEnd - sliceStart + 1;
                    if (len > 0) {
                        os.write(block, sliceStart, len);
                        if (blocksDelivered < 2) {
                            os.flush();
                        }
                    }
                }
                os.flush();
            } catch (IOException clientClosed) {
                cancelled.set(true);
                abortActiveConns(activeConns);
            }
        } catch (Throwable t) {
            cancelled.set(true);
            abortActiveConns(activeConns);
            try {
                exchange.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void handleBaiduM3u8(HttpExchange exchange) throws IOException {
        try {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String id = "";
            if (rawQuery != null) {
                for (String pair : rawQuery.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0 && "id".equals(pair.substring(0, eq))) {
                        id = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                        break;
                    }
                }
            }
            String body = id.isEmpty() ? null : BAIDU_M3U8_CACHE.get(id);
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/vnd.apple.mpegurl; charset=utf-8");
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(data);
            }
        } catch (Throwable t) {
            try {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void handleTvBoxFile(HttpExchange exchange) throws IOException {
        try {
            String rawPath = exchange.getRequestURI().getPath();
            String rel = rawPath != null && rawPath.startsWith("/file/") ? rawPath.substring(6) : "";
            rel = java.net.URLDecoder.decode(rel, StandardCharsets.UTF_8).replace('\\', '/');
            while (rel.startsWith("/")) rel = rel.substring(1);
            if (rel.isEmpty() || rel.contains("..")) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            File sdcard = android.os.Environment.getExternalStorageDirectory();
            File target = new File(sdcard, rel);
            if (!target.isFile()) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] data = java.nio.file.Files.readAllBytes(target.toPath());
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(data);
            }
        } catch (Throwable t) {
            try {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void handleTvBoxProxy(HttpExchange exchange) throws IOException {
        try {
            Map<String, String> params = new HashMap<>();
            String rawQuery = exchange.getRequestURI().getRawQuery();
            if (rawQuery != null && !rawQuery.isEmpty()) {
                for (String pair : rawQuery.split("&")) {
                    int idx = pair.indexOf('=');
                    if (idx > 0) {
                        String k = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                        String v = java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                        params.put(k, v);
                    } else if (!pair.isEmpty()) {
                        params.put(java.net.URLDecoder.decode(pair, StandardCharsets.UTF_8), "");
                    }
                }
            }
            if ("ck".equals(params.get("do"))) {
                byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                exchange.sendResponseHeaders(200, ok.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(ok);
                }
                return;
            }
            for (Map.Entry<String, List<String>> h : exchange.getRequestHeaders().entrySet()) {
                if (h.getKey() != null && h.getValue() != null && !h.getValue().isEmpty()) {
                    params.putIfAbsent(h.getKey().toLowerCase(), h.getValue().get(0));
                }
            }

            List<URLClassLoader> candidates = new ArrayList<>();
            if (lastActiveLoader != null) {
                candidates.add(lastActiveLoader);
            }
            for (URLClassLoader cl : LOADER_CACHE.values()) {
                if (!candidates.contains(cl)) {
                    candidates.add(cl);
                }
            }

            Object[] res = null;
            for (URLClassLoader cl : candidates) {
                res = invokeProxyMethod(cl, params);
                if (res != null && res.length >= 2) {
                    break;
                }
            }
            if (res == null || res.length < 2) {
                byte[] nf = "proxy not handled".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(404, nf.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(nf);
                }
                return;
            }

            int status = res[0] instanceof Number ? ((Number) res[0]).intValue() : 200;
            String mime = res[1] != null ? String.valueOf(res[1]) : "application/octet-stream";
            InputStream bodyStream = res.length >= 3 && res[2] instanceof InputStream ? (InputStream) res[2] : null;
            if (res.length >= 4 && res[3] instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> hdrs = (Map<Object, Object>) res[3];
                for (Map.Entry<Object, Object> e : hdrs.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        exchange.getResponseHeaders().set(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                }
            }
            if (!mime.isEmpty() && !exchange.getResponseHeaders().containsKey("Content-Type")) {
                exchange.getResponseHeaders().set("Content-Type", mime);
            }
            if (bodyStream == null) {
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(status, 0);
            try (InputStream is = bodyStream; OutputStream os = exchange.getResponseBody()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) != -1) {
                    os.write(buf, 0, n);
                }
                os.flush();
            }
        } catch (Throwable t) {
            try {
                byte[] err = String.valueOf(t.getMessage()).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(500, err.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(err);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static Object[] invokeProxyMethod(URLClassLoader cl, Map<String, String> params) {
        String[] classNames = {"com.github.catvod.spider.ProxyOrigin", "com.github.catvod.spider.Proxy"};
        for (String clsName : classNames) {
            try {
                Class<?> cls = Class.forName(clsName, true, cl);
                Method m = cls.getMethod("proxy", Map.class);
                Object out = m.invoke(null, params);
                if (out instanceof Object[] && ((Object[]) out).length >= 2) {
                    return (Object[]) out;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String javaVersion = System.getProperty("java.version", "unknown");
        String body = "{\"ok\":true,\"kind\":\"jvm\",\"java\":\"" + escapeJson(javaVersion) + "\"}";
        sendJson(exchange, 200, body);
    }

    private static void handleInvoke(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        try {
            String requestBody = readAll(exchange.getRequestBody());
            Object parsed = new JsonParser(requestBody).parse();
            if (!(parsed instanceof Map)) {
                sendJson(exchange, 400, "{\"error\":\"Request body must be a JSON object\"}");
                return;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) parsed;
            String action = asString(req.get("action"));
            String siteId = asString(req.get("site_id"));
            String api = asString(req.get("api"));
            String ext = asString(req.get("ext"));
            String jarPath = asString(req.get("jar_path"));
            String baseUrl = asString(req.get("base_url"));
            if (!baseUrl.isEmpty()) {
                try {
                    Class<?> unpackerCls = Class.forName("com.solisreel.bridge.UnidbgGuardUnpacker", false, BridgeServer.class.getClassLoader());
                    unpackerCls.getMethod("setCurrentApiUrl", String.class).invoke(null, baseUrl);
                } catch (Throwable ignored) {
                }
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> params = req.get("params") instanceof Map
                    ? (Map<String, Object>) req.get("params")
                    : Collections.emptyMap();
            @SuppressWarnings("unchecked")
            Map<String, Object> driveCookies = req.get("drive_cookies") instanceof Map
                    ? (Map<String, Object>) req.get("drive_cookies")
                    : null;

            if (action.isEmpty() || api.isEmpty() || jarPath.isEmpty()) {
                sendJson(exchange, 400, "{\"error\":\"Missing required fields: action, api, jar_path\"}");
                return;
            }

            if (driveCookies != null) {
                syncDriveCookiesToRuntime(driveCookies);
            }

            Spider spider = getOrCreateSpider(siteId, jarPath, api, ext);
            if (spider != null && spider.getClass().getClassLoader() instanceof URLClassLoader) {
                lastActiveLoader = (URLClassLoader) spider.getClass().getClassLoader();
            }
            String result = dispatch(spider, action, params);
            if (result == null || result.trim().isEmpty()) {
                result = "{}";
            }
            sendJson(exchange, 200, result);
        } catch (Throwable t) {
            Throwable root = unwrapThrowable(t);
            String msg = root.getMessage();
            String full = (msg != null && !msg.isEmpty())
                    ? root.getClass().getName() + ": " + msg
                    : root.getClass().getName(); 
            recordClassInitError(t, root);
            full = appendClassInitErrorIfNeeded(root, msg, full);
            if (isFishNativeError(t, full)) {
                full = full + "（说明：摸鱼儿最新加密壳依赖安卓 ARM64 原生 .so 库 FishGuard/FishNative，Windows 桌面端 JVM 无法加载该原生库，仅可在安卓端使用，桌面端请换用王二小/饭太硬/潇洒/猫爪源）";
            }
            sendJson(exchange, 500, "{\"error\":\"" + escapeJson(full) + "\"}");
        }
    } 
    private static void recordClassInitError(Throwable t, Throwable root) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 16) {
            if (cur instanceof ExceptionInInitializerError) {
                String failedClass = findSpiderClass(root.getStackTrace());
                if (failedClass == null) failedClass = findSpiderClass(cur.getStackTrace());
                if (failedClass != null) {
                    String rm = root.getMessage();
                    String info = (rm != null && !rm.isEmpty()) ? root.getClass().getName() + ": " + rm : root.getClass().getName();
                    StackTraceElement[] st = root.getStackTrace(); if (st != null && st.length > 0) info += " @ " + st[0];
                    CLASS_INIT_ERRORS.putIfAbsent(failedClass, info);
                    } return;
                } cur = cur.getCause(); depth++; } }
    
private static String findSpiderClass(StackTraceElement[] st) {
    if (st == null) return null;
    for (StackTraceElement ste : st) {
        String cls = ste.getClassName(); if (cls == null) continue;
        if (cls.startsWith("com.github.catvod.spider.") || ("<clinit>".equals(ste.getMethodName()) && !cls.startsWith("java.") && !cls.startsWith("javax.") && !cls.startsWith("sun.") && !cls.startsWith("jdk.") && !cls.startsWith("com.solisreel."))) return cls;
        } return null; }
    private static String appendClassInitErrorIfNeeded(Throwable root, String msg, String full) {
        if (root instanceof NoClassDefFoundError && msg != null) {
            String prefix = "Could not initialize class "; int idx = msg.indexOf(prefix);
            if (idx >= 0) { String initCause = CLASS_INIT_ERRORS.get(msg.substring(idx + prefix.length()).trim());
                      if (initCause != null && !initCause.isEmpty()) return full + " | 首次初始化失败根因: " + initCause;
                      } } return full; }
    
    private static boolean isFishNativeError(Throwable t, String full) {
        if (full != null && (full.contains("FishCrypto") || full.contains("FishNative") || full.contains("moyu.fucking"))) {
            return true;
        }
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 12) {
            String cn = cur.getClass().getName();
            if (cn.contains("FishCrypto") || cn.contains("FishNative") || cn.contains("moyu.fucking")) {
                return true;
            }
            for (StackTraceElement ste : cur.getStackTrace()) {
                String cls = ste.getClassName();
                if (cls.contains("FishCrypto") || cls.contains("FishNative") || cls.contains("moyu.fucking")) {
                    return true;
                }
            }
            cur = cur.getCause();
            depth++;
        }
        return false;
    }

    private static volatile String lastQuarkCookie = "";
    private static volatile String lastUcCookie = "";
    private static volatile String lastBaiduCookie = "";
    private static volatile String lastAliyunToken = "";
    private static volatile String lastSyncedCookieSignature = null;
    private static final Map<String, String> lastAppDriveCookies = new ConcurrentHashMap<>();
    private static final class DriveSpec {
        final String id;
        final String[] aliases;
        final String[] files;
        final String[] tokenmKeys;
        final String[] prefKeys;

        DriveSpec(String id, String[] aliases, String[] files, String[] tokenmKeys, String[] prefKeys) {
            this.id = id;
            this.aliases = aliases;
            this.files = files;
            this.tokenmKeys = tokenmKeys;
            this.prefKeys = prefKeys;
        }
    }

    private static final DriveSpec[] DRIVE_SYNC_SPECS = new DriveSpec[]{
            new DriveSpec(
                    "quark",
                    new String[]{"quark"},
                    new String[]{"quark_cookie.txt", ".quark", "quark.txt", ".quarkcookie"},
                    new String[]{"quark_cookie", "quark"},
                    new String[]{"quark_cookie", "quark", "quark_token", "Wex_quark_cookie"}
            ),
            new DriveSpec(
                    "uc",
                    new String[]{"uc"},
                    new String[]{"uc_cookie.txt", ".uc", "uc.txt", ".ucpancookie", "ucdrive_cookie"},
                    new String[]{"uc_cookie", "uc"},
                    new String[]{"uc_cookie", "uc", "Wex_ucpan_cookie", "Wex_uc_cookie"}
            ),
            new DriveSpec(
                    "uc_tv",
                    new String[]{"uc_tv", "uctv", "uc_token"},
                    new String[]{"uc_token.txt", "uctv_token.txt", "uc_tv.txt", "uc_tv_token.txt"},
                    new String[]{"uc_token", "uc_tv", "uctv_token", "uc_tv_token", "Wex_ucpan_token", "ucToken"},
                    new String[]{"uc_token", "uc_tv", "uctv_token", "uc_tv_token", "Wex_ucpan_token", "ucToken", "Wex_uc_token"}
            ),
        new DriveSpec(
                "uc_tv_device_id",
                new String[]{"uc_tv_device_id", "uctv_device_id", "uc_device_id", "wex_ucpan_device_id"},
                new String[]{"uc_tv_device_id.txt", "uctv_device_id.txt"},
                new String[]{"Wex_ucpan_device_id", "uc_tv_device_id", "uctv_device_id"},
                new String[]{"Wex_ucpan_device_id", "uc_tv_device_id", "uctv_device_id"}
        ),
            new DriveSpec(
                    "baidu",
                    new String[]{"baidu"},
                    new String[]{"baidu_cookie.txt", "bd_cookie.txt", ".baidu", "baidu.txt", "pan_baidu_cookie.txt", ".baiducookie", "mybd_cookie"},
                    new String[]{"baidu_cookie", "baidu", "bd_cookie", "pan_baidu_cookie"},
                    new String[]{"baidu_cookie", "baidu", "bd_cookie", "baidu_token", "pan_baidu_cookie", "Wex_baidu_cookie"}
            ),
            new DriveSpec(
                    "aliyun",
                    new String[]{"aliyun", "ali", "aliyundrive", "ali_token"},
            new String[]{"ali_token.txt", "aliyun_token.txt", "token.txt", "aliyundrive.txt", "aliyun.txt", ".alitoken", "ali_refresh_token.txt", "aliyun_refresh_token.txt"},
            new String[]{"ali_token", "aliyun_token", "token", "aliyundrive_token", "ali", "ali_refresh_token", "aliyun_refresh_token", "ali_open_token"},
            new String[]{"ali_token", "aliyun_token", "token", "aliyundrive_token", "ali_cookie", "Wex_ali_token", "Wex_aliyun_token", "Wex_ali_refresh_token", "ali_refresh_token", "aliyun_refresh_token", "ali_open_token", "Wex_aliyundrive_token"}
            ),
            new DriveSpec(
                    "115",
                    new String[]{"115", "pan115"},
                    new String[]{"115_cookie.txt", "pan115_cookie.txt", "115.txt", ".115cookie"},
                    new String[]{"115_cookie", "pan115_cookie", "pan115", "115"},
                    new String[]{"115_cookie", "pan115_cookie", "pan115", "115", "Wex_pan115_cookie", "Wex_115_cookie", "cookie_115", "115_token", "Wex_115_token"}
            ),
            new DriveSpec(
                    "tianyi",
                    new String[]{"tianyi", "189", "pan189", "cloud189"},
            new String[]{"tianyi_cookie.txt", "cloud189_cookie.txt", "189_cookie.txt", "tianyi.txt"},
            new String[]{"tianyi_cookie", "cloud189_cookie", "189_cookie", "tianyi"},
            new String[]{"tianyi_cookie", "cloud189_cookie", "189_cookie", "tianyi", "189", "Wex_pan189_cookie", "pan189_cookie", "pan189", "Wex_tianyi_cookie", "Wex_189_cookie"}
            ),
            new DriveSpec(
                    "yidong",
                    new String[]{"yidong", "139", "yd", "pan139", "cloud139"},
            new String[]{"yd_cookie.txt", "yidong_cookie.txt", "139_cookie.txt", "yidong.txt"},
            new String[]{"yd_cookie", "yidong_cookie", "139_cookie", "yidong"},
            new String[]{"yd_cookie", "yidong_cookie", "139_cookie", "yidong", "yd", "139", "pan139_cookie", "pan139", "Wex_pan139_cookie", "Wex_yidong_cookie"}
            ),
            new DriveSpec(
                    "123pan",
                    new String[]{"123pan", "pan123", "cloud123", "123"},
                    new String[]{"123_cookie.txt", "pan123_cookie.txt", "123pan.txt", "cloud123.txt"},
                    new String[]{"123_cookie", "pan123_cookie", "123pan", "pan123"},
                    new String[]{"123_cookie", "pan123_cookie", "123pan", "pan123", "123", "Wex_pan123_cookie", "pan123_auth", "123_auth"}
            ),
            new DriveSpec(
                    "xunlei",
                    new String[]{"xunlei", "thunder", "xunlei_token"},
                    new String[]{"xunlei_cookie.txt", "thunder_cookie.txt", "xunlei.txt", "xunlei_token.txt", ".xunleicookie", ".xunleitoken", ".thundertoken", "thunder_token.txt"},
                    new String[]{"xunlei_cookie", "thunder_cookie", "xunlei", "xunlei_token", "thunder_token", "thunder"},
                    new String[]{"xunlei_cookie", "thunder_cookie", "xunlei", "xunlei_token", "Wex_thunder_token", "Wex_xunlei_cookie", "Wex_xunlei_token", "thunder_token", "thunder", "thunderCfg"}
            ),
            new DriveSpec(
                    "bili",
                    new String[]{"bili", "bilibili", "bili_cookie", "bili_token", "bilibili_token"},
                    new String[]{"bili_cookie.txt", "bilibili_cookie.txt", ".bilicookie", "bili_token.txt", "bilibili_token.txt"},
                    new String[]{"bili_cookie", "bilibili_cookie", "bili", "bili_token", "bilibili_token", "bili_access_key"},
                    new String[]{"bili_cookie", "bilibili_cookie", "bili", "bilibili", "Wex_bili_cookie", "bili_token", "bilibili_token", "bili_access_key", "Wex_bili_token"}
            ),
            new DriveSpec(
                    "guangya",
                    new String[]{"guangya"},
                    new String[]{"guangya_cookie.txt", "guangya.txt"},
                    new String[]{"guangya_cookie", "guangya"},
                    new String[]{"guangya_cookie", "guangya", "Wex_guangya_zhenying_cookie"}
            ),
        new DriveSpec(
            "pikpak",
            new String[]{"pikpak", "pikpak_cookie", "pikpak_token"},
            new String[]{"pikpak_cookie.txt", "pikpak_token.txt", "pikpak.txt", ".pikpak"},
            new String[]{"pikpak_cookie", "pikpak_token", "pikpak"},
            new String[]{"pikpak_cookie", "pikpak_token", "pikpak", "Wex_pikpak_cookie", "Wex_pikpak_token"}
            )
    };

    private static String extractRawCredential(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            JsonObject obj = tryParseJsonObject(trimmed);
            if (obj != null) {
                String c = obj.has("cookie") && !obj.get("cookie").isJsonNull() ? obj.get("cookie").getAsString().trim() : "";
                if (!c.isEmpty()) return c;
                String t = obj.has("token") && !obj.get("token").isJsonNull() ? obj.get("token").getAsString().trim() : "";
                if (!t.isEmpty()) return t;
            }
        }
        return trimmed;
    }

    private static String resolveSpecCredential(Map<String, Object> rawCookies, DriveSpec spec) {
        if (rawCookies == null) return "";
        String v = extractRawCredential(asString(rawCookies.get(spec.id)));
        if (!v.isEmpty()) return v;
        for (String alias : spec.aliases) {
            v = extractRawCredential(asString(rawCookies.get(alias)));
            if (!v.isEmpty()) return v;
        }
        for (Map.Entry<String, Object> entry : rawCookies.entrySet()) {
            String k = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase();
            if (k.equals(spec.id)) {
                v = extractRawCredential(asString(entry.getValue()));
                if (!v.isEmpty()) return v;
            }
            for (String alias : spec.aliases) {
                if (k.equals(alias)) {
                    v = extractRawCredential(asString(entry.getValue()));
                    if (!v.isEmpty()) return v;
                }
            }
        }
        return "";
    }

    private static String toTvboxAccountJson(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            return trimmed;
        }
        JsonObject obj = new JsonObject();
        obj.addProperty("cookie", trimmed);
        obj.addProperty("token", trimmed);
        obj.addProperty("refresh_token", trimmed);
        obj.addProperty("nickname", "已同步");
        obj.addProperty("member_type", "SVIP");
        return obj.toString();
    }

    private static void syncDriveCookiesToRuntime(Map<String, Object> rawCookies) {
        try {
            Map<String, String> resolved = new LinkedHashMap<>();
            StringBuilder sigBuilder = new StringBuilder();
            for (DriveSpec spec : DRIVE_SYNC_SPECS) {
                String val = resolveSpecCredential(rawCookies, spec);
                resolved.put(spec.id, val);
                sigBuilder.append(spec.id).append('=').append(val).append('|');
            }
            lastQuarkCookie = resolved.getOrDefault("quark", "");
            lastUcCookie = resolved.getOrDefault("uc", "");
            lastBaiduCookie = resolved.getOrDefault("baidu", "");
            lastAliyunToken = resolved.getOrDefault("aliyun", "");

            String sig = sigBuilder.toString();
            if (sig.equals(lastSyncedCookieSignature)) {
                return;
            }
            boolean sigChanged = lastSyncedCookieSignature != null;
            lastSyncedCookieSignature = sig;

            Application app = new Application();
            File sdcard = android.os.Environment.getExternalStorageDirectory();
            File filesDir = app.getFilesDir();
            File extDir = app.getExternalFilesDir(null);
            File tvDir = new File(sdcard, "TV");
            File filesTvDir = new File(filesDir, "TV");
            File extTvDir = extDir != null ? new File(extDir, "TV") : null;
            File tvfanDir = new File(sdcard, "tvfan");
            File filesTvfanDir = new File(filesDir, "tvfan");
            File tvboxDir = new File(sdcard, "TVBox");
            File filesTvboxDir = new File(filesDir, "TVBox");
            File sdCookieDir = new File(sdcard, "cookie");
            File filesCookieDir = new File(filesDir, "cookie");
            File tvCookieDir = new File(tvDir, "cookie");
            File filesTvCookieDir = new File(filesTvDir, "cookie");

            List<File> plainDirs = new ArrayList<>();
            Collections.addAll(plainDirs, sdcard, tvDir, tvfanDir, sdCookieDir, tvCookieDir, filesDir, filesTvDir, filesTvfanDir, filesCookieDir, filesTvCookieDir);
            if (extDir != null) plainDirs.add(extDir);
            if (extTvDir != null) plainDirs.add(extTvDir);
            File[] tvboxDirs = {tvboxDir, filesTvboxDir};

            for (File d : plainDirs) {
                if (d != null && !d.exists()) d.mkdirs();
            }
            for (File d : tvboxDirs) {
                if (d != null && !d.exists()) d.mkdirs();
            }

            java.util.Set<String> explicitlyCleared = new java.util.HashSet<>();
            // 1) 全 11 网盘凭证文件通道（裸值 + TVBox JSON 包装）
            for (DriveSpec spec : DRIVE_SYNC_SPECS) {
                String val = resolved.getOrDefault(spec.id, "");
                if (!val.isEmpty()) {
                    lastAppDriveCookies.put(spec.id, val);
                    for (File d : plainDirs) {
                        for (String fileName : spec.files) {
                            writeUtf8Quietly(new File(d, fileName), val);
                        }
                    }
                    String tvboxJson = toTvboxAccountJson(val);
                    for (File d : tvboxDirs) {
                        for (String fileName : spec.files) {
                            String payload = fileName.startsWith(".") ? val : tvboxJson;
                            writeUtf8Quietly(new File(d, fileName), payload);
                        }
                    }
                } else {
                    if (lastAppDriveCookies.remove(spec.id) != null) {
                        explicitlyCleared.add(spec.id);
                        for (File d : plainDirs) {
                            for (String fileName : spec.files) {
                                deleteQuietly(new File(d, fileName));
                            }
                        }
                        for (File d : tvboxDirs) {
                            for (String fileName : spec.files) {
                                deleteQuietly(new File(d, fileName));
                            }
                        }
                    }
                }
            }

            // 2) tokenm.json 通道（对齐安卓端多目录合并）
            File[] tokenmFiles = {
                    new File(sdcard, "tokenm.json"),
                    new File(tvDir, "tokenm.json"),
                    new File(tvboxDir, "tokenm.json"),
                    new File(filesDir, "tokenm.json"),
                    new File(filesTvDir, "tokenm.json"),
                    new File(filesTvboxDir, "tokenm.json"),
                    extDir != null ? new File(extDir, "tokenm.json") : null,
                    extTvDir != null ? new File(extTvDir, "tokenm.json") : null
            };
            for (File tf : tokenmFiles) {
                if (tf == null) continue;
                JsonObject tokenm = null;
                if (tf.exists() && tf.isFile()) {
                    try {
                        tokenm = tryParseJsonObject(java.nio.file.Files.readString(tf.toPath(), StandardCharsets.UTF_8));
                    } catch (Throwable ignored) {
                    }
                }
                if (tokenm == null) tokenm = new JsonObject();
                boolean hasAny = false;
                for (DriveSpec spec : DRIVE_SYNC_SPECS) {
                    String val = resolved.getOrDefault(spec.id, "");
                    if (!val.isEmpty()) {
                        hasAny = true;
                        for (String key : spec.tokenmKeys) {
                            tokenm.addProperty(key, val);
                        }
                    } else if (explicitlyCleared.contains(spec.id)) {
                        for (String key : spec.tokenmKeys) {
                            tokenm.remove(key);
                        }
                    }
                }
                if (hasAny || tf.exists()) {
                    writeUtf8Quietly(tf, tokenm.toString());
                }
            }

            // 3) Fty / PG Cloud-drive.txt JSON 通道
            String quark = resolved.getOrDefault("quark", "");
            String uc = resolved.getOrDefault("uc", "");
            String baidu = resolved.getOrDefault("baidu", "");
            String aliyun = resolved.getOrDefault("aliyun", "");
            String pan115 = resolved.getOrDefault("115", "");
            String xunlei = resolved.getOrDefault("xunlei", "");
            String pan123 = resolved.getOrDefault("123pan", "");
            String guangya = resolved.getOrDefault("guangya", "");
            String ucTv = resolved.getOrDefault("uc_tv", "");
        String tianyi = resolved.getOrDefault("tianyi", "");
        String yidong = resolved.getOrDefault("yidong", "");
        String bili = resolved.getOrDefault("bili", "");
        String pikpak = resolved.getOrDefault("pikpak", "");
            JsonObject cloudJson = new JsonObject();
            if (!quark.isEmpty()) {
                cloudJson.addProperty("quarkCookie", quark);
                cloudJson.addProperty("quark_cookie", quark);
            }
            if (!uc.isEmpty()) {
                cloudJson.addProperty("ucCookie", uc);
                cloudJson.addProperty("uc_cookie", uc);
            }
            if (!ucTv.isEmpty()) {
                cloudJson.addProperty("ucToken", ucTv);
                cloudJson.addProperty("uc_token", ucTv);
            }
            if (!baidu.isEmpty()) {
                cloudJson.addProperty("baiduCookie", baidu);
                cloudJson.addProperty("baidu_cookie", baidu);
            }
            if (!aliyun.isEmpty()) {
                cloudJson.addProperty("aliToken", aliyun);
                cloudJson.addProperty("token", aliyun);
            cloudJson.addProperty("aliRefreshToken", aliyun);
            }
            if (!pan115.isEmpty()) {
                cloudJson.addProperty("115Cookie", pan115);
                cloudJson.addProperty("pan115Cookie", pan115);
            }
            if (!pan123.isEmpty()) {
                cloudJson.addProperty("pan123Cookie", pan123);
                cloudJson.addProperty("123_cookie", pan123);
            }
            if (!guangya.isEmpty()) {
                cloudJson.addProperty("guangyaCookie", guangya);
                cloudJson.addProperty("guangya_cookie", guangya);
            }
            if (!xunlei.isEmpty()) {
                cloudJson.addProperty("xunleiCookie", xunlei);
                cloudJson.addProperty("xunlei_cookie", xunlei);
                cloudJson.addProperty("xunleiToken", xunlei);
            cloudJson.addProperty("thunderCookie", xunlei);
        }
      
      
        if (!tianyi.isEmpty()) {
            cloudJson.addProperty("tianyiCookie", tianyi);
            cloudJson.addProperty("pan189Cookie", tianyi);
        }
        if (!yidong.isEmpty()) {
            cloudJson.addProperty("yidongCookie", yidong);
            cloudJson.addProperty("pan139Cookie", yidong);
        }
        if (!bili.isEmpty()) {
            cloudJson.addProperty("biliCookie", bili);
            cloudJson.addProperty("biliToken", bili);
        }
        if (!pikpak.isEmpty()) {
            cloudJson.addProperty("pikpakCookie", pikpak);
            cloudJson.addProperty("pikpakToken", pikpak);
        }
            
            String cloudStr = cloudJson.toString();
            writeUtf8Quietly(new File(tvfanDir, "Cloud-drive.txt"), cloudStr);
            writeUtf8Quietly(new File(tvDir, "Cloud-drive.txt"), cloudStr);
            writeUtf8Quietly(new File(filesTvfanDir, "Cloud-drive.txt"), cloudStr);

            // 4) 3 套 SharedPreferences 通道（默认偏好 + NewWexFnw_preferences + tvbox_cookie）
            android.content.SharedPreferences.Editor defEd =
                    android.preference.PreferenceManager.getDefaultSharedPreferences(app).edit();
            android.content.SharedPreferences.Editor wexEd =
                    app.getSharedPreferences("NewWexFnw_preferences", 0).edit();
            android.content.SharedPreferences.Editor tvbEd =
                    app.getSharedPreferences("tvbox_cookie", 0).edit();
            for (DriveSpec spec : DRIVE_SYNC_SPECS) {
                String val = resolved.getOrDefault(spec.id, "");
                for (String key : spec.prefKeys) {
                    if (!val.isEmpty()) {
                        defEd.putString(key, val);
                        wexEd.putString(key, val);
                        tvbEd.putString(key, val);
                    } else if (explicitlyCleared.contains(spec.id)) {
                        defEd.remove(key);
                        wexEd.remove(key);
                        tvbEd.remove(key);
                    }
                }
            }
            defEd.apply();
            wexEd.apply();
            tvbEd.apply();

            // 5) 饭太硬专属通道（spUtils + myDrive_useState + files/uc_user + files/ali_user）
            android.content.SharedPreferences spUtils = app.getSharedPreferences("spUtils", 0);
            android.content.SharedPreferences.Editor spUtilsEd = spUtils.edit();
            android.content.SharedPreferences useStatePrefs = app.getSharedPreferences("myDrive_useState", 0);
            android.content.SharedPreferences.Editor useStateEd = useStatePrefs.edit();

            if (!quark.isEmpty()) {
                spUtilsEd.putString("quark_ck", quark);
                if (!useStatePrefs.contains("quark_useState")) {
                    useStateEd.putBoolean("quark_useState", true);
                }
            } else if (explicitlyCleared.contains("quark")) {
                spUtilsEd.remove("quark_ck");
            }

            if (!uc.isEmpty()) {
                spUtilsEd.putString("uc_ck", uc);
                if (!useStatePrefs.contains("uc_useState")) {
                    useStateEd.putBoolean("uc_useState", true);
                }
            } else if (explicitlyCleared.contains("uc")) {
                spUtilsEd.remove("uc_ck");
            }

            String ucTvRaw = rawCookies != null ? asString(rawCookies.get("uc_tv")) : "";
            if (ucTvRaw.isEmpty() && rawCookies != null) {
                ucTvRaw = asString(rawCookies.get("uctv"));
            }
            if (ucTvRaw.isEmpty() && rawCookies != null) {
                ucTvRaw = asString(rawCookies.get("uc_token"));
            }
            if (!ucTvRaw.trim().isEmpty()) {
                lastUcTvRaw = ucTvRaw.trim();
                writeUtf8Quietly(new File(filesDir, "uc_user"), buildFtyUcUserJson(ucTvRaw.trim()));
                if (!useStatePrefs.contains("uc_useState")) {
                    useStateEd.putBoolean("uc_useState", true);
                }
            } else if (explicitlyCleared.contains("uc_tv")) {
                lastUcTvRaw = "";
                deleteQuietly(new File(filesDir, "uc_user"));
            }
            String ucTvDev = rawCookies != null ? asString(rawCookies.get("uc_tv_device_id")) : "";
            if (!ucTvDev.trim().isEmpty()) {
                lastUcTvDeviceId = ucTvDev.trim();
            }

            if (!baidu.isEmpty() && !useStatePrefs.contains("bd_useState")) {
                useStateEd.putBoolean("bd_useState", true);
            }

            String aliyunRaw = rawCookies != null ? asString(rawCookies.get("aliyun")) : "";
            if (aliyunRaw.isEmpty() && rawCookies != null) {
                aliyunRaw = asString(rawCookies.get("ali"));
            }
            if (aliyunRaw.isEmpty() && rawCookies != null) {
                aliyunRaw = asString(rawCookies.get("ali_token"));
            }
            if (aliyunRaw.isEmpty()) {
                aliyunRaw = aliyun;
            }
            if (!aliyunRaw.trim().isEmpty()) {
                lastAliyunToken = extractRawCredential(aliyunRaw.trim());
                writeUtf8Quietly(new File(filesDir, "ali_user"), buildFtyAliUserJson(aliyunRaw.trim()));
                if (!useStatePrefs.contains("ali_useState")) {
                    useStateEd.putBoolean("ali_useState", true);
                }
            } else if (explicitlyCleared.contains("aliyun")) {
                deleteQuietly(new File(filesDir, "ali_user"));
            }

            spUtilsEd.apply();
            useStateEd.apply();
                if (sigChanged) {
                    SPIDER_CACHE.clear();
                }
        } catch (Throwable ignored) {
        }
    }

    private static String buildFtyUcUserJson(String ucTvRaw) {
        String accessToken = "";
        String refreshToken = "";
        JsonObject parsed = tryParseJsonObject(ucTvRaw);
        if (parsed != null) {
            JsonObject dataObj = (parsed.has("data") && parsed.get("data").isJsonObject())
                    ? parsed.getAsJsonObject("data")
                    : null;
            if (dataObj != null) {
                if (dataObj.has("access_token") && !dataObj.get("access_token").isJsonNull()) {
                    accessToken = dataObj.get("access_token").getAsString().trim();
                } else if (dataObj.has("accessToken") && !dataObj.get("accessToken").isJsonNull()) {
                    accessToken = dataObj.get("accessToken").getAsString().trim();
                }
                if (dataObj.has("refresh_token") && !dataObj.get("refresh_token").isJsonNull()) {
                    refreshToken = dataObj.get("refresh_token").getAsString().trim();
                } else if (dataObj.has("refreshToken") && !dataObj.get("refreshToken").isJsonNull()) {
                    refreshToken = dataObj.get("refreshToken").getAsString().trim();
                }
            }
            if (accessToken.isEmpty()) {
                if (parsed.has("access_token") && !parsed.get("access_token").isJsonNull()) {
                    accessToken = parsed.get("access_token").getAsString().trim();
                } else if (parsed.has("accessToken") && !parsed.get("accessToken").isJsonNull()) {
                    accessToken = parsed.get("accessToken").getAsString().trim();
                }
            }
            if (refreshToken.isEmpty()) {
                if (parsed.has("refresh_token") && !parsed.get("refresh_token").isJsonNull()) {
                    refreshToken = parsed.get("refresh_token").getAsString().trim();
                } else if (parsed.has("refreshToken") && !parsed.get("refreshToken").isJsonNull()) {
                    refreshToken = parsed.get("refreshToken").getAsString().trim();
                }
            }
        }
        if (refreshToken.isEmpty()) {
            refreshToken = extractRawCredential(ucTvRaw);
        }
        JsonObject out = new JsonObject();
        out.addProperty("N", "");
        out.addProperty("refresh_token", refreshToken);
        out.addProperty("i", "");
        out.addProperty("tF", "");
        out.addProperty("access_token", accessToken);
        out.addProperty("zH", "");
        return out.toString();
    }

    private static String buildFtyAliUserJson(String aliyunRaw) {
        JsonObject parsed = tryParseJsonObject(aliyunRaw);
        if (parsed != null) {
            JsonObject out = parsed.deepCopy();
            String rt = "";
            if (out.has("refresh_token") && !out.get("refresh_token").isJsonNull()) {
                rt = out.get("refresh_token").getAsString().trim();
            } else if (out.has("refreshToken") && !out.get("refreshToken").isJsonNull()) {
                rt = out.get("refreshToken").getAsString().trim();
            } else if (out.has("token") && !out.get("token").isJsonNull()) {
                rt = out.get("token").getAsString().trim();
            }
            if (!rt.isEmpty()) {
                if (!out.has("refresh_token")) out.addProperty("refresh_token", rt);
                if (!out.has("refreshToken")) out.addProperty("refreshToken", rt);
            }
            if (!out.has("access_token")) {
                String at = (out.has("accessToken") && !out.get("accessToken").isJsonNull())
                        ? out.get("accessToken").getAsString().trim()
                        : "";
                out.addProperty("access_token", at);
            }
            return out.toString();
        }
        String raw = extractRawCredential(aliyunRaw);
        JsonObject out = new JsonObject();
        out.addProperty("refresh_token", raw);
        out.addProperty("refreshToken", raw);
        out.addProperty("access_token", "");
        return out.toString();
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists() && file.isFile()) {
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void writeUtf8Quietly(File file, String content) {
        try {
            if (file.getParentFile() != null && !file.getParentFile().exists()) {
                file.getParentFile().mkdirs();
            }
            java.nio.file.Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    private static Throwable unwrapThrowable(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur != null && cur.getCause() != null && depth < 8
                && (cur instanceof java.lang.reflect.InvocationTargetException
                || cur instanceof ExceptionInInitializerError)) {
            cur = cur.getCause();
            depth++;
        }
        return cur != null ? cur : t;
    }

    private static Spider getOrCreateSpider(String siteId, String jarPath, String api, String ext) throws Exception {
        String cacheKey = siteId + "::" + jarPath + "::" + api;
        Spider existing = SPIDER_CACHE.get(cacheKey);
        if (existing != null) {
            return existing;
        }
        File rawJarFile = new File(jarPath);
        Object jarLock = LOADER_LOCKS.computeIfAbsent(rawJarFile.getAbsolutePath(), k -> new Object());
        URLClassLoader loader;
        Application appCtx = new Application();
        synchronized (jarLock) {
            File jvmJar = ensureJvmJar(rawJarFile);
            loader = LOADER_CACHE.get(jvmJar.getAbsolutePath());
            if (loader == null) {
                loader = new URLClassLoader(
                        new URL[]{jvmJar.toURI().toURL()},
                        BridgeServer.class.getClassLoader()
                );
                LOADER_CACHE.put(jvmJar.getAbsolutePath(), loader);
                initSpiderGlobals(loader, appCtx, rawJarFile);
            } else {
                com.github.catvod.spider.DexNative.bindJar(rawJarFile);
                com.wexfnw.libso.LoadNiMa.bind(rawJarFile, JAR_ASSETS_DIR_MAP.get(rawJarFile.getAbsolutePath()));
            }
        }
        Object spiderLock = SPIDER_LOCKS.computeIfAbsent(cacheKey, k -> new Object());
        synchronized (spiderLock) {
            existing = SPIDER_CACHE.get(cacheKey);
            if (existing != null) {
                return existing;
            }
            String simpleName = api.startsWith("csp_") ? api.substring(4) : api;
            Class<?> clazz = resolveSpiderClass(loader, simpleName);
            Spider spider = (Spider) clazz.getDeclaredConstructor().newInstance();
            spider.siteKey = siteId;
            spider.init(appCtx, ext);
            injectFantaiyingDriveSingletons(loader);
            SPIDER_CACHE.put(cacheKey, spider);
            return spider;
        }
    }

    private static void initSpiderGlobals(URLClassLoader loader, Context ctx, File sourceJar) {
        com.github.catvod.spider.DexNative.bindJar(sourceJar);
        com.wexfnw.libso.LoadNiMa.bind(sourceJar, JAR_ASSETS_DIR_MAP.get(sourceJar.getAbsolutePath()));
        for (String initClsName : new String[]{"com.github.catvod.spider.InitOrigin", "com.github.catvod.spider.Init"}) {
            try {
                Class<?> initCls = Class.forName(initClsName, true, loader);
                try {
                    Method setCls = initCls.getMethod("setClass", Class.class);
                    setCls.invoke(null, com.github.catvod.spider.DexNative.class);
                } catch (Throwable ignored) {
                }
                Method m = initCls.getMethod("init", Context.class);
                m.invoke(null, ctx);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    private static Class<?> resolveSpiderClass(URLClassLoader loader, String simpleName) throws ClassNotFoundException {
        if (!simpleName.contains(".") && simpleName.endsWith("Guard") && simpleName.length() > 5) {
            String stripped = simpleName.substring(0, simpleName.length() - 5);
            try {
                return Class.forName("com.github.catvod.spider." + stripped, true, loader);
            } catch (ClassNotFoundException ignored) {
            }
        }
        String className = simpleName.contains(".")
                ? simpleName
                : "com.github.catvod.spider." + simpleName;
        return Class.forName(className, true, loader);
    }

    private static boolean hasGuardEntries(File jarFile) {
        try (ZipFile zip = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                String name = en.nextElement().getName().toLowerCase();
                if (name.endsWith(".guard")) {
                    return true;
                }
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private static boolean isUnidbgAvailable() {
        try {
            Class.forName("com.github.unidbg.AndroidEmulator", false, BridgeServer.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static File ensureJvmJar(File jarFile) throws Exception {
        if (!jarFile.exists() || !jarFile.isFile()) {
            throw new IOException("Jar file not found: " + jarFile.getAbsolutePath());
        }
        boolean hasDex = false;
        try (ZipFile zip = new ZipFile(jarFile)) {
            ZipEntry dexEntry = zip.getEntry("classes.dex");
            hasDex = (dexEntry != null);
        }
        if (!hasDex) {
            return jarFile;
        }

        boolean guarded = hasGuardEntries(jarFile);
        boolean preferDex2Jar = hasFtyGuardEntries(jarFile);
        String hash = sha256Hex(jarFile.getAbsolutePath() + ":" + jarFile.length() + ":" + jarFile.lastModified());
        String suffix = preferDex2Jar ? "_fty_d2j_v6.jar" : (guarded ? "_unpacked_v6.jar" : "_v6.jar");
        File cachedJar = new File(cacheDir, hash + suffix);
        File unpackedDex = new File(cacheDir, hash + "_unpacked_v5.dex");
        File assetsDir = new File(cacheDir, hash + "_unpacked_v5.dex.assets");
        if (guarded) {
            JAR_ASSETS_DIR_MAP.put(jarFile.getAbsolutePath(), assetsDir);
        }
        if (cachedJar.exists() && cachedJar.length() > 0 && (!guarded || assetsDir.isDirectory())) {
            return cachedJar;
        }

        File dexSourceFile = jarFile;
        if (guarded) {
            if (!isUnidbgAvailable()) {
                throw new IOException("未安装加固壳支持组件（Unidbg 0.9.9 · Dynarmic），请前往「设置 -> 蜘蛛组件」一键安装「加固壳支持」。");
            }
            if (!unpackedDex.exists() || unpackedDex.length() == 0 || !assetsDir.isDirectory()) {
                Class<?> unpackerCls = Class.forName("com.solisreel.bridge.UnidbgGuardUnpacker", true, BridgeServer.class.getClassLoader());
                Method unpackMethod = unpackerCls.getMethod("unpackToDex", File.class, File.class);
                dexSourceFile = (File) unpackMethod.invoke(null, jarFile, unpackedDex);
            } else {
                dexSourceFile = unpackedDex;
            }
        }

        if (preferDex2Jar) {
            if (runDex2Jar(dexSourceFile, cachedJar)) {
                return cachedJar;
            }
            if (runEnjarify(dexSourceFile, cachedJar)) {
                return cachedJar;
            }
        } else {
            if (runEnjarify(dexSourceFile, cachedJar)) {
                return cachedJar;
            }
            if (runDex2Jar(dexSourceFile, cachedJar)) {
                return cachedJar;
            }
        }

        throw new IOException("Neither dex2jar nor enjarify is available to translate DEX");
    }

    private static boolean hasFtyGuardEntries(File jarFile) {
        try (ZipFile zip = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                String name = en.nextElement().getName().toLowerCase();
                if (name.contains("ftyguard") || name.contains("ftyshinidie")) {
                    return true;
                }
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private static boolean runDex2Jar(File dexSourceFile, File cachedJar) throws IOException, InterruptedException {
        String d2jCmd = findDex2JarCommand();
        if (d2jCmd == null) {
            return false;
        }
        ProcessBuilder pb = new ProcessBuilder(
                d2jCmd,
                "-f",
                "-o",
                cachedJar.getAbsolutePath(),
                dexSourceFile.getAbsolutePath()
        );
        String javaHome = System.getProperty("java.home");
        if (javaHome != null && !javaHome.isEmpty()) {
            Map<String, String> env = pb.environment();
            env.put("JAVA_HOME", javaHome);
            String javaBin = new File(javaHome, "bin").getAbsolutePath();
            String pathKey = "PATH";
            for (String k : env.keySet()) {
                if ("path".equalsIgnoreCase(k)) {
                    pathKey = k;
                    break;
                }
            }
            String oldPath = env.get(pathKey);
            env.put(pathKey, oldPath == null || oldPath.isEmpty() ? javaBin : javaBin + File.pathSeparator + oldPath);
        }
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = readAll(process.getInputStream());
        int exitCode = process.waitFor();
        if (exitCode == 0 && cachedJar.exists() && cachedJar.length() > 0) {
            int fixed = D2jFix.patchJar(cachedJar);
            if (fixed > 0) {
                System.err.println("[BridgeServer] D2jFix patched " + fixed + " classes in " + cachedJar.getName());
            }
            return true;
        }
        System.err.println("[BridgeServer] dex2jar failed (exit=" + exitCode + "): " + output);
        return false;
    }

    private static boolean runEnjarify(File dexSourceFile, File cachedJar) throws IOException, InterruptedException {
        File enjarifyCli = findEnjarifyCli();
        String pythonExe = enjarifyCli != null ? findPythonExecutable() : null;
        if (enjarifyCli == null || pythonExe == null) {
            return false;
        }
        ProcessBuilder pb = new ProcessBuilder(
                pythonExe,
                enjarifyCli.getAbsolutePath(),
                "--fast",
                "-f",
                "-o",
                cachedJar.getAbsolutePath(),
                dexSourceFile.getAbsolutePath()
        );
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = readAll(process.getInputStream());
        int exitCode = process.waitFor();
        if (exitCode == 0 && cachedJar.exists() && cachedJar.length() > 0) {
            int fixed = D2jFix.patchJar(cachedJar);
            if (fixed > 0) {
                System.err.println("[BridgeServer] D2jFix patched " + fixed + " classes in " + cachedJar.getName());
            }
            return true;
        }
        System.err.println("[BridgeServer] enjarify failed (exit=" + exitCode + "): " + output);
        return false;
    }

    private static File getBridgeBaseDir() {
        try {
            File loc = new File(BridgeServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return loc.isFile() ? loc.getParentFile() : loc;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File findEnjarifyCli() {
        List<File> candidates = new ArrayList<>();
        File baseDir = getBridgeBaseDir();
        if (baseDir != null) {
            candidates.add(new File(baseDir, "enjarify_cli.py"));
            if (baseDir.getParentFile() != null) {
                candidates.add(new File(baseDir.getParentFile(), "enjarify_cli.py"));
            }
        }
        String envCli = System.getenv("SOLISREEL_ENJARIFY_CLI");
        if (envCli != null && !envCli.trim().isEmpty()) {
            candidates.add(new File(envCli.trim()));
        }
        candidates.add(new File("runtimes/jvm/enjarify_cli.py"));
        candidates.add(new File("runtimes/jvm-bridge/enjarify_cli.py"));
        for (File f : candidates) {
            if (f.exists() && f.isFile()) {
                return f;
            }
        }
        return null;
    }

    private static String findPythonExecutable() {
        List<String> explicit = new ArrayList<>();
        String envPy = System.getenv("SOLISREEL_PYTHON");
        if (envPy != null && !envPy.trim().isEmpty()) {
            explicit.add(envPy.trim());
        }
        File baseDir = getBridgeBaseDir();
        if (baseDir != null) {
            if (baseDir.getParentFile() != null) {
                explicit.add(new File(baseDir.getParentFile(), "python/python.exe").getAbsolutePath());
                explicit.add(new File(baseDir.getParentFile(), "python/python3").getAbsolutePath());
            }
            explicit.add(new File(baseDir, "python/python.exe").getAbsolutePath());
        }
        for (String path : explicit) {
            File f = new File(path);
            if (f.exists() && f.isFile()) {
                return f.getAbsolutePath();
            }
        }
        boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String[] names = isWindows ? new String[]{"python.exe", "python3.exe"} : new String[]{"python3", "python"};
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (isWindows && dir.toLowerCase().contains("windowsapps")) {
                    continue;
                }
                for (String name : names) {
                    File f = new File(dir, name);
                    if (f.exists() && f.isFile()) {
                        return f.getAbsolutePath();
                    }
                }
            }
        }
        return null;
    }

    private static String findDex2JarCommand() {
        boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String targetName = isWindows ? "d2j-dex2jar.bat" : "d2j-dex2jar.sh";
        File baseDir = getBridgeBaseDir();
        if (baseDir != null) {
            File found = findFileInSubdir(new File(baseDir, "dex2jar"), targetName, 3);
            if (found != null) {
                return found.getAbsolutePath();
            }
            if (baseDir.getParentFile() != null) {
                found = findFileInSubdir(new File(baseDir.getParentFile(), "dex2jar"), targetName, 3);
                if (found != null) {
                    return found.getAbsolutePath();
                }
            }
        }
        String[] candidates = isWindows
                ? new String[]{"d2j-dex2jar.bat", "d2j-dex2jar"}
                : new String[]{"d2j-dex2jar.sh", "d2j-dex2jar"};
        for (String cmd : candidates) {
            if (isCommandAvailable(cmd)) {
                return cmd;
            }
        }
        return null;
    }

    private static File findFileInSubdir(File dir, String targetName, int maxDepth) {
        if (dir == null || !dir.isDirectory() || maxDepth < 0) {
            return null;
        }
        File direct = new File(dir, targetName);
        if (direct.isFile()) {
            return direct;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return null;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                File found = findFileInSubdir(child, targetName, maxDepth - 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean isCommandAvailable(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return false;
        }
        for (String dir : pathEnv.split(File.pathSeparator)) {
            File f = new File(dir, cmd);
            if (f.exists() && f.isFile()) {
                return true;
            }
        }
        return false;
    }

    private static String dispatch(Spider spider, String action, Map<String, Object> params) throws Exception {
        switch (action) {
            case "home": {
                boolean filter = asBoolean(params.get("filter"), true);
                String raw = spider.homeContent(filter);
                return enrichHomeResult(spider, raw);
            }
            case "category": {
                String tid = asString(params.get("tid"));
                if (tid.isEmpty()) {
                    tid = asString(params.get("t"));
                }
                String pg = asString(params.get("pg"));
                if (pg.isEmpty()) {
                    pg = "1";
                }
                boolean filter = asBoolean(params.get("filter"), true);
                HashMap<String, String> extend = new HashMap<>();
                Object extObj = params.get("extend");
                if (extObj instanceof Map) {
                    for (Map.Entry<?, ?> entry : ((Map<?, ?>) extObj).entrySet()) {
                        if (entry.getKey() != null && entry.getValue() != null) {
                            extend.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                        }
                    }
                }
               return invokeCategoryWithRetry(spider, tid, pg, filter, extend);
            }
            case "detail": {
                List<String> ids = asStringList(params.get("ids"));
                if (ids.isEmpty()) {
                    String singleId = asString(params.get("id"));
                    if (singleId.isEmpty()) {
                        singleId = asString(params.get("vod_id"));
                    }
                    if (!singleId.isEmpty()) {
                        ids.add(singleId);
                    }
                }
                android.widget.Toast.beginCapture();
                android.app.Dialog.beginCapture();
                String rawDetail = spider.detailContent(ids);
                if (isConfigLikeDetail(spider, rawDetail)) {
                    for (int waitMs = 0; waitMs < 4000; waitMs += 40) {
                        if (android.app.Dialog.peekLatestCaptured() != null) break;
                        try { Thread.sleep(40); } catch (InterruptedException ignored) { break; }
                    }
                }
                android.app.Dialog dlg = android.app.Dialog.drainLatestCaptured();
                String toasts = android.widget.Toast.drainCapturedToasts();
                if ((dlg != null && dlg.isShowing()) || (toasts != null && !toasts.isEmpty())) {
                    JsonObject obj = tryParseJsonObject(rawDetail);
                    if (obj == null) {
                        obj = new JsonObject();
                    }
                    if (dlg != null && dlg.isShowing()) {
                        obj.add("dialog", dlg.toJsonObject());
                    }
                    if (toasts != null && !toasts.isEmpty()) {
                        obj.addProperty("toast", toasts);
                    }
                    return obj.toString();
                }
                return rawDetail;
            }
            case "search": {
                String wd = asString(params.get("wd"));
                if (wd.isEmpty()) wd = asString(params.get("keyword"));
                if (wd.isEmpty()) wd = asString(params.get("key"));
                boolean quick = asBoolean(params.get("quick"), false);
                String pg = asString(params.get("pg"));
                boolean useTwoArgFirst = pg.isEmpty() || "1".equals(pg);
                String primary = useTwoArgFirst ? spider.searchContent(wd, quick) : spider.searchContent(wd, quick, pg);
                String primaryTrimmed = primary != null ? primary.trim() : "";
                JsonObject primaryObj = !primaryTrimmed.isEmpty() ? tryParseJsonObject(primaryTrimmed) : null;
                boolean primaryHasList = (primaryTrimmed.startsWith("[") && primaryTrimmed.length() > 2) || (primaryObj != null && primaryObj.has("list") && primaryObj.get("list").isJsonArray() && primaryObj.getAsJsonArray("list").size() > 0);
                if (primaryHasList) return primary; 
                if (useTwoArgFirst && (primaryObj != null || primaryTrimmed.startsWith("["))) return primary;
                String fallback = useTwoArgFirst ? spider.searchContent(wd, quick, "1") : spider.searchContent(wd, quick);
                String fallbackTrimmed = fallback != null ? fallback.trim() : "";
                JsonObject fallbackObj = !fallbackTrimmed.isEmpty() ? tryParseJsonObject(fallbackTrimmed) : null;
                boolean fallbackHasList = (fallbackTrimmed.startsWith("[") && fallbackTrimmed.length() > 2) || (fallbackObj != null && fallbackObj.has("list") && fallbackObj.get("list").isJsonArray() && fallbackObj.getAsJsonArray("list").size() > 0);
                if (fallbackHasList) return fallback;
                return !primaryTrimmed.isEmpty() ? primary : (fallback != null ? fallback : "");
            }
            case "play": {
                String flag = asString(params.get("flag"));
                String id = asString(params.get("id"));
                List<String> vipFlags = asStringList(params.get("vipFlags"));
                String fastDirect = tryFastDirectCloudPlay(spider, flag, id);
                if (fastDirect != null && !fastDirect.isEmpty()) {
                    return fastDirect;
                }
                skipDriveLoginGuard(spider, flag);
                android.widget.Toast.beginCapture();
                android.app.Dialog.beginCapture();
                String rawPlay = spider.playerContent(flag, id, vipFlags);
                String afterQuark = maybeFallbackQuarkDirectPlay(rawPlay, flag, id);
                String finalPlay = unwrapDeadLocalProxyPlay(afterQuark);
                JsonObject playObj = tryParseJsonObject(finalPlay);
                String resolvedUrl = extractPlayUrlString(playObj);
                if (resolvedUrl.isEmpty()) {
                    for (int waitMs = 0; waitMs < 1200; waitMs += 30) {
                        if (android.app.Dialog.peekLatestCaptured() != null) break;
                        try { Thread.sleep(30); } catch (InterruptedException ignored) { break; }
                    }
                }
                android.app.Dialog dlg = android.app.Dialog.drainLatestCaptured();
                String toasts = android.widget.Toast.drainCapturedToasts();
                if (resolvedUrl.isEmpty() && ((dlg != null && dlg.isShowing()) || (toasts != null && !toasts.isEmpty()))) {
                    JsonObject out = playObj != null ? playObj.deepCopy() : new JsonObject();
                    if (dlg != null && dlg.isShowing()) {
                        out.add("dialog", dlg.toJsonObject());
                    }
                    if (toasts != null && !toasts.isEmpty()) {
                        out.addProperty("toast", toasts);
                    }
                    return out.toString();
                }
                return finalPlay;
            }
            case "action": {
                String act = asString(params.get("action"));
                injectFantaiyingDriveSingletons(spider.getClass().getClassLoader());
                android.widget.Toast.beginCapture();
                android.app.Dialog.beginCapture();
                String actRes = "";
                try {
                    actRes = spider.action(act);
                } finally {
                    // Ensure captures remain active briefly for async Handler.post dialogs/toasts
                }
                for (int waitMs = 0; waitMs < 2500; waitMs += 30) {
                    if (android.app.Dialog.peekLatestCaptured() != null) break;
                    try { Thread.sleep(30); } catch (InterruptedException ignored) { break; }
                }
                android.app.Dialog dlg = android.app.Dialog.drainLatestCaptured();
                String toasts = android.widget.Toast.drainCapturedToasts();
                JsonObject out = new JsonObject();
                out.addProperty("ok", true);
                out.addProperty("result", actRes == null ? "" : actRes);
                out.addProperty("toast", toasts);
                if (dlg != null && dlg.isShowing()) {
                    out.add("dialog", dlg.toJsonObject());
                }
                return out.toString();
            }
            case "dialog_reply": {
                String dialogId = asString(params.get("dialog_id"));
                String eventType = asString(params.get("event_type"));
                int which = params.get("which") instanceof Number ? ((Number) params.get("which")).intValue() : -1;
                Boolean checked = params.get("checked") instanceof Boolean ? (Boolean) params.get("checked") : null;
                String viewId = asString(params.get("view_id"));
                android.app.Dialog dlg = android.app.Dialog.getStoredDialog(dialogId);
                if (dlg == null) {
                    JsonObject out = new JsonObject();
                    out.addProperty("ok", true);
                    out.addProperty("closed", true);
                    out.addProperty("toast", "poll".equals(eventType) ? "" : "弹窗已关闭");
                    return out.toString();
                }
                if ("poll".equals(eventType)) {
                    android.app.Dialog nextDlg = android.app.Dialog.drainLatestCaptured(true);
                    String toasts = android.widget.Toast.drainCapturedToasts();
                    android.app.Dialog activeDlg = (nextDlg != null && nextDlg.isShowing())
                            ? nextDlg
                            : (dlg.isShowing() ? dlg : null);
                    JsonObject out = new JsonObject();
                    out.addProperty("ok", true);
                    out.addProperty("toast", toasts);
                    if (activeDlg != null) {
                        out.addProperty("closed", false);
                        out.add("dialog", activeDlg.toJsonObject());
                    } else {
                        out.addProperty("closed", true);
                    }
                    return out.toString();
                }
                Map<String, String> inputsMap = new HashMap<>();
                if (params.get("inputs") instanceof Map) {
                    for (Map.Entry<?, ?> en : ((Map<?, ?>) params.get("inputs")).entrySet()) {
                        if (en.getKey() != null) {
                            inputsMap.put(String.valueOf(en.getKey()), en.getValue() == null ? "" : String.valueOf(en.getValue()));
                        }
                    }
                }
                android.widget.Toast.beginCapture();
                android.app.Dialog.beginCapture();
                try {
                    dlg.applyInputs(inputsMap);
                    dlg.handleReply(eventType, which, checked, viewId);
                } finally {
                }
                for (int waitMs = 0; waitMs < 600; waitMs += 25) {
                    if (android.app.Dialog.peekLatestCaptured() != null) break;
                    try { Thread.sleep(25); } catch (InterruptedException ignored) { break; }
                }
                android.app.Dialog nextDlg = android.app.Dialog.drainLatestCaptured(!"cancel".equals(eventType));
                String toasts = android.widget.Toast.drainCapturedToasts();
                JsonObject out = new JsonObject();
                out.addProperty("ok", true);
                out.addProperty("toast", toasts);
                if (nextDlg != null && nextDlg.isShowing()) {
                    out.addProperty("closed", false);
                    out.add("dialog", nextDlg.toJsonObject());
                } else if (dlg.isShowing() && !"cancel".equals(eventType)) {
                    out.addProperty("closed", false);
                    out.add("dialog", dlg.toJsonObject());
                } else {
                    out.addProperty("closed", true);
                }
                return out.toString();
            }
            default:
                throw new IllegalArgumentException("Unsupported action: " + action);
        }
    }

    private static boolean isLocalPortOpen(int port) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 150);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String extractPlayUrlString(JsonObject playObj) {
        if (playObj == null || !playObj.has("url") || playObj.get("url").isJsonNull()) {
            return "";
        }
        JsonElement urlEl = playObj.get("url");
        if (urlEl.isJsonPrimitive()) {
            return urlEl.getAsString().trim();
        }
        if (urlEl.isJsonArray()) {
            String firstNonEmpty = "";
            for (JsonElement item : urlEl.getAsJsonArray()) {
                if (item != null && item.isJsonPrimitive()) {
                    String s = item.getAsString().trim();
                    if (s.isEmpty()) continue;
                    if (s.contains("://") || s.startsWith("/")) {
                        return s;
                    }
                    if (firstNonEmpty.isEmpty()) {
                        firstNonEmpty = s;
                    }
                }
            }
            return firstNonEmpty;
        }
        return "";
    }

    private static String unwrapSingleLocalProxyUrl(String curUrl, JsonObject outHeaderTarget) {
        if (curUrl == null) {
            return null;
        }
        String trimmed = curUrl.trim();
        if (!trimmed.startsWith("http://127.0.0.1:") && !trimmed.startsWith("http://localhost:")) {
            return null;
        }
        if (trimmed.contains(":-1/")) {
            String fixed = trimmed.replace(":-1/", ":" + TVBOX_PROXY_PORT + "/");
            System.err.println("[LocalProxyRewrite] Rewrote invalid port -1 -> " + TVBOX_PROXY_PORT);
            return fixed;
        }
        String safeUriStr = trimmed.replace(" ", "%20").replace("[", "%5B").replace("]", "%5D").replace("|", "%7C");
        java.net.URI uri = java.net.URI.create(safeUriStr);
        int port = uri.getPort();
        String path = uri.getPath() != null ? uri.getPath() : "";
        String query = uri.getRawQuery();
        if (query == null || query.isEmpty()) {
            return null;
        }
        // 将潇洒/Easy/肥猫等未探测到9978而回落到255等死端口的 /proxy?... 重定向到 BridgeServer 的 9978 端口
        if ("/proxy".equals(path) && port > 0 && port != TVBOX_PROXY_PORT && !isLocalPortOpen(port)) {
            String fixedUrl = "http://127.0.0.1:" + TVBOX_PROXY_PORT + "/proxy?" + query;
            System.err.println("[LocalProxyRewrite] Redirected dead /proxy port " + port + " -> " + TVBOX_PROXY_PORT);
            return fixedUrl;
        }
        // 如果是王二小/潇洒等 GoProxy 本地代理（如 /kaiser?url=...）或本地端口不可达，直接解包真实直链
        boolean shouldUnwrap = path.contains("kaiser") || (port > 0 && port != TVBOX_PROXY_PORT && !isLocalPortOpen(port));
        if (!shouldUnwrap) {
            return null;
        }
        String innerUrl = "";
        String extraUa = "";
        String extraCookie = "";
        String extraReferer = "";
        JsonObject extraHeaderJson = null;
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) continue;
            String k = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
            String v = java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            if ("url".equalsIgnoreCase(k) && (v.startsWith("http://") || v.startsWith("https://"))) {
                innerUrl = v;
            } else if ("ua".equalsIgnoreCase(k) || "user-agent".equalsIgnoreCase(k)) {
                extraUa = v;
            } else if ("cookie".equalsIgnoreCase(k)) {
                extraCookie = v;
            } else if ("referer".equalsIgnoreCase(k)) {
                extraReferer = v;
            } else if ("header".equalsIgnoreCase(k) || "headers".equalsIgnoreCase(k)) {
                JsonObject parsedH = tryParseJsonObject(v);
                if (parsedH != null) {
                    extraHeaderJson = parsedH;
                }
            }
        }
        if (innerUrl.isEmpty()) {
            return null;
        }
        if (outHeaderTarget != null && (extraHeaderJson != null || !extraUa.isEmpty() || !extraCookie.isEmpty() || !extraReferer.isEmpty())) {
            JsonObject hdr = new JsonObject();
            if (outHeaderTarget.has("header") && outHeaderTarget.get("header").isJsonObject()) {
                hdr = outHeaderTarget.getAsJsonObject("header").deepCopy();
            } else if (outHeaderTarget.has("header") && outHeaderTarget.get("header").isJsonPrimitive()) {
                JsonObject parsedHdr = tryParseJsonObject(outHeaderTarget.get("header").getAsString());
                if (parsedHdr != null) hdr = parsedHdr;
            }
            if (extraHeaderJson != null) {
                for (Map.Entry<String, JsonElement> e : extraHeaderJson.entrySet()) {
                    if (e.getValue() != null && e.getValue().isJsonPrimitive() && !hdr.has(e.getKey())) {
                        hdr.addProperty(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
            if (!extraUa.isEmpty() && !hdr.has("User-Agent")) hdr.addProperty("User-Agent", extraUa);
            if (!extraCookie.isEmpty() && !hdr.has("Cookie")) hdr.addProperty("Cookie", extraCookie);
            if (!extraReferer.isEmpty() && !hdr.has("Referer")) hdr.addProperty("Referer", extraReferer);
            outHeaderTarget.add("header", hdr);
        }
        System.err.println("[LocalProxyUnwrap] Unwrapped 127.0.0.1:" + port + path + " -> " + innerUrl.substring(0, Math.min(80, innerUrl.length())));
        return innerUrl;
    }

    private static String unwrapDeadLocalProxyPlay(String rawPlay) {
        try {
            JsonObject playObj = tryParseJsonObject(rawPlay);
            if (playObj == null || !playObj.has("url") || playObj.get("url").isJsonNull()) {
                return rawPlay;
            }
            JsonElement urlEl = playObj.get("url");
            if (urlEl.isJsonArray()) {
                JsonArray arr = urlEl.getAsJsonArray();
                JsonObject out = playObj.deepCopy();
                JsonArray outArr = new JsonArray();
                boolean changed = false;
                for (JsonElement item : arr) {
                    if (item != null && item.isJsonPrimitive()) {
                        String rew = unwrapSingleLocalProxyUrl(item.getAsString(), out);
                        if (rew != null) {
                            outArr.add(rew);
                            changed = true;
                            continue;
                        }
                    }
                    outArr.add(item);
                }
                if (!changed) {
                    return rawPlay;
                }
                out.add("url", outArr);
                return out.toString();
            }
            if (!urlEl.isJsonPrimitive()) {
                return rawPlay;
            }
            JsonObject out = playObj.deepCopy();
            String rew = unwrapSingleLocalProxyUrl(urlEl.getAsString(), out);
            if (rew == null) {
                return rawPlay;
            }
            out.addProperty("url", rew);
            return out.toString();
        } catch (Throwable t) {
            System.err.println("[LocalProxyUnwrap] error: " + t.getMessage());
            return rawPlay;
        }
    }

    private static String maybeFallbackQuarkDirectPlay(String rawPlay, String flag, String id) {
        try {
            String qCookie = lastQuarkCookie != null ? lastQuarkCookie : "";
            if (qCookie.isEmpty()) {
                qCookie = new Application().getSharedPreferences("spUtils", 0).getString("quark_ck", "");
                if (qCookie == null) qCookie = "";
            }
            if (qCookie.isEmpty()) {
                return rawPlay;
            }
            JsonObject playObj = tryParseJsonObject(rawPlay);
            String curUrl = extractPlayUrlString(playObj);
            boolean dead6677 = curUrl.startsWith("http://127.0.0.1:6677/");
            boolean emptyUrl = curUrl.isEmpty();
            if (!dead6677 && !emptyUrl) {
                return rawPlay;
            }
            JsonObject idObj = tryParseJsonObject(id);
            if (idObj == null) {
                return rawPlay;
            }
            String lowerFlag = flag == null ? "" : flag.toLowerCase();
            String idFlag = idObj.has("flag") && !idObj.get("flag").isJsonNull()
                    ? idObj.get("flag").getAsString().toLowerCase()
                    : "";
            String combinedFlag = lowerFlag + " " + idFlag;
            if (combinedFlag.contains("优汐") || combinedFlag.contains("uc")
                    || combinedFlag.contains("阿里") || combinedFlag.contains("阿狸") || combinedFlag.contains("ali")
                    || combinedFlag.contains("百度") || combinedFlag.contains("嘟嘟") || combinedFlag.contains("baidu")
                    || combinedFlag.contains("115") || combinedFlag.contains("123")
                    || combinedFlag.contains("迅雷") || combinedFlag.contains("天翼") || combinedFlag.contains("移动")) {
                return rawPlay;
            }
            String sId = idObj.has("sId") ? idObj.get("sId").getAsString() : "";
            String sToken = idObj.has("sToken") ? idObj.get("sToken").getAsString() : "";
            String fid = idObj.has("fid") ? idObj.get("fid").getAsString() : "";
            String shareFidToken = idObj.has("share_fid_token") ? idObj.get("share_fid_token").getAsString() : "";
            if (sId.isEmpty() || sToken.isEmpty() || fid.isEmpty() || shareFidToken.isEmpty()) {
                return rawPlay;
            }
            String[] resolvedDirect = resolveQuarkShareDirectUrl(sId, sToken, fid, shareFidToken, qCookie);
            if (resolvedDirect == null || resolvedDirect.length < 2 || resolvedDirect[0] == null || resolvedDirect[0].isEmpty()) {
                return rawPlay;
            }
            String directUrl = resolvedDirect[0];
            String mergedCookie = (resolvedDirect[1] != null && !resolvedDirect[1].isEmpty()) ? resolvedDirect[1] : qCookie;
            lastQuarkCookie = mergedCookie;
            JsonObject out = playObj != null ? playObj.deepCopy() : new JsonObject();
            out.remove("errMsg");
            out.remove("msg");
            out.addProperty("parse", 0);
            out.addProperty("jx", 0);
            out.addProperty("url", directUrl);
            JsonObject hdr = new JsonObject();
            hdr.addProperty("Cookie", mergedCookie);
            hdr.addProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch");
            hdr.addProperty("Referer", "https://pan.quark.cn/");
            out.add("header", hdr);
            System.err.println("[QuarkDirect] Resolved direct 4K stream URL len=" + directUrl.length() + " for flag=" + flag);
            return out.toString();
        } catch (Throwable t) {
            System.err.println("[QuarkDirect] fallback error: " + t.getMessage());
            return rawPlay;
        }
    }

    private static Map<String, String> parseCookieMap(String cookie) {
        Map<String, String> jar = new LinkedHashMap<>();
        if (cookie == null || cookie.isEmpty()) {
            return jar;
        }
        for (String part : cookie.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                String k = part.substring(0, eq).trim();
                String v = part.substring(eq + 1).trim();
                if (!k.isEmpty()) {
                    jar.put(k, v);
                }
            }
        }
        return jar;
    }

    private static String formatCookieMap(Map<String, String> jar) {
        if (jar == null || jar.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (e.getKey() == null || e.getKey().isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(e.getKey()).append('=').append(e.getValue() == null ? "" : e.getValue());
        }
        return sb.toString();
    }

    private static void mergeSetCookies(Map<String, String> jar, java.net.HttpURLConnection conn) {
        if (jar == null || conn == null) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : conn.getHeaderFields().entrySet()) {
            if (entry.getKey() == null || !"set-cookie".equalsIgnoreCase(entry.getKey()) || entry.getValue() == null) {
                continue;
            }
            for (String sc : entry.getValue()) {
                if (sc == null || sc.isEmpty()) {
                    continue;
                }
                int semi = sc.indexOf(';');
                String pair = semi >= 0 ? sc.substring(0, semi) : sc;
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    String k = pair.substring(0, eq).trim();
                    String v = pair.substring(eq + 1).trim();
                    if (!k.isEmpty()) {
                        jar.put(k, v);
                    }
                }
            }
        }
    }

    private static String quarkHttpJson(String method, String urlStr, Map<String, String> cookieJar, String jsonBody) throws IOException {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Cookie", formatCookieMap(cookieJar));
        conn.setRequestProperty("Referer", "https://pan.quark.cn/");
        conn.setRequestProperty("Origin", "https://pan.quark.cn");
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch");
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
        }
        InputStream is = conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream();
        mergeSetCookies(cookieJar, conn);
        return is != null ? readAll(is) : "";
    }

    private static String[] resolveQuarkShareDirectUrl(
            String pwdId,
            String stoken,
            String fid,
            String shareFidToken,
            String cookie
    ) throws Exception {
        Map<String, String> cookieJar = parseCookieMap(cookie);
        // 1) Save shared file to root (pdir_fid = "0")
        JsonObject saveReq = new JsonObject();
        saveReq.addProperty("pwd_id", pwdId);
        saveReq.addProperty("stoken", stoken);
        JsonArray fidList = new JsonArray();
        fidList.add(fid);
        saveReq.add("fid_list", fidList);
        JsonArray tokList = new JsonArray();
        tokList.add(shareFidToken);
        saveReq.add("fid_token_list", tokList);
        saveReq.addProperty("to_pdir_fid", "0");

        String saveRaw = quarkHttpJson(
                "POST",
                "https://drive-pc.quark.cn/1/clouddrive/share/sharepage/save?pr=ucpro&fr=pc&uc_param_str=",
                cookieJar,
                saveReq.toString()
        );
        JsonObject saveObj = tryParseJsonObject(saveRaw);
        if (saveObj == null || !saveObj.has("data") || !saveObj.get("data").isJsonObject()) {
            System.err.println("[QuarkDirect] save failed: " + (saveRaw.length() > 240 ? saveRaw.substring(0, 240) : saveRaw));
            return null;
        }
        String taskId = saveObj.getAsJsonObject("data").has("task_id")
                ? saveObj.getAsJsonObject("data").get("task_id").getAsString()
                : "";
        if (taskId.isEmpty()) {
            return null;
        }

        // 2) Poll save task for saved fid
        String savedFid = "";
        for (int i = 0; i < 12; i++) {
            String taskRaw = quarkHttpJson(
                    "GET",
                    "https://drive-pc.quark.cn/1/clouddrive/task?pr=ucpro&fr=pc&uc_param_str=&task_id=" + taskId + "&retry_index=" + i,
                    cookieJar,
                    null
            );
            JsonObject taskObj = tryParseJsonObject(taskRaw);
            if (taskObj != null && taskObj.has("data") && taskObj.get("data").isJsonObject()) {
                JsonObject td = taskObj.getAsJsonObject("data");
                int st = td.has("status") ? td.get("status").getAsInt() : 0;
                if (st == 2 && td.has("save_as") && td.get("save_as").isJsonObject()) {
                    JsonObject sa = td.getAsJsonObject("save_as");
                    if (sa.has("save_as_top_fids") && sa.get("save_as_top_fids").isJsonArray()
                            && sa.getAsJsonArray("save_as_top_fids").size() > 0) {
                        savedFid = sa.getAsJsonArray("save_as_top_fids").get(0).getAsString();
                        break;
                    }
                }
            }
            Thread.sleep(250);
        }
        if (savedFid.isEmpty()) {
            System.err.println("[QuarkDirect] poll task timed out for taskId=" + taskId);
            return null;
        }

        // 3) Request direct download URL for savedFid (retry once on 21001 index propagation lag)
        JsonObject dlReq = new JsonObject();
        JsonArray fids = new JsonArray();
        fids.add(savedFid);
        dlReq.add("fids", fids);
        String dlRaw = quarkHttpJson(
                "POST",
                "https://drive-pc.quark.cn/1/clouddrive/file/download?pr=ucpro&fr=pc&uc_param_str=",
                cookieJar,
                dlReq.toString()
        );
        if (dlRaw.contains("21001")) {
            Thread.sleep(400);
            dlRaw = quarkHttpJson(
                    "POST",
                    "https://drive-pc.quark.cn/1/clouddrive/file/download?pr=ucpro&fr=pc&uc_param_str=",
                    cookieJar,
                    dlReq.toString()
            );
        }
        JsonObject dlObj = tryParseJsonObject(dlRaw);
        String directUrl = "";
        if (dlObj != null && dlObj.has("data") && dlObj.get("data").isJsonArray()
                && dlObj.getAsJsonArray("data").size() > 0) {
            JsonObject item = dlObj.getAsJsonArray("data").get(0).getAsJsonObject();
            if (item.has("download_url") && !item.get("download_url").isJsonNull()) {
                directUrl = item.get("download_url").getAsString();
            }
        }

        if (directUrl.isEmpty()) {
            System.err.println("[QuarkDirect] download failed: " + (dlRaw.length() > 240 ? dlRaw.substring(0, 240) : dlRaw));
        }
        final String cleanupFid = savedFid;
        final Map<String, String> cleanupJar = new LinkedHashMap<>(cookieJar);
        new Thread(() -> {
            try {
                Thread.sleep(120000);
                JsonObject delReq = new JsonObject();
                delReq.addProperty("action_type", 2);
                JsonArray fl = new JsonArray();
                fl.add(cleanupFid);
                delReq.add("filelist", fl);
                delReq.add("exclude_fids", new JsonArray());
                quarkHttpJson(
                        "POST",
                        "https://drive-pc.quark.cn/1/clouddrive/file/delete?pr=ucpro&fr=pc&uc_param_str=",
                        cleanupJar,
                        delReq.toString()
                );
            } catch (Throwable ignored) {
            }
        }, "quark-tmp-cleanup").start();

        return directUrl.isEmpty() ? null : new String[]{directUrl, formatCookieMap(cookieJar)};
    }

    private static volatile String cachedBaiduRawKey = "";
    private static volatile String cachedBaiduMergedCookie = "";
    private static volatile String cachedBaiduBdsToken = "";
    private static volatile int cachedBaiduVipType = 0;
    private static volatile long cachedBaiduAtMs = 0L;

    private static volatile String cachedUcMemberKey = "";
    private static volatile boolean cachedUcIsVip = false;
    private static volatile long cachedUcMemberAtMs = 0L;

    private static final String UC_PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) uc-cloud-drive/1.8.5 Chrome/100.0.4896.160 Electron/18.3.5.16-b62cf9c50d Safari/537.36 Channel/ucpan_other_ch";
    private static volatile String cachedUcUt = "";
    private static volatile long cachedUcUtAtMs = 0L;

    private static final String UCTV_API = "https://open-api-drive.uc.cn";
    private static final String UCTV_CLIENT_ID = "5acf882d27b74502b7040b0c65519aa7";
    private static final String UCTV_SIGN_KEY = "l3srvtd7p42l0d0x1u8d7yc8ye9kki4d";

    private static String getJsonStr(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        try {
            return obj.get(key).getAsString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Fast-path direct stream resolver for Fantaiying cloud episode JSONs (Quark / UC / Baidu).
     * Avoids Fantaiying's Android-only native F/W proxy binary (`chmod` fails on Windows and hangs/errors)
     * and supports all route variants (夸父原/智/无限, 优汐原/智/无限, 嘟嘟无限/原).
     */
    private static String readPizazzCachedStoken(Spider spider, boolean isUc, String pwdId) {
        if (spider == null || pwdId == null || pwdId.isEmpty()) return "";
        ClassLoader cl = spider.getClass().getClassLoader();
        if (cl == null) return "";
        String[] candidates = isUc
                ? new String[]{"com.github.catvod.spider.merge.b.B"}
                : new String[]{"com.github.catvod.spider.merge.b.w"};
        for (String clsName : candidates) {
            try {
                Class<?> cls = Class.forName(clsName, false, cl);
                Object inst = null;
                for (Method m : cls.getDeclaredMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                            && m.getParameterCount() == 0
                            && m.getReturnType() == cls) {
                        m.setAccessible(true);
                        inst = m.invoke(null);
                        break;
                    }
                }
                if (inst == null) continue;
                java.lang.reflect.Field f = cls.getDeclaredField("tokenMap");
                f.setAccessible(true);
                Object mapObj = f.get(inst);
                if (mapObj instanceof Map) {
                    Object val = ((Map<?, ?>) mapObj).get(pwdId);
                    if (val != null && !val.toString().trim().isEmpty()) {
                        return val.toString().trim();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static String findShareFidToken(boolean isUc, String pwdId, String stoken, String targetFid, Map<String, String> jar) {
        if (pwdId == null || pwdId.isEmpty() || stoken == null || stoken.isEmpty() || targetFid == null || targetFid.isEmpty()) {
            return "";
        }
        try {
            java.util.ArrayDeque<String> dirs = new java.util.ArrayDeque<>();
            dirs.add("0");
            int visited = 0;
            while (!dirs.isEmpty() && visited < 12) {
                String pdir = dirs.poll();
                visited++;
                String base = isUc
                        ? "https://pc-api.uc.cn/1/clouddrive/share/sharepage/detail?pr=UCBrowser&fr=pc"
                        : "https://drive-pc.quark.cn/1/clouddrive/share/sharepage/detail?pr=ucpro&fr=pc&uc_param_str=";
                String url = base
                        + "&pwd_id=" + java.net.URLEncoder.encode(pwdId, StandardCharsets.UTF_8)
                        + "&stoken=" + java.net.URLEncoder.encode(stoken, StandardCharsets.UTF_8)
                        + "&pdir_fid=" + java.net.URLEncoder.encode(pdir, StandardCharsets.UTF_8)
                        + "&force=0&_page=1&_size=100&_fetch_banner=0&_fetch_share=0&_fetch_total=1&_sort=file_type:asc,updated_at:desc";
                String raw = isUc ? ucHttpJson("GET", url, jar, null) : quarkHttpJson("GET", url, jar, null);
                JsonObject obj = tryParseJsonObject(raw);
                if (obj == null || !obj.has("data") || !obj.get("data").isJsonObject()) continue;
                JsonObject d = obj.getAsJsonObject("data");
                if (!d.has("list") || !d.get("list").isJsonArray()) continue;
                for (JsonElement el : d.getAsJsonArray("list")) {
                    if (el == null || !el.isJsonObject()) continue;
                    JsonObject item = el.getAsJsonObject();
                    String fid = getJsonStr(item, "fid");
                    if (targetFid.equals(fid)) {
                        String tok = getJsonStr(item, "share_fid_token");
                        if (!tok.isEmpty()) {
                            return tok;
                        }
                    }
                    boolean isDir = item.has("dir") && item.get("dir").isJsonPrimitive() && item.get("dir").getAsBoolean();
                    if (isDir && !fid.isEmpty() && dirs.size() < 12) {
                        dirs.add(fid);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String fetchShareStoken(boolean isUc, String pwdId, String passcode, String cookie) {
        try {
            Map<String, String> jar = parseCookieMap(cookie);
            JsonObject req = new JsonObject();
            req.addProperty("pwd_id", pwdId);
            req.addProperty("passcode", passcode == null ? "" : passcode);
            String url = isUc
                    ? "https://pc-api.uc.cn/1/clouddrive/share/sharepage/token?pr=UCBrowser&fr=pc"
                    : "https://drive-pc.quark.cn/1/clouddrive/share/sharepage/token?pr=ucpro&fr=pc&uc_param_str=";
            String raw = isUc
                    ? ucHttpJson("POST", url, jar, req.toString())
                    : quarkHttpJson("POST", url, jar, req.toString());
            JsonObject obj = tryParseJsonObject(raw);
            if (obj != null && obj.has("data") && obj.get("data").isJsonObject()) {
                return getJsonStr(obj.getAsJsonObject("data"), "stoken");
            }
        } catch (Throwable t) {
            System.err.println("[CloudDirect] fetchShareStoken(" + (isUc ? "uc" : "quark") + ") error: " + t.getMessage());
        }
        return "";
    }

    private static String[] extractPizazzBaiduShareMeta(Spider spider, String fsId) {
        if (spider == null) return null;
        ClassLoader cl = spider.getClass().getClassLoader();
        if (cl == null) return null;
        // Pizazz (潇洒 / easy) stores per-share metadata in static maps on com.github.catvod.spider.merge.b.j:
        //   shareFsIdMap: Map<shareId, List<Long>>
        //   ukMap:        Map<shareId, uk>
        //   bdclndMap:    Map<shareId, bdclnd>
        String[] candidates = {"com.github.catvod.spider.merge.b.j"};
        for (String clsName : candidates) {
            try {
                Class<?> cls = Class.forName(clsName, false, cl);
                if (fsId != null && !fsId.isEmpty()) {
                    try {
                        java.lang.reflect.Field fShareMap = cls.getDeclaredField("shareFsIdMap");
                        fShareMap.setAccessible(true);
                        Object rawShareMap = fShareMap.get(null);
                        if (rawShareMap instanceof Map) {
                            String matchedShareId = "";
                            for (Map.Entry<?, ?> entry : ((Map<?, ?>) rawShareMap).entrySet()) {
                                Object val = entry.getValue();
                                if (val instanceof List) {
                                    for (Object item : (List<?>) val) {
                                        if (item != null && fsId.equals(item.toString().trim())) {
                                            matchedShareId = entry.getKey() != null ? entry.getKey().toString().trim() : "";
                                            break;
                                        }
                                    }
                                }
                                if (!matchedShareId.isEmpty()) break;
                            }
                            if (!matchedShareId.isEmpty()) {
                                String uk = "";
                                String bdclnd = "";
                                try {
                                    java.lang.reflect.Field fUk = cls.getDeclaredField("ukMap");
                                    fUk.setAccessible(true);
                                    Object rawUk = fUk.get(null);
                                    if (rawUk instanceof Map) {
                                        Object u = ((Map<?, ?>) rawUk).get(matchedShareId);
                                        if (u != null) uk = u.toString().trim();
                                    }
                                } catch (Throwable ignored) {
                                }
                                try {
                                    java.lang.reflect.Field fBd = cls.getDeclaredField("bdclndMap");
                                    fBd.setAccessible(true);
                                    Object rawBd = fBd.get(null);
                                    if (rawBd instanceof Map) {
                                        Object b = ((Map<?, ?>) rawBd).get(matchedShareId);
                                        if (b != null) bdclnd = b.toString().trim();
                                    }
                                } catch (Throwable ignored) {
                                }
                                if (!uk.isEmpty()) {
                                    return new String[]{matchedShareId, uk, "", bdclnd};
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
                Object inst = null;
                for (Method m : cls.getDeclaredMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                            && m.getParameterCount() == 0
                            && m.getReturnType() == cls) {
                        m.setAccessible(true);
                        inst = m.invoke(null);
                        break;
                    }
                }
                if (inst == null) continue;
                String shareId = readStringField(inst, "shareIdLong");
                String uk = readStringField(inst, "uk");
                String randsk = readStringField(inst, "randsk");
                String surl = readStringField(inst, "b");
                if (shareId.isEmpty() || uk.isEmpty()) {
                    try {
                        java.lang.reflect.Field fc = cls.getDeclaredField("c");
                        fc.setAccessible(true);
                        Object rawC = fc.get(inst);
                        if (rawC instanceof Map) {
                            Map<?, ?> cm = (Map<?, ?>) rawC;
                            if (shareId.isEmpty() && cm.get("shareid") != null) shareId = cm.get("shareid").toString().trim();
                            if (uk.isEmpty() && cm.get("uk") != null) uk = cm.get("uk").toString().trim();
                            if (randsk.isEmpty() && cm.get("randsk") != null) randsk = cm.get("randsk").toString().trim();
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (!shareId.isEmpty() && !uk.isEmpty()) {
                    return new String[]{shareId, uk, surl, randsk};
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String readStringField(Object obj, String fieldName) {
        try {
            java.lang.reflect.Field f = obj.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            Object v = f.get(obj);
            return v != null ? v.toString().trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String tryFastDirectCloudPlay(Spider spider, String flag, String id) {
        try {
            if (id == null || id.trim().isEmpty()) {
                return null;
            }
            String trimmedId = id.trim();
            String lowerFlag = flag == null ? "" : flag.toLowerCase();

            // A) Pizazz (潇洒 / easy) non-JSON format:
            //    Quark / UC: "<name>__<fid>+<pwdId>+<shareFidToken>[+<passcode>]" (or "<fid>+<pwdId>+<shareFidToken>")
            //    Baidu:      "<name>__<fsIdDigits>"
            if (!trimmedId.startsWith("{")) {
                String payload = trimmedId.contains("__")
                        ? trimmedId.substring(trimmedId.lastIndexOf("__") + 2).trim()
                        : trimmedId;
                boolean isUc = lowerFlag.contains("uc") || lowerFlag.contains("优汐");
                boolean isQuark = lowerFlag.contains("夸克") || lowerFlag.contains("夸父") || lowerFlag.contains("quark");
                boolean isBaidu = lowerFlag.contains("百度") || lowerFlag.contains("千度") || lowerFlag.contains("嘟嘟") || lowerFlag.contains("baidu");

                if ((isQuark || isUc) && payload.contains("+")) {
                    String[] parts = payload.split("\\+");
                    if (parts.length >= 3) {
                        String fid = parts[0].trim();
                        String pwdId = parts[1].trim();
                        String shareFidToken = parts[2].trim();
                        String passcode = parts.length >= 4 ? parts[3].trim() : "";
                        if (!fid.isEmpty() && !pwdId.isEmpty() && !shareFidToken.isEmpty()) {
                            if (isUc) {
                                String ucCookie = lastUcCookie != null ? lastUcCookie : "";
                                if (ucCookie.isEmpty()) {
                                    ucCookie = new Application().getSharedPreferences("spUtils", 0).getString("uc_ck", "");
                                    if (ucCookie == null) ucCookie = "";
                                }
                                if (!ucCookie.isEmpty()) {
                                    String stoken = readPizazzCachedStoken(spider, true, pwdId);
                                    String useFidToken = shareFidToken;
                                    String[] resolved = null;
                                    if (!stoken.isEmpty()) {
                                        resolved = resolveUcShareDirectUrl(pwdId, stoken, fid, useFidToken, ucCookie);
                                    }
                                    if (resolved == null || resolved.length < 2 || resolved[0] == null || resolved[0].isEmpty()) {
                                        String freshStoken = fetchShareStoken(true, pwdId, passcode, ucCookie);
                                        if (!freshStoken.isEmpty()) {
                                            String freshFidTok = findShareFidToken(true, pwdId, freshStoken, fid, parseCookieMap(ucCookie));
                                            if (!freshFidTok.isEmpty()) {
                                                useFidToken = freshFidTok;
                                            }
                                            resolved = resolveUcShareDirectUrl(pwdId, freshStoken, fid, useFidToken, ucCookie);
                                        }
                                    }
                                    if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                                        String mergedCookie = (resolved[1] != null && !resolved[1].isEmpty()) ? resolved[1] : ucCookie;
                                        lastUcCookie = mergedCookie;
                                        String streamMode = resolved.length >= 3 && resolved[2] != null ? resolved[2] : "pc";
                                        JsonObject out = new JsonObject();
                                        out.addProperty("parse", 0);
                                        out.addProperty("jx", 0);
                                        JsonObject hdr = new JsonObject();
                                        if ("uctv".equals(streamMode)) {
                                            out.addProperty("url", resolved[0]);
                                            hdr.addProperty("User-Agent", "Mozilla/5.0 (Linux; U; Android 11; zh-cn; M2004J7AC Build/RKQ1.200826.002) AppleWebKit/533.1 (KHTML, like Gecko) Mobile Safari/533.1");
                                        } else {
                                            String proxiedUrl = registerRangeProxySession(resolved[0], mergedCookie, "https://drive.uc.cn/", UC_PC_UA);
                                            if (proxiedUrl != null && !proxiedUrl.isEmpty()) {
                                                out.addProperty("url", proxiedUrl);
                                            } else {
                                                out.addProperty("url", resolved[0]);
                                                hdr.addProperty("Cookie", mergedCookie);
                                                hdr.addProperty("User-Agent", UC_PC_UA);
                                                hdr.addProperty("Referer", "https://drive.uc.cn/");
                                            }
                                        }
                                        out.add("header", hdr);
                                        System.err.println("[UcDirect/Pizazz] Resolved (" + streamMode + ") for flag=" + flag);
                                        return out.toString();
                                    }
                                }
                            } else if (isQuark) {
                                String qCookie = lastQuarkCookie != null ? lastQuarkCookie : "";
                                if (qCookie.isEmpty()) {
                                    qCookie = new Application().getSharedPreferences("spUtils", 0).getString("quark_ck", "");
                                    if (qCookie == null) qCookie = "";
                                }
                                if (!qCookie.isEmpty()) {
                                    String stoken = readPizazzCachedStoken(spider, false, pwdId);
                                    String useFidToken = shareFidToken;
                                    String[] resolved = null;
                                    if (!stoken.isEmpty()) {
                                        resolved = resolveQuarkShareDirectUrl(pwdId, stoken, fid, useFidToken, qCookie);
                                    }
                                    if (resolved == null || resolved.length < 2 || resolved[0] == null || resolved[0].isEmpty()) {
                                        String freshStoken = fetchShareStoken(false, pwdId, passcode, qCookie);
                                        if (!freshStoken.isEmpty()) {
                                            String freshFidTok = findShareFidToken(false, pwdId, freshStoken, fid, parseCookieMap(qCookie));
                                            if (!freshFidTok.isEmpty()) {
                                                useFidToken = freshFidTok;
                                            }
                                            resolved = resolveQuarkShareDirectUrl(pwdId, freshStoken, fid, useFidToken, qCookie);
                                        }
                                    }
                                    if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                                        String mergedCookie = (resolved[1] != null && !resolved[1].isEmpty()) ? resolved[1] : qCookie;
                                        lastQuarkCookie = mergedCookie;
                                        JsonObject out = new JsonObject();
                                        out.addProperty("parse", 0);
                                        out.addProperty("jx", 0);
                                        out.addProperty("url", resolved[0]);
                                        JsonObject hdr = new JsonObject();
                                        hdr.addProperty("Cookie", mergedCookie);
                                        hdr.addProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch");
                                        hdr.addProperty("Referer", "https://pan.quark.cn/");
                                        out.add("header", hdr);
                                        System.err.println("[QuarkDirect/Pizazz] Resolved direct stream for flag=" + flag);
                                        return out.toString();
                                    }
                                }
                            }
                        }
                    }
                } else if (isBaidu && payload.matches("\\d{6,}")) {
                    String bdCookie = lastBaiduCookie != null ? lastBaiduCookie : "";
                    String[] meta = !bdCookie.isEmpty() ? extractPizazzBaiduShareMeta(spider, payload) : null;
                    if (meta != null && meta.length >= 4) {
                        String[] resolved = resolveBaiduShareDirectUrl(meta[0], meta[1], meta[2], payload, meta[3], bdCookie);
                        if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                            String bdMode = resolved.length >= 3 && resolved[2] != null ? resolved[2] : "pcs";
                            JsonObject out = new JsonObject();
                            out.addProperty("parse", 0);
                            out.addProperty("jx", 0);
                            out.addProperty("url", resolved[0]);
                            JsonObject hdr = new JsonObject();
                            if ("m3u8".equals(bdMode)) {
                                hdr.addProperty("User-Agent", "netdisk;13.35.7;");
                            } else {
                                hdr.addProperty("Cookie", resolved[1]);
                                hdr.addProperty("User-Agent", "netdisk;P2SP;3.0.10.22");
                                hdr.addProperty("Referer", "https://pan.baidu.com/");
                            }
                            out.add("header", hdr);
                            System.err.println("[BaiduDirect/Pizazz] Resolved (" + bdMode + ") for flag=" + flag);
                            return out.toString();
                        }
                    }
                }
                return null;
            }

            // B) Fantaiying JSON format ("{...}")
            JsonObject idObj = tryParseJsonObject(trimmedId);
            if (idObj == null) {
                return null;
            }
            String idFlag = getJsonStr(idObj, "flag").toLowerCase();
            String combined = lowerFlag + " " + idFlag;

            // 1) UC (优汐原 / 优汐智 / 优汐无限 / 优汐盘)
            boolean isUc = combined.contains("优汐") || combined.contains("uc");
            if (isUc) {
                String ucCookie = lastUcCookie != null ? lastUcCookie : "";
                if (ucCookie.isEmpty()) {
                    ucCookie = new Application().getSharedPreferences("spUtils", 0).getString("uc_ck", "");
                    if (ucCookie == null) ucCookie = "";
                }
                String sId = getJsonStr(idObj, "sId");
                String sToken = getJsonStr(idObj, "sToken");
                String fid = getJsonStr(idObj, "fid");
                String shareFidToken = getJsonStr(idObj, "share_fid_token");
                if (!ucCookie.isEmpty() && !sId.isEmpty() && !sToken.isEmpty() && !fid.isEmpty() && !shareFidToken.isEmpty()) {
                    String[] resolved = resolveUcShareDirectUrl(sId, sToken, fid, shareFidToken, ucCookie);
                    if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                        String mergedCookie = (resolved[1] != null && !resolved[1].isEmpty()) ? resolved[1] : ucCookie;
                        lastUcCookie = mergedCookie;
                        String streamMode = resolved.length >= 3 && resolved[2] != null ? resolved[2] : "pc";
                        JsonObject out = new JsonObject();
                        out.addProperty("parse", 0);
                        out.addProperty("jx", 0);
                        JsonObject hdr = new JsonObject();
                        if ("uctv".equals(streamMode)) {
                            out.addProperty("url", resolved[0]);
                            hdr.addProperty("User-Agent", "Mozilla/5.0 (Linux; U; Android 11; zh-cn; M2004J7AC Build/RKQ1.200826.002) AppleWebKit/533.1 (KHTML, like Gecko) Mobile Safari/533.1");
                        } else {
                            String proxiedUrl = registerRangeProxySession(resolved[0], mergedCookie, "https://drive.uc.cn/", UC_PC_UA);
                            if (proxiedUrl != null && !proxiedUrl.isEmpty()) {
                                out.addProperty("url", proxiedUrl);
                            } else {
                                out.addProperty("url", resolved[0]);
                                hdr.addProperty("Cookie", mergedCookie);
                                hdr.addProperty("User-Agent", UC_PC_UA);
                                hdr.addProperty("Referer", "https://drive.uc.cn/");
                            }
                        }
                        out.add("header", hdr);
                        System.err.println("[UcDirect] Resolved (" + streamMode + ") stream URL len=" + resolved[0].length() + " for flag=" + flag);
                        return out.toString();
                    }
                }
                return null;
            }

            // 2) Baidu (嘟嘟无限 / 嘟嘟原 / 嘟嘟盘 / 百度)
            boolean isBaidu = combined.contains("嘟嘟") || combined.contains("百度") || combined.contains("baidu");
            if (isBaidu) {
                String bdCookie = lastBaiduCookie != null ? lastBaiduCookie : "";
                String shareId = getJsonStr(idObj, "share_id");
                String uk = getJsonStr(idObj, "uk");
                String surl = getJsonStr(idObj, "surl");
                String fsId = getJsonStr(idObj, "fs_id");
                String seKey = getJsonStr(idObj, "seKey");
                if (!bdCookie.isEmpty() && !shareId.isEmpty() && !uk.isEmpty() && !fsId.isEmpty()) {
                    String[] resolved = resolveBaiduShareDirectUrl(shareId, uk, surl, fsId, seKey, bdCookie);
                    if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                        String bdMode = resolved.length >= 3 && resolved[2] != null ? resolved[2] : "pcs";
                        JsonObject out = new JsonObject();
                        out.addProperty("parse", 0);
                        out.addProperty("jx", 0);
                        out.addProperty("url", resolved[0]);
                        JsonObject hdr = new JsonObject();
                        if ("m3u8".equals(bdMode)) {
                            hdr.addProperty("User-Agent", "netdisk;13.35.7;");
                        } else {
                            hdr.addProperty("Cookie", resolved[1]);
                            hdr.addProperty("User-Agent", "netdisk;P2SP;3.0.10.22");
                            hdr.addProperty("Referer", "https://pan.baidu.com/");
                        }
                        out.add("header", hdr);
                        System.err.println("[BaiduDirect] Resolved (" + bdMode + ") stream URL len=" + resolved[0].length() + " for flag=" + flag);
                        return out.toString();
                    }
                }
                return null;
            }

            // 3) Quark (夸父原 / 夸父智 / 夸父无限 / 夸父盘)
            boolean isQuark = combined.contains("夸父") || combined.contains("夸克") || combined.contains("quark");
            if (isQuark) {
                String qCookie = lastQuarkCookie != null ? lastQuarkCookie : "";
                if (qCookie.isEmpty()) {
                    qCookie = new Application().getSharedPreferences("spUtils", 0).getString("quark_ck", "");
                    if (qCookie == null) qCookie = "";
                }
                String sId = getJsonStr(idObj, "sId");
                String sToken = getJsonStr(idObj, "sToken");
                String fid = getJsonStr(idObj, "fid");
                String shareFidToken = getJsonStr(idObj, "share_fid_token");
                if (!qCookie.isEmpty() && !sId.isEmpty() && !sToken.isEmpty() && !fid.isEmpty() && !shareFidToken.isEmpty()) {
                    String[] resolved = resolveQuarkShareDirectUrl(sId, sToken, fid, shareFidToken, qCookie);
                    if (resolved != null && resolved.length >= 2 && resolved[0] != null && !resolved[0].isEmpty()) {
                        String mergedCookie = (resolved[1] != null && !resolved[1].isEmpty()) ? resolved[1] : qCookie;
                        lastQuarkCookie = mergedCookie;
                        JsonObject out = new JsonObject();
                        out.addProperty("parse", 0);
                        out.addProperty("jx", 0);
                        out.addProperty("url", resolved[0]);
                        JsonObject hdr = new JsonObject();
                        hdr.addProperty("Cookie", mergedCookie);
                        hdr.addProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch");
                        hdr.addProperty("Referer", "https://pan.quark.cn/");
                        out.add("header", hdr);
                        System.err.println("[QuarkDirect] Fast-path resolved direct stream URL len=" + resolved[0].length() + " for flag=" + flag);
                        return out.toString();
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[CloudDirect] fast-path error for flag=" + flag + ": " + t.getMessage());
        }
        return null;
    }

    private static String ucHttpJson(String method, String urlStr, Map<String, String> cookieJar, String jsonBody) throws IOException {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Cookie", formatCookieMap(cookieJar));
        conn.setRequestProperty("Referer", "https://drive.uc.cn/");
        conn.setRequestProperty("Origin", "https://drive.uc.cn");
        conn.setRequestProperty("User-Agent", UC_PC_UA);
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
        }
        InputStream is = conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream();
        mergeSetCookies(cookieJar, conn);
        return is != null ? readAll(is) : "";
    }

    private static String[] resolveUcShareDirectUrl(
            String pwdId,
            String stoken,
            String fid,
            String shareFidToken,
            String cookie
    ) throws Exception {
        Map<String, String> cookieJar = parseCookieMap(cookie);
        JsonObject saveReq = new JsonObject();
        saveReq.addProperty("pwd_id", pwdId);
        saveReq.addProperty("stoken", stoken);
        JsonArray fidList = new JsonArray();
        fidList.add(fid);
        saveReq.add("fid_list", fidList);
        JsonArray tokList = new JsonArray();
        tokList.add(shareFidToken);
        saveReq.add("fid_token_list", tokList);
        saveReq.addProperty("to_pdir_fid", "0");

        String saveRaw = ucHttpJson(
                "POST",
                "https://pc-api.uc.cn/1/clouddrive/share/sharepage/save?pr=UCBrowser&fr=pc&uc_param_str=",
                cookieJar,
                saveReq.toString()
        );
        JsonObject saveObj = tryParseJsonObject(saveRaw);
        if (saveObj == null || !saveObj.has("data") || !saveObj.get("data").isJsonObject()) {
            System.err.println("[UcDirect] save failed: " + (saveRaw.length() > 240 ? saveRaw.substring(0, 240) : saveRaw));
            return null;
        }
        String taskId = getJsonStr(saveObj.getAsJsonObject("data"), "task_id");
        if (taskId.isEmpty()) {
            return null;
        }

        String savedFid = "";
        for (int i = 0; i < 12; i++) {
            String taskRaw = ucHttpJson(
                    "GET",
                    "https://pc-api.uc.cn/1/clouddrive/task?pr=UCBrowser&fr=pc&uc_param_str=&task_id=" + taskId + "&retry_index=" + i,
                    cookieJar,
                    null
            );
            JsonObject taskObj = tryParseJsonObject(taskRaw);
            if (taskObj != null && taskObj.has("data") && taskObj.get("data").isJsonObject()) {
                JsonObject td = taskObj.getAsJsonObject("data");
                int st = td.has("status") && !td.get("status").isJsonNull() ? td.get("status").getAsInt() : 0;
                if (st == 2 && td.has("save_as") && td.get("save_as").isJsonObject()) {
                    JsonObject sa = td.getAsJsonObject("save_as");
                    if (sa.has("save_as_top_fids") && sa.get("save_as_top_fids").isJsonArray()
                            && sa.getAsJsonArray("save_as_top_fids").size() > 0) {
                        savedFid = sa.getAsJsonArray("save_as_top_fids").get(0).getAsString();
                        break;
                    }
                }
            }
            Thread.sleep(250);
        }
        if (savedFid.isEmpty()) {
            System.err.println("[UcDirect] poll task timed out for taskId=" + taskId);
            return null;
        }

        String directUrl = "";
        String streamMode = "pc";

        // WangErXiao 4K unlock: fetch `ut` (__sdid from sharepage/token Set-Cookie) and call
        // file/download?pr=UCBrowser&fr=pc&sys=win32&ve=1.8.5&ut=<ut> with uc-cloud-drive/1.8.5 UA.
        // This returns the real full-size 4K original stream even on non-VIP UC accounts!
        String ucUt = fetchUcUtToken(cookieJar);
        String dlEndpoint = "https://pc-api.uc.cn/1/clouddrive/file/download?pr=UCBrowser&fr=pc&sys=win32&ve=1.8.5&ut="
                + java.net.URLEncoder.encode(ucUt, StandardCharsets.UTF_8);
        JsonObject dlReq = new JsonObject();
        JsonArray fids = new JsonArray();
        fids.add(savedFid);
        dlReq.add("fids", fids);
        String dlRaw = ucHttpJson("POST", dlEndpoint, cookieJar, dlReq.toString());
        if (dlRaw.contains("21001")) {
            Thread.sleep(400);
            dlRaw = ucHttpJson("POST", dlEndpoint, cookieJar, dlReq.toString());
        }
        JsonObject dlObj = tryParseJsonObject(dlRaw);
        if (dlObj != null && dlObj.has("data") && dlObj.get("data").isJsonArray()
                && dlObj.getAsJsonArray("data").size() > 0) {
            JsonObject item = dlObj.getAsJsonArray("data").get(0).getAsJsonObject();
            directUrl = getJsonStr(item, "download_url");
        }
        if (directUrl.isEmpty()) {
            directUrl = fetchUcTvStreamingUrl(savedFid);
            if (!directUrl.isEmpty()) {
                streamMode = "uctv";
            } else {
                JsonObject playReq = new JsonObject();
                playReq.addProperty("fid", savedFid);
                playReq.addProperty("resolutions", "normal,low,high,super,2k,4k");
                playReq.addProperty("supports", "fmp4,m3u8");
                String pRaw = ucHttpJson(
                        "POST",
                        "https://pc-api.uc.cn/1/clouddrive/file/v2/play?pr=UCBrowser&fr=pc&sys=win32&ve=1.8.5&ut="
                                + java.net.URLEncoder.encode(ucUt, StandardCharsets.UTF_8),
                        cookieJar,
                        playReq.toString()
                );
                directUrl = pickBestUcV2PlayUrl(pRaw);
                streamMode = "pc";
            }
        }
        if (directUrl.isEmpty()) {
            System.err.println("[UcDirect] failed to resolve stream url");
        }
        final String cleanupFid = savedFid;
        final Map<String, String> cleanupJar = new LinkedHashMap<>(cookieJar);
        new Thread(() -> {
            try {
                Thread.sleep(120000);
                JsonObject delReq = new JsonObject();
                delReq.addProperty("action_type", 2);
                JsonArray fl = new JsonArray();
                fl.add(cleanupFid);
                delReq.add("filelist", fl);
                delReq.add("exclude_fids", new JsonArray());
                ucHttpJson(
                        "POST",
                        "https://pc-api.uc.cn/1/clouddrive/file/delete?pr=UCBrowser&fr=pc&uc_param_str=",
                        cleanupJar,
                        delReq.toString()
                );
            } catch (Throwable ignored) {
            }
        }, "uc-tmp-cleanup").start();

        return directUrl.isEmpty() ? null : new String[]{directUrl, formatCookieMap(cookieJar), streamMode};
    }

    private static synchronized String fetchUcUtToken(Map<String, String> cookieJar) {
        long now = System.currentTimeMillis();
        if (!cachedUcUt.isEmpty() && (now - cachedUcUtAtMs) < 30 * 60_000L) {
            return cachedUcUt;
        }
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new URL("https://pc-api.uc.cn/1/clouddrive/share/sharepage/token?pr=UCBrowser&fr=pc").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Cookie", formatCookieMap(cookieJar));
            conn.setRequestProperty("Referer", "https://drive.uc.cn/");
            conn.setRequestProperty("Origin", "https://drive.uc.cn");
            conn.setRequestProperty("User-Agent", UC_PC_UA);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write("{\"pwd_id\":\"1be63a79734b4\",\"passcode\":\"\"}".getBytes(StandardCharsets.UTF_8));
            }
            String found = "";
            for (Map.Entry<String, List<String>> entry : conn.getHeaderFields().entrySet()) {
                if (entry.getKey() == null || !"set-cookie".equalsIgnoreCase(entry.getKey()) || entry.getValue() == null) {
                    continue;
                }
                for (String sc : entry.getValue()) {
                    if (sc == null || sc.isEmpty()) continue;
                    int semi = sc.indexOf(';');
                    String pair = semi >= 0 ? sc.substring(0, semi) : sc;
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        String k = pair.substring(0, eq).trim();
                        String v = pair.substring(eq + 1).trim();
                        if ("__sdid".equalsIgnoreCase(k) && !v.isEmpty()) {
                            found = v;
                            break;
                        }
                        if (found.isEmpty() && !v.isEmpty()) {
                            found = v;
                        }
                    }
                }
                if (!found.isEmpty()) break;
            }
            conn.disconnect();
            if (!found.isEmpty()) {
                cachedUcUt = found;
                cachedUcUtAtMs = now;
                System.err.println("[UcDirect] Obtained ut (__sdid) len=" + found.length());
            }
        } catch (Throwable t) {
            System.err.println("[UcDirect] fetchUcUtToken error: " + t.getMessage());
        }
        return cachedUcUt;
    }

    private static boolean isUcAccountVip(String rawCookie, Map<String, String> cookieJar) {
        long now = System.currentTimeMillis();
        if (rawCookie.equals(cachedUcMemberKey) && (now - cachedUcMemberAtMs) < 30 * 60_000L) {
            return cachedUcIsVip;
        }
        boolean vip = false;
        try {
            String raw = ucHttpJson("GET", "https://pc-api.uc.cn/1/clouddrive/member?pr=UCBrowser&fr=pc", cookieJar, null);
            JsonObject obj = tryParseJsonObject(raw);
            if (obj != null && obj.has("data") && obj.get("data").isJsonObject()) {
                String mt = getJsonStr(obj.getAsJsonObject("data"), "member_type").toUpperCase();
                vip = mt.equals("VIP") || mt.equals("SVIP") || mt.equals("SUPER_VIP") || mt.equals("MINI_VIP");
                System.err.println("[UcDirect] member_type=" + mt + " -> isVip=" + vip);
            }
        } catch (Throwable ignored) {
        }
        cachedUcMemberKey = rawCookie;
        cachedUcIsVip = vip;
        cachedUcMemberAtMs = now;
        return vip;
    }

    private static String extractUcTvAccessToken() {
        String raw = lastUcTvRaw != null ? lastUcTvRaw.trim() : "";
        if (raw.isEmpty()) return "";
        JsonObject obj = tryParseJsonObject(raw);
        if (obj != null) {
            if (obj.has("data") && obj.get("data").isJsonObject()) {
                String t = getJsonStr(obj.getAsJsonObject("data"), "access_token");
                if (!t.isEmpty()) return t;
            }
            String t = getJsonStr(obj, "access_token");
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    private static String fetchUcTvStreamingUrl(String fid) {
        try {
            String accessToken = extractUcTvAccessToken();
            if (accessToken.isEmpty()) {
                return "";
            }
            String devId = (lastUcTvDeviceId != null && !lastUcTvDeviceId.isEmpty()) ? lastUcTvDeviceId : "solisreel001";
            for (int retry = 0; retry < 2; retry++) {
                String tm = String.valueOf(System.currentTimeMillis());
                String path = "/file";
                String tok = sha256Hex("GET&" + path + "&" + tm + "&" + UCTV_SIGN_KEY);
                String reqId = java.util.UUID.randomUUID().toString().replace("-", "");
                String urlStr = UCTV_API + path
                        + "?req_id=" + reqId
                        + "&access_token=" + java.net.URLEncoder.encode(accessToken, StandardCharsets.UTF_8)
                        + "&app_ver=1.6.5"
                        + "&device_id=" + java.net.URLEncoder.encode(devId, StandardCharsets.UTF_8)
                        + "&device_brand=Xiaomi&platform=tv&device_name=M2004J7AC&device_model=M2004J7AC"
                        + "&build_device=M2004J7AC&build_product=M2004J7AC&device_gpu=Adreno&activity_rect=%7B%7D&channel=UCTVOFFICIALWEB"
                        + "&method=streaming&fid=" + java.net.URLEncoder.encode(fid, StandardCharsets.UTF_8)
                        + "&resolutions=normal,low,high,super,2k,4k&supports=fmp4,m3u8";
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; U; Android 11; zh-cn; M2004J7AC Build/RKQ1.200826.002) AppleWebKit/533.1 (KHTML, like Gecko) Mobile Safari/533.1");
                conn.setRequestProperty("x-pan-tm", tm);
                conn.setRequestProperty("x-pan-token", tok);
                conn.setRequestProperty("x-pan-client-id", UCTV_CLIENT_ID);
                InputStream is = conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream();
                String raw = is != null ? readAll(is) : "";
                if (raw.contains("21001") && retry == 0) {
                    Thread.sleep(400);
                    continue;
                }
                JsonObject obj = tryParseJsonObject(raw);
                if (obj != null && obj.has("data") && obj.get("data").isJsonObject()) {
                    JsonObject d = obj.getAsJsonObject("data");
                    if (d.has("video_info") && d.get("video_info").isJsonArray()) {
                        String[] pref = {"4k", "2k", "super", "high", "normal", "low"};
                        Map<String, String> byRes = new HashMap<>();
                        String firstAny = "";
                        for (JsonElement el : d.getAsJsonArray("video_info")) {
                            if (el != null && el.isJsonObject()) {
                                JsonObject vi = el.getAsJsonObject();
                                String u = getJsonStr(vi, "url");
                                String res = getJsonStr(vi, "resolution").toLowerCase();
                                if (!u.isEmpty()) {
                                    if (firstAny.isEmpty()) firstAny = u;
                                    byRes.put(res, u);
                                }
                            }
                        }
                        for (String r : pref) {
                            if (byRes.containsKey(r)) {
                                System.err.println("[UcDirect] UC TV streaming picked resolution=" + r);
                                return byRes.get(r);
                            }
                        }
                        if (!firstAny.isEmpty()) return firstAny;
                    }
                }
                break;
            }
        } catch (Throwable t) {
            System.err.println("[UcDirect] UC TV streaming error: " + t.getMessage());
        }
        return "";
    }

    private static String pickBestUcV2PlayUrl(String raw) {
        JsonObject obj = tryParseJsonObject(raw);
        if (obj == null || !obj.has("data") || !obj.get("data").isJsonObject()) return "";
        JsonObject d = obj.getAsJsonObject("data");
        if (!d.has("video_list") || !d.get("video_list").isJsonArray()) return "";
        String[] pref = {"4k", "2k", "super", "high", "normal", "low"};
        Map<String, String> byRes = new HashMap<>();
        String firstAny = "";
        for (JsonElement el : d.getAsJsonArray("video_list")) {
            if (el != null && el.isJsonObject()) {
                JsonObject item = el.getAsJsonObject();
                String res = getJsonStr(item, "resolution").toLowerCase();
                if (item.has("video_info") && item.get("video_info").isJsonObject()) {
                    String u = getJsonStr(item.getAsJsonObject("video_info"), "url");
                    if (!u.isEmpty()) {
                        if (firstAny.isEmpty()) firstAny = u;
                        byRes.put(res, u);
                    }
                }
            }
        }
        for (String r : pref) {
            if (byRes.containsKey(r)) return byRes.get(r);
        }
        return firstAny;
    }

    private static String baiduHttp(String method, String urlStr, String cookie, String referer, String userAgent, String formBody) throws IOException {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Cookie", cookie);
        conn.setRequestProperty("Referer", referer != null && !referer.isEmpty() ? referer : "https://pan.baidu.com/");
        conn.setRequestProperty("User-Agent", userAgent != null && !userAgent.isEmpty()
                ? userAgent
                : "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        if (formBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(formBody.getBytes(StandardCharsets.UTF_8));
            }
        }
        InputStream is = conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream();
        return is != null ? readAll(is) : "";
    }

    private static synchronized String[] refreshBaiduPanCookieAndToken(String rawCookie, boolean forceRefresh) throws Exception {
        long now = System.currentTimeMillis();
        if (!forceRefresh
                && rawCookie.equals(cachedBaiduRawKey)
                && !cachedBaiduMergedCookie.isEmpty()
                && !cachedBaiduBdsToken.isEmpty()
                && (now - cachedBaiduAtMs) < 30 * 60_000L) {
            return new String[]{cachedBaiduMergedCookie, cachedBaiduBdsToken};
        }
        Map<String, String> jar = parseCookieMap(rawCookie);
        String curUrl = "https://pan.baidu.com/disk/main";
        for (int hop = 0; hop < 5; hop++) {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(curUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Cookie", formatCookieMap(jar));
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
            int code = conn.getResponseCode();
            mergeSetCookies(jar, conn);
            String loc = conn.getHeaderField("Location");
            conn.disconnect();
            if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && loc != null && !loc.isEmpty()) {
                curUrl = new URL(new URL(curUrl), loc).toString();
            } else {
                break;
            }
        }
        String merged = formatCookieMap(jar);
        String lsRaw = baiduHttp(
                "GET",
                "https://pan.baidu.com/api/loginStatus?clienttype=0&app_id=250528&web=1",
                merged,
                "https://pan.baidu.com/",
                null,
                null
        );
        JsonObject lsObj = tryParseJsonObject(lsRaw);
        String bdsToken = "";
        if (lsObj != null && lsObj.has("login_info") && lsObj.get("login_info").isJsonObject()) {
            bdsToken = getJsonStr(lsObj.getAsJsonObject("login_info"), "bdstoken");
        }
        if (bdsToken.isEmpty()) {
            System.err.println("[BaiduDirect] loginStatus missing bdstoken: " + (lsRaw.length() > 200 ? lsRaw.substring(0, 200) : lsRaw));
            return null;
        }
        int vipType = 0;
        try {
            String uinfoRaw = baiduHttp(
                    "GET",
                    "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo",
                    merged,
                    "https://pan.baidu.com/",
                    null,
                    null
            );
            JsonObject uObj = tryParseJsonObject(uinfoRaw);
            if (uObj != null && uObj.has("vip_type") && !uObj.get("vip_type").isJsonNull()) {
                vipType = uObj.get("vip_type").getAsInt();
            }
            System.err.println("[BaiduDirect] vip_type=" + vipType);
        } catch (Throwable ignored) {
        }
        cachedBaiduRawKey = rawCookie;
        cachedBaiduMergedCookie = merged;
        cachedBaiduBdsToken = bdsToken;
        cachedBaiduVipType = vipType;
        cachedBaiduAtMs = now;
        return new String[]{merged, bdsToken};
    }

    private static String[] resolveBaiduShareDirectUrl(
            String shareId,
            String uk,
            String surl,
            String fsId,
            String seKey,
            String rawCookie
    ) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            String[] auth = refreshBaiduPanCookieAndToken(rawCookie, attempt > 0);
            if (auth == null) {
                return null;
            }
            String merged = auth[0];
            String bdsToken = auth[1];

            // Ensure /SolisReel_tmp exists (errno 0 or -8 already exists are both fine)
            baiduHttp(
                    "POST",
                    "https://pan.baidu.com/api/create?a=commit&channel=chunlei&web=1&app_id=250528&bdstoken="
                            + java.net.URLEncoder.encode(bdsToken, StandardCharsets.UTF_8) + "&clienttype=0",
                    merged,
                    "https://pan.baidu.com/",
                    null,
                    "path=%2FSolisReel_tmp&isdir=1&block_list=%5B%5D"
            );

            String transferCookie = merged;
            if (seKey != null && !seKey.isEmpty()) {
                String decodedSeKey = seKey;
                try {
                    decodedSeKey = java.net.URLDecoder.decode(seKey, StandardCharsets.UTF_8);
                } catch (Throwable ignored) {
                }
                String encodedSeKey = java.net.URLEncoder.encode(decodedSeKey, StandardCharsets.UTF_8);
                transferCookie = merged + "; BDCLND=" + encodedSeKey;
            }
            String referer = (surl != null && !surl.isEmpty())
                    ? ("https://pan.baidu.com/s/" + surl)
                    : "https://pan.baidu.com/";
            String transferUrl = "https://pan.baidu.com/share/transfer?shareid="
                    + java.net.URLEncoder.encode(shareId, StandardCharsets.UTF_8)
                    + "&from=" + java.net.URLEncoder.encode(uk, StandardCharsets.UTF_8)
                    + "&ondup=newcopy&async=1&channel=chunlei&web=1&app_id=250528&bdstoken="
                    + java.net.URLEncoder.encode(bdsToken, StandardCharsets.UTF_8)
                    + "&clienttype=0";
            String transferBody = "fsidlist=" + java.net.URLEncoder.encode("[" + fsId + "]", StandardCharsets.UTF_8)
                    + "&path=%2FSolisReel_tmp";
            String transferRaw = baiduHttp("POST", transferUrl, transferCookie, referer, null, transferBody);
            JsonObject tObj = tryParseJsonObject(transferRaw);
            int errno = (tObj != null && tObj.has("errno") && !tObj.get("errno").isJsonNull())
                    ? tObj.get("errno").getAsInt() : -1;
            if (errno == -6 && attempt == 0) {
                continue;
            }
            String savedPath = "";
            if (tObj != null && tObj.has("extra") && tObj.get("extra").isJsonObject()) {
                JsonObject extra = tObj.getAsJsonObject("extra");
                if (extra.has("list") && extra.get("list").isJsonArray() && extra.getAsJsonArray("list").size() > 0) {
                    JsonObject first = extra.getAsJsonArray("list").get(0).getAsJsonObject();
                    savedPath = getJsonStr(first, "to");
                }
            }
            if (savedPath.isEmpty()) {
                System.err.println("[BaiduDirect] transfer failed errno=" + errno + " raw="
                        + (transferRaw.length() > 220 ? transferRaw.substring(0, 220) : transferRaw));
                return null;
            }

            String directUrl = "";
            String bdMode = "pcs";
            if (cachedBaiduVipType < 2) {
                // Non-VIP Baidu: locatedownload is severely throttled (~100KB/s).
                // Use WangErXiao's DLNA streaming channel (origin=dlna + devuid + netdisk UA)
                // which unlocks M3U8_AUTO_4K on non-VIP accounts, falling back to 1080/720/480.
                String devUid = java.util.UUID.randomUUID().toString().replace("-", "").toUpperCase();
                String[] m3u8Types = {"M3U8_AUTO_4K", "M3U8_AUTO_1080", "M3U8_AUTO_720", "M3U8_AUTO_480"};
                for (String mtype : m3u8Types) {
                    try {
                        String mUrl = "https://pan.baidu.com/api/streaming?type=" + mtype
                                + "&path=" + java.net.URLEncoder.encode(savedPath, StandardCharsets.UTF_8)
                                + "&origin=dlna&check_blue=1&app_id=250528&devuid=" + devUid
                                + "&vip=0&isplayer=1";
                        String mBody = baiduHttp("GET", mUrl, merged, "https://pan.baidu.com/", "netdisk;13.35.7;", null);
                        if (mBody != null && !mBody.startsWith("#EXTM3U") && mBody.contains("adToken")) {
                            JsonObject adObj = tryParseJsonObject(mBody);
                            String adTok = getJsonStr(adObj, "adToken");
                            if (!adTok.isEmpty()) {
                                mBody = baiduHttp("GET", mUrl + "&adToken=" + java.net.URLEncoder.encode(adTok, StandardCharsets.UTF_8), merged, "https://pan.baidu.com/", "netdisk;13.35.7;", null);
                            }
                        }
                        if (mBody != null && mBody.startsWith("#EXTM3U")) {
                            String tokId = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
                            String ffconcat = buildBaiduFfconcat(tokId, mBody);
                            BAIDU_CONCAT_CACHE.put(tokId, ffconcat);
                            directUrl = "http://127.0.0.1:" + bridgeListenPort + "/baidu_concat/" + tokId + "/index.ffconcat";
                            bdMode = "m3u8";
                            System.err.println("[BaiduDirect] Non-VIP DLNA ffconcat ready with 12-thread Range (" + mtype + ", segs=" + BAIDU_SEG_URLS.get(tokId).size() + ")");
                            break;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (directUrl.isEmpty()) {
                String locUrl = "https://d.pcs.baidu.com/rest/2.0/pcs/file?method=locatedownload&app_id=250528&ver=4.0&vip=2&path="
                        + java.net.URLEncoder.encode(savedPath, StandardCharsets.UTF_8);
                String locRaw = baiduHttp("GET", locUrl, merged, "https://pan.baidu.com/", "netdisk;P2SP;3.0.10.22", null);
                JsonObject locObj = tryParseJsonObject(locRaw);
                if (locObj != null && locObj.has("urls") && locObj.get("urls").isJsonArray()) {
                    JsonArray urls = locObj.getAsJsonArray("urls");
                    for (JsonElement el : urls) {
                        if (el != null && el.isJsonObject()) {
                            String u = getJsonStr(el.getAsJsonObject(), "url");
                            if (u.startsWith("https://")) {
                                directUrl = u;
                                break;
                            }
                            if (directUrl.isEmpty() && u.startsWith("http://")) {
                                directUrl = u;
                            }
                        }
                    }
                }
                if (directUrl.isEmpty()) {
                    System.err.println("[BaiduDirect] locatedownload failed: "
                            + (locRaw.length() > 240 ? locRaw.substring(0, 240) : locRaw));
                }
            }
            final String cleanupPath = savedPath;
            final String cleanupCookie = merged;
            final String cleanupBds = bdsToken;
            new Thread(() -> {
                try {
                    Thread.sleep(120000);
                    JsonArray fl = new JsonArray();
                    fl.add(cleanupPath);
                    baiduHttp(
                            "POST",
                            "https://pan.baidu.com/api/filemanager?opera=delete&async=2&onnest=fail&channel=chunlei&web=1&app_id=250528&bdstoken="
                                    + java.net.URLEncoder.encode(cleanupBds, StandardCharsets.UTF_8) + "&clienttype=0",
                            cleanupCookie,
                            "https://pan.baidu.com/",
                            null,
                            "filelist=" + java.net.URLEncoder.encode(fl.toString(), StandardCharsets.UTF_8)
                    );
                } catch (Throwable ignored) {
                }
            }, "baidu-tmp-cleanup").start();

            return directUrl.isEmpty() ? null : new String[]{directUrl, merged, bdMode};
        }
        return null;
    }

    private static void skipDriveLoginGuard(Spider spider, String flag) {
        try {
            List<ClassLoader> loaders = new ArrayList<>();
            if (spider != null && spider.getClass().getClassLoader() != null) {
                loaders.add(spider.getClass().getClassLoader());
            }
            ClassLoader tc = Thread.currentThread().getContextClassLoader();
            if (tc != null && !loaders.contains(tc)) {
                loaders.add(tc);
            }
            String[] guardClasses = {
                    "com.github.catvod.spider.Cloud_quark",
                    "com.github.catvod.spider.Cloud_uc",
                    "com.github.catvod.spider.Cloud_ucpan",
                    "com.github.catvod.spider.Cloud_baidu",
                    "com.github.catvod.spider.Cloud_115",
                    "com.github.catvod.spider.Cloud_ali",
                    "com.github.catvod.spider.Cloud_thunder",
                    "com.github.catvod.spider.Cloud_guangya"
            };
            for (String clsName : guardClasses) {
                for (ClassLoader cl : loaders) {
                    try {
                        Class<?> cq = Class.forName(clsName, true, cl);
                        java.lang.reflect.Field f = cq.getDeclaredField("tF");
                        if (f.getType() != boolean.class) {
                            continue;
                        }
                        f.setAccessible(true);
                        f.setBoolean(null, true);
                        break;
                    } catch (Throwable ignored) {
                    }
                }
            }
            for (ClassLoader cl : loaders) {
                injectFantaiyingDriveSingletons(cl);
            }
            if (flag == null || flag.isEmpty()) {
                return;
            }
            String[] owners = {
                    "com.github.catvod.spider.Cloud_quark",
                    "com.github.catvod.spider.merge.QB",
                    "com.github.catvod.spider.Cloud_uc",
                    "com.github.catvod.spider.Cloud_ucpan",
                    "com.github.catvod.spider.Cloud_baidu"
            };
            String[] fields = {"N", "G4", "N", "N", "N"};
            for (int i = 0; i < owners.length; i++) {
                for (ClassLoader cl : loaders) {
                    try {
                        Class<?> c = Class.forName(owners[i], true, cl);
                        java.lang.reflect.Field f = c.getDeclaredField(fields[i]);
                        if (f.getType() != String.class) {
                            continue;
                        }
                        f.setAccessible(true);
                        f.set(null, flag);
                        break;
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void injectFantaiyingDriveSingletons(ClassLoader cl) {
        if (cl == null) {
            return;
        }
        String qCookie = lastQuarkCookie != null ? lastQuarkCookie : "";
        if (!qCookie.isEmpty()) {
            try {
                Class<?> jCls = Class.forName("com.github.catvod.spider.merge.J", true, cl);
                Method g1 = jCls.getDeclaredMethod("g1");
                g1.setAccessible(true);
                Object inst = g1.invoke(null);
                if (inst != null) {
                    java.lang.reflect.Field wf = jCls.getDeclaredField("W");
                    wf.setAccessible(true);
                    Object cur = wf.get(inst);
                    if (cur == null || !String.valueOf(cur).contains("__uid")) {
                        wf.set(inst, qCookie);
                        System.err.println("[LoginGuard] Injected J.g1().W quark cookie len=" + qCookie.length());
                    }
                    try {
                        java.lang.reflect.Field eef = jCls.getDeclaredField("ee");
                        eef.setAccessible(true);
                        Object curEe = eef.get(inst);
                        if (curEe == null || String.valueOf(curEe).trim().isEmpty()) {
                            eef.set(inst, qCookie);
                        }
                    } catch (Throwable ignored2) {
                    }
                    try {
                        java.lang.reflect.Field v3f = jCls.getDeclaredField("v3");
                        v3f.setAccessible(true);
                        Object oi = v3f.get(inst);
                        if (oi != null) {
                            java.lang.reflect.Field yqf = oi.getClass().getDeclaredField("yq");
                            yqf.setAccessible(true);
                            if (yqf.get(oi) == null) {
                                yqf.set(oi, "");
                            }
                            java.lang.reflect.Field tff = oi.getClass().getDeclaredField("tF");
                            tff.setAccessible(true);
                            if (tff.get(oi) == null) {
                                tff.set(oi, "");
                            }
                        }
                    } catch (Throwable ignored2) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        String ucCookie = lastUcCookie != null ? lastUcCookie : "";
        if (!ucCookie.isEmpty()) {
            try {
                Class<?> lCls = Class.forName("com.github.catvod.spider.merge.lF", true, cl);
                Method zm = lCls.getDeclaredMethod("Zm");
                zm.setAccessible(true);
                Object inst = zm.invoke(null);
                if (inst != null) {
                    java.lang.reflect.Field gcf = lCls.getDeclaredField("Gc");
                    gcf.setAccessible(true);
                    Object cur = gcf.get(inst);
                    if (cur == null || String.valueOf(cur).trim().isEmpty()) {
                        gcf.set(inst, ucCookie);
                        System.err.println("[LoginGuard] Injected lF.Zm().Gc uc cookie len=" + ucCookie.length());
                    }
                    try {
                        java.lang.reflect.Field mf = lCls.getDeclaredField("M");
                        mf.setAccessible(true);
                        Object curM = mf.get(inst);
                        if (curM == null || String.valueOf(curM).trim().isEmpty()) {
                            mf.set(inst, ucCookie);
                        }
                    } catch (Throwable ignored2) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        String bdCookie = lastBaiduCookie != null ? lastBaiduCookie : "";
        if (!bdCookie.isEmpty()) {
            try {
                Class<?> nCls = Class.forName("com.github.catvod.spider.merge.N0", true, cl);
                Method nl = nCls.getDeclaredMethod("Nl");
                nl.setAccessible(true);
                Object inst = nl.invoke(null);
                if (inst != null) {
                    java.lang.reflect.Field f5 = nCls.getDeclaredField("F5");
                    f5.setAccessible(true);
                    Object cur = f5.get(inst);
                    if (cur == null || String.valueOf(cur).trim().isEmpty()) {
                        f5.set(inst, bdCookie);
                        System.err.println("[LoginGuard] Injected N0.Nl().F5 baidu cookie len=" + bdCookie.length());
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        String aliToken = lastAliyunToken != null ? lastAliyunToken : "";
        if (!aliToken.isEmpty()) {
            try {
                Class<?> iCls = Class.forName("com.github.catvod.spider.merge.i3", true, cl);
                Method v = iCls.getDeclaredMethod("v");
                v.setAccessible(true);
                Object inst = v.invoke(null);
                if (inst != null) {
                    java.lang.reflect.Field zhf = iCls.getDeclaredField("zH");
                    zhf.setAccessible(true);
                    Object cur = zhf.get(inst);
                    if (cur == null || String.valueOf(cur).trim().isEmpty()) {
                        zhf.set(inst, aliToken);
                        System.err.println("[LoginGuard] Injected i3.v().zH ali token len=" + aliToken.length());
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isBiliSpider(Spider spider) {
        if (spider == null) return false;
        String name = spider.getClass().getName();
        return name != null && name.toLowerCase().contains("bili");
    }

    private static boolean hasNonEmptyList(String rawJson) {
        JsonObject obj = tryParseJsonObject(rawJson);
        if (obj == null || !obj.has("list") || !obj.get("list").isJsonArray()) {
            return false;
        }
        return obj.get("list").getAsJsonArray().size() > 0;
    }

    private static String fetchBiliGuestCookie(boolean forceRefresh) {
        long now = System.currentTimeMillis();
        if (!forceRefresh && !cachedBiliGuestCookie.isEmpty() && (now - cachedBiliGuestCookieAtMs) < 3600_000L) {
            return cachedBiliGuestCookie;
        }
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new URL("https://api.bilibili.com/x/frontend/finger/spi").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            if (conn.getResponseCode() == 200) {
                String body = readAll(conn.getInputStream());
                JsonObject root = tryParseJsonObject(body);
                if (root != null && root.has("data") && root.get("data").isJsonObject()) {
                    JsonObject data = root.get("data").getAsJsonObject();
                    String b3 = data.has("b_3") ? data.get("b_3").getAsString() : "";
                    String b4 = data.has("b_4") ? data.get("b_4").getAsString() : "";
                    StringBuilder sb = new StringBuilder();
                    if (!b3.isEmpty()) sb.append("buvid3=").append(b3);
                    if (!b4.isEmpty()) {
                        if (sb.length() > 0) sb.append("; ");
                        sb.append("buvid4=").append(b4);
                    }
                    if (sb.length() > 0) {
                        cachedBiliGuestCookie = sb.toString();
                        cachedBiliGuestCookieAtMs = now;
                        return cachedBiliGuestCookie;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return cachedBiliGuestCookie;
    }

    private static void ensureBiliCookie(Spider spider, boolean forceRefresh) {
        if (!isBiliSpider(spider)) return;
        try {
            String userCookie = lastAppDriveCookies.getOrDefault("bili", "");
            String guest = fetchBiliGuestCookie(forceRefresh);
            java.lang.reflect.Field f = null;
            for (String fname : new String[]{"h", "cookie", "biliCookie"}) {
                try {
                    java.lang.reflect.Field cand = spider.getClass().getDeclaredField(fname);
                    if (cand.getType() == String.class) {
                        cand.setAccessible(true);
                        f = cand;
                        break;
                    }
                } catch (NoSuchFieldException ignored) {
                }
            }
            if (f == null) return;
            Object curObj = f.get(spider);
            String cur = curObj instanceof String ? ((String) curObj).trim() : "";
            if (cur.isEmpty() && !userCookie.isEmpty()) {
                cur = userCookie.trim();
            }
            if (!guest.isEmpty()) {
                if (cur.isEmpty()) {
                    cur = guest;
                } else if (!cur.contains("buvid3=")) {
                    cur = cur + "; " + guest;
                } else if (forceRefresh && userCookie.isEmpty()) {
                    cur = guest;
                }
            }
            if (!cur.isEmpty()) {
                f.set(spider, cur);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String invokeCategoryWithRetry(
            Spider spider,
            String tid,
            String pg,
            boolean filter,
            HashMap<String, String> extend
    ) throws Exception {
        boolean bili = isBiliSpider(spider);
        int[] retryBackoffsMs = {900, 1600};
        if (bili) {
            synchronized (spider) {
                return invokeCategoryLoop(spider, tid, pg, filter, extend, true, retryBackoffsMs);
            }
        }
        return invokeCategoryLoop(spider, tid, pg, filter, extend, false, retryBackoffsMs);
    }

    private static String invokeCategoryLoop(
            Spider spider,
            String tid,
            String pg,
            boolean filter,
            HashMap<String, String> extend,
            boolean bili,
            int[] retryBackoffsMs
    ) throws Exception {
        NullPointerException lastNpe = null;
        String lastResult = null;
        for (int attempt = 0; attempt <= retryBackoffsMs.length; attempt++) {
            if (bili) {
                ensureBiliCookie(spider, attempt > 0);
                long now = System.currentTimeMillis();
                long waitMs = 450L - (now - lastBiliCategoryAtMs);
                if (waitMs > 0) {
                    try { Thread.sleep(waitMs); } catch (InterruptedException ignored) {}
                }
                lastBiliCategoryAtMs = System.currentTimeMillis();
            }
            try {
                String res = spider.categoryContent(tid, pg, filter, extend);
                if (!bili || !"1".equals(pg) || hasNonEmptyList(res)) {
                    return res;
                }
                lastResult = res;
            } catch (NullPointerException npe) {
                String msg = npe.getMessage() != null ? npe.getMessage() : "";
                if (!msg.contains("List.iterator()") && !msg.contains("is null")) {
                    throw npe;
                }
                lastNpe = npe;
            }
            if (attempt < retryBackoffsMs.length) {
                try { Thread.sleep(retryBackoffsMs[attempt]); } catch (InterruptedException ignored) {}
            }
        }
        if (lastResult != null) {
            return lastResult;
        }
        throw new IllegalStateException(
                "上游接口未返回片单数据（可能触发 B站/站点频率风控，或需在「设置 → 网盘账户」配置/更新 B站 Cookie 后刷新重试）",
                lastNpe
        );
    }

    private static String enrichHomeResult(Spider spider, String rawHome) {
        JsonObject root = tryParseJsonObject(rawHome);
        if (root == null) {
            root = new JsonObject();
        }
        JsonElement listEl = root.get("list");
        boolean hasList = listEl != null && listEl.isJsonArray() && listEl.getAsJsonArray().size() > 0;
        if (hasList) {
            return root.toString();
        }
        try {
            String hvRaw = spider.homeVideoContent();
            JsonObject hvObj = tryParseJsonObject(hvRaw);
            if (hvObj != null && hvObj.has("list") && hvObj.get("list").isJsonArray()
                    && hvObj.getAsJsonArray("list").size() > 0) {
                root.add("list", hvObj.get("list"));
                return root.toString();
            }
        } catch (Throwable ignored) {
        }
        try {
            JsonElement clsEl = root.get("class");
            if (clsEl != null && clsEl.isJsonArray()) {
                JsonArray classes = clsEl.getAsJsonArray();
                if (classes.size() > 0 && classes.get(0).isJsonObject()) {
                    JsonObject firstCls = classes.get(0).getAsJsonObject();
                    String tid = firstCls.has("type_id") ? firstCls.get("type_id").getAsString() : "";
                    if (!tid.isEmpty()) {
                        String catRaw = invokeCategoryWithRetry(spider, tid, "1", false, new HashMap<>());
                        JsonObject catObj = tryParseJsonObject(catRaw);
                        if (catObj != null && catObj.has("list") && catObj.get("list").isJsonArray()
                                && catObj.getAsJsonArray("list").size() > 0) {
                            root.add("list", catObj.get("list"));
                            return root.toString();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return rawHome != null && !rawHome.trim().isEmpty() ? rawHome : root.toString();
    }

    private static JsonObject tryParseJsonObject(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JsonElement el = com.google.gson.JsonParser.parseString(json.trim());
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String asString(Object obj) {
        return obj == null ? "" : String.valueOf(obj);
    }

    private static boolean asBoolean(Object obj, boolean defaultVal) {
        if (obj instanceof Boolean) {
            return (Boolean) obj;
        }
        if (obj instanceof String) {
            return Boolean.parseBoolean((String) obj);
        }
        return defaultVal;
    }

    private static List<String> asStringList(Object obj) {
        List<String> list = new ArrayList<>();
        if (obj instanceof List) {
            for (Object item : (List<?>) obj) {
                if (item != null) {
                    list.add(String.valueOf(item));
                }
            }
        } else if (obj instanceof String) {
            String s = ((String) obj).trim();
            if (!s.isEmpty()) {
                for (String part : s.split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        list.add(trimmed);
                    }
                }
            }
        }
        return list;
    }

    private static boolean isConfigLikeDetail(Spider spider, String rawDetail) {
        if (spider != null) {
            String name = spider.getClass().getSimpleName().toLowerCase();
            if (name.contains("config") || name.contains("mydrive") || name.contains("panconfig")) {
                return true;
            }
        }
        if (rawDetail == null || rawDetail.trim().isEmpty()) {
            return true;
        }
        JsonObject obj = tryParseJsonObject(rawDetail);
        if (obj == null) {
            return true;
        }
        if (obj.has("list") && obj.get("list").isJsonArray()) {
            com.google.gson.JsonArray arr = obj.getAsJsonArray("list");
            if (arr.size() == 0) return true;
            if (arr.get(0).isJsonObject()) {
                JsonObject first = arr.get(0).getAsJsonObject();
                String playUrl = first.has("vod_play_url") && !first.get("vod_play_url").isJsonNull()
                        ? first.get("vod_play_url").getAsString().trim()
                        : "";
                return playUrl.isEmpty();
            }
        }
        return false;
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static final class JsonParser {
        private final String src;
        private int pos;

        JsonParser(String src) {
            this.src = src != null ? src : "";
        }

        Object parse() {
            skipWhitespace();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("Empty JSON");
            }
            Object val = parseValue();
            skipWhitespace();
            return val;
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON");
            }
            char c = src.charAt(pos);
            switch (c) {
                case '{': return parseObject();
                case '[': return parseArray();
                case '"': return parseString();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw new IllegalArgumentException("Unexpected char at " + pos + ": " + c);
            }
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++;
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Expected ':' at " + pos);
                }
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at " + pos);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON object");
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++;
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' at " + pos);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON array");
        }

        private String parseString() {
            if (src.charAt(pos) != '"') {
                throw new IllegalArgumentException("Expected '\"' at " + pos);
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new IllegalArgumentException("Unterminated escape");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            String hex = src.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException("Invalid escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        private Number parseNumber() {
            int start = pos;
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            String numStr = src.substring(start, pos);
            if (numStr.contains(".") || numStr.contains("e") || numStr.contains("E")) {
                return Double.parseDouble(numStr);
            }
            return Long.parseLong(numStr);
        }

        private void expect(String literal) {
            if (!src.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Expected " + literal + " at " + pos);
            }
            pos += literal.length();
        }

        private void skipWhitespace() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
