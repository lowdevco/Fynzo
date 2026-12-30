package com.lowdevco.fynzo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.upcomingItems
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Home-screen summary: this month's spending and the next bill. */
class SummaryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as FynzoApp
        val pending = goAsync()
        app.scope.launch { try { updateSummaryWidgets(app) } finally { pending.finish() } }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        onUpdate(context, manager, intArrayOf(id))
}

suspend fun updateSummaryWidgets(app: FynzoApp) {
    val manager = AppWidgetManager.getInstance(app)
    val ids = manager.getAppWidgetIds(ComponentName(app, SummaryWidget::class.java))
    if (ids.isEmpty()) return
    val today = LocalDate.now().toEpochDay()
    val month = YearMonth.now()
    val currency = app.settings.currency.first()
    // Someone who locks the app doesn't expect its figures on the home screen unless they asked for them.
    val hidden = app.settings.pinOn.first() && !app.settings.widgetAmounts.first()
    fun money(v: Long) = if (hidden) "••••" else formatAmount(v, currency)

    val txns = app.db.txns().observe(minOf(month.atDay(1).toEpochDay(), today - 62), Long.MAX_VALUE, null, null).first().map { it.txn }
    val spent = txns.filter { it.type == TxnType.EXPENSE && it.date in month.atDay(1).toEpochDay()..month.atEndOfMonth().toEpochDay() }.sumOf { it.amount }
    val bill = upcomingItems(
        today, today + 60, app.db.subscriptions().observeAll().first(), app.db.accounts().observeWithBalance().first(),
        app.db.debts().observeAll().first(), app.db.txns().observeFdFlows().first(), txns, ::money,
    ).firstOrNull { it.amount < 0 }

    val due = bill?.let { if (it.overdue) "Overdue" else dueLabel(it.date, today).replaceFirstChar(Char::uppercase) } ?: "No bills in the next 60 days"
    // Short widgets drop the button and the due line; narrow ones drop the icons, so the text stays readable.
    fun views(widthDp: Int, heightDp: Int) = RemoteViews(app.packageName, R.layout.widget_summary).apply {
        val roomy = heightDp >= 150
        val wide = widthDp >= 230
        val amount = bill?.let { money(-it.amount) }.orEmpty()
        val dueLine = if (wide || bill == null) due else "$amount · $due"
        fun show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
        setTextViewText(R.id.widget_month, "Spent in ${month.format(DateTimeFormatter.ofPattern("MMMM"))}")
        setTextViewText(R.id.widget_spent, money(spent))
        setTextViewText(R.id.widget_bill, bill?.title ?: "Nothing due")
        setTextViewText(R.id.widget_bill_due, dueLine)
        setTextViewText(R.id.widget_bill_overdue, dueLine)
        setTextViewText(R.id.widget_bill_amount, amount)
        show(R.id.widget_logo, wide)
        show(R.id.widget_bill_icon, wide)
        show(R.id.widget_bill_amount, wide || !roomy)
        show(R.id.widget_plus, roomy)
        show(R.id.widget_bill_due, roomy && bill?.overdue != true)
        show(R.id.widget_bill_overdue, bill?.overdue == true && roomy)
        setOnClickPendingIntent(R.id.widget_summary, openApp(app, null))
        setOnClickPendingIntent(R.id.widget_bill_panel, openApp(app, "upcoming"))
        setOnClickPendingIntent(R.id.widget_plus, addTransaction(app))
    }
    ids.forEach { id ->
        val size = manager.getAppWidgetOptions(id)
        // Android reports portrait as the smallest width and largest height, landscape the other way round.
        manager.updateAppWidget(id, RemoteViews(
            views(size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
            views(size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
        ))
    }
}

/** Opens Fynzo, on [route] if given. */
fun openApp(context: Context, route: String?): PendingIntent = PendingIntent.getActivity(
    context, route.hashCode(),
    android.content.Intent(context, MainActivity::class.java).putExtra(EXTRA_ROUTE, route)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
