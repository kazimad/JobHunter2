package com.jobhunter2.app.presentation.ui

import androidx.core.net.toUri

/** A link that the app may open. It came from the text of a vacancy, so it can be anything (spec 003, FR-9). */
data class WebLink(
    val url: String,
    val site: String,
)

fun webLink(url: String?): WebLink? {
    val uri = url?.toUri() ?: return null
    val site = uri.host.orEmpty()
    return WebLink(url, site).takeIf { site.isNotEmpty() && uri.scheme?.lowercase() in setOf("http", "https") }
}
