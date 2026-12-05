package ru.kiiy.telegramtv

import android.app.Application
import ru.kiiy.telegramtv.td.TdSession

/** Process owner for the single TDLib client; Activity/ViewModel recreation must not close it. */
class TelegramTvApplication : Application() {
    val telegramSession: TdSession by lazy { TdSession(this) }

    override fun onCreate() {
        super.onCreate()
        telegramSession.start()
    }
}
