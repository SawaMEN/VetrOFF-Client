package app.vetroff.client

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionInterval

internal fun subscriptionSummary(context: Context, subscription: Subscription): String {
    val date = subscription.lastSuccessMillis.takeIf { it > 0 }?.let {
        DateFormat.format("dd.MM.yyyy HH:mm", it).toString()
    }
    val update = when {
        subscription.refreshFailed -> if (date == null) "Ошибка обновления" else "Ошибка · последнее обновление $date"
        date != null -> "Обновлено $date"
        else -> "Ожидает обновления"
    }
    return buildString {
        append(update)
        if (!subscription.autoRefresh) {
            append("\nАвтообновление выключено")
        } else if (subscription.interval != SubscriptionInterval.SIX_HOURS) {
            append("\nИнтервал автообновления: ${subscription.interval.hours} ч")
        }
        subscription.usage?.let { usage ->
            val remaining = usage.remainingBytes
            val total = usage.totalBytes
            when {
                remaining != null && total != null -> {
                    val left = Formatter.formatShortFileSize(context, remaining)
                    val limit = Formatter.formatShortFileSize(context, total)
                    append("\nОсталось $left из $limit")
                }
                total != null && total > 0 ->
                    append("\nЛимит: ${Formatter.formatShortFileSize(context, total)}")
                total == 0L -> append("\nТрафик без лимита")
            }
            usage.expiresAtSeconds?.takeIf { it > 0 }?.let { seconds ->
                val time = seconds * 1000
                val date = DateFormat.format("dd.MM.yyyy HH:mm", time)
                append(if (time <= System.currentTimeMillis()) "\nСрок истёк: $date" else "\nДействует до $date")
            }
        }
    }
}
