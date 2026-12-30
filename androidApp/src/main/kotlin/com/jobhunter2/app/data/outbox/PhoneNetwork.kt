package com.jobhunter2.app.data.outbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jobhunter2.app.domain.outbox.Network

class PhoneNetwork(
    private val context: Context,
) : Network {
    override fun isOnline(): Boolean {
        val networks = context.getSystemService(ConnectivityManager::class.java)
        val network = networks.getNetworkCapabilities(networks.activeNetwork)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
