package dev.fonebrew.data.remote

import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

/**
 * Every SSH connection starts here. sshj asks for its algorithms by the provider name "BC". Android has a
 * cut-down provider of that name, without the key agreement today's servers use, so the whole one that
 * comes with the app takes the name first. It goes last in the list: everything else in the app goes on
 * using Android's own.
 */
object SshSecurity {
    @Synchronized
    fun ready() {
        val name = BouncyCastleProvider.PROVIDER_NAME
        if (Security.getProvider(name) is BouncyCastleProvider) return
        Security.removeProvider(name)
        Security.addProvider(BouncyCastleProvider())
    }

    fun client(): SSHClient {
        ready()
        val config = DefaultConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
        return SSHClient(config).apply {
            connectTimeout = 20_000
            // A connection that went away without a word is noticed within a couple of minutes.
            connection.keepAlive.keepAliveInterval = 20
        }
    }
}
