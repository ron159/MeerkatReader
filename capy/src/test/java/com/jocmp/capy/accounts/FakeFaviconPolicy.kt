package com.jocmp.capy.accounts

object FakeFaviconPolicy : FaviconPolicy {
    override suspend fun load(url: String) = url
}
