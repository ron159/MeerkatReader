package com.jocmp.feedfinder

val String.withProtocol: String
    get() {
        return if (!startsWith("http")) {
            "https://$this"
        } else {
            this
        }
    }
