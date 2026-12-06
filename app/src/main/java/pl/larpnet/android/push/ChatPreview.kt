package pl.larpnet.android.push

import android.content.Context
import androidx.core.content.edit

/**
 * Settings -> Chat "Show message text in notifications". On (the default): chat notifications
 * show the text, on the lock screen too. Off: they say who wrote and where, with
 * "Nowa wiadomość" instead of the text, everywhere.
 *
 * Only how notifications are drawn changes: [ChatNotificationStore] keeps the real text, so
 * switching back on shows it again in the notifications still up.
 */
object ChatPreview {
    private const val PREFS_NAME = "larpnet_chat_preview"
    private const val KEY_SHOW_TEXT = "show_text"

    fun showText(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_SHOW_TEXT, true)

    fun setShowText(context: Context, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { putBoolean(KEY_SHOW_TEXT, show) }
    }
}
