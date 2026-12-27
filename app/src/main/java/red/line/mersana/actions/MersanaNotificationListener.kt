package red.line.mersana.actions

import android.app.Notification
import android.service.notification.NotificationListenerService

/** Reads the notifications currently shown, only when the user asks. Nothing is stored. */
class MersanaNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    fun summary(messagesOnly: Boolean): String {
        val items = activeNotifications.orEmpty()
            .filter { it.packageName != packageName && !it.isOngoing }
            .filter { !messagesOnly || it.notification.category == Notification.CATEGORY_MESSAGE }
            .sortedByDescending { it.postTime }.take(5)
            .mapNotNull {
                val e = it.notification.extras
                val text = e.getCharSequence(Notification.EXTRA_TEXT) ?: return@mapNotNull null
                "${e.getCharSequence(Notification.EXTRA_TITLE) ?: ""}: $text"
            }
        return if (items.isEmpty()) "مورد جدیدی نیست." else items.joinToString("\n")
    }

    companion object {
        @Volatile var instance: MersanaNotificationListener? = null
    }
}
