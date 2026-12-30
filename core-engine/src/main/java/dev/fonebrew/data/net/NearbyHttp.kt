// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.net

import dev.fonebrew.domain.cloud.ServerAddress
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException

/**
 * The one way this app talks http without encryption: to a model server of the person's own, on this phone or on
 * its own network.
 *
 * Android's network security config can't name private address ranges, and opening it up for every address would
 * let every other client and page in the app do the same. So it stays shut: Android goes on refusing plain http
 * to everything but this phone itself. A client made here is for exactly one server. It asks for `localhost`,
 * which Android lets through, and is given that server's own number when it looks the name up, after checking
 * that the number is a private one. A name that leads out to the internet gets no connection.
 */
object NearbyHttp {
    /** [base] itself for anything encrypted or refused; a client for this one server when [address] is plain http and nearby. */
    fun client(address: String, base: OkHttpClient, lookup: (String) -> List<InetAddress> = Dns.SYSTEM::lookup): OkHttpClient {
        if (ServerAddress.reach(address) != ServerAddress.Reach.NEARBY) return base
        val server = address.trim().toHttpUrlOrNull() ?: return base
        return base.newBuilder()
            .dns(OnlyNearby(server.host, lookup))
            .proxy(Proxy.NO_PROXY)
            // A redirect could lead somewhere else, and no model server needs one.
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor(Door(server))
            .build()
    }

    /** Refuses every request but one to [server], and has that one ask for `localhost`, with the server's own name in its Host line. */
    private class Door(private val server: HttpUrl) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url
            if (url.scheme != "http" || url.host != server.host || url.port != server.port) throw IOException("This connection is for ${server.host} only.")
            val name = if (':' in url.host) "[${url.host}]" else url.host
            val inside = request.newBuilder().url(url.newBuilder().host("localhost").build())
                .header("Host", if (url.port == 80) name else "$name:${url.port}").build()
            return chain.proceed(inside).newBuilder().request(request).build()
        }
    }

    /** Equal only for the same server, so that two of them never share an open connection. */
    private data class OnlyNearby(private val host: String, private val lookup: (String) -> List<InetAddress>) : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            lookup.invoke(host).filter { ServerAddress.isPrivate(it.address) }.ifEmpty { throw UnknownHostException("$host isn't on this network") }
    }
}
