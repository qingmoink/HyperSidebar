package com.qingmoink.hypersidebar.ui

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

private data class MediaPhotoItem(
    val id: Long,
    val uri: Uri,
    val bucketId: String,
    val bucketName: String,
    val sizeBytes: Long
)

private data class AlbumBucket(
    val id: String?,
    val name: String,
    val count: Int
)

private enum class PhotoAccessLevel {
    NONE,
    PARTIAL,
    FULL
}

class GalleryPickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val themeMode = AppThemePrefs.load(this)
        val language = AppLanguagePrefs.load(this)
        val english = resolveEnglish(this, language)
        val dark = when (themeMode) {
            AppThemeMode.Dark -> true
            AppThemeMode.Light -> false
            AppThemeMode.System -> {
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        }
        enableEdgeToEdge(
            statusBarStyle = if (dark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            },
            navigationBarStyle = if (dark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            }
        )

        val maxSelect = intent.getIntExtra(EXTRA_MAX_SELECT, 1).coerceAtLeast(1)
        val alreadyIds = intent.getLongArrayExtra(EXTRA_ALREADY_MEDIA_IDS)?.toHashSet() ?: emptySet()
        val alreadySizes = intent.getLongArrayExtra(EXTRA_ALREADY_SIZES)?.toHashSet() ?: emptySet()
        val alreadyHashes = intent.getStringArrayListExtra(EXTRA_ALREADY_HASHES)?.toHashSet() ?: emptySet()

        setContent {
            CompositionLocalProvider(LocalAppEnglish provides english) {
                PerfMiuixTheme(themeMode) {
                    GalleryPickerScreen(
                        maxSelect = maxSelect,
                        alreadyAddedIds = alreadyIds,
                        alreadyAddedSizes = alreadySizes,
                        alreadyAddedHashes = alreadyHashes,
                        onBack = { finish() },
                        onUseSystemPicker = {
                            setResult(RESULT_USE_SYSTEM_PICKER)
                            finish()
                        },
                        onConfirm = { items ->
                            val uris = ArrayList<Uri>(items.size)
                            val ids = LongArray(items.size)
                            items.forEachIndexed { idx, item ->
                                uris.add(item.uri)
                                ids[idx] = item.id
                            }
                            setResult(
                                Activity.RESULT_OK,
                                Intent()
                                    .putParcelableArrayListExtra(EXTRA_SELECTED_URIS, uris)
                                    .putExtra(EXTRA_SELECTED_MEDIA_IDS, ids)
                            )
                            finish()
                        }
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_MAX_SELECT = "picker_max_select"
        const val EXTRA_ALREADY_MEDIA_IDS = "picker_already_media_ids"
        const val EXTRA_ALREADY_SIZES = "picker_already_sizes"
        const val EXTRA_ALREADY_HASHES = "picker_already_hashes"
        const val EXTRA_SELECTED_URIS = "picker_selected_uris"
        const val EXTRA_SELECTED_MEDIA_IDS = "picker_selected_media_ids"
        const val RESULT_USE_SYSTEM_PICKER = Activity.RESULT_FIRST_USER + 2
    }
}

private fun checkPhotoAccess(context: Context): PhotoAccessLevel {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val full = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        if (full) {
            PhotoAccessLevel.FULL
        } else {
            val partial = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
            if (partial) PhotoAccessLevel.PARTIAL else PhotoAccessLevel.NONE
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val full = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        if (full) PhotoAccessLevel.FULL else PhotoAccessLevel.NONE
    } else {
        val full = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (full) PhotoAccessLevel.FULL else PhotoAccessLevel.NONE
    }
}

private fun requiredPhotoPermissions(): Array<String> {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private suspend fun queryDevicePhotos(context: Context): List<MediaPhotoItem> =
    withContext(Dispatchers.IO) {
        val result = ArrayList<MediaPhotoItem>(256)
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.SIZE
        )
        val selection = "${MediaStore.Images.Media.SIZE} > 0"
        val sortOrder =
            "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC"
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val bucketIdCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_ID)
                val bucketNameCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol).orEmpty() else ""
                    val bucketName = if (bucketNameCol >= 0) {
                        cursor.getString(bucketNameCol)?.takeIf { it.isNotBlank() } ?: "Other"
                    } else {
                        "Other"
                    }
                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else -1L
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    result.add(
                        MediaPhotoItem(
                            id = id,
                            uri = uri,
                            bucketId = bucketId,
                            bucketName = bucketName,
                            sizeBytes = sizeBytes
                        )
                    )
                }
            }
        }
        result
    }

private suspend fun resolveAlreadyAddedIds(
    context: Context,
    photos: List<MediaPhotoItem>,
    initialIds: Set<Long>,
    alreadySizes: Set<Long>,
    alreadyHashes: Set<String>
): Set<Long> = withContext(Dispatchers.IO) {
    val resolved = HashSet(initialIds)
    if (alreadyHashes.isEmpty() || photos.isEmpty()) return@withContext resolved

    // 1. Fast exact-size candidate matching (covers system-picker uploads with recorded size)
    if (alreadySizes.isNotEmpty()) {
        for (photo in photos) {
            if (photo.id in resolved) continue
            if (photo.sizeBytes > 0L && photo.sizeBytes in alreadySizes) {
                val fp = computeUriFingerprint(context, photo.uri)
                if (fp != null && fp.hash in alreadyHashes) {
                    resolved.add(photo.id)
                }
            }
        }
    }

    // 2. Fallback for legacy system-picker items that stored hash without sizeBytes:
    // check recent photos (up to 120) so previously uploaded system-picker items gray out too.
    if (alreadyHashes.size > alreadySizes.size) {
        var checked = 0
        for (photo in photos) {
            if (checked >= 120) break
            if (photo.id in resolved) continue
            checked++
            val fp = computeUriFingerprint(context, photo.uri)
            if (fp != null && fp.hash in alreadyHashes) {
                resolved.add(photo.id)
            }
        }
    }
    resolved
}

@Composable
private fun GalleryPickerScreen(
    maxSelect: Int,
    alreadyAddedIds: Set<Long>,
    alreadyAddedSizes: Set<Long>,
    alreadyAddedHashes: Set<String>,
    onBack: () -> Unit,
    onUseSystemPicker: () -> Unit,
    onConfirm: (List<MediaPhotoItem>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var accessLevel by remember { mutableStateOf(checkPhotoAccess(context)) }
    var permissionRequested by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf<List<MediaPhotoItem>>(emptyList()) }
    var resolvedAlreadyIds by remember { mutableStateOf(alreadyAddedIds) }
    var loading by remember { mutableStateOf(true) }
    var selectedBucketId by remember { mutableStateOf<String?>(null) }
    var showBucketDialog by remember { mutableStateOf(false) }
    var hintMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableStateOf(0) }
    val selectedOrder = remember { mutableStateListOf<Long>() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = checkPhotoAccess(context)
                if (updated != accessLevel) {
                    accessLevel = updated
                    if (updated != PhotoAccessLevel.NONE) reloadNonce++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val thumbCache = remember {
        object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            thumbCache.evictAll()
        }
    }

    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionRequested = true
        accessLevel = checkPhotoAccess(context)
        if (accessLevel != PhotoAccessLevel.NONE) {
            reloadNonce++
        }
    }

    LaunchedEffect(Unit) {
        if (accessLevel == PhotoAccessLevel.NONE && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(requiredPhotoPermissions())
        }
    }

    LaunchedEffect(accessLevel, reloadNonce) {
        if (accessLevel != PhotoAccessLevel.NONE) {
            loading = true
            val loaded = queryDevicePhotos(context)
            photos = loaded
            loading = false
            resolvedAlreadyIds = resolveAlreadyAddedIds(
                context = context,
                photos = loaded,
                initialIds = alreadyAddedIds,
                alreadySizes = alreadyAddedSizes,
                alreadyHashes = alreadyAddedHashes
            )
            // Ensure none of the resolved already-added items remain selected
            selectedOrder.removeAll { it in resolvedAlreadyIds }
        } else {
            loading = false
        }
    }

    val allPhotosLabel = tr("全部图片", "All photos")
    val buckets = remember(photos, allPhotosLabel) {
        val grouped = LinkedHashMap<String, MutableList<MediaPhotoItem>>()
        for (p in photos) {
            grouped.getOrPut(p.bucketId) { ArrayList() }.add(p)
        }
        buildList {
            add(AlbumBucket(id = null, name = allPhotosLabel, count = photos.size))
            grouped.entries
                .sortedByDescending { it.value.size }
                .forEach { (bId, list) ->
                    add(AlbumBucket(id = bId, name = list.first().bucketName, count = list.size))
                }
        }
    }

    val visiblePhotos = remember(photos, selectedBucketId) {
        if (selectedBucketId == null) photos else photos.filter { it.bucketId == selectedBucketId }
    }
    val currentBucketName = buckets.firstOrNull { it.id == selectedBucketId }?.name ?: allPhotosLabel
    val photoById = remember(photos) { photos.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = MiuixIcons.Back,
                    contentDescription = tr("返回", "Back"),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .clickable(enabled = accessLevel != PhotoAccessLevel.NONE && buckets.size > 1) {
                        showBucketDialog = true
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = if (buckets.size > 1) "$currentBucketName ▾" else currentBucketName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                text = tr("系统相册", "System"),
                onClick = onUseSystemPicker
            )
        }

        if (accessLevel == PhotoAccessLevel.PARTIAL) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .clickable { permissionLauncher.launch(requiredPhotoPermissions()) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = tr("当前仅授权访问部分照片", "Limited photo access granted"),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Text(
                    text = tr("管理权限", "Manage"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary
                )
            }
        }

        // Main Content
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                accessLevel == PhotoAccessLevel.NONE -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tr("需要相册权限以显示已选置灰状态", "Photo access required"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = tr(
                                "授予相册读取权限后，已添加的背景图片将在相册中自动置灰，防止重复选择。",
                                "Grant photo permission so already-added images are grayed out to prevent duplicate selection."
                            ),
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = onUseSystemPicker,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors()
                            ) {
                                Text(tr("系统相册", "System picker"))
                            }
                            Button(
                                onClick = {
                                    val shouldShowRationale =
                                        (context as? Activity)?.let { act ->
                                            requiredPhotoPermissions().any {
                                                act.shouldShowRequestPermissionRationale(it)
                                            }
                                        } ?: true
                                    if (shouldShowRationale || !permissionRequested) {
                                        permissionLauncher.launch(requiredPhotoPermissions())
                                    } else {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null)
                                                )
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColorsPrimary()
                            ) {
                                Text(tr("授予权限", "Grant access"))
                            }
                        }
                    }
                }
                loading -> {
                    Text(
                        text = tr("正在读取相册…", "Loading photos…"),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                visiblePhotos.isEmpty() -> {
                    Text(
                        text = tr("当前相册暂无图片", "No photos found in this album"),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        items(
                            items = visiblePhotos,
                            key = { it.id }
                        ) { item ->
                            val isAlreadyAdded = item.id in resolvedAlreadyIds
                            val selectedIndex = selectedOrder.indexOf(item.id)
                            val isSelected = selectedIndex >= 0
                            GalleryGridTile(
                                item = item,
                                cache = thumbCache,
                                isAlreadyAdded = isAlreadyAdded,
                                selectedNumber = if (isSelected) selectedIndex + 1 else null,
                                grayscaleFilter = grayscaleFilter,
                                onClick = {
                                    if (isAlreadyAdded) {
                                        hintMessage = localized(
                                            context,
                                            "该图片已添加，不可重复选择",
                                            "This image is already added"
                                        )
                                        return@GalleryGridTile
                                    }
                                    hintMessage = null
                                    if (isSelected) {
                                        selectedOrder.remove(item.id)
                                    } else if (selectedOrder.size < maxSelect) {
                                        selectedOrder.add(item.id)
                                    } else {
                                        hintMessage = localized(
                                            context,
                                            "最多还能再选 $maxSelect 张图片",
                                            "You can select at most $maxSelect more images"
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Bottom Selection Bar
        if (accessLevel != PhotoAccessLevel.NONE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(
                            "已选 ${selectedOrder.size} / 最多可选 $maxSelect 张",
                            "Selected ${selectedOrder.size} / max $maxSelect"
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    val subText = hintMessage
                    if (subText != null) {
                        Text(
                            text = subText,
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = {
                        val chosen = selectedOrder.mapNotNull { photoById[it] }
                        if (chosen.isNotEmpty()) {
                            onConfirm(chosen)
                        }
                    },
                    enabled = selectedOrder.isNotEmpty(),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(
                        text = if (selectedOrder.isNotEmpty()) {
                            tr("确定 (${selectedOrder.size})", "Done (${selectedOrder.size})")
                        } else {
                            tr("确定", "Done")
                        }
                    )
                }
            }
        }
    }

    WindowDialog(
        show = showBucketDialog,
        title = tr("选择相册", "Select album"),
        onDismissRequest = { showBucketDialog = false }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
        ) {
            items(buckets, key = { it.id ?: "__ALL__" }) { bucket ->
                val isCurrent = bucket.id == selectedBucketId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isCurrent) {
                                MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                Color.Transparent
                            }
                        )
                        .clickable {
                            selectedBucketId = bucket.id
                            showBucketDialog = false
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = bucket.name,
                        fontSize = 15.sp,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${bucket.count}",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryGridTile(
    item: MediaPhotoItem,
    cache: LruCache<Long, Bitmap>,
    isAlreadyAdded: Boolean,
    selectedNumber: Int?,
    grayscaleFilter: ColorFilter,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = cache.get(item.id), item.id) {
        if (value != null) return@produceState
        val signal = CancellationSignal()
        try {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.loadThumbnail(item.uri, Size(260, 260), signal)
                }.getOrNull()
            }
            if (loaded != null) {
                cache.put(item.id, loaded)
                value = loaded
            }
        } finally {
            signal.cancel()
        }
    }

    val isSelected = selectedNumber != null
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 2.dp,
                        color = MiuixTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp)
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (isAlreadyAdded) 0.42f else 1f),
                contentScale = ContentScale.Crop,
                colorFilter = if (isAlreadyAdded) grayscaleFilter else null
            )
        }

        if (isAlreadyAdded) {
            // Grayed-out scrim & badge preventing duplicate selection
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xB32A2A2E))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = tr("已添加", "Added"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFD0D0D6)
                )
            }
        } else {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x33000000))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            Color(0x55000000)
                        }
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.85f)
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selectedNumber != null) {
                    Text(
                        text = "$selectedNumber",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}
