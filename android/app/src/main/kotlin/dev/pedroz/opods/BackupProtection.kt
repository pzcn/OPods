package dev.pedroz.opods

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class DavAccount(val url: String, val user: String, val password: String, val passphrase: String)

private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val NONCE_BYTES = 12

// Version 1 fixes the KDF parameters. A fresh salt and IV are generated for each upload.
// The backup password is independent of both the WebDAV login and this phone's Keystore.
internal object CloudArchive {
    private val prefix = "OPods-DAV-1\n".encodeToByteArray()
    private const val SALT_BYTES = 16

    private fun derive(password: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        return try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(raw, "AES") } finally { raw.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(plain: ByteArray, password: String): ByteArray {
        require(password.length >= 8)
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, derive(password, salt))
        require(cipher.iv.size == NONCE_BYTES)
        val header = prefix + salt + cipher.iv
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    fun open(bytes: ByteArray, password: String): ByteArray {
        val ivStart = prefix.size + SALT_BYTES
        val dataStart = ivStart + NONCE_BYTES
        if (bytes.size < dataStart + 16 || !bytes.copyOf(prefix.size).contentEquals(prefix)) {
            throw BackupFailure("backupInvalid")
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val key = derive(password, bytes.copyOfRange(prefix.size, ivStart))
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, ivStart, NONCE_BYTES))
            cipher.updateAAD(bytes, 0, dataStart)
            return cipher.doFinal(bytes, dataStart, bytes.size - dataStart)
        } catch (_: GeneralSecurityException) {
            throw BackupFailure("backupPassword")
        }
    }
}

/** The account is local to this Android installation and excluded from every snapshot. */
internal object DavCredentials {
    private const val ALIAS = "opods.webdav.v1"
    private fun prefs(context: Context) = context.getSharedPreferences(ALIAS, Context.MODE_PRIVATE)

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) throw BackupFailure("davKey")
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    fun save(context: Context, account: DavAccount) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        require(cipher.iv.size == NONCE_BYTES)
        val plain = json("url" to account.url, "user" to account.user, "password" to account.password,
            "passphrase" to account.passphrase).toString().encodeToByteArray()
        val sealed = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
        if (!prefs(context).edit().putString("account", Base64.getEncoder().encodeToString(sealed)).commit()) {
            throw IOException()
        }
    }

    fun load(context: Context): DavAccount? {
        val value = prefs(context).getString("account", null) ?: return null
        val bytes = Base64.getDecoder().decode(value)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, NONCE_BYTES))
        val raw = cipher.doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
        val data = try { JSONObject(raw.decodeToString()) } finally { raw.fill(0) }
        return DavAccount(data.getString("url"), data.getString("user"), data.getString("password"), data.getString("passphrase"))
    }

    fun forget(context: Context) {
        if (!prefs(context).edit().clear().commit()) throw IOException()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
    }
}
