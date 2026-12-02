package ru.kiiy.telegramtv.player

import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import ru.kiiy.telegramtv.td.TdSession
import java.io.RandomAccessFile
import android.net.Uri

class TdRangeDataSource(private val session: TdSession, private val fileId: Int) : BaseDataSource(false) {
    private var file: RandomAccessFile? = null; private var remaining = 0L
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val requested = if (dataSpec.length == C.LENGTH_UNSET.toLong()) 2 * 1024 * 1024 else dataSpec.length
        val path = session.downloadRange(fileId, dataSpec.position, requested.coerceAtMost(2 * 1024 * 1024).toInt()) ?: throw java.io.IOException("TDLib range download failed")
        file = RandomAccessFile(path, "r").also { it.seek(dataSpec.position) }
        remaining = requested
        transferStarted(dataSpec); return remaining
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val read = file?.read(buffer, offset, minOf(length.toLong(), remaining).toInt()) ?: C.RESULT_END_OF_INPUT
        if (read > 0) { remaining -= read; bytesTransferred(read) }; return read
    }
    override fun getUri(): Uri? = null
    override fun close() { file?.close(); file = null; transferEnded() }
    class Factory(private val session: TdSession, private val fileId: Int) : DataSource.Factory { override fun createDataSource() = TdRangeDataSource(session, fileId) }
}
