package com.jobhunter2.app.domain.outbox

/** Asks the system to send what waits when there is a network, even if the app is closed. */
fun interface SendingSchedule {
    fun ask()
}

/** What the system knows about the network of the phone. */
fun interface Network {
    fun isOnline(): Boolean
}
