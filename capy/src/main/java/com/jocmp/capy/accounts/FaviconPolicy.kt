package com.jocmp.capy.accounts

fun interface FaviconPolicy {
    /** Returns a displayable snapshot, or null if the image could not be loaded. */
    suspend fun load(url: String): String?
}
