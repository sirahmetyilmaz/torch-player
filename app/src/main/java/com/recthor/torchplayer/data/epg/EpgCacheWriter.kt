package com.recthor.torchplayer.data.epg

import androidx.room.withTransaction
import com.recthor.torchplayer.data.local.EpgProgramEntity
import com.recthor.torchplayer.data.local.EpgProgramStagingEntity
import com.recthor.torchplayer.data.local.IptvDatabase
import java.io.InputStream
import java.util.UUID

class EpgCacheWriter(private val database: IptvDatabase, private val parser: XmltvParser = XmltvParser()) {
    suspend fun refresh(profileId: Long, stream: InputStream, nowMs: Long = System.currentTimeMillis()): Int {
        val dao = database.epgDao()
        val generation = UUID.randomUUID().toString()
        val batch = ArrayList<EpgProgramStagingEntity>(BATCH_SIZE)
        var parsedCount = 0
        dao.clearStaging(profileId)
        try {
            parser.parse(stream.maybeGunzip(), profileId) { item ->
                batch += item.toStaging(generation)
                parsedCount++
                if (batch.size == BATCH_SIZE) {
                    dao.insertStaging(batch)
                    batch.clear()
                }
            }
            if (batch.isNotEmpty()) dao.insertStaging(batch)
            check(parsedCount > 0) { "XMLTV contains no valid programs" }
            database.withTransaction {
                dao.clearPrograms(profileId)
                dao.activateStaging(profileId, generation)
                dao.cleanup(profileId, nowMs - EpgPolicy.RETENTION_MS)
                database.iptvDao().markEpgUpdated(profileId, nowMs)
                dao.clearStaging(profileId)
            }
            return parsedCount
        } catch (error: Throwable) {
            dao.clearStaging(profileId)
            throw error
        }
    }
    private fun EpgProgramEntity.toStaging(generation: String) = EpgProgramStagingEntity(profileId,generation,channelId,startTime,endTime,title,subtitle,description,category,episodeNum)
    private companion object { const val BATCH_SIZE = 250 }
}

/** EPG links often point at a .xml.gz file served without Content-Encoding: unpack it ourselves. */
internal fun InputStream.maybeGunzip(): InputStream {
    val buffered = if (markSupported()) this else java.io.BufferedInputStream(this)
    buffered.mark(2)
    val first = buffered.read()
    val second = buffered.read()
    buffered.reset()
    return if (first == 0x1f && second == 0x8b) java.util.zip.GZIPInputStream(buffered, 64 * 1024) else buffered
}
