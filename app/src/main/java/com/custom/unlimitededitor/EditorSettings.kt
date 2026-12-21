package com.custom.unlimitededitor

import android.content.Context
import android.graphics.Typeface
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object EditorSettings {
    private const val PREF_NAME = "textedit_settings_v6"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val SECRET_KEY_ALIAS = "textedit_secrets_aes_gcm_v1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val ENC_PREFIX = "enc_v1:"
    const val MIN_FONT_SIZE_SP: Float = 11f
    const val MAX_FONT_SIZE_SP: Float = 36f
    const val DEFAULT_FONT_SIZE_SP: Float = 16f
    const val DIFF_MINIMAP_CENTER: Int = 0
    const val DIFF_MINIMAP_LEFT: Int = 1
    const val DIFF_MINIMAP_HIDDEN: Int = 2

    var themeIndex: Int = 0
    var fontFamilyIndex: Int = 1 // 0: Sans, 1: Monospace, 2: Serif
    var fontSizeSp: Float = DEFAULT_FONT_SIZE_SP
    var lineSpacing: Float = 1.45f
    var wordWrap: Boolean = true
    var showLineNumbers: Boolean = true
    var showWhitespace: Boolean = false
    var syntaxHighlight: Boolean = true
    var keepScreenOn: Boolean = false

    var autoIndent: Boolean = true
    var autoPairEnabled: Boolean = true
    var autoPair: Boolean
        get() = autoPairEnabled
        set(value) { autoPairEnabled = value }
    var tabWidth: Int = 4
    var useHardTab: Boolean = false
    var showQuickBar: Boolean = true
    var appendTimestampOnShare: Boolean = true
    var volumeKeyScroll: Boolean = false

    var defaultEncoding: String = "UTF-8"
    var useCrLf: Boolean = false
    var restoreTabsOnStart: Boolean = true
    var appLanguage: String = "system"
    var appLockEnabled: Boolean = false
    var dexImeTipShown: Boolean = false
    var diffMinimapPosition: Int = DIFF_MINIMAP_CENTER
    var autoCheckUpdates: Boolean = true
    var lastUpdateCheckTimeMs: Long = 0L
    var skippedUpdateVersion: String = ""

    var webDavBaseUrl: String = ""
    var webDavUsername: String = ""
    var webDavPassword: String = ""

    // 외부 발행 플랫폼 설정
    var wpSiteUrl: String = ""
    var wpUsername: String = ""
    var wpAppPassword: String = ""

    var ghOwnerRepo: String = ""
    var ghBranch: String = "main"
    var ghToken: String = ""
    var ghPostsDir: String = "_posts"
    var ghImagesDir: String = "assets/images"

    var notionToken: String = ""
    var notionParentPageId: String = ""

    fun load(context: Context) {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        themeIndex = p.getInt("themeIndex", 0)
        fontFamilyIndex = p.getInt("fontFamilyIndex", 1)
        val migrated = p.getBoolean("fontSizeMigratedToSp", false)
        val savedSp = if (p.contains("fontSizeSp")) p.getFloat("fontSizeSp", DEFAULT_FONT_SIZE_SP) else null
        val legacyPx = if (p.contains("textSizePx")) p.getFloat("textSizePx", DEFAULT_FONT_SIZE_SP) else null
        fontSizeSp = migrateLegacyFontSizeToSp(migrated, savedSp, legacyPx)
        if (!migrated) {
            p.edit()
                .putFloat("fontSizeSp", fontSizeSp)
                .putBoolean("fontSizeMigratedToSp", true)
                .apply()
        }
        lineSpacing = p.getFloat("lineSpacing", 1.45f)
        wordWrap = p.getBoolean("wordWrap", true)
        showLineNumbers = p.getBoolean("showLineNumbers", true)
        showWhitespace = p.getBoolean("showWhitespace", false)
        syntaxHighlight = p.getBoolean("syntaxHighlight", true)
        keepScreenOn = p.getBoolean("keepScreenOn", false)

        autoIndent = p.getBoolean("autoIndent", true)
        autoPairEnabled = p.getBoolean("autoPair", true)
        tabWidth = p.getInt("tabWidth", 4)
        useHardTab = p.getBoolean("useHardTab", false)
        showQuickBar = p.getBoolean("showQuickBar", true)
        appendTimestampOnShare = p.getBoolean("appendTimestampOnShare", true)
        volumeKeyScroll = p.getBoolean("volumeKeyScroll", false)

        defaultEncoding = p.getString("defaultEncoding", "UTF-8") ?: "UTF-8"
        useCrLf = p.getBoolean("useCrLf", false)
        restoreTabsOnStart = p.getBoolean("restoreTabsOnStart", true)
        appLanguage = p.getString("appLanguage", "system") ?: "system"
        appLockEnabled = p.getBoolean("appLockEnabled", false)
        dexImeTipShown = p.getBoolean("dexImeTipShown", false)
        diffMinimapPosition = p.getInt("diffMinimapPosition", DIFF_MINIMAP_CENTER)
            .coerceIn(DIFF_MINIMAP_CENTER, DIFF_MINIMAP_HIDDEN)
        autoCheckUpdates = p.getBoolean("autoCheckUpdates", true)
        lastUpdateCheckTimeMs = p.getLong("lastUpdateCheckTimeMs", 0L)
        skippedUpdateVersion = p.getString("skippedUpdateVersion", "") ?: ""

        webDavBaseUrl = p.getString("webDavBaseUrl", "") ?: ""
        webDavUsername = p.getString("webDavUsername", "") ?: ""
        val (davPass, davMigrated) = decryptSecret(p.getString("webDavPassword", "") ?: "")
        webDavPassword = davPass

        wpSiteUrl = p.getString("wpSiteUrl", "") ?: ""
        wpUsername = p.getString("wpUsername", "") ?: ""
        val (wpPass, wpMigrated) = decryptSecret(p.getString("wpAppPassword", "") ?: "")
        wpAppPassword = wpPass

        ghOwnerRepo = p.getString("ghOwnerRepo", "") ?: ""
        ghBranch = p.getString("ghBranch", "main") ?: "main"
        val (ghTok, ghMigrated) = decryptSecret(p.getString("ghToken", "") ?: "")
        ghToken = ghTok
        ghPostsDir = p.getString("ghPostsDir", "_posts") ?: "_posts"
        ghImagesDir = p.getString("ghImagesDir", "assets/images") ?: "assets/images"

        val (ntTok, ntMigrated) = decryptSecret(p.getString("notionToken", "") ?: "")
        notionToken = ntTok
        notionParentPageId = PublishManager.normalizeNotionPageId(p.getString("notionParentPageId", "") ?: "")

        if (davMigrated || wpMigrated || ghMigrated || ntMigrated) {
            val migrateEditor = p.edit()
            if (davMigrated) migrateEditor.putString("webDavPassword", encryptSecret(webDavPassword))
            if (wpMigrated) migrateEditor.putString("wpAppPassword", encryptSecret(wpAppPassword))
            if (ghMigrated) migrateEditor.putString("ghToken", encryptSecret(ghToken))
            if (ntMigrated) migrateEditor.putString("notionToken", encryptSecret(notionToken))
            migrateEditor.apply()
        }
    }

    fun save(context: Context) {
        notionParentPageId = PublishManager.normalizeNotionPageId(notionParentPageId)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("themeIndex", themeIndex)
            .putInt("fontFamilyIndex", fontFamilyIndex)
            .putFloat("fontSizeSp", fontSizeSp)
            .putBoolean("fontSizeMigratedToSp", true)
            .putFloat("lineSpacing", lineSpacing)
            .putBoolean("wordWrap", wordWrap)
            .putBoolean("showLineNumbers", showLineNumbers)
            .putBoolean("showWhitespace", showWhitespace)
            .putBoolean("syntaxHighlight", syntaxHighlight)
            .putBoolean("keepScreenOn", keepScreenOn)
            .putBoolean("autoIndent", autoIndent)
            .putBoolean("autoPair", autoPairEnabled)
            .putInt("tabWidth", tabWidth)
            .putBoolean("useHardTab", useHardTab)
            .putBoolean("showQuickBar", showQuickBar)
            .putBoolean("appendTimestampOnShare", appendTimestampOnShare)
            .putBoolean("volumeKeyScroll", volumeKeyScroll)
            .putString("defaultEncoding", defaultEncoding)
            .putBoolean("useCrLf", useCrLf)
            .putBoolean("restoreTabsOnStart", restoreTabsOnStart)
            .putString("appLanguage", appLanguage)
            .putBoolean("appLockEnabled", appLockEnabled)
            .putBoolean("dexImeTipShown", dexImeTipShown)
            .putInt("diffMinimapPosition", diffMinimapPosition.coerceIn(DIFF_MINIMAP_CENTER, DIFF_MINIMAP_HIDDEN))
            .putBoolean("autoCheckUpdates", autoCheckUpdates)
            .putLong("lastUpdateCheckTimeMs", lastUpdateCheckTimeMs)
            .putString("skippedUpdateVersion", skippedUpdateVersion)
            .putString("webDavBaseUrl", webDavBaseUrl)
            .putString("webDavUsername", webDavUsername)
            .putString("webDavPassword", encryptSecret(webDavPassword))
            .putString("wpSiteUrl", wpSiteUrl)
            .putString("wpUsername", wpUsername)
            .putString("wpAppPassword", encryptSecret(wpAppPassword))
            .putString("ghOwnerRepo", ghOwnerRepo)
            .putString("ghBranch", ghBranch)
            .putString("ghToken", encryptSecret(ghToken))
            .putString("ghPostsDir", ghPostsDir)
            .putString("ghImagesDir", ghImagesDir)
            .putString("notionToken", encryptSecret(notionToken))
            .putString("notionParentPageId", notionParentPageId)
            .commit()
    }

    fun saveUpdateCheckState(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("autoCheckUpdates", autoCheckUpdates)
            .putLong("lastUpdateCheckTimeMs", lastUpdateCheckTimeMs)
            .putString("skippedUpdateVersion", skippedUpdateVersion)
            .apply()
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(SECRET_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                SECRET_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun encryptSecret(plain: String): String {
        if (plain.isEmpty()) return ""
        val key = getOrCreateSecretKey() ?: return plain
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$ENC_PREFIX$ivB64:$ctB64"
        } catch (_: Exception) {
            plain
        }
    }

    private fun decryptSecret(stored: String): Pair<String, Boolean> {
        if (stored.isEmpty()) return "" to false
        if (!stored.startsWith(ENC_PREFIX)) {
            return stored to true
        }
        val payload = stored.removePrefix(ENC_PREFIX)
        val sepIdx = payload.indexOf(':')
        if (sepIdx <= 0 || sepIdx >= payload.lastIndex) return "" to false
        val key = getOrCreateSecretKey() ?: return "" to false
        return try {
            val iv = Base64.decode(payload.substring(0, sepIdx), Base64.NO_WRAP)
            val cipherBytes = Base64.decode(payload.substring(sepIdx + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8) to false
        } catch (_: Exception) {
            "" to false
        }
    }

    fun resolveUpdatedSecret(existingValue: String, userInput: String, trimInput: Boolean = true): String {
        val candidate = if (trimInput) userInput.trim() else userInput
        return if (candidate.isEmpty()) existingValue else candidate
    }

    fun nextDiffMinimapPosition(current: Int): Int = when (current) {
        DIFF_MINIMAP_CENTER -> DIFF_MINIMAP_LEFT
        DIFF_MINIMAP_LEFT -> DIFF_MINIMAP_HIDDEN
        else -> DIFF_MINIMAP_CENTER
    }

    fun getTypeface(): Typeface = when (fontFamilyIndex) {
        0 -> Typeface.SANS_SERIF
        2 -> Typeface.SERIF
        else -> Typeface.MONOSPACE
    }

    fun getTabString(): String = if (useHardTab) "\t" else " ".repeat(tabWidth.coerceIn(2, 8))

    fun getSavedLanguage(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString("appLanguage", "system") ?: "system"
    }

    fun migrateLegacyFontSizeToSp(migrated: Boolean, savedSp: Float?, legacyPx: Float?): Float {
        if (migrated && savedSp != null) {
            return savedSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        }
        return if (legacyPx == null || legacyPx >= 24f || legacyPx < MIN_FONT_SIZE_SP) {
            DEFAULT_FONT_SIZE_SP
        } else {
            legacyPx.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        }
    }
}