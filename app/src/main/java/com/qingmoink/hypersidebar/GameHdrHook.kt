package com.qingmoink.hypersidebar

import android.content.Context
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Dynamically locates and hooks SecurityCenter's Game Mode HDR support checks
 * (`isSupportGameModeHDR` — e.g. `t.b()`, `t.c()`, `performancetab/a.p(boolean)`).
 *
 * Why this is required in addition to hooking `FeatureParser` and `SystemProperties`:
 * On Dual-DPU / Vision-Enhance devices (`ro.vendor.display.hyperos.miDualDPU_support=true`),
 * SecurityCenter's `t.c()` ignores `ro.vendor.pq.disp_game_HDR_support` and instead checks
 * `GameBoxVisionEnhanceUtils.A().V()`, which starts as `false` after a restart (and stays
 * `false` for non-whitelisted games). As soon as `GameDisplayEnhanceView.z()` sees `t.c()==false`
 * while the saved DB value is `settings_hdr=4` (HDR画面), it overwrites `settings_hdr` back to
 * `0` (原始画面), causing Game HDR to reset on every restart.
 *
 * Resolved method descriptors are cached per SecurityCenter APK fingerprint in SharedPreferences
 * so subsequent restarts install the hooks synchronously inside `Application.onCreate()` before
 * any Game Turbo UI reads `settings_hdr`.
 */
internal object GameHdrHook {
    private const val FEATURE_KEY = "support_displayfeature_gamemode_HDR"
    private val FEATURE_KEY_BYTES = FEATURE_KEY.toByteArray(Charsets.UTF_8)
    private const val CACHE_PREFS = "hypersidebar_dex_cache"
    private const val KEY_APK_SIG = "hdr_apk_sig"
    private const val KEY_METHODS = "hdr_methods"
    private val started = AtomicBoolean(false)

    internal data class TargetMethod(
        val className: String,
        val methodName: String,
        val paramCount: Int
    ) {
        fun encode(): String = "$className|$methodName|$paramCount"

        companion object {
            fun decode(raw: String): TargetMethod? {
                val parts = raw.split('|')
                if (parts.size != 3) return null
                val count = parts[2].toIntOrNull() ?: return null
                if (parts[0].isBlank() || parts[1].isBlank()) return null
                return TargetMethod(parts[0], parts[1], count)
            }
        }
    }

    fun install(
        xposed: XposedInterface,
        context: Context,
        apkPath: String?,
        classLoader: ClassLoader,
        isHdrUnlocked: () -> Boolean
    ) {
        if (apkPath.isNullOrEmpty() || !started.compareAndSet(false, true)) return
        val apkFile = File(apkPath)
        val apkSig = if (apkFile.isFile) "${apkFile.lastModified()}:${apkFile.length()}" else ""
        val prefs = runCatching {
            context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        }.getOrNull()

        if (apkSig.isNotEmpty() && prefs?.getString(KEY_APK_SIG, null) == apkSig) {
            val cached = prefs.getString(KEY_METHODS, null)
                ?.split(';')
                ?.mapNotNull { TargetMethod.decode(it) }
                .orEmpty()
            if (cached.isNotEmpty()) {
                val count = hookTargets(xposed, classLoader, cached, isHdrUnlocked)
                ModuleLogger.xposed(
                    LogEntryLevel.INFO,
                    "GameHdr",
                    "Hooked $count/${cached.size} Game HDR support method(s) synchronously from cache"
                )
                return
            }
        }

        val thread = Thread({
            runCatching {
                val targets = resolveFromApk(apkPath)
                if (targets.isEmpty()) {
                    ModuleLogger.xposed(
                        LogEntryLevel.WARN,
                        "GameHdr",
                        "No Game HDR support methods located in $apkPath"
                    )
                    return@runCatching
                }
                val count = hookTargets(xposed, classLoader, targets, isHdrUnlocked)
                if (count > 0 && apkSig.isNotEmpty() && prefs != null) {
                    prefs.edit()
                        .putString(KEY_APK_SIG, apkSig)
                        .putString(KEY_METHODS, targets.joinToString(";") { it.encode() })
                        .apply()
                }
                ModuleLogger.xposed(
                    LogEntryLevel.INFO,
                    "GameHdr",
                    "Hooked $count/${targets.size} Game HDR support method(s): " +
                        targets.joinToString(", ") { "${it.className}.${it.methodName}/${it.paramCount}" }
                )
            }.onFailure { t ->
                ModuleLogger.xposed(
                    LogEntryLevel.WARN,
                    "GameHdr",
                    "Failed to install Game HDR support hooks",
                    t
                )
            }
        }, "HGT-GameHdrInit")
        thread.isDaemon = true
        thread.start()
    }

    private fun hookTargets(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        targets: List<TargetMethod>,
        isHdrUnlocked: () -> Boolean
    ): Int {
        var hooked = 0
        for ((idx, target) in targets.withIndex()) {
            runCatching {
                val clazz = Class.forName(target.className, false, classLoader)
                val method = when (target.paramCount) {
                    0 -> clazz.getDeclaredMethod(target.methodName)
                    1 -> clazz.getDeclaredMethod(target.methodName, Boolean::class.javaPrimitiveType)
                    else -> null
                } ?: return@runCatching
                if (method.returnType != Boolean::class.javaPrimitiveType) return@runCatching
                method.isAccessible = true
                xposed.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/game-hdr-support-$idx")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (isHdrUnlocked()) {
                            return@Hooker true
                        }
                        chain.proceed()
                    })
                hooked++
            }
        }
        return hooked
    }

    internal fun resolveFromApk(apkPath: String): List<TargetMethod> {
        val file = File(apkPath)
        if (!file.isFile || !file.canRead()) return emptyList()
        val found = LinkedHashSet<TargetMethod>()
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!name.startsWith("classes") || !name.endsWith(".dex") || '/' in name) continue
                val dex = zip.getInputStream(entry).use { it.readBytes() }
                if (!containsBytes(dex, FEATURE_KEY_BYTES)) continue
                found.addAll(resolveFromDex(dex))
            }
        }
        return found.toList()
    }

    private fun resolveFromDex(dex: ByteArray): List<TargetMethod> {
        if (dex.size < 112) return emptyList()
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
            while (p < dex.size && (dex[p].toInt() and 0x80) != 0) p++
            p++
            var end = p
            while (end < dex.size && dex[end].toInt() != 0) end++
            return String(dex, p, end - p, Charsets.UTF_8)
        }

        var lo = 0
        var hi = stringIdsSize - 1
        var targetStrIdx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = readString(mid).compareTo(FEATURE_KEY)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> {
                    targetStrIdx = mid
                    break
                }
            }
        }
        if (targetStrIdx < 0) return emptyList()

        fun typeDesc(typeIdx: Int): String {
            if (typeIdx < 0 || typeIdx >= typeIdsSize) return ""
            return readString(readU32(dex, typeIdsOff + typeIdx * 4))
        }

        fun matchingParamCount(protoIdx: Int): Int {
            if (protoIdx < 0 || protoIdx >= protoIdsSize) return -1
            val base = protoIdsOff + protoIdx * 12
            if (typeDesc(readU32(dex, base + 4)) != "Z") return -1
            val paramsOff = readU32(dex, base + 8)
            if (paramsOff == 0) return 0
            val count = readU32(dex, paramsOff)
            if (count == 1 && typeDesc(readU16(dex, paramsOff + 4)) == "Z") return 1
            return -1
        }

        val results = ArrayList<TargetMethod>()
        for (ci in 0 until classDefsSize) {
            val defOff = classDefsOff + ci * 32
            val classTypeIdx = readU32(dex, defOff)
            val classDataOff = readU32(dex, defOff + 24)
            if (classDataOff == 0) continue
            val desc = typeDesc(classTypeIdx)
            if (!desc.startsWith("Lcom/miui/gamebooster/")) continue

            val cursor = intArrayOf(classDataOff)
            val staticFields = readUleb(dex, cursor)
            val instanceFields = readUleb(dex, cursor)
            val directMethods = readUleb(dex, cursor)
            val virtualMethods = readUleb(dex, cursor)
            repeat(staticFields + instanceFields) {
                readUleb(dex, cursor)
                readUleb(dex, cursor)
            }

            fun scanList(count: Int) {
                var mid = 0
                repeat(count) {
                    mid += readUleb(dex, cursor)
                    readUleb(dex, cursor)
                    val codeOff = readUleb(dex, cursor)
                    if (codeOff == 0 || mid >= methodIdsSize) return@repeat
                    val mBase = methodIdsOff + mid * 8
                    val protoIdx = readU16(dex, mBase + 2)
                    val paramCount = matchingParamCount(protoIdx)
                    if (paramCount < 0) return@repeat
                    if (!codeReferencesString(dex, codeOff, targetStrIdx)) return@repeat
                    val mName = readString(readU32(dex, mBase + 4))
                    val className = desc.substring(1, desc.length - 1).replace('/', '.')
                    results.add(TargetMethod(className, mName, paramCount))
                }
            }
            scanList(directMethods)
            scanList(virtualMethods)
        }
        return results
    }

    private fun codeReferencesString(dex: ByteArray, codeOff: Int, targetStrIdx: Int): Boolean {
        val insnsSize = readU32(dex, codeOff + 12)
        val insnsOff = codeOff + 16
        var i = 0
        while (i < insnsSize) {
            val unit = readU16(dex, insnsOff + i * 2)
            val op = unit and 0xff
            if (op == 0x1a && i + 1 < insnsSize) {
                if (readU16(dex, insnsOff + (i + 1) * 2) == targetStrIdx) return true
                i += 2
            } else if (op == 0x1b && i + 2 < insnsSize) {
                if (readU32(dex, insnsOff + (i + 1) * 2) == targetStrIdx) return true
                i += 3
            } else {
                i += instructionWidthUnits(dex, insnsOff, i, unit)
            }
        }
        return false
    }

    private fun instructionWidthUnits(dex: ByteArray, insnsOff: Int, i: Int, unit: Int): Int {
        val op = unit and 0xff
        if (op == 0x00) {
            return when ((unit ushr 8) and 0xff) {
                0x01 -> readU16(dex, insnsOff + (i + 1) * 2) * 2 + 4
                0x02 -> readU16(dex, insnsOff + (i + 1) * 2) * 4 + 2
                0x03 -> {
                    val elemWidth = readU16(dex, insnsOff + (i + 1) * 2)
                    val size = readU32(dex, insnsOff + (i + 2) * 2)
                    ((size * elemWidth + 1) / 2) + 4
                }
                else -> 1
            }
        }
        return when (op) {
            in 0x01..0x01, 0x04, 0x07, in 0x0a..0x12, 0x1d, 0x1e, 0x21, 0x27, 0x28,
            in 0x3e..0x43, 0x73, 0x79, 0x7a, in 0x7b..0x8f, in 0xb0..0xcf -> 1
            0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23,
            0x29, in 0x2d..0x3d, in 0x44..0x6d, in 0x90..0xaf, in 0xd0..0xe2 -> 2
            0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c,
            in 0x6e..0x72, in 0x74..0x78 -> 3
            0x18 -> 5
            else -> 1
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

    private fun readU16(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xff) or ((data[off + 1].toInt() and 0xff) shl 8)

    private fun readU32(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xff) or
            ((data[off + 1].toInt() and 0xff) shl 8) or
            ((data[off + 2].toInt() and 0xff) shl 16) or
            ((data[off + 3].toInt() and 0xff) shl 24)

    private fun readUleb(data: ByteArray, cursor: IntArray): Int {
        var result = 0
        var shift = 0
        var p = cursor[0]
        while (p < data.size) {
            val b = data[p++].toInt() and 0xff
            result = result or ((b and 0x7f) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        cursor[0] = p
        return result
    }
}
