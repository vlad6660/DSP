package app.carsound

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Код сопряжения вводится в уведомлении DSP: окно «Подключить устройство с кодом» в настройках Android должно оставаться
 * открытым (закроется — порт сопряжения пропадёт), поэтому код печатают в шторке, не уходя из настроек (так делает и Shizuku).
 */
class AdbCodeReceiver : BroadcastReceiver() {
    companion object {
        const val CH = "adb"; const val ID = 4207; const val KEY = "code"; const val ACTION = "app.carsound.ADB_CODE"
        fun show(c: Context, text: String, input: Boolean = true) {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.createNotificationChannel(NotificationChannel(CH, L.t("Встроенный ADB"), NotificationManager.IMPORTANCE_HIGH)) }
            val b = Notification.Builder(c, CH).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle(L.t("DSP: сопряжение ADB"))
                .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setOnlyAlertOnce(true).setAutoCancel(!input)
            if (input) {
                val pi = PendingIntent.getBroadcast(c, 1, Intent(c, AdbCodeReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                val ri = RemoteInput.Builder(KEY).setLabel(L.t("Код из 6 цифр")).build()
                b.addAction(Notification.Action.Builder(null, L.t("Ввести код"), pi).addRemoteInput(ri).build()) }
            runCatching { nm.notify(ID, b.build()) }
        }
    }
    override fun onReceive(c: Context, i: Intent) {
        val code = RemoteInput.getResultsFromIntent(i)?.getCharSequence(KEY)?.toString() ?: return
        show(c, L.t("Сопрягаю…"), false)
        val pr = goAsync()
        AdbLocal.pair(c, code) { _, msg -> show(c, L.t(msg), msg.startsWith("✖")); pr.finish() }
    }
}
