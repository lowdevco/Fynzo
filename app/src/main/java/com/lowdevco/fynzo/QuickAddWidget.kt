package com.lowdevco.fynzo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home-screen button that opens the app straight on the "New transaction" form. */
class QuickAddWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_quick_add).apply {
            setOnClickPendingIntent(R.id.widget_add, addTransaction(context))
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

/** Opens Fynzo on the "New transaction" form. */
fun addTransaction(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 1,
    Intent(context, MainActivity::class.java).setAction(ACTION_ADD_TRANSACTION)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE,
)
