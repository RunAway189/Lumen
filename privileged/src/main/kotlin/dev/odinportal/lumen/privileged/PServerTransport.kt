package dev.odinportal.lumen.privileged

import android.annotation.SuppressLint
import android.os.IBinder
import android.os.Parcel

/** A read command whose text is derived only from a [SnapshotKey]; there is no String constructor. */
internal class PServerReadCommand private constructor(val key: SnapshotKey) {
    val text: String = SnapshotReads.of(key).argv.joinToString(" ")

    companion object {
        private val commands: Map<SnapshotKey, PServerReadCommand> =
            SnapshotKey.entries.associateWith(::PServerReadCommand)

        fun of(key: SnapshotKey): PServerReadCommand = commands.getValue(key)
    }
}

internal interface PServerTransport {
    fun isServicePresent(): Boolean
    fun read(command: PServerReadCommand): String?
}

/**
 * Client for AYN's stock `PServerBinder` service. Wire format (no interface token): int32 string
 * count, the command as a UTF-16 string, then "1" to request captured output; transaction code 0,
 * synchronous. The reply is a byte array of the command output. The service is resolved on every
 * call through the non-blocking `checkService`, so a restarted service is never held stale.
 * Service lookup and parcel layout adapted from ClusterTune 1.5.0 (MIT), see privileged/NOTICE.
 */
internal class BinderPServerTransport : PServerTransport {
    override fun isServicePresent(): Boolean = lookup()?.isBinderAlive == true

    override fun read(command: PServerReadCommand): String? {
        val service = lookup() ?: throw PrivilegedFailure.Unavailable("PServer service is not registered")
        val request = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            request.writeInt(2)
            request.writeString(command.text)
            request.writeString(CAPTURE_OUTPUT)
            if (!service.transact(TRANSACTION_RUN, request, reply, 0)) {
                throw PrivilegedFailure.InvalidReply("PServer rejected the transaction")
            }
            return reply.createByteArray()?.toString(Charsets.UTF_8)
        } finally {
            reply.recycle()
            request.recycle()
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun lookup(): IBinder? {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val checkService = serviceManager.getMethod("checkService", String::class.java)
        return checkService.invoke(null, SERVICE_NAME) as? IBinder
    }

    companion object {
        const val SERVICE_NAME = "PServerBinder"
        const val TRANSACTION_RUN = 0
        const val CAPTURE_OUTPUT = "1"
    }
}
