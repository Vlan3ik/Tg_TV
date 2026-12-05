package ru.kiiy.telegramtv

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import ru.kiiy.telegramtv.td.TdSession

/** Activity recreation must not recreate or close the Telegram client. */
class TelegramVideoViewModel(application: Application) : AndroidViewModel(application) {
    val session = TdSession(application)

    init { session.start() }

    override fun onCleared() {
        session.close()
        super.onCleared()
    }
}
