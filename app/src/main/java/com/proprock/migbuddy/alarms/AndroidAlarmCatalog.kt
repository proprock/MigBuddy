package com.proprock.migbuddy.alarms

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidAlarmCatalog(context: Context) : AlarmCatalog {
    private val context = context.applicationContext

    override suspend fun load(): AlarmCatalogResult = withContext(Dispatchers.IO) {
        try {
            val actualDefault = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            val options = mutableListOf(AlarmOption(null, null, actualDefault != null && isReadable(actualDefault)))
            val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_ALARM) }
            manager.cursor.use { cursor ->
                while (cursor.moveToNext()) {
                    val uri = manager.getRingtoneUri(cursor.position) ?: continue
                    val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX) ?: uri.toString()
                    options.add(AlarmOption(uri.toString(), title, isReadable(uri)))
                }
            }
            AlarmCatalogResult.Loaded(options.distinctBy { it.reference })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AlarmCatalogResult.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    /** Opening the exact URI verifies readability without starting playback or using ringtone fallback. */
    private fun isReadable(uri: Uri): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
