package com.solisreel.bridge;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Post-processes dex2jar / enjarify translated classes for JVM execution compatibility:
 * 1) Fixes dex2jar v2.4 swapped src/dest System.arraycopy in $d2j$hex$ decoders.
 * 2) Rewrites CONSTANT_Methodref -> CONSTANT_InterfaceMethodref for static/special interface calls.
 * 3) Rewrites enjarify self-recursive non-private invokespecial calls to target the superclass.
 * 4) Redirects org.json.JSONObject/JSONArray.getString to AndroidJsonCompat for AOSP coercion.
 */
public final class D2jFix {
    private static final String HELPER_INTERNAL_NAME = "com/solisreel/bridge/D2jFix";
    private static final String JSON_COMPAT_INTERNAL_NAME = "com/solisreel/bridge/AndroidJsonCompat";
    private static final ConcurrentHashMap<String, Boolean> CLASSPATH_INTERFACE_CACHE = new ConcurrentHashMap<>();

    private static final int[] OPCODE_LEN = new int[256];
    static {
        for (int i = 0; i < 256; i++) OPCODE_LEN[i] = 1;
        OPCODE_LEN[0x10] = 2; // bipush
        OPCODE_LEN[0x11] = 3; // sipush
        OPCODE_LEN[0x12] = 2; // ldc
        OPCODE_LEN[0x13] = 3; // ldc_w
        OPCODE_LEN[0x14] = 3; // ldc2_w
        for (int op = 0x15; op <= 0x19; op++) OPCODE_LEN[op] = 2; // iload..aload
        for (int op = 0x36; op <= 0x3A; op++) OPCODE_LEN[op] = 2; // istore..astore
        OPCODE_LEN[0x84] = 3; // iinc
        for (int op = 0x99; op <= 0xA8; op++) OPCODE_LEN[op] = 3; // ifeq..jsr
        OPCODE_LEN[0xA9] = 2; // ret
        OPCODE_LEN[0xAA] = -1; // tableswitch
        OPCODE_LEN[0xAB] = -1; // lookupswitch
        for (int op = 0xB2; op <= 0xB8; op++) OPCODE_LEN[op] = 3; // getstatic..invokestatic
        OPCODE_LEN[0xB9] = 5; // invokeinterface
        OPCODE_LEN[0xBA] = 5; // invokedynamic
        OPCODE_LEN[0xBB] = 3; // new
        OPCODE_LEN[0xBC] = 2; // newarray
        OPCODE_LEN[0xBD] = 3; // anewarray
        OPCODE_LEN[0xC0] = 3; // checkcast
        OPCODE_LEN[0xC1] = 3; // instanceof
        OPCODE_LEN[0xC4] = -1; // wide
        OPCODE_LEN[0xC5] = 4; // multianewarray
        OPCODE_LEN[0xC6] = 3; // ifnull
        OPCODE_LEN[0xC7] = 3; // ifnonnull
        OPCODE_LEN[0xC8] = 5; // goto_w
        OPCODE_LEN[0xC9] = 5; // jsr_w
    }

    public static void arraycopy(Object dest, int destPos, Object src, int srcPos, int length) {
        System.arraycopy(src, srcPos, dest, destPos, length);
    }

    public static int patchJar(File jarFile) throws IOException {
        if (jarFile == null || !jarFile.isFile()) {
            return 0;
        }
        Set<String> jarInterfaces = collectJarInterfaces(jarFile);
        File tmpFile = new File(jarFile.getParentFile(), jarFile.getName() + ".d2jfix.tmp");
        int patchedCount = 0;
        try (ZipFile inZip = new ZipFile(jarFile);
             ZipOutputStream outZip = new ZipOutputStream(new FileOutputStream(tmpFile))) {
            Enumeration<? extends ZipEntry> entries = inZip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                ZipEntry outEntry = new ZipEntry(entry.getName());
                outZip.putNextEntry(outEntry);
                if (!entry.isDirectory()) {
                    byte[] bytes;
                    try (InputStream is = inZip.getInputStream(entry)) {
                        bytes = is.readAllBytes();
                    }
                    if (entry.getName().endsWith(".class")) {
                        byte[] patched = patchClassBytes(bytes, jarInterfaces);
                        if (patched != null) {
                            bytes = patched;
                            patchedCount++;
                        }
                    }
                    outZip.write(bytes);
                }
                outZip.closeEntry();
            }
        }
        if (patchedCount > 0) {
            Files.move(tmpFile.toPath(), jarFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } else {
            tmpFile.delete();
        }
        return patchedCount;
    }

    private static Set<String> collectJarInterfaces(File jarFile) {
        Set<String> interfaces = new HashSet<>();
        try (ZipFile zip = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class")) {
                    continue;
                }
                try (InputStream is = zip.getInputStream(e)) {
                    byte[] b = is.readAllBytes();
                    ClassHeaderInfo hdr = parseClassHeader(b);
                    if (hdr != null && (hdr.accessFlags & 0x0200) != 0 && hdr.thisClassName != null) {
                        interfaces.add(hdr.thisClassName);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return interfaces;
    }

    private static boolean isInterfaceType(String internalName, Set<String> jarInterfaces) {
        if (internalName == null || internalName.isEmpty() || internalName.startsWith("[")) {
            return false;
        }
        if (jarInterfaces.contains(internalName)) {
            return true;
        }
        Boolean cached = CLASSPATH_INTERFACE_CACHE.get(internalName);
        if (cached != null) {
            return cached;
        }
        boolean isIface = false;
        try {
            Class<?> cls = Class.forName(internalName.replace('/', '.'), false, D2jFix.class.getClassLoader());
            isIface = cls.isInterface();
        } catch (Throwable ignored) {
        }
        CLASSPATH_INTERFACE_CACHE.put(internalName, isIface);
        return isIface;
    }

    private static final class ClassHeaderInfo {
        int cpCount;
        int cpEndPos;
        String[] utf8;
        int[] tagOffset;
        int[] tag;
        int[] classNameIdx;
        int[] natNameIdx;
        int[] natDescIdx;
        int[] mrefClassIdx;
        int[] mrefNatIdx;
        int accessFlags;
        int thisClassIdx;
        int superClassIdx;
        String thisClassName;
        String superClassName;
    }

    private static ClassHeaderInfo parseClassHeader(byte[] b) {
        if (b == null || b.length < 16 || u4(b, 0) != 0xCAFEBABE) {
            return null;
        }
        int pos = 8;
        int cpCount = u2(b, pos);
        pos += 2;
        if (cpCount <= 1 || cpCount > 65535) {
            return null;
        }
        ClassHeaderInfo info = new ClassHeaderInfo();
        info.cpCount = cpCount;
        info.utf8 = new String[cpCount];
        info.tagOffset = new int[cpCount];
        info.tag = new int[cpCount];
        info.classNameIdx = new int[cpCount];
        info.natNameIdx = new int[cpCount];
        info.natDescIdx = new int[cpCount];
        info.mrefClassIdx = new int[cpCount];
        info.mrefNatIdx = new int[cpCount];

        for (int i = 1; i < cpCount; i++) {
            if (pos >= b.length) return null;
            info.tagOffset[i] = pos;
            int t = b[pos++] & 0xFF;
            info.tag[i] = t;
            switch (t) {
                case 1: {
                    if (pos + 2 > b.length) return null;
                    int len = u2(b, pos);
                    pos += 2;
                    if (pos + len > b.length) return null;
                    info.utf8[i] = new String(b, pos, len, StandardCharsets.UTF_8);
                    pos += len;
                    break;
                }
                case 3:
                case 4:
                case 9:
                case 18:
                case 17:
                    pos += 4;
                    break;
                case 5:
                case 6:
                    pos += 8;
                    i++;
                    break;
                case 7:
                    info.classNameIdx[i] = u2(b, pos);
                    pos += 2;
                    break;
                case 8:
                case 16:
                case 19:
                case 20:
                    pos += 2;
                    break;
                case 10:
                case 11:
                    info.mrefClassIdx[i] = u2(b, pos);
                    info.mrefNatIdx[i] = u2(b, pos + 2);
                    pos += 4;
                    break;
                case 12:
                    info.natNameIdx[i] = u2(b, pos);
                    info.natDescIdx[i] = u2(b, pos + 2);
                    pos += 4;
                    break;
                case 15:
                    pos += 3;
                    break;
                default:
                    return null;
            }
        }
        if (pos + 6 > b.length) return null;
        info.cpEndPos = pos;
        info.accessFlags = u2(b, pos);
        info.thisClassIdx = u2(b, pos + 2);
        info.superClassIdx = u2(b, pos + 4);
        if (info.thisClassIdx > 0 && info.thisClassIdx < cpCount) {
            int nIdx = info.classNameIdx[info.thisClassIdx];
            if (nIdx > 0 && nIdx < cpCount) info.thisClassName = info.utf8[nIdx];
        }
        if (info.superClassIdx > 0 && info.superClassIdx < cpCount) {
            int nIdx = info.classNameIdx[info.superClassIdx];
            if (nIdx > 0 && nIdx < cpCount) info.superClassName = info.utf8[nIdx];
        }
        return info;
    }

    private static final class CpBuilder {
        final int baseCpCount;
        int nextIdx;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final DataOutputStream dos = new DataOutputStream(out);
        final Map<String, Integer> utf8Cache = new HashMap<>();
        final Map<Integer, Integer> classCache = new HashMap<>();
        final Map<Long, Integer> natCache = new HashMap<>();
        final Map<Long, Integer> mrefCache = new HashMap<>();

        CpBuilder(int baseCpCount) {
            this.baseCpCount = baseCpCount;
            this.nextIdx = baseCpCount;
        }

        boolean hasRoom(int slots) {
            return nextIdx + slots <= 65535;
        }

        int addUtf8(String s) throws IOException {
            Integer existing = utf8Cache.get(s);
            if (existing != null) return existing;
            byte[] raw = s.getBytes(StandardCharsets.UTF_8);
            int idx = nextIdx++;
            dos.writeByte(1);
            dos.writeShort(raw.length);
            dos.write(raw);
            utf8Cache.put(s, idx);
            return idx;
        }

        int addClass(int utf8Idx) throws IOException {
            Integer existing = classCache.get(utf8Idx);
            if (existing != null) return existing;
            int idx = nextIdx++;
            dos.writeByte(7);
            dos.writeShort(utf8Idx);
            classCache.put(utf8Idx, idx);
            return idx;
        }

        int addNat(int nameIdx, int descIdx) throws IOException {
            long key = (((long) nameIdx) << 16) | (descIdx & 0xFFFFL);
            Integer existing = natCache.get(key);
            if (existing != null) return existing;
            int idx = nextIdx++;
            dos.writeByte(12);
            dos.writeShort(nameIdx);
            dos.writeShort(descIdx);
            natCache.put(key, idx);
            return idx;
        }

        int addMethodref(int classIdx, int natIdx) throws IOException {
            long key = (((long) classIdx) << 16) | (natIdx & 0xFFFFL);
            Integer existing = mrefCache.get(key);
            if (existing != null) return existing;
            int idx = nextIdx++;
            dos.writeByte(10);
            dos.writeShort(classIdx);
            dos.writeShort(natIdx);
            mrefCache.put(key, idx);
            return idx;
        }
    }

    private static byte[] patchClassBytes(byte[] b, Set<String> jarInterfaces) {
        ClassHeaderInfo info = parseClassHeader(b);
        if (info == null) {
            return null;
        }
        int cpCount = info.cpCount;
        int cpEndPos = info.cpEndPos;

        int sysArraycopyIdx = -1;
        int sysArraycopyNatIdx = -1;
        int jsonObjGetStrIdx = -1;
        int jsonArrGetStrIdx = -1;
        Set<Integer> decodeMethodIndices = new HashSet<>();
        boolean[] methodrefIsInterface = new boolean[cpCount];

        for (int i = 1; i < cpCount; i++) {
            if (info.mrefClassIdx[i] != 0 && info.mrefNatIdx[i] != 0) {
                String cls = info.utf8[info.classNameIdx[info.mrefClassIdx[i]]];
                String mName = info.utf8[info.natNameIdx[info.mrefNatIdx[i]]];
                String mDesc = info.utf8[info.natDescIdx[info.mrefNatIdx[i]]];
                if ("java/lang/System".equals(cls)
                        && "arraycopy".equals(mName)
                        && "(Ljava/lang/Object;ILjava/lang/Object;II)V".equals(mDesc)) {
                    sysArraycopyIdx = i;
                    sysArraycopyNatIdx = info.mrefNatIdx[i];
                } else if (mName != null && mName.startsWith("$d2j$hex$")) {
                    decodeMethodIndices.add(i);
                } else if ("org/json/JSONObject".equals(cls)
                        && "getString".equals(mName)
                        && "(Ljava/lang/String;)Ljava/lang/String;".equals(mDesc)) {
                    jsonObjGetStrIdx = i;
                } else if ("org/json/JSONArray".equals(cls)
                        && "getString".equals(mName)
                        && "(I)Ljava/lang/String;".equals(mDesc)) {
                    jsonArrGetStrIdx = i;
                }
                if (info.tag[i] == 10 && isInterfaceType(cls, jarInterfaces)) {
                    methodrefIsInterface[i] = true;
                }
            }
        }

        byte[] headerCopy = new byte[cpEndPos];
        System.arraycopy(b, 0, headerCopy, 0, cpEndPos);
        byte[] tail = new byte[b.length - cpEndPos];
        System.arraycopy(b, cpEndPos, tail, 0, tail.length);

        boolean[] usedByStaticOrSpecial = new boolean[cpCount];
        boolean[] usedByVirtual = new boolean[cpCount];
        CpBuilder cpb = new CpBuilder(cpCount);

        int t = 6; // access_flags, this_class, super_class
        if (t + 2 > tail.length) return null;
        int ifaceCount = u2(tail, t);
        t += 2 + ifaceCount * 2;
        if (t + 2 > tail.length) return null;
        int fieldCount = u2(tail, t);
        t += 2;
        for (int f = 0; f < fieldCount; f++) {
            t += 6;
            int ac = u2(tail, t);
            t += 2;
            for (int a = 0; a < ac; a++) {
                t += 2;
                int al = u4(tail, t);
                t += 4 + al;
            }
        }
        if (t + 2 > tail.length) return null;
        int methodCount = u2(tail, t);
        t += 2;

        boolean modified = false;
        int d2jArraycopyRef = -1;
        int jsonCompatClassIdx = -1;
        int jsonObjCompatRef = -1;
        int jsonArrCompatRef = -1;

        for (int m = 0; m < methodCount; m++) {
            int mAccess = u2(tail, t);
            int mNameIdx = u2(tail, t + 2);
            int mDescIdx = u2(tail, t + 4);
            String mName = mNameIdx < cpCount ? info.utf8[mNameIdx] : null;
            String mDesc = mDescIdx < cpCount ? info.utf8[mDescIdx] : null;
            t += 6;
            int ac = u2(tail, t);
            t += 2;
            boolean allowSuperRewrite = (mAccess & 0x0002) == 0 // non-private
                    && (mAccess & 0x0008) == 0 // non-static
                    && mName != null && !"<init>".equals(mName) && !"<clinit>".equals(mName)
                    && info.superClassIdx > 0
                    && info.superClassName != null
                    && !"java/lang/Object".equals(info.superClassName);

            for (int a = 0; a < ac; a++) {
                int attrNameIdx = u2(tail, t);
                t += 2;
                int attrLen = u4(tail, t);
                t += 4;
                if (attrNameIdx < cpCount && "Code".equals(info.utf8[attrNameIdx]) && attrLen >= 12) {
                    int codeLen = u4(tail, t + 4);
                    int codeStart = t + 8;
                    int codeEnd = codeStart + codeLen;
                    if (codeEnd <= tail.length) {
                        int pc = codeStart;
                        List<Integer> codeOffsets = new ArrayList<>();
                        while (pc < codeEnd) {
                            codeOffsets.add(pc);
                            int op = tail[pc] & 0xFF;
                            int next = nextOpcodePos(tail, pc, codeStart, op);
                            if (next <= pc || next > codeEnd) {
                                codeOffsets = null;
                                break;
                            }
                            pc = next;
                        }
                        if (codeOffsets != null) {
                            for (int idxPos = 0; idxPos < codeOffsets.size(); idxPos++) {
                                int pos = codeOffsets.get(idxPos);
                                int op = tail[pos] & 0xFF;
                                if (op == 0xB8) { // invokestatic
                                    int cpIdx = u2(tail, pos + 1);
                                    if (cpIdx < cpCount) {
                                        usedByStaticOrSpecial[cpIdx] = true;
                                    }
                                    if (sysArraycopyIdx > 0 && decodeMethodIndices.contains(cpIdx)) {
                                        // Check d2j hex decode -> iconst_0 -> push len -> invokestatic System.arraycopy
                                        int p = pos + 3;
                                        if (p < codeEnd && (tail[p] & 0xFF) == 0x03) {
                                            p++;
                                            int lenOp = p < codeEnd ? (tail[p] & 0xFF) : -1;
                                            if (lenOp >= 0x02 && lenOp <= 0x08) p += 1;
                                            else if (lenOp == 0x10 || lenOp == 0x12) p += 2;
                                            else if (lenOp == 0x11 || lenOp == 0x13) p += 3;
                                            else p = -1;
                                            if (p > 0 && p + 2 < codeEnd && (tail[p] & 0xFF) == 0xB8 && u2(tail, p + 1) == sysArraycopyIdx) {
                                                if (d2jArraycopyRef < 0 && cpb.hasRoom(3)) {
                                                    try {
                                                        int u = cpb.addUtf8(HELPER_INTERNAL_NAME);
                                                        int c = cpb.addClass(u);
                                                        d2jArraycopyRef = cpb.addMethodref(c, sysArraycopyNatIdx);
                                                    } catch (IOException ignored) {
                                                    }
                                                }
                                                if (d2jArraycopyRef > 0) {
                                                    writeU2(tail, p + 1, d2jArraycopyRef);
                                                    modified = true;
                                                }
                                            }
                                        }
                                    }
                                } else if (op == 0xB7) { // invokespecial
                                    int cpIdx = u2(tail, pos + 1);
                                    if (cpIdx < cpCount) {
                                        usedByStaticOrSpecial[cpIdx] = true;
                                        int clsIdx = info.mrefClassIdx[cpIdx];
                                        int natIdx = info.mrefNatIdx[cpIdx];
                                        if (allowSuperRewrite && clsIdx == info.thisClassIdx && natIdx != 0) {
                                            String targetName = info.utf8[info.natNameIdx[natIdx]];
                                            String targetDesc = info.utf8[info.natDescIdx[natIdx]];
                                            if (mName.equals(targetName) && mDesc.equals(targetDesc) && cpb.hasRoom(1)) {
                                                try {
                                                    int superMref = cpb.addMethodref(info.superClassIdx, natIdx);
                                                    writeU2(tail, pos + 1, superMref);
                                                    modified = true;
                                                } catch (IOException ignored) {
                                                }
                                            }
                                        }
                                    }
                                } else if (op == 0xB6) { // invokevirtual
                                    int cpIdx = u2(tail, pos + 1);
                                    if (cpIdx < cpCount) {
                                        usedByVirtual[cpIdx] = true;
                                        if (cpIdx == jsonObjGetStrIdx) {
                                            if (jsonObjCompatRef < 0 && cpb.hasRoom(5)) {
                                                try {
                                                    if (jsonCompatClassIdx < 0) {
                                                        jsonCompatClassIdx = cpb.addClass(cpb.addUtf8(JSON_COMPAT_INTERNAL_NAME));
                                                    }
                                                    int nIdx = cpb.addUtf8("getString");
                                                    int dIdx = cpb.addUtf8("(Lorg/json/JSONObject;Ljava/lang/String;)Ljava/lang/String;");
                                                    jsonObjCompatRef = cpb.addMethodref(jsonCompatClassIdx, cpb.addNat(nIdx, dIdx));
                                                } catch (IOException ignored) {
                                                }
                                            }
                                            if (jsonObjCompatRef > 0) {
                                                tail[pos] = (byte) 0xB8; // invokestatic
                                                writeU2(tail, pos + 1, jsonObjCompatRef);
                                                modified = true;
                                            }
                                        } else if (cpIdx == jsonArrGetStrIdx) {
                                            if (jsonArrCompatRef < 0 && cpb.hasRoom(5)) {
                                                try {
                                                    if (jsonCompatClassIdx < 0) {
                                                        jsonCompatClassIdx = cpb.addClass(cpb.addUtf8(JSON_COMPAT_INTERNAL_NAME));
                                                    }
                                                    int nIdx = cpb.addUtf8("getString");
                                                    int dIdx = cpb.addUtf8("(Lorg/json/JSONArray;I)Ljava/lang/String;");
                                                    jsonArrCompatRef = cpb.addMethodref(jsonCompatClassIdx, cpb.addNat(nIdx, dIdx));
                                                } catch (IOException ignored) {
                                                }
                                            }
                                            if (jsonArrCompatRef > 0) {
                                                tail[pos] = (byte) 0xB8; // invokestatic
                                                writeU2(tail, pos + 1, jsonArrCompatRef);
                                                modified = true;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                t += attrLen;
            }
        }

        // Convert CONSTANT_Methodref (10) -> CONSTANT_InterfaceMethodref (11) when targeting an interface
        for (int i = 1; i < cpCount; i++) {
            if (methodrefIsInterface[i] && usedByStaticOrSpecial[i] && !usedByVirtual[i]) {
                headerCopy[info.tagOffset[i]] = 11;
                modified = true;
            }
        }

        if (!modified) {
            return null;
        }

        try {
            cpb.dos.flush();
            byte[] addedCp = cpb.out.toByteArray();
            ByteArrayOutputStream baos = new ByteArrayOutputStream(b.length + addedCp.length + 16);
            DataOutputStream dos = new DataOutputStream(baos);
            dos.write(headerCopy, 0, 8);
            dos.writeShort(cpb.nextIdx);
            dos.write(headerCopy, 10, cpEndPos - 10);
            dos.write(addedCp);
            dos.write(tail);
            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static int nextOpcodePos(byte[] code, int pos, int codeStart, int op) {
        int len = OPCODE_LEN[op];
        if (len > 0) {
            return pos + len;
        }
        if (op == 0xC4) { // wide
            if (pos + 1 >= code.length) return -1;
            int sub = code[pos + 1] & 0xFF;
            return pos + (sub == 0x84 ? 6 : 4);
        }
        int rel = pos - codeStart;
        int pad = (4 - ((rel + 1) & 3)) & 3;
        int base = pos + 1 + pad;
        if (op == 0xAA) { // tableswitch
            if (base + 12 > code.length) return -1;
            int low = u4(code, base + 4);
            int high = u4(code, base + 8);
            long count = (long) high - (long) low + 1L;
            if (count < 0 || count > 1_000_000L) return -1;
            return base + 12 + (int) count * 4;
        }
        if (op == 0xAB) { // lookupswitch
            if (base + 8 > code.length) return -1;
            int npairs = u4(code, base + 4);
            if (npairs < 0 || npairs > 1_000_000) return -1;
            return base + 8 + npairs * 8;
        }
        return -1;
    }

    private static void writeU2(byte[] buf, int off, int val) {
        buf[off] = (byte) ((val >>> 8) & 0xFF);
        buf[off + 1] = (byte) (val & 0xFF);
    }

    private static int u2(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static int u4(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24)
                | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8)
                | (b[off + 3] & 0xFF);
    }
}
