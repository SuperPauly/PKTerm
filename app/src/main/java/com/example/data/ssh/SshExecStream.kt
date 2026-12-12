package com.example.data.ssh

import com.example.core.contracts.ExecStream
import com.example.core.contracts.Outcome
import com.example.core.contracts.TransportError
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Long-lived non-PTY JSch `ChannelExec`. stderr is discarded so it cannot corrupt framed stdout;
 * callers must [close] the stream to release the channel.
 */
internal class SshExecStream private constructor(
    private val channel: ChannelExec,
    private val stdin: OutputStream,
    private val stdout: InputStream,
) : ExecStream {
    override val output: Flow<ByteArray> = flow {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = stdout.read(buffer)
            if (count == -1) break
            emit(buffer.copyOf(count))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(bytes: ByteArray): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
        try {
            stdin.write(bytes)
            stdin.flush()
            Outcome.ok(Unit)
        } catch (error: IOException) {
            Outcome.err(TransportError.IoFailure(error.message ?: "Cannot write to SSH exec channel"))
        }
    }

    override suspend fun close(): Outcome<Unit, TransportError> = withContext(Dispatchers.IO) {
        channel.disconnect()
        Outcome.ok(Unit)
    }

    private object DiscardStream : OutputStream() {
        override fun write(b: Int) = Unit

        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    companion object {
        private const val BUFFER_SIZE = 8192
        private const val CONNECT_TIMEOUT_MS = 10_000

        /** Opens `exec` on an already-connected [session] with the PTY off. */
        suspend fun open(session: Session, command: String): Outcome<ExecStream, TransportError> =
            withContext(Dispatchers.IO) {
                var channel: ChannelExec? = null
                try {
                    val opened = session.openChannel("exec") as ChannelExec
                    channel = opened
                    opened.setCommand(command)
                    opened.setPty(false)
                    opened.setErrStream(DiscardStream)
                    val stdin = opened.outputStream
                    val stdout = opened.inputStream
                    opened.connect(CONNECT_TIMEOUT_MS)
                    Outcome.ok(SshExecStream(opened, stdin, stdout))
                } catch (error: JSchException) {
                    failed(channel, error)
                } catch (error: IOException) {
                    failed(channel, error)
                }
            }

        private fun failed(channel: ChannelExec?, error: Exception): Outcome<Nothing, TransportError> {
            channel?.disconnect()
            return Outcome.err(TransportError.IoFailure(error.message ?: "Cannot open SSH exec channel"))
        }
    }
}
