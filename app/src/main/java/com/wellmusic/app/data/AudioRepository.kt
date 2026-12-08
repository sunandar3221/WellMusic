package com.wellmusic.app.data

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.wellmusic.app.model.AudioTrack
import com.wellmusic.app.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AudioRepository(private val context: Context) {

    suspend fun loadTracks(sortOrder: SortOrder = SortOrder.TITLE): List<AudioTrack> =
        withContext(Dispatchers.IO) {
            val tracks = mutableListOf<AudioTrack>()
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }

            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DATE_ADDED,
            )

            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 5000"
            val sortSql = when (sortOrder) {
                SortOrder.TITLE -> "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                SortOrder.ARTIST -> "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE ASC"
                SortOrder.RECENT -> "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            }

            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortSql,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val duration = cursor.getLong(durationCol)
                    if (duration < 1000L) continue

                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                    val rawArtist = cursor.getString(artistCol)?.trim().orEmpty()
                    val rawAlbum = cursor.getString(albumCol)?.trim().orEmpty()

                    tracks.add(
                        AudioTrack(
                            id = id,
                            uri = uri,
                            title = rawTitle.ifBlank { "Track $id" },
                            artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Artis Tidak Diketahui" else rawArtist,
                            album = if (rawAlbum.isBlank() || rawAlbum == "<unknown>") "Single" else rawAlbum,
                            durationMs = duration,
                            sizeBytes = cursor.getLong(sizeCol),
                            mimeType = cursor.getString(mimeCol) ?: "audio/mpeg",
                            albumId = cursor.getLong(albumIdCol),
                            dateAddedSec = cursor.getLong(dateCol),
                        ),
                    )
                }
            }
            tracks
        }
}

object AlbumArtCache {
    private val cache = LruCache<Long, ImageBitmap>(32)

    suspend fun load(context: Context, track: AudioTrack): ImageBitmap? {
        cache.get(track.albumId)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(track.uri, Size(400, 400), null)
                } else {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, track.uri)
                        retriever.embeddedPicture?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                    } finally {
                        retriever.release()
                    }
                }
            }.getOrNull() ?: return@withContext null

            val imageBitmap = bitmap.asImageBitmap()
            cache.put(track.albumId, imageBitmap)
            imageBitmap
        }
    }
}
