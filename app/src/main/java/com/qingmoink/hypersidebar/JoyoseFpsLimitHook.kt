package com.qingmoink.hypersidebar

import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/**
 * Hooks `com.xiaomi.joyose` (`MiDFUtils`, obfuscated across Joyose versions) to
 * block Joyose cloud/thermal dynamic FPS throttling without disabling cloud
 * configs or breaking normal game optimizations:
 *
 * 1. Intercepts `(Context, String pkg, float/int fps, int reason)` limiter calls
 *    when `pkg != null && fps > 0`, returning immediately and clearing
 *    `/data/system/mcd/df` & `/data/system/mcd/dfi`.
 * 2. Passes through `pkg == null || fps <= 0` calls (restore / clear limit).
 * 3. Hooks the zero-arg `int` FPS limit reader (`readFpsInFile`) to return `-1`
 *    while enabled so upper Joyose state machines see no active frame cap.
 */
internal object JoyoseFpsLimitHook {
    private const val TAG = "HGT-JoyoseFps"
    private const val MCD_DF_PATH = "/data/system/mcd/df"
    private const val MCD_DFI_PATH = "/data/system/mcd/dfi"

    @Volatile
    private var cachedAppContext: Context? = null
    private val statsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HGT-JoyoseFpsStats").apply { isDaemon = true }
    }

    private val KNOWN_CANDIDATE_CLASSES = arrayOf(
        "com.xiaomi.joyose.utils.w",
        "com.xiaomi.joyose.utils.v",
        "com.xiaomi.joyose.utils.x",
        "com.xiaomi.joyose.utils.y",
        "com.xiaomi.joyose.utils.z",
        "com.xiaomi.joyose.utils.u",
        "com.xiaomi.joyose.utils.a0",
        "com.xiaomi.joyose.utils.b0",
        "com.xiaomi.joyose.utils.c0",
        "com.xiaomi.joyose.utils.MiDFUtils"
    )

    private data class TargetMatch(
        val targetClass: Class<*>,
        val readerMethodName: String?
    )

    private data class DexCandidate(
        val className: String,
        val readerMethodName: String?,
        val hasStrongTag: Boolean
    )

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        apkPath: String?,
        isEnabled: () -> Boolean
    ) {
        if (isEnabled()) {
            clearMcdDfFiles()
        }

        val match = findTargetClass(classLoader, apkPath)
        if (match == null) {
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "JoyoseFps",
                "Failed to locate MiDFUtils in Joyose (apkPath=${apkPath != null})"
            )
            return
        }

        val cls = match.targetClass
        val zeroArgIntMethods = ArrayList<Method>()
        var floatHooks = 0
        var intHooks = 0
        var getterHooked = false

        for (method in cls.declaredMethods) {
            val params = method.parameterTypes
            when {
                params.size == 4 &&
                    params[0] == Context::class.java &&
                    params[1] == String::class.java &&
                    params[2] == Float::class.javaPrimitiveType &&
                    params[3] == Int::class.javaPrimitiveType -> {
                    if (hookLimiterMethod(xposed, method, isFloat = true, isEnabled = isEnabled)) {
                        floatHooks++
                    }
                }
                params.size == 4 &&
                    params[0] == Context::class.java &&
                    params[1] == String::class.java &&
                    params[2] == Int::class.javaPrimitiveType &&
                    params[3] == Int::class.javaPrimitiveType -> {
                    if (hookLimiterMethod(xposed, method, isFloat = false, isEnabled = isEnabled)) {
                        intHooks++
                    }
                }
                params.isEmpty() && method.returnType == Int::class.javaPrimitiveType -> {
                    zeroArgIntMethods.add(method)
                }
            }
        }

        val getter = pickStateGetter(zeroArgIntMethods, match.readerMethodName)
        if (getter != null) {
            runCatching {
                getter.isAccessible = true
                xposed.hook(getter)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-df-state-${getter.name}")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (isEnabled()) {
                            return@Hooker -1
                        }
                        chain.proceed()
                    })
                getterHooked = true
            }.onFailure {
                Log.w(TAG, "Failed to hook MiDFUtils state getter ${getter.name}", it)
            }
        }

        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "JoyoseFps",
            "MiDFUtils hooks installed (${cls.name}: float=$floatHooks, int=$intHooks, getter=${getter?.name ?: "none"}/$getterHooked, enabled=${isEnabled()})"
        )
    }

    fun onUnlockStateChanged(enabled: Boolean) {
        if (enabled) {
            clearMcdDfFiles()
        }
        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "JoyoseFps",
            "Cloud FPS limit blocker toggled: enabled=$enabled"
        )
    }

    private fun hookLimiterMethod(
        xposed: XposedInterface,
        method: Method,
        isFloat: Boolean,
        isEnabled: () -> Boolean
    ): Boolean = runCatching {
        method.isAccessible = true
        val kind = if (isFloat) "f" else "i"
        xposed.hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("hgt-perftheme/joyose-df-limit-${method.name}-$kind")
            .intercept(XposedInterface.Hooker { chain ->
                if (!isEnabled()) {
                    return@Hooker chain.proceed()
                }
                val ctx = (chain.args.getOrNull(0) as? Context)?.also {
                    cachedAppContext = it.applicationContext ?: it
                } ?: cachedAppContext
                val pkg = chain.args.getOrNull(1) as? String
                val fps = (chain.args.getOrNull(2) as? Number)?.toFloat() ?: 0f
                val reason = (chain.args.getOrNull(3) as? Number)?.toInt() ?: 0
                if (pkg != null && fps > 0f) {
                    clearMcdDfFiles()
                    recordBlockedRequest(ctx)
                    val fpsStr = if (isFloat) fps.toString() else fps.toInt().toString()
                    ModuleLogger.xposed(
                        LogEntryLevel.INFO,
                        "JoyoseFps",
                        "Blocked cloud FPS limit (${method.name}): pkg=$pkg, targetFps=$fpsStr, reason=$reason",
                        context = ctx
                    )
                    return@Hooker null
                }
                chain.proceed()
            })
        true
    }.onFailure {
        Log.w(TAG, "Failed to hook MiDFUtils limiter ${method.name}", it)
    }.getOrDefault(false)

    private fun recordBlockedRequest(context: Context?) {
        val targetCtx = context?.applicationContext ?: context ?: cachedAppContext ?: runCatching {
            val at = Class.forName("android.app.ActivityThread")
            at.getMethod("currentApplication").invoke(null) as? Context
        }.getOrNull() ?: return
        statsExecutor.execute {
            runCatching {
                targetCtx.contentResolver.call(
                    PreviewProvider.CONTENT_URI,
                    PreviewProvider.METHOD_RECORD_FPS_BLOCK,
                    null,
                    null
                )
            }
        }
    }

    private fun clearMcdDfFiles() {
        truncateIfNonEmpty(MCD_DF_PATH)
        truncateIfNonEmpty(MCD_DFI_PATH)
    }

    private fun truncateIfNonEmpty(path: String) {
        runCatching {
            val file = File(path)
            if (file.exists() && file.length() > 0L) {
                FileOutputStream(file, false).use { /* truncate to 0 bytes */ }
            }
        }
    }

    private fun findTargetClass(classLoader: ClassLoader, apkPath: String?): TargetMatch? {
        // 1. DEX anchor scan first when apkPath is available so we also identify the exact reader method
        if (!apkPath.isNullOrBlank()) {
            val dexCandidates = runCatching { scanApkForMiDfUtils(apkPath) }.getOrDefault(emptyList())
            for (cand in dexCandidates) {
                val cls = runCatching { Class.forName(cand.className, false, classLoader) }.getOrNull()
                    ?: continue
                if (hasDfSignatures(cls, requireBoth = false)) {
                    return TargetMatch(cls, cand.readerMethodName)
                }
            }
        }

        // 2. Known obfuscated class names fast-path
        for (name in KNOWN_CANDIDATE_CLASSES) {
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            if (hasDfSignatures(cls, requireBoth = true)) {
                return TargetMatch(cls, null)
            }
        }

        // 3. Alphabet scan fallback under com.xiaomi.joyose.utils.*
        for (ch in 'a'..'z') {
            val name = "com.xiaomi.joyose.utils.$ch"
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            if (hasDfSignatures(cls, requireBoth = true)) {
                return TargetMatch(cls, null)
            }
        }
        return null
    }

    private fun hasDfSignatures(cls: Class<*>, requireBoth: Boolean): Boolean {
        var hasFloat = false
        var hasInt = false
        for (method in cls.declaredMethods) {
            val p = method.parameterTypes
            if (p.size == 4 && p[0] == Context::class.java && p[1] == String::class.java) {
                if (p[2] == Float::class.javaPrimitiveType && p[3] == Int::class.javaPrimitiveType) {
                    hasFloat = true
                } else if (p[2] == Int::class.javaPrimitiveType && p[3] == Int::class.javaPrimitiveType) {
                    hasInt = true
                }
            }
        }
        return if (requireBoth) (hasFloat && hasInt) else (hasFloat || hasInt)
    }

    private fun pickStateGetter(candidates: List<Method>, preferredName: String?): Method? {
        if (candidates.isEmpty()) return null
        if (!preferredName.isNullOrBlank()) {
            candidates.firstOrNull { it.name == preferredName }?.let { return it }
        }
        if (candidates.size == 1) return candidates[0]
        return candidates.firstOrNull { it.name == "d" }
    }

    private fun scanApkForMiDfUtils(apkPath: String): List<DexCandidate> {
        val strong = ArrayList<DexCandidate>()
        val weak = ArrayList<DexCandidate>()
        ZipFile(File(apkPath)).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (name.startsWith("classes") && name.endsWith(".dex") && '/' !in name) {
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    scanDexBytes(bytes, strong, weak)
                }
            }
        }
        strong.addAll(weak)
        return strong
    }

    private fun scanDexBytes(
        dex: ByteArray,
        strongOut: MutableList<DexCandidate>,
        weakOut: MutableList<DexCandidate>
    ) {
        if (dex.size < 112) return
        val buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsSize = buf.getInt(56)
        val stringIdsOff = buf.getInt(60)
        val typeIdsSize = buf.getInt(64)
        val typeIdsOff = buf.getInt(68)
        val methodIdsSize = buf.getInt(88)
        val methodIdsOff = buf.getInt(92)
        val classDefsSize = buf.getInt(96)
        val classDefsOff = buf.getInt(100)

        var dfPathStrId = -1
        val strongTagStrIds = HashSet<Int>()
        val readerTagStrIds = HashSet<Int>()

        for (i in 0 until stringIdsSize) {
            val s = readDexString(dex, buf, stringIdsOff, i) ?: continue
            when {
                s == MCD_DF_PATH -> dfPathStrId = i
                s.contains("MiDFUtils") || s.contains("writeToFile skip low fps") -> strongTagStrIds.add(i)
                s.contains("readFpsInFile") -> readerTagStrIds.add(i)
            }
        }
        if (dfPathStrId < 0) return

        val posHolder = IntArray(1)
        for (i in 0 until classDefsSize) {
            val defOff = classDefsOff + i * 32
            if (defOff + 32 > dex.size) break
            val classIdx = buf.getInt(defOff)
            val classDataOff = buf.getInt(defOff + 24)
            if (classDataOff <= 0 || classDataOff >= dex.size || classIdx < 0 || classIdx >= typeIdsSize) {
                continue
            }

            posHolder[0] = classDataOff
            val staticFields = readUleb128(dex, posHolder)
            val instanceFields = readUleb128(dex, posHolder)
            val directMethods = readUleb128(dex, posHolder)
            val virtualMethods = readUleb128(dex, posHolder)
            repeat(staticFields + instanceFields) {
                readUleb128(dex, posHolder)
                readUleb128(dex, posHolder)
            }

            var refsDfPath = false
            var refsStrongTag = false
            var readerMethodName: String? = null

            for (methodCount in intArrayOf(directMethods, virtualMethods)) {
                var methodIdx = 0
                repeat(methodCount) {
                    methodIdx += readUleb128(dex, posHolder)
                    readUleb128(dex, posHolder) // access flags
                    val codeOff = readUleb128(dex, posHolder)
                    if (codeOff > 0 && codeOff + 16 <= dex.size) {
                        val insnsSize = buf.getInt(codeOff + 12)
                        val insnsStart = codeOff + 16
                        if (insnsSize > 0 && insnsStart + insnsSize * 2 <= dex.size) {
                            val flags = scanCodeItemForAnchors(
                                buf,
                                insnsStart,
                                insnsSize,
                                dfPathStrId,
                                strongTagStrIds,
                                readerTagStrIds
                            )
                            if ((flags and 1) != 0) refsDfPath = true
                            if ((flags and 2) != 0) refsStrongTag = true
                            if ((flags and 4) != 0 && readerMethodName == null &&
                                methodIdx in 0 until methodIdsSize
                            ) {
                                val nameIdx = buf.getInt(methodIdsOff + methodIdx * 8 + 4)
                                readerMethodName = readDexString(dex, buf, stringIdsOff, nameIdx)
                            }
                        }
                    }
                }
            }

            if (refsDfPath) {
                val typeDescIdx = buf.getInt(typeIdsOff + classIdx * 4)
                val desc = readDexString(dex, buf, stringIdsOff, typeDescIdx) ?: continue
                if (desc.startsWith("L") && desc.endsWith(";")) {
                    val className = desc.substring(1, desc.length - 1).replace('/', '.')
                    val cand = DexCandidate(className, readerMethodName, refsStrongTag)
                    if (refsStrongTag) strongOut.add(cand) else weakOut.add(cand)
                }
            }
        }
    }

    private fun scanCodeItemForAnchors(
        buf: ByteBuffer,
        insnsStart: Int,
        insnsSize: Int,
        dfPathStrId: Int,
        strongTagStrIds: Set<Int>,
        readerTagStrIds: Set<Int>
    ): Int {
        var flags = 0
        var pc = 0
        while (pc < insnsSize) {
            val w0 = buf.getShort(insnsStart + pc * 2).toInt() and 0xFFFF
            if (w0 == 0x0100 && pc + 2 < insnsSize) {
                val sz = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                pc += 4 + sz * 2
                continue
            } else if (w0 == 0x0200 && pc + 2 < insnsSize) {
                val sz = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                pc += 2 + sz * 4
                continue
            } else if (w0 == 0x0300 && pc + 4 <= insnsSize) {
                val ew = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                val sz = buf.getInt(insnsStart + (pc + 2) * 2)
                pc += 4 + (sz * ew + 1) / 2
                continue
            }
            val op = w0 and 0xFF
            if (op == 0x1a && pc + 1 < insnsSize) {
                val strIdx = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                if (strIdx == dfPathStrId) flags = flags or 1
                if (strIdx in strongTagStrIds) flags = flags or 2
                if (strIdx in readerTagStrIds) flags = flags or 4
                pc += 2
            } else if (op == 0x1b && pc + 2 < insnsSize) {
                val strIdx = buf.getInt(insnsStart + (pc + 1) * 2)
                if (strIdx == dfPathStrId) flags = flags or 1
                if (strIdx in strongTagStrIds) flags = flags or 2
                if (strIdx in readerTagStrIds) flags = flags or 4
                pc += 3
            } else {
                pc += dalvikInsnUnits(op)
            }
        }
        return flags
    }

    private fun dalvikInsnUnits(op: Int): Int = when (op) {
        0x00, 0x01, 0x04, 0x07, in 0x0a..0x12, 0x1d, 0x1e, 0x21, 0x27, 0x28,
        in 0x7b..0x8f, in 0xb0..0xcf -> 1
        0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
        0x22, 0x23, 0x29, in 0x2d..0x3d, in 0x44..0x6d, in 0x90..0xaf, in 0xd0..0xe2 -> 2
        0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c,
        in 0x6e..0x78 -> 3
        0x18 -> 5
        else -> 1
    }

    private fun readDexString(dex: ByteArray, buf: ByteBuffer, stringIdsOff: Int, idx: Int): String? {
        if (idx < 0) return null
        val offPos = stringIdsOff + idx * 4
        if (offPos + 4 > dex.size) return null
        val dataOff = buf.getInt(offPos)
        if (dataOff <= 0 || dataOff >= dex.size) return null
        val p = IntArray(1).apply { this[0] = dataOff }
        readUleb128(dex, p) // utf16 length
        val start = p[0]
        var end = start
        while (end < dex.size && dex[end].toInt() != 0) end++
        return String(dex, start, end - start, StandardCharsets.UTF_8)
    }

    private fun readUleb128(data: ByteArray, pos: IntArray): Int {
        var result = 0
        var shift = 0
        var p = pos[0]
        while (p < data.size) {
            val b = data[p++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        pos[0] = p
        return result
    }
}
