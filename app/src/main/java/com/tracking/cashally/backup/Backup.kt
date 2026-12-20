package com.tracking.cashally.backup

import com.tracking.cashally.data.Category
import com.tracking.cashally.data.DepositoEntry
import com.tracking.cashally.data.DepositoItem
import com.tracking.cashally.data.Preset
import com.tracking.cashally.data.Tx
import com.tracking.cashally.data.TxType
import com.tracking.cashally.data.Wallet
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Everything the app stores, with row ids, so a restore is exact. */
class BackupData(
    val wallets: List<Wallet>,
    val categories: List<Category>,
    val transactions: List<Tx>,
    val depositoItems: List<DepositoItem>,
    val depositoEntries: List<DepositoEntry>,
    val presets: List<Preset>,
)

/** A backup that can't be read. [message] is written for the user. */
class BackupException(message: String) : Exception(message)

/** Turns [BackupData] into JSON bytes and back. */
object BackupCodec {
    /** Raised when the JSON layout changes in a way older app versions can't read. */
    private const val FORMAT = 1

    fun encode(data: BackupData): ByteArray {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("wallets", data.wallets.toArray {
            JSONObject().put("id", it.id).put("name", it.name).put("isAsset", it.isAsset)
                .put("initialBalance", it.initialBalance).put("sortIndex", it.sortIndex).put("color", it.color)
        })
        root.put("categories", data.categories.toArray {
            JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("sortIndex", it.sortIndex)
        })
        root.put("transactions", data.transactions.toArray {
            JSONObject().put("id", it.id).put("date", it.date).put("type", it.type.name).put("amount", it.amount)
                .put("walletId", it.walletId).putOpt("toWalletId", it.toWalletId).putOpt("categoryId", it.categoryId)
                .put("description", it.description).put("sortIndex", it.sortIndex)
        })
        root.put("depositoItems", data.depositoItems.toArray { JSONObject().put("id", it.id).put("name", it.name) })
        root.put("depositoEntries", data.depositoEntries.toArray {
            JSONObject().put("id", it.id).put("itemId", it.itemId).put("date", it.date).put("amount", it.amount)
        })
        root.put("presets", data.presets.toArray {
            JSONObject().put("id", it.id).put("name", it.name).put("type", it.type.name).putOpt("amount", it.amount)
                .putOpt("walletId", it.walletId).putOpt("toWalletId", it.toWalletId)
                .putOpt("categoryId", it.categoryId).put("description", it.description)
        })
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): BackupData = try {
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        if (root.getInt("format") > FORMAT) {
            throw BackupException("This backup was made by a newer version of the app. Update the app, then import it.")
        }
        BackupData(
            wallets = root.list("wallets") {
                Wallet(
                    it.getLong("id"), it.getString("name"), it.getBoolean("isAsset"),
                    it.getLong("initialBalance"), it.getInt("sortIndex"), it.getInt("color"),
                )
            },
            categories = root.list("categories") {
                Category(it.getLong("id"), it.getString("name"), it.getInt("color"), it.getInt("sortIndex"))
            },
            transactions = root.list("transactions") {
                Tx(
                    it.getLong("id"), it.getLong("date"), TxType.valueOf(it.getString("type")), it.getLong("amount"),
                    it.getLong("walletId"), it.longOrNull("toWalletId"), it.longOrNull("categoryId"),
                    it.getString("description"), it.getLong("sortIndex"),
                )
            },
            depositoItems = root.list("depositoItems") { DepositoItem(it.getLong("id"), it.getString("name")) },
            depositoEntries = root.list("depositoEntries") {
                DepositoEntry(it.getLong("id"), it.getLong("itemId"), it.getLong("date"), it.getLong("amount"))
            },
            presets = root.list("presets") {
                Preset(
                    it.getLong("id"), it.getString("name"), TxType.valueOf(it.getString("type")),
                    it.longOrNull("amount"), it.longOrNull("walletId"), it.longOrNull("toWalletId"),
                    it.longOrNull("categoryId"), it.getString("description"),
                )
            },
        )
    } catch (e: JSONException) {
        throw BackupException("The backup's contents are damaged.")
    } catch (e: IllegalArgumentException) {
        throw BackupException("The backup's contents are damaged.")
    }

    private fun <T> List<T>.toArray(toJson: (T) -> JSONObject) = JSONArray().also { a -> forEach { a.put(toJson(it)) } }

    private fun <T> JSONObject.list(name: String, fromJson: (JSONObject) -> T): List<T> {
        val array = getJSONArray(name)
        return List(array.length()) { fromJson(array.getJSONObject(it)) }
    }

    private fun JSONObject.longOrNull(name: String): Long? = if (isNull(name)) null else getLong(name)
}

/**
 * Encrypts a backup with a key the user keeps. The file is:
 * "CASHALLY", a version byte, a 16-byte salt, a 12-byte nonce, then the gzipped
 * content encrypted with AES-256-GCM. The AES key is derived from the user's key
 * with PBKDF2, so a key the user typed themselves is still slow to guess.
 */
object BackupCrypto {
    private val MAGIC = "CASHALLY".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val HEADER_SIZE = 8 + 1 + SALT_SIZE + NONCE_SIZE
    private const val ITERATIONS = 200_000
    private const val TAG_BITS = 128

    /** The shortest key the app accepts when the user types their own. */
    const val MIN_KEY_LENGTH = 8

    /** Letters and digits that are hard to mix up when copied by hand. */
    private const val KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** A random key such as "K7QMD-2XHRP-9FWTB-ALC4E" (100 bits). */
    fun newKey(random: SecureRandom = SecureRandom()): String =
        (0 until 4).joinToString("-") { (0 until 5).map { KEY_ALPHABET[random.nextInt(KEY_ALPHABET.length)] }.joinToString("") }

    fun encrypt(content: ByteArray, key: String, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val header = MAGIC + VERSION + salt + nonce
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(content) } }.toByteArray()
        return header + cipher(Cipher.ENCRYPT_MODE, key, salt, nonce, header).doFinal(zipped)
    }

    /** @throws BackupException if [file] is not a backup, or [key] is not the key it was made with. */
    fun decrypt(file: ByteArray, key: String): ByteArray {
        if (file.size <= HEADER_SIZE || !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw BackupException("This file is not a CashAlly backup.")
        }
        if (file[MAGIC.size] != VERSION) {
            throw BackupException("This backup was made by a newer version of the app. Update the app, then import it.")
        }
        val header = file.copyOfRange(0, HEADER_SIZE)
        val salt = header.copyOfRange(MAGIC.size + 1, MAGIC.size + 1 + SALT_SIZE)
        val nonce = header.copyOfRange(MAGIC.size + 1 + SALT_SIZE, HEADER_SIZE)
        val zipped = try {
            cipher(Cipher.DECRYPT_MODE, key, salt, nonce, header).doFinal(file, HEADER_SIZE, file.size - HEADER_SIZE)
        } catch (e: GeneralSecurityException) {
            // GCM can't tell a wrong key from a changed file: both fail the same check.
            throw BackupException(
                "The backup key doesn't match this file. Set the backup key to the one that was " +
                    "used when the backup was made, then import again.",
            )
        }
        return GZIPInputStream(ByteArrayInputStream(zipped)).use { it.readBytes() }
    }

    private fun cipher(mode: Int, key: String, salt: ByteArray, nonce: ByteArray, header: ByteArray): Cipher {
        val spec = PBEKeySpec(key.toCharArray(), salt, ITERATIONS, 256)
        val aesKey = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        spec.clearPassword()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, aesKey, GCMParameterSpec(TAG_BITS, nonce))
            // The header is not secret, but any change to it must make decryption fail.
            updateAAD(header)
        }
    }
}
