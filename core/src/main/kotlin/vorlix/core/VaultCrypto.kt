package vorlix.core

import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/* Формат v2: "VRLX", версия(1), память КиБ(4), итерации(4), соль(16),
   слот пароля: nonce(12)+ключ(48), слот восстановления: nonce(12)+ключ(48), nonce данных(12), данные.
   Данные шифрует случайный ключ, а он лежит в двух слотах. */
private const val PREFIX = 29
private const val SLOT = 60
private const val HEADER = PREFIX + 2 * SLOT + 12
private const val MAGIC = 0x56524C58
private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private val random = SecureRandom()
private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)

private fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray) =
    Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(aad)
        doFinal(input)
    }

private fun derive(password: CharArray, salt: ByteArray, memory: Int, iterations: Int): ByteArray {
    val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
        .withSalt(salt).withMemoryAsKB(memory).withIterations(iterations).withParallelism(1).build()
    return ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(password, it) }
}

/* Ключ восстановления случаен (160 бит), поэтому медленная функция ему не нужна. */
private fun recoveryKek(text: String): ByteArray {
    val clean = text.uppercase().filter { it in ALPHABET }
    require(clean.length == 32) { "Неверная длина ключа" }
    return MessageDigest.getInstance("SHA-256").digest("vorlix-recovery:$clean".toByteArray())
}

private fun wrap(kek: ByteArray, dek: ByteArray, aad: ByteArray): ByteArray {
    val nonce = bytes(12)
    return nonce + gcm(Cipher.ENCRYPT_MODE, kek, nonce, aad, dek).also { kek.fill(0) }
}

private fun unwrap(kek: ByteArray, slot: ByteArray, aad: ByteArray) =
    gcm(Cipher.DECRYPT_MODE, kek, slot.copyOf(12), aad, slot.copyOfRange(12, SLOT)).also { kek.fill(0) }

class VaultSession private constructor(private val dek: ByteArray, private val keys: ByteArray) {
    private var closed = false

    fun seal(vault: Vault): ByteArray {
        check(!closed) { "Хранилище заблокировано" }
        val nonce = bytes(12)
        val header = keys + nonce
        val plain = json.encodeToString(Vault.serializer(), vault).toByteArray()
        try { return header + gcm(Cipher.ENCRYPT_MODE, dek, nonce, header, plain) }
        finally { plain.fill(0) }
    }

    fun close() { closed = true; dek.fill(0) }

    companion object {
        /** Новые ключи данных и восстановления. Используется и при смене мастер-пароля. */
        fun create(password: CharArray, memory: Int = 65536, iterations: Int = 3): Pair<VaultSession, String> {
            val salt = bytes(16)
            val dek = bytes(32)
            val recovery = (1..32).map { ALPHABET[random.nextInt(32)] }.joinToString("").chunked(4).joinToString("-")
            val prefix = ByteBuffer.allocate(PREFIX).putInt(MAGIC).put(2)
                .putInt(memory).putInt(iterations).put(salt).array()
            val keys = prefix + wrap(derive(password, salt, memory, iterations), dek, prefix) +
                wrap(recoveryKek(recovery), dek, prefix)
            return VaultSession(dek, keys) to recovery
        }

        fun isVault(data: ByteArray) = data.size > HEADER &&
            ByteBuffer.wrap(data).int == MAGIC && data[4].toInt() == 2

        fun open(data: ByteArray, password: CharArray) = read(data) { prefix ->
            val b = ByteBuffer.wrap(prefix, 5, PREFIX - 5)
            val memory = b.int
            val iterations = b.int
            require(memory in 8192..262144 && iterations in 1..10)
            val salt = ByteArray(16).also { b.get(it) }
            unwrap(derive(password, salt, memory, iterations), data.copyOfRange(PREFIX, PREFIX + SLOT), prefix)
        }

        fun openWithRecovery(data: ByteArray, recovery: String) = read(data) { prefix ->
            unwrap(recoveryKek(recovery), data.copyOfRange(PREFIX + SLOT, PREFIX + 2 * SLOT), prefix)
        }

        private fun read(data: ByteArray, key: (ByteArray) -> ByteArray): Pair<VaultSession, Vault> {
            require(isVault(data)) { "Неизвестный формат" }
            val dek = key(data.copyOf(PREFIX))
            val header = data.copyOf(HEADER)
            val plain = gcm(Cipher.DECRYPT_MODE, dek, header.copyOfRange(HEADER - 12, HEADER), header,
                data.copyOfRange(HEADER, data.size))
            try {
                val vault = json.decodeFromString(Vault.serializer(), plain.decodeToString())
                return VaultSession(dek, data.copyOf(HEADER - 12)) to vault
            } finally { plain.fill(0) }
        }
    }
}

fun generatePassword(length: Int = 20): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%&*-_=+?"
    return String(CharArray(length) { chars[random.nextInt(chars.length)] })
}
