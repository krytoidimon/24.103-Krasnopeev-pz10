package com.example.pz10.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.example.pz10.data.MediaEntry
import com.example.pz10.data.MediaRepository
import kotlinx.coroutines.launch

/** Разрешения, нужные для чтения медиафайлов на разных версиях Android. */
private fun requiredPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** true, если выдано хотя бы одно из разрешений (на Android 14 допускается доступ к выбранным файлам). */
private fun hasMediaAccess(context: Context): Boolean = requiredPermissions().any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** "mm:ss" для длительности видео. */
private fun formatDuration(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * Главный экран галереи: вкладки «Все / Фото / Видео», сетка миниатюр, просмотр,
 * копирование, удаление и съёмка камерой. Список обновляется при каждом возврате на экран.
 */
@Composable
fun GalleryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var mediaList by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var hasPermission by remember { mutableStateOf(hasMediaAccess(context)) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var captureUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    // ---- Разрешения ----
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermission = hasMediaAccess(context)
        reloadTick++
    }

    // ---- Съёмка камерой ----
    fun finishCapture(ok: Boolean) {
        val uri = captureUri
        captureUri = null
        if (!ok && uri != null) MediaRepository.discard(context, uri) // съёмка отменена
        reloadTick++
        if (ok) message("Сохранено в галерею")
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { finishCapture(it) }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { finishCapture(it) }

    fun startCapture(video: Boolean) {
        val uri = MediaRepository.createCaptureUri(context, video)
        if (uri == null) {
            message("Не удалось создать файл для съёмки")
            return
        }
        captureUri = uri
        try {
            if (video) videoLauncher.launch(uri) else photoLauncher.launch(uri)
        } catch (e: Exception) {
            MediaRepository.discard(context, uri)
            captureUri = null
            message("Камера недоступна")
        }
    }

    // ---- Удаление (системный запрос подтверждения) ----
    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            selected = null
            reloadTick++
            message("Удалено")
        }
    }

    fun requestDelete(entry: MediaEntry) {
        try {
            val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(entry.uri))
            deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (e: Exception) {
            message("Не удалось удалить файл")
        }
    }

    // ---- Копирование ----
    fun copy(entry: MediaEntry) {
        scope.launch {
            val newUri = MediaRepository.copyMedia(context, entry)
            if (newUri != null) {
                reloadTick++
                message("Копия создана")
            } else {
                message("Не удалось скопировать файл")
            }
        }
    }

    // ---- Загрузка списка ----
    LaunchedEffect(Unit) {
        if (!hasMediaAccess(context)) permissionLauncher.launch(requiredPermissions())
    }
    // Обновление списка при каждом повторном открытии экрана
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = hasMediaAccess(context)
        reloadTick++
    }
    LaunchedEffect(hasPermission, reloadTick) {
        if (hasPermission) mediaList = MediaRepository.loadMedia(context)
    }

    val filtered = when (selectedTab) {
        1 -> mediaList.filter { !it.isVideo }
        2 -> mediaList.filter { it.isVideo }
        else -> mediaList
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = { startCapture(video = true) }) { Text("🎥", fontSize = 18.sp) }
                FloatingActionButton(onClick = { startCapture(video = false) }) { Text("📷", fontSize = 24.sp) }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
            Text("Моя галерея", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))

            TabRow(selectedTabIndex = selectedTab) {
                listOf("Все", "Фото", "Видео").forEachIndexed { index, title ->
                    Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(title) })
                }
            }
            Spacer(Modifier.height(8.dp))

            when {
                !hasPermission -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Нет доступа к фотографиям и видео")
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { permissionLauncher.launch(requiredPermissions()) }) {
                        Text("Предоставить доступ")
                    }
                }
                filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Медиафайлы не найдены")
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(items = filtered, key = { it.key }) { item ->
                        Thumbnail(item, onClick = { selected = item })
                    }
                }
            }
        }
    }

    selected?.let { entry ->
        MediaViewer(
            entry = entry,
            onClose = { selected = null },
            onCopy = { copy(entry) },
            onDelete = { requestDelete(entry) }
        )
    }
}

/** Квадратная миниатюра; у видео – значок «▶» и длительность. */
@Composable
private fun Thumbnail(item: MediaEntry, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.uri,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (item.isVideo) {
            Box(
                modifier = Modifier.align(Alignment.Center).size(36.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("▶", color = Color.White, fontSize = 16.sp) }
            if (item.durationMs > 0) {
                Text(
                    text = formatDuration(item.durationMs),
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}
