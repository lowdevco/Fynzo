package com.lowdevco.fynzo.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

const val PIN_LENGTH = 4
private const val FREE_TRIES = 5
const val MAX_WAIT_MS = 15 * 60_000L

private fun derive(pin: String, salt: ByteArray): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)).encoded

/** What is stored instead of the PIN: a random salt and a slow hash. Takes a moment; call off the main thread. */
fun hashPin(pin: String): String {
    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val b64 = Base64.getEncoder()
    return "${b64.encodeToString(salt)}:${b64.encodeToString(derive(pin, salt))}"
}

fun pinMatches(pin: String, stored: String): Boolean {
    val (salt, hash) = stored.split(':').map { Base64.getDecoder().decode(it) }
    return MessageDigest.isEqual(derive(pin, salt), hash)
}

/** How long to wait after [fails] wrong PINs in a row: nothing for the first few, then 30 s, doubling up to 15 minutes. */
fun pinWaitMs(fails: Int): Long =
    if (fails < FREE_TRIES) 0 else (30_000L shl (fails - FREE_TRIES).coerceAtMost(10)).coerceAtMost(MAX_WAIT_MS)
