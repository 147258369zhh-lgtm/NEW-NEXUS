package io.github.mangi.nexo.data.repository

import javax.crypto.spec.SecretKeySpec

/** Unit-test backend for repositories that exercise encrypted provider-key persistence. */
internal fun testProviderApiKeyCipher(): ProviderApiKeyCipher = ProviderApiKeyCipher {
    SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
}
