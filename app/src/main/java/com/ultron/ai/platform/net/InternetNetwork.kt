package com.ultron.ai.platform.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory
import okhttp3.Dns

/**
 * Sends ULTRON's internet traffic (Gemini, search, weather) over a network that really has internet.
 * When the phone is joined to a Wi-Fi without internet (e.g. the ESP32 "Maya-Home" box) some phones still route app traffic
 * there, which makes every Gemini connection time out. Here the validated network (mobile data, or a normal Wi-Fi) is chosen per connection.
 * If no validated network exists, the system default is used unchanged.
 */
class InternetNetwork(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    fun best(): Network? = try {
        val c = cm ?: return null
        fun ok(n: Network) = c.getNetworkCapabilities(n)?.let {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } == true
        c.activeNetwork?.takeIf(::ok) ?: c.allNetworks.firstOrNull(::ok)
    } catch (_: Exception) { null }

    val socketFactory: SocketFactory = object : SocketFactory() {
        private fun f(): SocketFactory = best()?.socketFactory ?: SocketFactory.getDefault()
        override fun createSocket(): Socket = f().createSocket()
        override fun createSocket(host: String?, port: Int): Socket = f().createSocket(host, port)
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = f().createSocket(host, port, localHost, localPort)
        override fun createSocket(host: InetAddress?, port: Int): Socket = f().createSocket(host, port)
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = f().createSocket(address, port, localAddress, localPort)
    }

    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val n = best()
            return if (n != null) {
                try { n.getAllByName(hostname).toList() } catch (_: Exception) { Dns.SYSTEM.lookup(hostname) }
            } else Dns.SYSTEM.lookup(hostname)
        }
    }
}
