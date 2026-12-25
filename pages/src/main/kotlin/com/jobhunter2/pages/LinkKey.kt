package com.jobhunter2.pages

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val ADVERTISING = setOf("gclid", "fbclid")

/** Two links with the same key lead to the same page (spec 002, FR-17). Null for something that is not a link. */
fun linkKey(link: String): String? {
    val url = link.toHttpUrlOrNull() ?: return null
    val builder = url.newBuilder().fragment(null)
    for (name in url.queryParameterNames) {
        if (name.lowercase() in ADVERTISING ||
            name.startsWith("utm_", ignoreCase = true)
        ) {
            builder.removeAllQueryParameters(name)
        }
    }
    val key = builder.build()
    // Without this `/offer?` and `/offer` would differ after the marks are gone.
    return (
        if (key.querySize ==
            0
        ) {
            key.newBuilder().query(null).build()
        } else {
            key
        }
    ).toString().takeIf { it.length <= 2_000 }
}
