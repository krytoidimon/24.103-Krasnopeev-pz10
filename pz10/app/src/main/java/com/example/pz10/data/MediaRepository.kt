package com.example.pz10.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Элемент галереи.
 * @property id идентификатор в MediaStore (уникален только внутри своей коллекции)
 * @property uri адрес файла
 * @property isVideo true для видео, false для фото
 * @property dateAdded дата добавления (секунды) – по ней сортируется список
 * @property durationMs длительность видео, мс (0 для фото)
 */
data class MediaEntry(
    val id: Long,
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val dateAdded: Long,
    val durationMs: Long = 0
) {
    /** Уникальный ключ элемента сетки (id фото и видео могут совпадать). */
    val key: String get() = (if (isVideo) "v" else "i") + id
}

/**
 * Работа с общими медиафайлами устройства через MediaStore:
 * чтение списка, копирование, создание файла для камеры.
 * Удаление выполняется через системный запрос (MediaStore.createDeleteRequest) в UI.
 */
object MediaRepository {
    private const val PHOTO_DIR = "Pictures/Gallery"
    private const val VIDEO_DIR = "Movies/Gallery"

    private val imagesCollection: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val videoCollection: Uri get() = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /**
     * Загружает фото и видео, отсортированные от новых к старым.
     * Если доступ к одной из коллекций не выдан (SecurityException) – она пропускается.
     */
    suspend fun loadMedia(context: Context): List<MediaEntry> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val result = mutableListOf<MediaEntry>()

        listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true
        ).forEach { (collection, isVideo) ->
            val projection = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.DATE_ADDED)
                if (isVideo) add(MediaStore.Video.Media.DURATION)
            }.toTypedArray()

            try {
                resolver.query(collection, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")
                    ?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                        val durCol = if (isVideo) cursor.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            result += MediaEntry(
                                id = id,
                                uri = ContentUris.withAppendedId(collection, id),
                                name = cursor.getString(nameCol).orEmpty(),
                                isVideo = isVideo,
                                dateAdded = cursor.getLong(dateCol),
                                durationMs = if (durCol >= 0) cursor.getLong(durCol) else 0
                            )
                        }
                    }
            } catch (e: SecurityException) {
                // Доступ к этой коллекции не предоставлен – пропускаем
            }
        }
        result.sortedByDescending { it.dateAdded }
    }

    /**
     * Копирует фото или видео в галерею (папка Gallery) под новым именем.
     * @return адрес копии или null, если копирование не удалось
     */
    suspend fun copyMedia(context: Context, entry: MediaEntry): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(entry.uri) ?: if (entry.isVideo) "video/mp4" else "image/jpeg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, copyName(entry.name))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (entry.isVideo) VIDEO_DIR else PHOTO_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val newUri = resolver.insert(if (entry.isVideo) videoCollection else imagesCollection, values)
            ?: return@withContext null
        try {
            val input = resolver.openInputStream(entry.uri) ?: error("Не удалось открыть исходный файл")
            val output = resolver.openOutputStream(newUri) ?: error("Не удалось создать копию")
            input.use { i -> output.use { o -> i.copyTo(o) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(newUri, done, null, null)
            newUri
        } catch (e: Exception) {
            resolver.delete(newUri, null, null)
            null
        }
    }

    /**
     * Создаёт пустую запись в MediaStore, в которую камера сохранит снимок или ролик.
     * @param video true – для видео, false – для фото
     * @return адрес для передачи камере или null при ошибке
     */
    fun createCaptureUri(context: Context, video: Boolean): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, if (video) "VID_$stamp.mp4" else "IMG_$stamp.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) VIDEO_DIR else PHOTO_DIR)
        }
        return context.contentResolver.insert(if (video) videoCollection else imagesCollection, values)
    }

    /** Удаляет запись, созданную для камеры, если съёмка была отменена. */
    fun discard(context: Context, uri: Uri) {
        try {
            context.contentResolver.delete(uri, null, null)
        } catch (e: Exception) {
            // запись уже удалена или недоступна
        }
    }

    private fun copyName(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) + "_copy" + name.substring(dot) else name + "_copy"
    }
}
