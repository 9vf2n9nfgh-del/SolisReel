package com.solisreel.bridge;

import com.github.unidbg.AndroidEmulator;
import com.github.unidbg.Emulator;
import com.github.unidbg.Module;
import com.github.unidbg.arm.backend.DynarmicFactory;
import com.github.unidbg.file.FileResult;
import com.github.unidbg.file.IOResolver;
import com.github.unidbg.file.linux.AndroidFileIO;
import com.github.unidbg.linux.android.AndroidEmulatorBuilder;
import com.github.unidbg.linux.android.AndroidResolver;
import com.github.unidbg.linux.android.dvm.AbstractJni;
import com.github.unidbg.linux.android.dvm.BaseVM;
import com.github.unidbg.linux.android.dvm.DalvikModule;
import com.github.unidbg.linux.android.dvm.DvmClass;
import com.github.unidbg.linux.android.dvm.DvmObject;
import com.github.unidbg.linux.android.dvm.StringObject;
import com.github.unidbg.linux.android.dvm.VM;
import com.github.unidbg.linux.android.dvm.VaList;
import com.github.unidbg.linux.android.dvm.VarArg;
import com.github.unidbg.linux.android.dvm.array.ByteArray;
import com.github.unidbg.linux.android.dvm.array.IntArray;
import com.github.unidbg.linux.android.dvm.jni.ProxyDvmObject;
import com.github.unidbg.linux.file.DirectoryFileIO;
import com.github.unidbg.linux.file.SimpleFileIO;
import com.github.unidbg.memory.Memory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 基于 Unidbg 0.9.9 + Dynarmic 的 Android Guard/DexNative 加固壳脱壳器。
 * 模拟运行 wexguard_v8.so / wexguard_v7.so，捕获解密后的明文 DEX 并写入本地文件。
 */
public class UnidbgGuardUnpacker extends AbstractJni implements IOResolver<AndroidFileIO> {
    private static final String VIRTUAL_CACHE_DIR = "/data/user/0/com.github.tvbox.osc/cache";
    private static final String VIRTUAL_FILES_DIR = "/data/user/0/com.github.tvbox.osc/files";
    private static final String VIRTUAL_SHARED_PREFS_DIR = "/data/user/0/com.github.tvbox.osc/shared_prefs";
    private static final String VIRTUAL_PKG = "com.github.tvbox.osc";
    private static volatile String CURRENT_API_URL = "";
    private static final Map<String, NativeSession> NATIVE_SESSIONS = new HashMap<>();
    private static final Map<String, NativeSession> AUX_NATIVE_SESSIONS = new HashMap<>();

    public static void setCurrentApiUrl(String url) {
        if (url != null && !url.trim().isEmpty()) {
            CURRENT_API_URL = url.trim();
        }
    }

    private static final class NativeSession {
        final AndroidEmulator emulator;
        final VM vm;
        final UnidbgGuardUnpacker unpacker;

        NativeSession(AndroidEmulator emulator, VM vm, UnidbgGuardUnpacker unpacker) {
            this.emulator = emulator;
            this.vm = vm;
            this.unpacker = unpacker;
        }
    }

    private static boolean isContextDescriptorAt(String signature, int argIndex) {
        if (signature == null) return false;
        int open = signature.indexOf('(');
        int close = signature.indexOf(')');
        if (open < 0 || close <= open) return false;
        String params = signature.substring(open + 1, close);
        int idx = 0;
        int pos = 0;
        while (pos < params.length()) {
            int start = pos;
            while (pos < params.length() && params.charAt(pos) == '[') pos++;
            if (pos >= params.length()) break;
            char c = params.charAt(pos);
            if (c == 'L') {
                int semi = params.indexOf(';', pos);
                if (semi < 0) break;
                pos = semi + 1;
            } else {
                pos++;
            }
            if (idx == argIndex) {
                String desc = params.substring(start, pos);
                return "Landroid/content/Context;".equals(desc)
                        || "Landroid/app/Application;".equals(desc)
                        || "Landroid/content/ContextWrapper;".equals(desc);
            }
            idx++;
        }
        return false;
    }

    private static Object[] wrapJniArgs(VM vm, String signature, Object... args) {
        if (args == null) return new Object[0];
        Object[] wrapped = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof String) {
                wrapped[i] = new StringObject(vm, (String) a);
            } else if (a instanceof int[]) {
                wrapped[i] = new IntArray(vm, (int[]) a);
            } else if (a instanceof byte[]) {
                wrapped[i] = new ByteArray(vm, (byte[]) a);
            } else if (a instanceof android.content.Context || (a == null && isContextDescriptorAt(signature, i))) {
                DvmClass ctxCls = vm.resolveClass("android/content/Context");
                DvmClass ctxWrapperCls = vm.resolveClass("android/content/ContextWrapper", ctxCls);
                DvmClass appCls = vm.resolveClass("android/app/Application", ctxWrapperCls);
                wrapped[i] = appCls.newObject(a);
            } else {
                wrapped[i] = a;
            }
        }
        return wrapped;
    }

    private static GuardSoCandidate findSoInDir(File dir, String soPrefix) {
        if (dir == null || !dir.isDirectory()) return null;
        String prefixLower = soPrefix.toLowerCase();
        GuardSoCandidate best32 = null;
        java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
        stack.push(dir);
        while (!stack.isEmpty()) {
            File cur = stack.pop();
            File[] children = cur.listFiles();
            if (children == null) continue;
            for (File f : children) {
                if (f.isDirectory()) {
                    stack.push(f);
                    continue;
                }
                String name = f.getName();
                String lower = name.toLowerCase();
                if (!lower.endsWith(".so") || !lower.contains(prefixLower)) continue;
                try {
                    byte[] data = Files.readAllBytes(f.toPath());
                    if (data.length < 16) continue;
                    boolean elf64 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 2);
                    boolean elf32 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 1);
                    boolean is64 = elf64 || (!elf32 && (lower.contains("v8") || lower.contains("arm64")));
                    if (is64) {
                        return new GuardSoCandidate(name, data, true);
                    }
                    if (best32 == null) {
                        best32 = new GuardSoCandidate(name, data, false);
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return best32;
    }

    private GuardSoCandidate findAuxSoEntry(File assetsDir, String soPrefix) {
        GuardSoCandidate fromAssets = findSoInDir(assetsDir, soPrefix);
        if (fromAssets != null) {
            return fromAssets;
        }
        String prefixLower = soPrefix.toLowerCase();
        GuardSoCandidate best32 = null;
        for (Map.Entry<String, byte[]> entry : jarEntries.entrySet()) {
            String name = entry.getKey();
            byte[] data = entry.getValue();
            if (name == null || data == null || data.length < 16) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".so") || !lower.contains(prefixLower)) continue;
            boolean elf64 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 2);
            boolean elf32 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 1);
            boolean is64 = elf64 || (!elf32 && (lower.contains("v8") || lower.contains("arm64")));
            String baseName = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
            if (is64) {
                return new GuardSoCandidate(baseName, data, true);
            }
            if (best32 == null) {
                best32 = new GuardSoCandidate(baseName, data, false);
            }
        }
        return best32;
    }

    private static NativeSession buildNativeSession(UnidbgGuardUnpacker unpacker, GuardSoCandidate soEntry) {
        String soPath = soEntry.name;
        byte[] soBytes = soEntry.bytes;
        boolean is64 = soEntry.is64Bit;
        AndroidEmulatorBuilder builder = is64
                ? AndroidEmulatorBuilder.for64Bit()
                : AndroidEmulatorBuilder.for32Bit();
        AndroidEmulator emulator = builder
                .setProcessName(VIRTUAL_PKG)
                .addBackendFactory(new DynarmicFactory(true))
                .build();
        emulator.getSyscallHandler().addIOResolver(unpacker);
        Memory memory = emulator.getMemory();
        memory.setLibraryResolver(new AndroidResolver(23));
        VM vm = emulator.createDalvikVM();
        unpacker.vm = vm;
        vm.setJni(unpacker);
        vm.setVerbose(Boolean.getBoolean("solis.unidbg.verbose"));
        vm.setAssetResolver(path -> {
            byte[] direct = unpacker.findEntry(path);
            if (direct != null) return direct;
            return unpacker.findEntry("assets/" + path);
        });
        String fileName = soPath.contains("/") ? soPath.substring(soPath.lastIndexOf('/') + 1) : soPath;
        String baseName = fileName.replaceFirst("^lib", "").replaceFirst("\\.so$", "");
        String soName = baseName.replaceAll("(_v[78]|-v[78])$", "");
        if (soName.isEmpty()) soName = "guard";
        DalvikModule dm = vm.loadLibrary(soName, soBytes, false);
        dm.callJNI_OnLoad(emulator);
        return new NativeSession(emulator, vm, unpacker);
    }

    private static synchronized NativeSession getOrCreateAuxNativeSession(File guardedJar, File assetsDir, String soPrefix) throws Exception {
        if (guardedJar == null || !guardedJar.isFile()) {
            throw new IOException("Guarded jar not found for aux native session");
        }
        String assetsPath = assetsDir != null ? assetsDir.getAbsolutePath() : "";
        String key = guardedJar.getAbsolutePath() + "|" + assetsPath + "|" + soPrefix;
        NativeSession existing = AUX_NATIVE_SESSIONS.get(key);
        if (existing != null) {
            return existing;
        }
        File sandbox = new File(System.getProperty("java.io.tmpdir"), "solisreel");
        UnidbgGuardUnpacker unpacker = new UnidbgGuardUnpacker(guardedJar, sandbox);
        GuardSoCandidate soEntry = unpacker.findAuxSoEntry(assetsDir, soPrefix);
        if (soEntry == null) {
            throw new IOException("No native .so matching '" + soPrefix + "' found in " + guardedJar.getName() + " or unpacked assets");
        }
        NativeSession session = buildNativeSession(unpacker, soEntry);
        AUX_NATIVE_SESSIONS.put(key, session);
        return session;
    }

    public static synchronized String callAuxStaticStringJni(File guardedJar, File assetsDir, String soPrefix, String className, String signature, Object... args) throws Exception {
        NativeSession s = getOrCreateAuxNativeSession(guardedJar, assetsDir, soPrefix);
        DvmClass cls = s.vm.resolveClass(className);
        Object[] wrapped = wrapJniArgs(s.vm, signature, args);
        DvmObject<?> res = cls.callStaticJniMethodObject(s.emulator, signature, wrapped);
        return res == null || res.getValue() == null ? "" : String.valueOf(res.getValue());
    }

    public static synchronized boolean callAuxStaticBooleanJni(File guardedJar, File assetsDir, String soPrefix, String className, String signature, Object... args) throws Exception {
        NativeSession s = getOrCreateAuxNativeSession(guardedJar, assetsDir, soPrefix);
        DvmClass cls = s.vm.resolveClass(className);
        Object[] wrapped = wrapJniArgs(s.vm, signature, args);
        return cls.callStaticJniMethodBoolean(s.emulator, signature, wrapped);
    }

    public static synchronized void callAuxStaticVoidJni(File guardedJar, File assetsDir, String soPrefix, String className, String signature, Object... args) throws Exception {
        NativeSession s = getOrCreateAuxNativeSession(guardedJar, assetsDir, soPrefix);
        DvmClass cls = s.vm.resolveClass(className);
        Object[] wrapped = wrapJniArgs(s.vm, signature, args);
        cls.callStaticJniMethod(s.emulator, signature, wrapped);
    }

    private static synchronized NativeSession getOrCreateNativeSession(File guardedJar) throws Exception {
        if (guardedJar == null || !guardedJar.isFile()) {
            throw new IOException("Guarded jar not found for native session");
        }
        String key = guardedJar.getAbsolutePath();
        NativeSession existing = NATIVE_SESSIONS.get(key);
        if (existing != null) {
            return existing;
        }
        File sandbox = new File(System.getProperty("java.io.tmpdir"), "solis_unidbg_nat_" + Math.abs(key.hashCode()));
        UnidbgGuardUnpacker unpacker = new UnidbgGuardUnpacker(guardedJar, sandbox);
        GuardSoCandidate soEntry = unpacker.findGuardSoEntry();
        if (soEntry == null) {
            throw new IOException("No native guard .so found in " + guardedJar.getName());
        }
        NativeSession session = buildNativeSession(unpacker, soEntry);
        NATIVE_SESSIONS.put(key, session);
        return session;
    }

    public static synchronized String callStaticStringJni(File guardedJar, String className, String signature, Object... args) throws Exception {
        NativeSession s = getOrCreateNativeSession(guardedJar);
        DvmClass cls = s.vm.resolveClass(className);
        Object[] wrapped = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof String) {
                wrapped[i] = new StringObject(s.vm, (String) a);
            } else if (a instanceof int[]) {
                wrapped[i] = new IntArray(s.vm, (int[]) a);
            } else if (a instanceof byte[]) {
                wrapped[i] = new ByteArray(s.vm, (byte[]) a);
            } else {
                wrapped[i] = a;
            }
        }
        DvmObject<?> res = cls.callStaticJniMethodObject(s.emulator, signature, wrapped);
        return res == null || res.getValue() == null ? "" : String.valueOf(res.getValue());
    }

    public static synchronized int[] callStaticIntArrayJni(File guardedJar, String className, String signature, int[] input) throws Exception {
        NativeSession s = getOrCreateNativeSession(guardedJar);
        DvmClass cls = s.vm.resolveClass(className);
        IntArray arr = new IntArray(s.vm, input == null ? new int[0] : input);
        DvmObject<?> res = cls.callStaticJniMethodObject(s.emulator, signature, arr);
        if (res != null && res.getValue() instanceof int[]) {
            return (int[]) res.getValue();
        }
        return new int[0];
    }

    private final File guardedJar;
    private final File sandboxRoot;
    private final File sandboxCache;
    private final File sandboxFiles;
    private final Map<String, byte[]> jarEntries = new HashMap<>();
    private final Map<String, byte[]> unpackedSoEntries = new LinkedHashMap<>();

    private byte[] capturedDexBytes;
    private File capturedDexFile;
    private VM vm;

    private UnidbgGuardUnpacker(File guardedJar, File sandboxRoot) throws IOException {
        this.guardedJar = guardedJar;
        this.sandboxRoot = sandboxRoot;
        this.sandboxCache = new File(sandboxRoot, "cache");
        this.sandboxFiles = new File(sandboxRoot, "files");
        this.sandboxCache.mkdirs();
        this.sandboxFiles.mkdirs();
        try (ZipFile zip = new ZipFile(guardedJar)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                if (!entry.isDirectory()) {
                    try (InputStream is = zip.getInputStream(entry)) {
                        jarEntries.put(entry.getName(), is.readAllBytes());
                    }
                }
            }
        }
    }

    public static boolean isAvailable() {
        try {
            Class.forName("com.github.unidbg.AndroidEmulator", false, UnidbgGuardUnpacker.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasGuardEntries(File jarFile) {
        if (jarFile == null || !jarFile.isFile()) {
            return false;
        }
        try (ZipFile zip = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                String name = en.nextElement().getName().toLowerCase();
                if (name.endsWith(".guard") || name.contains("wexguard_") || name.endsWith(".so")) {
                    return true;
                }
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    public static File getAssetsDirForDex(File outDexFile) {
        if (outDexFile == null) {
            return null;
        }
        return new File(outDexFile.getParentFile(), outDexFile.getName() + ".assets");
    }

    public static File unpackToDex(File guardedJar, File outDexFile) throws Exception {
        File assetsDir = getAssetsDirForDex(outDexFile);
        if (outDexFile.exists() && outDexFile.length() > 1024 && assetsDir != null && assetsDir.isDirectory()) {
            return outDexFile;
        }
        File sandbox = new File(outDexFile.getParentFile(), "unidbg_" + System.nanoTime());
        UnidbgGuardUnpacker unpacker = new UnidbgGuardUnpacker(guardedJar, sandbox);
        try {
            byte[] dex = unpacker.runUnpack();
            if (dex == null || dex.length < 112) {
                throw new IOException("Unidbg completed without capturing valid DEX bytes");
            }
            if (outDexFile.getParentFile() != null) {
                outDexFile.getParentFile().mkdirs();
            }
            File tmp = new File(outDexFile.getParentFile(), outDexFile.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(dex);
            }
            if (outDexFile.exists()) {
                outDexFile.delete();
            }
            if (!tmp.renameTo(outDexFile)) {
                Files.copy(tmp.toPath(), outDexFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                tmp.delete();
            }
            if (assetsDir != null) {
                assetsDir.mkdirs();
                for (Map.Entry<String, byte[]> entry : unpacker.unpackedSoEntries.entrySet()) {
                    String rel = entry.getKey().replace('\\', '/').replaceFirst("^/+", "");
                    if (rel.isEmpty() || rel.contains("..")) continue;
                    File dest = new File(assetsDir, rel);
                    if (dest.getParentFile() != null) {
                        dest.getParentFile().mkdirs();
                    }
                    Files.write(dest.toPath(), entry.getValue());
                }
            }
            return outDexFile;
        } finally {
            deleteDirQuietly(sandbox);
        }
    }

    private static class GuardSoCandidate {
        final String name;
        final byte[] bytes;
        final boolean is64Bit;

        GuardSoCandidate(String name, byte[] bytes, boolean is64Bit) {
            this.name = name;
            this.bytes = bytes;
            this.is64Bit = is64Bit;
        }
    }

    private GuardSoCandidate findGuardSoEntry() {
        GuardSoCandidate best32 = null;
        for (Map.Entry<String, byte[]> entry : jarEntries.entrySet()) {
            String name = entry.getKey();
            byte[] data = entry.getValue();
            if (name == null || data == null || data.length < 16) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".so")) continue;
            if (!(lower.startsWith("assets/") || lower.startsWith("lib/"))) continue;
            boolean elf64 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 2);
            boolean elf32 = (data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F' && data[4] == 1);
            boolean is64 = elf64 || (!elf32 && (lower.contains("v8") || lower.contains("arm64")));
            String baseName = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
            if (is64) {
                return new GuardSoCandidate(baseName, data, true);
            }
            if (best32 == null) {
                best32 = new GuardSoCandidate(baseName, data, false);
            }
        }
        return best32;
    }

    private byte[] runUnpack() throws Exception {
        GuardSoCandidate soCand = findGuardSoEntry();
        if (soCand == null) {
            throw new IOException("No native guard .so found inside " + guardedJar.getName());
        }
        boolean use64 = soCand.is64Bit;
        byte[] soBytes = soCand.bytes;
        String soName = soCand.name;

        AndroidEmulator emulator = (use64 ? AndroidEmulatorBuilder.for64Bit() : AndroidEmulatorBuilder.for32Bit())
                .addBackendFactory(new DynarmicFactory(true))
                .setProcessName(VIRTUAL_PKG)
                .build();
        try {
            emulator.getSyscallHandler().addIOResolver(this);
            Memory memory = emulator.getMemory();
            memory.setLibraryResolver(new AndroidResolver(23));

            this.vm = emulator.createDalvikVM();
            vm.setJni(this);
            vm.setVerbose(Boolean.getBoolean("solis.unidbg.verbose"));
            vm.setAssetResolver(path -> {
                byte[] direct = findEntry(path);
                if (direct != null) return direct;
                return findEntry("assets/" + path);
            });

            DalvikModule dm = vm.loadLibrary(soName, soBytes, false);
            Module module = dm.getModule();
            dm.callJNI_OnLoad(emulator);

            DvmClass inputStreamCls = vm.resolveClass("java/io/InputStream");
            vm.resolveClass("java/io/FileInputStream", inputStreamCls);
            vm.resolveClass("java/io/ByteArrayInputStream", inputStreamCls);
            DvmClass outputStreamCls = vm.resolveClass("java/io/OutputStream");
            vm.resolveClass("java/io/FileOutputStream", outputStreamCls);
            vm.resolveClass("java/io/ByteArrayOutputStream", outputStreamCls);

            DvmClass dexNativeCls = vm.resolveClass("com/github/catvod/spider/DexNative");
            DvmClass ctxCls = vm.resolveClass("android/content/Context");
            DvmClass ctxWrapperCls = vm.resolveClass("android/content/ContextWrapper", ctxCls);
            DvmClass appCls = vm.resolveClass("android/app/Application", ctxWrapperCls);
            DvmObject<?> fakeApp = appCls.newObject(null);

            try {
                dexNativeCls.callStaticJniMethodObject(emulator, "getLoader(Ljava/lang/Object;)Ljava/lang/Object;", fakeApp);
            } catch (Throwable t) {
                if (capturedDexBytes == null && scanSandboxForDex() == null) {
                    throw t;
                }
            }

            if (capturedDexBytes != null) {
                return capturedDexBytes;
            }
            if (capturedDexFile != null && capturedDexFile.isFile()) {
                byte[] fileData = captureDexAndAssetsFromFile(capturedDexFile);
                if (fileData != null) {
                    return fileData;
                }
            }
            byte[] scanned = scanSandboxForDex();
            if (scanned != null) {
                return scanned;
            }
            throw new IOException("DexNative.getLoader finished (module=" + module.name + ") but no DEX output captured");
        } finally {
            emulator.close();
        }
    }

    private byte[] findEntry(String name) {
        if (name == null) return null;
        String clean = name.startsWith("/") ? name.substring(1) : name;
        byte[] exact = jarEntries.get(clean);
        if (exact != null) return exact;
        for (Map.Entry<String, byte[]> e : jarEntries.entrySet()) {
            if (e.getKey().equalsIgnoreCase(clean)) {
                return e.getValue();
            }
        }
        return null;
    }

    private byte[] scanSandboxForDex() {
        File[] roots = new File[]{sandboxCache, sandboxFiles, sandboxRoot};
        for (File root : roots) {
            byte[] found = scanDirForDex(root);
            if (found != null) return found;
        }
        return null;
    }

    private byte[] scanDirForDex(File dir) {
        if (dir == null || !dir.isDirectory()) return null;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File f : children) {
            if (f.isDirectory()) {
                byte[] sub = scanDirForDex(f);
                if (sub != null) return sub;
            } else if (f.isFile() && f.length() > 1024) {
                byte[] data = captureDexAndAssetsFromFile(f);
                if (data != null) return data;
            }
        }
        return null;
    }

    private byte[] captureDexAndAssetsFromFile(File f) {
        try {
            byte[] raw = Files.readAllBytes(f.toPath());
            if (isDexMagic(raw)) {
                return raw;
            }
            if (raw.length > 4 && raw[0] == 'P' && raw[1] == 'K') {
                try (ZipFile z = new ZipFile(f)) {
                    byte[] dexBytes = null;
                    Enumeration<? extends ZipEntry> en = z.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        if (e.isDirectory()) continue;
                        String name = e.getName();
                        String lower = name.toLowerCase();
                        if ("classes.dex".equals(name)) {
                            try (InputStream is = z.getInputStream(e)) {
                                byte[] inner = is.readAllBytes();
                                if (isDexMagic(inner)) dexBytes = inner;
                            }
                        } else if (lower.endsWith(".so")) {
                            try (InputStream is = z.getInputStream(e)) {
                                byte[] soData = is.readAllBytes();
                                if (soData.length >= 16) {
                                    unpackedSoEntries.put(name, soData);
                                }
                            }
                        }
                    }
                    return dexBytes;
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static boolean isDexMagic(byte[] b) {
        return b != null && b.length > 8 && b[0] == 'd' && b[1] == 'e' && b[2] == 'x' && b[3] == '\n';
    }

    private File resolveVirtualOrRealFile(String path) {
        File mapped = mapVirtualPath(path);
        return mapped != null ? mapped : new File(path);
    }

    private File mapVirtualPath(String pathname) {
        if (pathname == null) return null;
        if (pathname.startsWith(VIRTUAL_CACHE_DIR)) {
            String rel = pathname.substring(VIRTUAL_CACHE_DIR.length()).replaceFirst("^/+", "");
            File inSandbox = rel.isEmpty() ? sandboxCache : new File(sandboxCache, rel);
            if (!rel.isEmpty() && !inSandbox.exists()) {
                File hostCache = new File(new File(System.getProperty("java.io.tmpdir"), "solisreel/cache"), rel);
                if (hostCache.exists()) return hostCache;
            }
            return inSandbox;
        }
        if (pathname.startsWith(VIRTUAL_FILES_DIR)) {
            String rel = pathname.substring(VIRTUAL_FILES_DIR.length()).replaceFirst("^/+", "");
            File inSandbox = rel.isEmpty() ? sandboxFiles : new File(sandboxFiles, rel);
            if (!rel.isEmpty() && !inSandbox.exists()) {
                File hostFile = new File(new File(System.getProperty("java.io.tmpdir"), "solisreel/files"), rel);
                if (hostFile.exists()) return hostFile;
            }
            return inSandbox;
        }
        if (pathname.startsWith(VIRTUAL_SHARED_PREFS_DIR)) {
            String rel = pathname.substring(VIRTUAL_SHARED_PREFS_DIR.length()).replaceFirst("^/+", "");
            File hostPrefsDir = new File(System.getProperty("java.io.tmpdir"), "solisreel/files/shared_prefs");
            if (rel.isEmpty()) {
                hostPrefsDir.mkdirs();
                return hostPrefsDir;
            }
            File target = new File(hostPrefsDir, rel);
            if (rel.endsWith(".xml")) {
                String stem = rel.substring(0, rel.length() - 4);
                File jsonFile = new File(hostPrefsDir, stem + ".json");
                syncSharedPrefsJsonToXml(jsonFile, target);
            }
            return target;
        }
        return null;
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static void syncSharedPrefsJsonToXml(File jsonFile, File xmlFile) {
        try {
            if (xmlFile.getParentFile() != null) xmlFile.getParentFile().mkdirs();
            StringBuilder sb = new StringBuilder();
            sb.append("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n");
            boolean hasApiUrl = false;
            if (jsonFile != null && jsonFile.isFile()) {
                String raw = new String(Files.readAllBytes(jsonFile.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim();
                if (raw.startsWith("{")) {
                    org.json.JSONObject obj = new org.json.JSONObject(raw);
                    java.util.Iterator<String> it = obj.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        if ("api_url".equals(k)) hasApiUrl = true;
                        Object v = obj.opt(k);
                        if (v == null || v == org.json.JSONObject.NULL) continue;
                        if (v instanceof Boolean) {
                            sb.append("    <boolean name=\"").append(escapeXml(k)).append("\" value=\"").append(v).append("\" />\n");
                        } else if (v instanceof Integer) {
                            sb.append("    <int name=\"").append(escapeXml(k)).append("\" value=\"").append(v).append("\" />\n");
                        } else if (v instanceof Long) {
                            sb.append("    <long name=\"").append(escapeXml(k)).append("\" value=\"").append(v).append("\" />\n");
                        } else if (v instanceof Float || v instanceof Double) {
                            sb.append("    <float name=\"").append(escapeXml(k)).append("\" value=\"").append(v).append("\" />\n");
                        } else {
                            sb.append("    <string name=\"").append(escapeXml(k)).append("\">")
                                    .append(escapeXml(String.valueOf(v))).append("</string>\n");
                        }
                    }
                }
            }
            if (!hasApiUrl && CURRENT_API_URL != null && !CURRENT_API_URL.isEmpty()) {
                sb.append("    <string name=\"api_url\">").append(escapeXml(CURRENT_API_URL)).append("</string>\n");
            }
            sb.append("</map>\n");
            Files.write(xmlFile.toPath(), sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public FileResult<AndroidFileIO> resolve(Emulator<AndroidFileIO> emulator, String pathname, int oflags) {
        File mapped = mapVirtualPath(pathname);
        if (Boolean.getBoolean("solis.unidbg.verbose")) {
            System.err.println("[UnidbgIO] open pathname=" + pathname + " oflags=0x" + Integer.toHexString(oflags)
                    + " -> " + (mapped == null ? "null" : (mapped.getAbsolutePath() + " exists=" + mapped.exists() + " dir=" + mapped.isDirectory())));
        }
        if (mapped != null) {
            if (mapped.isDirectory()) {
                return FileResult.success(new DirectoryFileIO(oflags, pathname, mapped));
            }
            boolean isCreate = (oflags & 0x40) != 0; // Linux O_CREAT = 0100 = 0x40
            if (!mapped.exists() && !isCreate) {
                return null;
            }
            if (mapped.getParentFile() != null) {
                mapped.getParentFile().mkdirs();
            }
            return FileResult.success(new SimpleFileIO(oflags, mapped, pathname));
        }
        return null;
    }

    @Override
    public DvmObject<?> callStaticObjectMethod(BaseVM vm, DvmClass dvmClass, String signature, VarArg varArg) {
        if ("com/github/catvod/spider/Init->context()Landroid/app/Application;".equals(signature)) {
            return vm.resolveClass("android/app/Application", vm.resolveClass("android/content/Context")).newObject(null);
        }
        if ("com/github/catvod/spider/Init->classLoader()Ljava/lang/ClassLoader;".equals(signature)) {
            return vm.resolveClass("java/lang/ClassLoader").newObject(this);
        }
        if ("com/github/catvod/spider/Init->generateRandomString(I)Ljava/lang/String;".equals(signature)) {
            return new StringObject(vm, "solis12345");
        }
        if ("com/orhanobut/hawk/Hawk->get(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;".equals(signature)) {
            DvmObject<?> keyObj = varArg.getObjectArg(0);
            String key = keyObj == null || keyObj.getValue() == null ? "" : String.valueOf(keyObj.getValue());
            if (("api_url".equals(key) || "url".equals(key)) && CURRENT_API_URL != null && !CURRENT_API_URL.isEmpty()) {
                return new StringObject(vm, CURRENT_API_URL);
            }
            return varArg.getObjectArg(1);
        }
        if ("com/orhanobut/hawk/Hawk->get(Ljava/lang/String;)Ljava/lang/Object;".equals(signature)) {
            DvmObject<?> keyObj = varArg.getObjectArg(0);
            String key = keyObj == null || keyObj.getValue() == null ? "" : String.valueOf(keyObj.getValue());
            if (("api_url".equals(key) || "url".equals(key)) && CURRENT_API_URL != null && !CURRENT_API_URL.isEmpty()) {
                return new StringObject(vm, CURRENT_API_URL);
            }
            return null;
        }
        return super.callStaticObjectMethod(vm, dvmClass, signature, varArg);
    }

    @Override
    public DvmObject<?> callStaticObjectMethodV(BaseVM vm, DvmClass dvmClass, String signature, VaList vaList) {
        if ("com/github/catvod/spider/Init->context()Landroid/app/Application;".equals(signature)) {
            return vm.resolveClass("android/app/Application", vm.resolveClass("android/content/Context")).newObject(null);
        }
        if ("com/github/catvod/spider/Init->classLoader()Ljava/lang/ClassLoader;".equals(signature)) {
            return vm.resolveClass("java/lang/ClassLoader").newObject(this);
        }
        if ("com/github/catvod/spider/Init->generateRandomString(I)Ljava/lang/String;".equals(signature)) {
            return new StringObject(vm, "solis12345");
        }
        if ("com/orhanobut/hawk/Hawk->get(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;".equals(signature)) {
            DvmObject<?> keyObj = vaList.getObjectArg(0);
            String key = keyObj == null || keyObj.getValue() == null ? "" : String.valueOf(keyObj.getValue());
            if (("api_url".equals(key) || "url".equals(key)) && CURRENT_API_URL != null && !CURRENT_API_URL.isEmpty()) {
                return new StringObject(vm, CURRENT_API_URL);
            }
            return vaList.getObjectArg(1);
        }
        if ("com/orhanobut/hawk/Hawk->get(Ljava/lang/String;)Ljava/lang/Object;".equals(signature)) {
            DvmObject<?> keyObj = vaList.getObjectArg(0);
            String key = keyObj == null || keyObj.getValue() == null ? "" : String.valueOf(keyObj.getValue());
            if (("api_url".equals(key) || "url".equals(key)) && CURRENT_API_URL != null && !CURRENT_API_URL.isEmpty()) {
                return new StringObject(vm, CURRENT_API_URL);
            }
            return null;
        }
        return super.callStaticObjectMethodV(vm, dvmClass, signature, vaList);
    }

    @Override
    public DvmObject<?> callObjectMethod(BaseVM vm, DvmObject<?> dvmObject, String signature, VarArg varArg) {
        return handleObjectMethod(vm, dvmObject, signature, varArg);
    }

    @Override
    public DvmObject<?> callObjectMethodV(BaseVM vm, DvmObject<?> dvmObject, String signature, VaList vaList) {
        return handleObjectMethod(vm, dvmObject, signature, vaList);
    }

    private DvmObject<?> handleObjectMethod(BaseVM vm, DvmObject<?> dvmObject, String signature, VarArg varArg) {
        switch (signature) {
            case "android/content/Context->getCacheDir()Ljava/io/File;":
            case "android/app/Application->getCacheDir()Ljava/io/File;":
            case "android/content/ContextWrapper->getCacheDir()Ljava/io/File;":
            case "android/content/Context->getCodeCacheDir()Ljava/io/File;":
            case "android/app/Application->getCodeCacheDir()Ljava/io/File;":
            case "android/content/ContextWrapper->getCodeCacheDir()Ljava/io/File;":
                return vm.resolveClass("java/io/File").newObject(VIRTUAL_CACHE_DIR);
            case "android/content/Context->getFilesDir()Ljava/io/File;":
            case "android/app/Application->getFilesDir()Ljava/io/File;":
                return vm.resolveClass("java/io/File").newObject(VIRTUAL_FILES_DIR);
            case "android/content/Context->getPackageName()Ljava/lang/String;":
            case "android/app/Application->getPackageName()Ljava/lang/String;":
                return new StringObject(vm, VIRTUAL_PKG);
            case "android/content/Context->getClassLoader()Ljava/lang/ClassLoader;":
            case "android/app/Application->getClassLoader()Ljava/lang/ClassLoader;":
                return vm.resolveClass("java/lang/ClassLoader").newObject(this);
            case "android/content/Context->getAssets()Landroid/content/res/AssetManager;":
            case "android/app/Application->getAssets()Landroid/content/res/AssetManager;":
                return vm.resolveClass("android/content/res/AssetManager").newObject(this);
            case "java/io/File->getAbsolutePath()Ljava/lang/String;":
            case "java/io/File->getPath()Ljava/lang/String;":
                return new StringObject(vm, String.valueOf(dvmObject.getValue()));
            case "java/lang/String->toString()Ljava/lang/String;":
            case "java/lang/Object->toString()Ljava/lang/String;":
                return new StringObject(vm, dvmObject == null || dvmObject.getValue() == null ? "" : String.valueOf(dvmObject.getValue()));
            case "java/lang/ClassLoader->getResourceAsStream(Ljava/lang/String;)Ljava/io/InputStream;":
            case "android/content/res/AssetManager->open(Ljava/lang/String;)Ljava/io/InputStream;": {
                String resName = String.valueOf(varArg.getObjectArg(0).getValue());
                byte[] bytes = findEntry(resName);
                if (bytes == null && !resName.startsWith("assets/")) {
                    bytes = findEntry("assets/" + resName);
                }
                if (bytes == null) {
                    return null;
                }
                return vm.resolveClass("java/io/InputStream").newObject(new ByteArrayInputStream(bytes));
            }
            case "dalvik/system/DexClassLoader->loadClass(Ljava/lang/String;)Ljava/lang/Class;":
            case "dalvik/system/PathClassLoader->loadClass(Ljava/lang/String;)Ljava/lang/Class;":
            case "dalvik/system/InMemoryDexClassLoader->loadClass(Ljava/lang/String;)Ljava/lang/Class;":
            case "java/lang/ClassLoader->loadClass(Ljava/lang/String;)Ljava/lang/Class;": {
                String clsName = String.valueOf(varArg.getObjectArg(0).getValue()).replace('.', '/');
                if ("com/orhanobut/hawk/Hawk".equals(clsName)) {
                    return null;
                }
                return vm.resolveClass(clsName);
            }
            case "java/io/ByteArrayOutputStream->toByteArray()[B": {
                ByteArrayOutputStream baos = (ByteArrayOutputStream) dvmObject.getValue();
                return new ByteArray(vm, baos.toByteArray());
            }
            case "java/nio/ByteBuffer->array()[B": {
                ByteBuffer buf = (ByteBuffer) dvmObject.getValue();
                byte[] copy = Arrays.copyOf(buf.array(), buf.limit());
                return new ByteArray(vm, copy);
            }
            default:
                break;
        }
        return dvmObject == null
                ? super.callObjectMethod(vm, null, signature, varArg)
                : (varArg instanceof VaList
                    ? super.callObjectMethodV(vm, dvmObject, signature, (VaList) varArg)
                    : super.callObjectMethod(vm, dvmObject, signature, varArg));
    }

    @Override
    public int callIntMethodV(BaseVM vm, DvmObject<?> dvmObject, String signature, VaList vaList) {
        Integer res = handleIntMethod(dvmObject, signature, vaList);
        return res != null ? res : super.callIntMethodV(vm, dvmObject, signature, vaList);
    }

    @Override
    public int callIntMethod(BaseVM vm, DvmObject<?> dvmObject, String signature, VarArg varArg) {
        Integer res = handleIntMethod(dvmObject, signature, varArg);
        return res != null ? res : super.callIntMethod(vm, dvmObject, signature, varArg);
    }

    private Integer handleIntMethod(DvmObject<?> dvmObject, String signature, VarArg varArg) {
        if ("java/io/InputStream->read([B)I".equals(signature)
                || "java/io/FileInputStream->read([B)I".equals(signature)) {
            InputStream is = (InputStream) dvmObject.getValue();
            ByteArray arr = varArg.getObjectArg(0);
            byte[] buf = new byte[arr.length()];
            try {
                int n = is.read(buf);
                if (n > 0) {
                    arr.setData(0, Arrays.copyOf(buf, n));
                }
                return n;
            } catch (IOException e) {
                return -1;
            }
        }
        if ("java/io/InputStream->read([BII)I".equals(signature)
                || "java/io/FileInputStream->read([BII)I".equals(signature)) {
            InputStream is = (InputStream) dvmObject.getValue();
            ByteArray arr = varArg.getObjectArg(0);
            int off = varArg.getIntArg(1);
            int len = varArg.getIntArg(2);
            byte[] buf = new byte[len];
            try {
                int n = is.read(buf, 0, len);
                if (n > 0) {
                    arr.setData(off, Arrays.copyOf(buf, n));
                }
                return n;
            } catch (IOException e) {
                return -1;
            }
        }
        return null;
    }

    @Override
    public boolean callBooleanMethodV(BaseVM vm, DvmObject<?> dvmObject, String signature, VaList vaList) {
        Boolean res = handleBooleanMethod(dvmObject, signature, () -> vaList.getIntArg(0) != 0);
        return res != null ? res : super.callBooleanMethodV(vm, dvmObject, signature, vaList);
    }

    @Override
    public boolean callBooleanMethod(BaseVM vm, DvmObject<?> dvmObject, String signature, VarArg varArg) {
        Boolean res = handleBooleanMethod(dvmObject, signature, () -> varArg.getIntArg(0) != 0);
        return res != null ? res : super.callBooleanMethod(vm, dvmObject, signature, varArg);
    }

    private Boolean handleBooleanMethod(DvmObject<?> dvmObject, String signature, java.util.function.BooleanSupplier arg0) {
        if ("java/io/File->exists()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).exists();
        }
        if ("java/io/File->mkdirs()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).mkdirs();
        }
        if ("java/io/File->delete()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).delete();
        }
        if ("java/io/File->setReadOnly()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).setReadOnly();
        }
        if ("java/io/File->setWritable(Z)Z".equals(signature) || "java/io/File->setWritable(ZZ)Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).setWritable(arg0.getAsBoolean());
        }
        if ("java/io/File->setReadable(Z)Z".equals(signature) || "java/io/File->setReadable(ZZ)Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).setReadable(arg0.getAsBoolean());
        }
        if ("java/io/File->canRead()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).canRead();
        }
        if ("java/io/File->canWrite()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).canWrite();
        }
        if ("java/io/File->isFile()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).isFile();
        }
        if ("java/io/File->isDirectory()Z".equals(signature)) {
            return resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue())).isDirectory();
        }
        if ("java/io/File->createNewFile()Z".equals(signature)) {
            try {
                File f = resolveVirtualOrRealFile(String.valueOf(dvmObject.getValue()));
                if (f.getParentFile() != null && !f.getParentFile().exists()) {
                    f.getParentFile().mkdirs();
                }
                return f.createNewFile();
            } catch (IOException e) {
                return false;
            }
        }
        return null;
    }

    @Override
    public void callStaticVoidMethod(BaseVM vm, DvmClass dvmClass, String signature, VarArg varArg) {
        if ("com/github/catvod/spider/InitOrigin->init(Landroid/content/Context;)V".equals(signature)
                || "com/github/catvod/spider/Init->init(Landroid/content/Context;)V".equals(signature)
                || "com/github/catvod/spider/InitOrigin->setClass(Ljava/lang/Class;)V".equals(signature)
                || "com/github/catvod/spider/Init->setClass(Ljava/lang/Class;)V".equals(signature)) {
            return;
        }
        super.callStaticVoidMethod(vm, dvmClass, signature, varArg);
    }

    @Override
    public void callStaticVoidMethodV(BaseVM vm, DvmClass dvmClass, String signature, VaList vaList) {
        if ("com/github/catvod/spider/InitOrigin->init(Landroid/content/Context;)V".equals(signature)
                || "com/github/catvod/spider/Init->init(Landroid/content/Context;)V".equals(signature)
                || "com/github/catvod/spider/InitOrigin->setClass(Ljava/lang/Class;)V".equals(signature)
                || "com/github/catvod/spider/Init->setClass(Ljava/lang/Class;)V".equals(signature)) {
            return;
        }
        super.callStaticVoidMethodV(vm, dvmClass, signature, vaList);
    }

    @Override
    public void callVoidMethodV(BaseVM vm, DvmObject<?> dvmObject, String signature, VaList vaList) {
        if (!handleVoidMethod(dvmObject, signature, vaList)) {
            super.callVoidMethodV(vm, dvmObject, signature, vaList);
        }
    }

    @Override
    public void callVoidMethod(BaseVM vm, DvmObject<?> dvmObject, String signature, VarArg varArg) {
        if (!handleVoidMethod(dvmObject, signature, varArg)) {
            super.callVoidMethod(vm, dvmObject, signature, varArg);
        }
    }

    private boolean handleVoidMethod(DvmObject<?> dvmObject, String signature, VarArg varArg) {
        if ("java/io/InputStream->close()V".equals(signature)
                || "java/io/FileInputStream->close()V".equals(signature)) {
            try {
                ((InputStream) dvmObject.getValue()).close();
            } catch (IOException ignored) {
            }
            return true;
        }
        if ("java/io/OutputStream->close()V".equals(signature)
                || "java/io/FileOutputStream->close()V".equals(signature)) {
            try {
                ((OutputStream) dvmObject.getValue()).close();
            } catch (IOException ignored) {
            }
            return true;
        }
        if ("java/io/OutputStream->write([BII)V".equals(signature)
                || "java/io/FileOutputStream->write([BII)V".equals(signature)
                || "java/io/ByteArrayOutputStream->write([BII)V".equals(signature)) {
            OutputStream os = (OutputStream) dvmObject.getValue();
            ByteArray arr = varArg.getObjectArg(0);
            int off = varArg.getIntArg(1);
            int len = varArg.getIntArg(2);
            try {
                os.write(arr.getValue(), off, len);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return true;
        }
        if ("java/io/OutputStream->write([B)V".equals(signature)
                || "java/io/FileOutputStream->write([B)V".equals(signature)) {
            OutputStream os = (OutputStream) dvmObject.getValue();
            ByteArray arr = varArg.getObjectArg(0);
            try {
                os.write(arr.getValue());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return true;
        }
        return false;
    }

    @Override
    public DvmObject<?> newObjectV(BaseVM vm, DvmClass dvmClass, String signature, VaList vaList) {
        DvmObject<?> obj = handleNewObject(dvmClass, signature, vaList);
        return obj != null ? obj : super.newObjectV(vm, dvmClass, signature, vaList);
    }

    @Override
    public DvmObject<?> newObject(BaseVM vm, DvmClass dvmClass, String signature, VarArg varArg) {
        DvmObject<?> obj = handleNewObject(dvmClass, signature, varArg);
        return obj != null ? obj : super.newObject(vm, dvmClass, signature, varArg);
    }

    private DvmObject<?> handleNewObject(DvmClass dvmClass, String signature, VarArg varArg) {
        if ("java/io/File-><init>(Ljava/io/File;Ljava/lang/String;)V".equals(signature)) {
            String parent = String.valueOf(varArg.getObjectArg(0).getValue());
            String child = String.valueOf(varArg.getObjectArg(1).getValue());
            String joined = parent.endsWith("/") || parent.endsWith("\\") ? parent + child : parent + "/" + child;
            return dvmClass.newObject(joined);
        }
        if ("java/io/File-><init>(Ljava/lang/String;)V".equals(signature)) {
            return dvmClass.newObject(String.valueOf(varArg.getObjectArg(0).getValue()));
        }
        if ("java/io/FileInputStream-><init>(Ljava/lang/String;)V".equals(signature)) {
            File target = resolveVirtualOrRealFile(String.valueOf(varArg.getObjectArg(0).getValue()));
            try {
                return dvmClass.newObject(new FileInputStream(target));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if ("java/io/FileOutputStream-><init>(Ljava/lang/String;)V".equals(signature)) {
            File target = resolveVirtualOrRealFile(String.valueOf(varArg.getObjectArg(0).getValue()));
            if (target.getParentFile() != null) target.getParentFile().mkdirs();
            try {
                return dvmClass.newObject(new FileOutputStream(target));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if ("java/io/ByteArrayOutputStream-><init>()V".equals(signature)) {
            return dvmClass.newObject(new ByteArrayOutputStream());
        }
        if ("java/nio/ByteBuffer->wrap([B)Ljava/nio/ByteBuffer;".equals(signature)) {
            ByteArray arr = varArg.getObjectArg(0);
            return dvmClass.newObject(ByteBuffer.wrap(arr.getValue()));
        }
        if ("dalvik/system/DexClassLoader-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/ClassLoader;)V".equals(signature)
                || "dalvik/system/PathClassLoader-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/ClassLoader;)V".equals(signature)
                || "dalvik/system/PathClassLoader-><init>(Ljava/lang/String;Ljava/lang/ClassLoader;)V".equals(signature)) {
            String dexPath = String.valueOf(varArg.getObjectArg(0).getValue());
            File mapped = mapVirtualPath(dexPath);
            if (mapped != null) {
                this.capturedDexFile = mapped;
                byte[] b = captureDexAndAssetsFromFile(mapped);
                if (b != null) this.capturedDexBytes = b;
            } else {
                File f = new File(dexPath);
                if (f.isFile()) {
                    this.capturedDexFile = f;
                    byte[] b = captureDexAndAssetsFromFile(f);
                    if (b != null) this.capturedDexBytes = b;
                }
            }
            return dvmClass.newObject(dexPath);
        }
        if ("dalvik/system/InMemoryDexClassLoader-><init>(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V".equals(signature)) {
            Object raw = varArg.getObjectArg(0).getValue();
            if (raw instanceof ByteBuffer) {
                ByteBuffer bb = (ByteBuffer) raw;
                byte[] dup = new byte[bb.remaining()];
                bb.duplicate().get(dup);
                if (isDexMagic(dup)) {
                    this.capturedDexBytes = dup;
                }
            } else if (raw instanceof byte[] && isDexMagic((byte[]) raw)) {
                this.capturedDexBytes = (byte[]) raw;
            }
            return dvmClass.newObject("in-memory-dex");
        }
        if ("dalvik/system/InMemoryDexClassLoader-><init>([Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V".equals(signature)) {
            Object raw = varArg.getObjectArg(0).getValue();
            if (raw instanceof DvmObject[]) {
                for (DvmObject<?> item : (DvmObject<?>[]) raw) {
                    if (item != null && item.getValue() instanceof ByteBuffer) {
                        ByteBuffer bb = (ByteBuffer) item.getValue();
                        byte[] dup = new byte[bb.remaining()];
                        bb.duplicate().get(dup);
                        if (isDexMagic(dup)) {
                            this.capturedDexBytes = dup;
                            break;
                        }
                    }
                }
            }
            return dvmClass.newObject("in-memory-dex-array");
        }
        return null;
    }

    private static void deleteDirQuietly(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) {
                if (f.isDirectory()) deleteDirQuietly(f);
                else f.delete();
            }
        }
        dir.delete();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: UnidbgGuardUnpacker <guarded.jar> <out.dex>");
            System.exit(2);
        }
        System.setProperty("solis.unidbg.verbose", "true");
        File out = unpackToDex(new File(args[0]), new File(args[1]));
        System.out.println("UNPACK_OK: " + out.getAbsolutePath() + " size=" + out.length());
    }
}
