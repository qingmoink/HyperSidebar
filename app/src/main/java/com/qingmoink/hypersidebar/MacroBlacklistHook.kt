package com.qingmoink.hypersidebar

import io.github.libxposed.api.XposedInterface
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Dynamically locates and hooks SecurityCenter's Auto Combo (Game Macro)
 * app blacklist checker without hardcoding obfuscated class or method names.
 *
 * In SecurityCenter (`com.miui.securitycenter`), Game Turbo blocks Auto Combo
 * for two combined blacklists inside a single helper method `(String) -> boolean`:
 * 1. A hardcoded list of ~36 popular games (Honor of Kings, LoL Wild Rift,
 *    Sky, Onmyoji, etc.).
 * 2. A cloud-controlled list persisted under `pref_gb_unsupport_macro_apps`
 *    (synced from `UnSupportMacro`).
 *
 * By scanning the installed SecurityCenter DEX for the exact unobfuscated
 * preference key `"pref_gb_unsupport_macro_apps"`, we resolve the obfuscated
 * helper class & blacklist-check method across SecurityCenter versions and
 * return `false` (not blacklisted) whenever the user enables this toggle.
 */
internal object MacroBlacklistHook {
    private const val PREF_KEY = "pref_gb_unsupport_macro_apps"
    private val PREF_KEY_BYTES = PREF_KEY.toByteArray(Charsets.UTF_8)
    private val started = AtomicBoolean(false)

    internal data class TargetMethod(
        val className: String,
        val methodName: String
    )

    fun installAsync(
        xposed: XposedInterface,
        apkPath: String?,
        classLoader: ClassLoader,
        isBypassEnabled: () -> Boolean
    ) {
        if (apkPath.isNullOrEmpty() || !started.compareAndSet(false, true)) return
        val thread = Thread({
            runCatching {
                val target = resolveFromApk(apkPath)
                if (target == null) {
                    ModuleLogger.xposed(
                        LogEntryLevel.WARN,
                        "MacroBlacklist",
                        "Could not locate Auto Combo blacklist method in $apkPath"
                    )
                    return@runCatching
                }
                val clazz = Class.forName(target.className, false, classLoader)
                val method = clazz.getDeclaredMethod(target.methodName, String::class.java)
                method.isAccessible = true
                xposed.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/macro-blacklist")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (isBypassEnabled()) {
                            return@Hooker false
                        }
                        chain.proceed()
                    })
                ModuleLogger.xposed(
                    LogEntryLevel.INFO,
                    "MacroBlacklist",
                    "Hooked Auto Combo blacklist check: ${target.className}.${target.methodName}(String)"
                )
            }.onFailure { t ->
                ModuleLogger.xposed(
                    LogEntryLevel.WARN,
                    "MacroBlacklist",
                    "Failed to install Auto Combo blacklist hook",
                    t
                )
            }
        }, "HGT-MacroBlacklistInit")
        thread.isDaemon = true
        thread.start()
    }

    internal fun resolveFromApk(apkPath: String): TargetMethod? {
        val file = File(apkPath)
        if (!file.isFile || !file.canRead()) return null
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!name.startsWith("classes") || !name.endsWith(".dex") || '/' in name) continue
                val dex = zip.getInputStream(entry).use { it.readBytes() }
                if (!containsBytes(dex, PREF_KEY_BYTES)) continue
                val found = resolveFromDex(dex)
                if (found != null) return found
            }
        }
        return null
    }

    private fun resolveFromDex(dex: ByteArray): TargetMethod? {
        if (dex.size < 112) return null
        val stringIdsSize = readU32(dex, 56)
        val stringIdsOff = readU32(dex, 60)
        val typeIdsSize = readU32(dex, 64)
        val typeIdsOff = readU32(dex, 68)
        val protoIdsSize = readU32(dex, 72)
        val protoIdsOff = readU32(dex, 76)
        val methodIdsSize = readU32(dex, 88)
        val methodIdsOff = readU32(dex, 92)
        val classDefsSize = readU32(dex, 96)
        val classDefsOff = readU32(dex, 100)

        fun readString(idx: Int): String {
            if (idx < 0 || idx >= stringIdsSize) return ""
            val dataOff = readU32(dex, stringIdsOff + idx * 4)
            var p = dataOff
            // Skip ULEB128 UTF-16 length prefix
            while (p < dex.size && (dex[p].toInt() and 0x80) != 0) p++
            p++
            var end = p
            while (end < dex.size && dex[end].toInt() != 0) end++
            return String(dex, p, end - p, Charsets.UTF_8)
        }

        // Binary-search DEX sorted string_ids table for PREF_KEY
        var lo = 0
        var hi = stringIdsSize - 1
        var targetStrIdx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val s = readString(mid)
            val cmp = s.compareTo(PREF_KEY)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> {
                    targetStrIdx = mid
                    break
                }
            }
        }
        if (targetStrIdx < 0) return null

        fun typeDesc(typeIdx: Int): String {
            if (typeIdx < 0 || typeIdx >= typeIdsSize) return ""
            return readString(readU32(dex, typeIdsOff + typeIdx * 4))
        }

        fun protoIsZeroArgList(protoIdx: Int): Boolean {
            if (protoIdx < 0 || protoIdx >= protoIdsSize) return false
            val base = protoIdsOff + protoIdx * 12
            val retType = typeDesc(readU32(dex, base + 4))
            val paramsOff = readU32(dex, base + 8)
            if (paramsOff != 0) return false
            return retType == "Ljava/util/List;" || retType == "Ljava/util/ArrayList;"
        }

        fun protoIsStringToBoolean(protoIdx: Int): Boolean {
            if (protoIdx < 0 || protoIdx >= protoIdsSize) return false
            val base = protoIdsOff + protoIdx * 12
            val retType = typeDesc(readU32(dex, base + 4))
            if (retType != "Z") return false
            val paramsOff = readU32(dex, base + 8)
            if (paramsOff == 0) return false
            val count = readU32(dex, paramsOff)
            if (count != 1) return false
            val paramType = typeDesc(readU16(dex, paramsOff + 4))
            return paramType == "Ljava/lang/String;"
        }

        val ulebPos = IntArray(1)
        fun readUleb128(): Int {
            var p = ulebPos[0]
            var result = 0
            var shift = 0
            while (true) {
                val b = dex[p++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            ulebPos[0] = p
            return result
        }

        for (i in 0 until classDefsSize) {
            val defOff = classDefsOff + i * 32
            val classDataOff = readU32(dex, defOff + 24)
            if (classDataOff == 0) continue

            ulebPos[0] = classDataOff
            val staticFieldsSize = readUleb128()
            val instanceFieldsSize = readUleb128()
            val directMethodsSize = readUleb128()
            readUleb128() // virtualMethodsSize

            // Skip field tables
            repeat(staticFieldsSize + instanceFieldsSize) {
                readUleb128()
                readUleb128()
            }

            // Collect direct (including static) methods of this class
            var mid = 0
            val directMids = IntArray(directMethodsSize)
            val directCodeOffs = IntArray(directMethodsSize)
            var getterMid = -1

            for (m in 0 until directMethodsSize) {
                mid += readUleb128()
                readUleb128() // access_flags
                val codeOff = readUleb128()
                directMids[m] = mid
                directCodeOffs[m] = codeOff
                if (codeOff == 0 || mid >= methodIdsSize) continue

                if (codeReferencesString(dex, codeOff, targetStrIdx)) {
                    val protoIdx = readU16(dex, methodIdsOff + mid * 8 + 2)
                    if (protoIsStringToBoolean(protoIdx)) {
                        // Case A: preference key lookup inlined directly inside the (String)->boolean checker
                        val classIdx = readU16(dex, methodIdsOff + mid * 8)
                        val nameIdx = readU32(dex, methodIdsOff + mid * 8 + 4)
                        return TargetMethod(
                            className = descriptorToClassName(typeDesc(classIdx)),
                            methodName = readString(nameIdx)
                        )
                    } else if (protoIsZeroArgList(protoIdx)) {
                        // Case B: dedicated getter method (e.g. v1.f()) returning List/ArrayList
                        getterMid = mid
                    }
                }
            }

            if (getterMid >= 0) {
                for (m in 0 until directMethodsSize) {
                    val candidateMid = directMids[m]
                    val codeOff = directCodeOffs[m]
                    if (codeOff == 0 || candidateMid == getterMid || candidateMid >= methodIdsSize) continue
                    val protoIdx = readU16(dex, methodIdsOff + candidateMid * 8 + 2)
                    if (!protoIsStringToBoolean(protoIdx)) continue
                    if (codeInvokesMethod(dex, codeOff, getterMid)) {
                        val classIdx = readU16(dex, methodIdsOff + candidateMid * 8)
                        val nameIdx = readU32(dex, methodIdsOff + candidateMid * 8 + 4)
                        return TargetMethod(
                            className = descriptorToClassName(typeDesc(classIdx)),
                            methodName = readString(nameIdx)
                        )
                    }
                }
            }
        }
        return null
    }

    private fun codeReferencesString(dex: ByteArray, codeOff: Int, targetStrIdx: Int): Boolean {
        val insnsSize = readU32(dex, codeOff + 12)
        val start = codeOff + 16
        val end = start + insnsSize * 2
        var pos = start
        while (pos + 2 <= end) {
            val unit = readU16(dex, pos)
            val op = unit and 0xFF
            if (op == 0x1a && pos + 4 <= end) {
                if (readU16(dex, pos + 2) == targetStrIdx) return true
            } else if (op == 0x1b && pos + 6 <= end) {
                if (readU32(dex, pos + 2) == targetStrIdx) return true
            }
            val width = dalvikInstructionWidthUnits(dex, pos, unit)
            if (width <= 0) break
            pos += width * 2
        }
        return false
    }

    private fun codeInvokesMethod(dex: ByteArray, codeOff: Int, targetMid: Int): Boolean {
        val insnsSize = readU32(dex, codeOff + 12)
        val start = codeOff + 16
        val end = start + insnsSize * 2
        var pos = start
        while (pos + 2 <= end) {
            val unit = readU16(dex, pos)
            val op = unit and 0xFF
            if ((op in 0x6e..0x72 || op in 0x74..0x78) && pos + 6 <= end) {
                if (readU16(dex, pos + 2) == targetMid) return true
            }
            val width = dalvikInstructionWidthUnits(dex, pos, unit)
            if (width <= 0) break
            pos += width * 2
        }
        return false
    }

    private fun dalvikInstructionWidthUnits(dex: ByteArray, pos: Int, unit: Int): Int {
        val op = unit and 0xFF
        if (op == 0x00) {
            return when (unit) {
                0x0100 -> readU16(dex, pos + 2) * 2 + 4
                0x0200 -> readU16(dex, pos + 2) * 4 + 2
                0x0300 -> {
                    val elemWidth = readU16(dex, pos + 2)
                    val size = readU32(dex, pos + 4)
                    ((size * elemWidth + 1) / 2) + 4
                }
                else -> 1
            }
        }
        return when (op) {
            0x01, 0x04, 0x07, in 0x0a..0x12, 0x1d, 0x1e, 0x21, 0x27, 0x28,
            in 0x3e..0x43, 0x73, 0x79, 0x7a, in 0x7b..0x8f, in 0xb0..0xcf,
            in 0xe3..0xf9 -> 1

            0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
            0x22, 0x23, 0x29, in 0x2d..0x3d, in 0x44..0x6d, in 0x90..0xaf,
            in 0xd0..0xe2, 0xfe, 0xff -> 2

            0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, in 0x24..0x26, in 0x2a..0x2c,
            in 0x6e..0x72, in 0x74..0x78, 0xfc, 0xfd -> 3

            0xfa, 0xfb -> 4
            0x18 -> 5
            else -> 1
        }
    }

    private fun descriptorToClassName(desc: String): String {
        return if (desc.startsWith("L") && desc.endsWith(";")) {
            desc.substring(1, desc.length - 1).replace('/', '.')
        } else {
            desc
        }
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        val first = needle[0]
        val max = haystack.size - needle.size
        var i = 0
        while (i <= max) {
            if (haystack[i] == first) {
                var j = 1
                while (j < needle.size && haystack[i + j] == needle[j]) j++
                if (j == needle.size) return true
            }
            i++
        }
        return false
    }

    private fun readU16(buf: ByteArray, off: Int): Int {
        return (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU32(buf: ByteArray, off: Int): Int {
        return (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)
    }
}
