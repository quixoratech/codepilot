package com.codepilot.ai.domain.terminal

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Base64
import kotlin.coroutines.coroutineContext

data class SshConfig(
    val host: String,
    val port: Int = 22,
    val username: String,
    val remoteDir: String = "."
)

class SshException(message: String) : Exception(message)

/**
 * First-use (TOFU) host-key repository persisted in app-private storage.
 * Unknown keys are accepted once and pinned; a changed key for the same
 * host/port is REJECTED (return 2) so a MITM key swap fails loudly instead
 * of silently connecting. Fingerprints shown to the user are SHA256 of the
 * raw key bytes, base64 without padding.
 */
class TofuHostKeyRepository(private val file: File) : HostKeyRepository {

    private data class Entry(val host: String, val port: Int, val type: String, val keyBase64: String)

    @Synchronized
    private fun entries(): MutableList<Entry> {
        if (!file.exists()) return mutableListOf()
        return file.readLines(Charsets.UTF_8).mapNotNull { line ->
            val parts = line.split(" ")
            if (parts.size != 4) null else Entry(parts[0], parts[1].toIntOrNull() ?: 22, parts[2], parts[3])
        }.toMutableList()
    }

    @Synchronized
    private fun persist(entries: List<Entry>) {
        file.parentFile?.mkdirs()
        file.writeText(entries.joinToString("\n") { "${it.host} ${it.port} ${it.type} ${it.keyBase64}" }, Charsets.UTF_8)
    }

    override fun getKnownHostsRepositoryID(): String = "codepilot-tofu:${file.name}"

    private fun nameToTypeInt(name: String): Int = when (name) {
        "ssh-dss" -> HostKey.SSHDSS
        "ssh-rsa" -> HostKey.SSHRSA
        "ecdsa-sha2-nistp256" -> HostKey.ECDSA256
        "ecdsa-sha2-nistp384" -> HostKey.ECDSA384
        "ecdsa-sha2-nistp521" -> HostKey.ECDSA521
        "ssh-ed25519" -> HostKey.ED25519
        "ssh-ed448" -> HostKey.ED448
        else -> HostKey.GUESS
    }

    private fun Entry.toHostKey(): HostKey =
        HostKey(host, nameToTypeInt(type), Base64.getDecoder().decode(keyBase64))

    override fun getHostKey(): Array<HostKey> =
        entries().map { it.toHostKey() }.toTypedArray()

    override fun getHostKey(host: String, type: String): Array<HostKey> =
        entries().filter { it.host.equals(host, ignoreCase = true) && it.type == type }
            .map { it.toHostKey() }.toTypedArray()

    /** 0 = OK, 1 = unknown (accept-and-pin under StrictHostKeyChecking=no), 2 = REJECT (changed key). */
    override fun check(host: String, key: ByteArray): Int {
        val forHost = entries().filter { it.host.equals(host, ignoreCase = true) }
        if (forHost.isEmpty()) return 1
        val incoming = Base64.getEncoder().encodeToString(key)
        return if (forHost.any { it.keyBase64 == incoming }) 0 else 2
    }

    override fun add(hostkey: HostKey, ui: UserInfo?) {
        val list = entries()
        list.removeAll { it.host.equals(hostkey.host, ignoreCase = true) && it.type == hostkey.type }
        // JSch host identity is port-less; the port field is retained (always
        // 22) only for on-disk format compatibility.
        // HostKey.getKey() returns Base64 text; normalize to raw bytes -> canonical Base64.
        val rawKeyB64 = Base64.getEncoder().encodeToString(
            Base64.getDecoder().decode(hostkey.key.replace(Regex("\\s"), ""))
        )
        list.add(Entry(hostkey.host, 22, hostkey.type, rawKeyB64))
        persist(list)
    }

    override fun remove(host: String, type: String) {
        val list = entries()
        list.removeAll { it.host.equals(host, ignoreCase = true) && it.type == type }
        persist(list)
    }

    override fun remove(host: String, type: String, key: ByteArray) {
        val incoming = Base64.getEncoder().encodeToString(key)
        val list = entries()
        list.removeAll {
            it.host.equals(host, ignoreCase = true) && it.type == type && it.keyBase64 == incoming
        }
        persist(list)
    }

    fun fingerprintFor(host: String, port: Int): String? {
        val entry = entries().firstOrNull { it.host.equals(host, ignoreCase = true) }
            ?: return null
        val keyBytes = Base64.getDecoder().decode(entry.keyBase64)
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    /** Forget all pins for a host (port kept for call-site compatibility; JSch identity is port-less). */
    fun forget(host: String, port: Int): Boolean {
        val list = entries()
        val before = list.size
        list.removeAll { it.host.equals(host, ignoreCase = true) }
        if (list.size != before) persist(list)
        return list.size != before
    }
}

/**
 * Remote SSH execution (Phase 3, optional). Pure-Java JSch — no native code,
 * so it is safe on armeabi-v7a. Passwords come from the caller's Keystore
 * store and are never logged. Remote commands run only when the user types
 * them (or explicitly starts a remote preview forward); nothing auto-runs.
 */
class SshRemoteEngine(private val knownHostsFile: File) {

    private val tofu = TofuHostKeyRepository(knownHostsFile)
    private var session: Session? = null
    private var activeChannel: ChannelExec? = null
    private val forwards = mutableSetOf<Int>()

    val isConnected: Boolean get() = session?.isConnected == true

    suspend fun connect(config: SshConfig, password: String?): String = withContext(Dispatchers.IO) {
        disconnect()
        require(config.host.isNotBlank()) { "SSH host must not be blank" }
        require(config.username.isNotBlank()) { "SSH username must not be blank" }
        try {
            val jsch = JSch()
            jsch.setHostKeyRepository(tofu)
            val newSession = jsch.getSession(config.username, config.host, config.port.coerceIn(1, 65535))
            if (!password.isNullOrEmpty()) newSession.setPassword(password)
            newSession.setConfig("StrictHostKeyChecking", "no") // handled by TOFU repo above
            newSession.setTimeout(15_000)
            newSession.setServerAliveInterval(30_000)
            newSession.connect(15_000)
            session = newSession
            tofu.fingerprintFor(config.host, config.port)
                ?: "connected (key pinning on first connect)"
        } catch (e: JSchException) {
            session = null
            throw SshException(sanitizeSshError(e, config))
        }
    }

    fun disconnect() {
        try {
            activeChannel?.disconnect()
        } catch (_: Exception) {
        }
        activeChannel = null
        forwards.toList().forEach { port ->
            try {
                session?.delPortForwardingL(port)
            } catch (_: Exception) {
            }
        }
        forwards.clear()
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
    }

    /**
     * Run [command] on the server (optionally inside [workingDir]) streaming
     * output lines to [onLine]. Cancellation (coroutine), timeout or Stop
     * disconnects the channel. Returns the remote exit code (-1 unknown).
     */
    suspend fun exec(
        command: String,
        workingDir: String?,
        timeoutMs: Long = 120_000,
        onLine: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val currentSession = session?.takeIf { it.isConnected }
            ?: throw SshException("Not connected. Configure and connect to your SSH server first.")
        val fullCommand = if (!workingDir.isNullOrBlank() && workingDir != ".") {
            "cd ${shellQuote(workingDir)} && $command"
        } else {
            command
        }
        val channel = currentSession.openChannel("exec") as ChannelExec
        channel.setCommand(fullCommand)
        channel.setInputStream(null)
        val stdout = BufferedReader(InputStreamReader(channel.inputStream, Charsets.UTF_8))
        val stderr = BufferedReader(InputStreamReader(channel.errStream, Charsets.UTF_8))
        activeChannel = channel
        val lock = Any()
        fun emit(line: String) {
            synchronized(lock) { onLine(line) }
        }
        val outThread = Thread({ runCatching { stdout.forEachLine { emit(it) } } }, "ssh-stdout").apply { isDaemon = true }
        val errThread = Thread({ runCatching { stderr.forEachLine { emit(it) } } }, "ssh-stderr").apply { isDaemon = true }
        channel.connect(15_000)
        outThread.start()
        errThread.start()
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(1000)
        try {
            while (!channel.isClosed) {
                if (!coroutineContext.isActive || System.currentTimeMillis() > deadline) {
                    channel.disconnect()
                    break
                }
                Thread.sleep(40)
            }
            outThread.join(2_000)
            errThread.join(2_000)
            if (channel.isClosed) {
                try {
                    channel.exitStatus
                } catch (_: Exception) {
                    -1
                }
            } else {
                -1
            }
        } finally {
            if (activeChannel === channel) activeChannel = null
            try {
                channel.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /** Cancel a running exec (Stop button). */
    fun cancelActive() {
        try {
            activeChannel?.disconnect()
        } catch (_: Exception) {
        }
    }

    /**
     * Forward a local ephemeral port to [remotePort] on the SSH server
     * (remote preview workflow). Returns the local port to browse.
     */
    suspend fun startPortForward(remotePort: Int): Int = withContext(Dispatchers.IO) {
        val currentSession = session?.takeIf { it.isConnected }
            ?: throw SshException("Not connected. Connect to your SSH server before starting a remote preview.")
        val assigned = currentSession.setPortForwardingL(0, "127.0.0.1", remotePort.coerceIn(1, 65535))
        forwards.add(assigned)
        assigned
    }

    suspend fun stopPortForward(localPort: Int) = withContext(Dispatchers.IO) {
        try {
            session?.delPortForwardingL(localPort)
        } catch (_: Exception) {
        }
        forwards.remove(localPort)
    }

    fun trustInfo(host: String, port: Int): String? = tofu.fingerprintFor(host, port)

    fun forgetHost(host: String, port: Int): Boolean = tofu.forget(host, port)

    companion object {
        /** POSIX single-quote a shell argument. */
        fun shellQuote(value: String): String =
            "'" + value.replace("'", "'\\''") + "'"

        private fun sanitizeSshError(e: JSchException, config: SshConfig): String {
            val raw = e.message ?: e.javaClass.simpleName
            return "SSH connection to ${config.username}@${config.host}:${config.port} failed: $raw. " +
                "Check host/port/username and that password authentication is enabled on the server."
        }
    }
}
