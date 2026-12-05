package app.vetroff.client.core

data class SubscriptionUsage(
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    val expiresAtSeconds: Long? = null,
) {
    val remainingBytes: Long?
        get() {
            val total = totalBytes?.takeIf { it > 0 } ?: return null
            val upload = uploadBytes ?: return null
            val download = downloadBytes ?: return null
            return (total - upload.coerceAtMost(total) - download).coerceAtLeast(0)
        }

    companion object {
        private const val MAX_EXPIRY_SECONDS = 253402300799L

        fun parse(header: String?): SubscriptionUsage? {
            if (header.isNullOrBlank() || header.length > 4096) return null
            val values = header.split(';').mapNotNull { item ->
                val key = item.substringBefore('=', "").trim().lowercase()
                val number = item.substringAfter('=', "").trim().toLongOrNull()?.takeIf { it >= 0 }
                number?.let { key to it }
            }.toMap()
            return of(values["upload"], values["download"], values["total"], values["expire"])
        }

        internal fun of(upload: Long?, download: Long?, total: Long?, expiry: Long?): SubscriptionUsage? {
            val value = SubscriptionUsage(upload?.takeIf { it >= 0 }, download?.takeIf { it >= 0 },
                total?.takeIf { it >= 0 }, expiry?.takeIf { it in 0..MAX_EXPIRY_SECONDS })
            return value.takeUnless {
                it.uploadBytes == null && it.downloadBytes == null && it.totalBytes == null && it.expiresAtSeconds == null
            }
        }
    }
}
