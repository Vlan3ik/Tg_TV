package ru.kiiy.telegramtv.player

import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import ru.kiiy.telegramtv.td.TdSession
import java.io.RandomAccessFile
import android.net.Uri

@androidx.media3.common.util.UnstableApi
class TdRangeDataSource(private val session: TdSession, private val fileId: Int) : BaseDataSource(false) {
    private var file: RandomAccessFile? = null; private var remaining = 0L
    private var position = 0L; private var windowEnd = 0L; private var totalLength = C.LENGTH_UNSET.toLong()
    private var opened = false
    private val uri = Uri.parse("td://$fileId")
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        try {
            val requested = if (dataSpec.length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else dataSpec.length
            position = dataSpec.position.coerceAtLeast(0L)
            val range = session.downloadRange(fileId, position, 2 * 1024 * 1024) ?: throw java.io.IOException("TDLib range download failed")
            totalLength = range.size.takeIf { it > 0 } ?: C.LENGTH_UNSET.toLong()
            if (totalLength != C.LENGTH_UNSET.toLong() && position > totalLength) throw java.io.IOException("Position is past the end of the video")
            val available = if (totalLength == C.LENGTH_UNSET.toLong()) Long.MAX_VALUE else (totalLength - position).coerceAtLeast(0L)
            remaining = if (requested == C.LENGTH_UNSET.toLong()) available else minOf(requested.coerceAtLeast(0L), available)
            windowEnd = position + minOf(remaining, 2 * 1024 * 1024L)
            file = RandomAccessFile(range.path, "r").also { it.seek(position) }
            transferStarted(dataSpec); opened = true; return remaining
        } catch (error: Throwable) {
            file?.close(); file = null
            throw error
        }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (position >= windowEnd) {
            val nextLimit = minOf(2 * 1024 * 1024L, remaining).toInt()
            val next = session.downloadRange(fileId, position, nextLimit) ?: throw java.io.IOException("TDLib range download failed")
            file?.close(); file = RandomAccessFile(next.path, "r").also { it.seek(position) }
            windowEnd = position + minOf(remaining, 2 * 1024 * 1024L)
        }
        val count = minOf(length.toLong(), remaining, windowEnd - position).toInt()
        val read = file?.read(buffer, offset, count) ?: throw java.io.IOException("TDLib stream is closed")
        if (read < 0) throw java.io.IOException("TDLib range did not cover requested bytes")
        if (read > 0) { position += read; remaining -= read; bytesTransferred(read) }
        return read
    }
    override fun getUri(): Uri? = uri
    override fun close() { file?.close(); file = null; if (opened) transferEnded(); opened = false; session.closeRange(fileId) }
    class Factory(private val session: TdSession, private val fileId: Int) : DataSource.Factory { override fun createDataSource() = TdRangeDataSource(session, fileId) }
}
