package dev.slicker.sample

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.runBlocking
import java.io.File

private val Context.settings by preferencesDataStore("settings")

/** Writes a few files so the Storage plugin has something to show. */
object SampleFiles {
    fun write(context: Context) {
        File(context.filesDir, "profile.json").writeText(
            """{"id": 42, "name": "Sample User", "plan": "pro", "tags": ["beta", "early"]}""",
        )
        File(context.filesDir, "logs").mkdirs()
        File(context.filesDir, "logs/today.txt").writeText("app started\nuser opened cart\n")
        val avatar = File(context.cacheDir, "avatar.png")
        if (!avatar.exists()) {
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(Color.parseColor("#8D6E63"))
                drawCircle(48f, 48f, 30f, Paint().apply { color = Color.WHITE })
            }
            avatar.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        runBlocking {
            context.settings.edit {
                it[stringPreferencesKey("theme")] = "dark"
                it[booleanPreferencesKey("onboarding_done")] = true
                it[intPreferencesKey("launch_count")] = (it[intPreferencesKey("launch_count")] ?: 0) + 1
                it[stringSetPreferencesKey("favorites")] = setOf("coffee", "tea")
            }
        }
    }
}
