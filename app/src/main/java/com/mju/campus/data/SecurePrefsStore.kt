package com.mju.campus.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * 凭据存储（**独立**的 DataStore 文件）。
 *
 * ## 为什么必须单独一个文件
 *
 * 这里存的是教务密码、教务会话 Cookie、学习通 Cookie 的**密文**，密文由
 * Android Keystore 的密钥加密，而 **Keystore 密钥不随云备份走**。所以：
 *
 *  - 备份它 → 换机恢复后解不开，是废数据；而且它确实离开了设备；
 *  - 不备份它 → 恢复后用户重新登录一次即可，代价很小。
 *
 * 但课表、笔记、成绩这些**必须能备份**。两者混在 `mju_prefs` 一个文件里时，
 * 只能二选一：要么凭据上云，要么课表不能恢复。拆开就没有这个矛盾了。
 *
 * 对应 `res/xml/backup_rules.xml` 与 `data_extraction_rules.xml`：
 * 只 include `datastore/mju_prefs*`，把 `datastore/mju_secure*` 排除。
 */
private val Context.secureStore: DataStore<Preferences> by preferencesDataStore(name = "mju_secure")

class SecurePrefsStore private constructor(context: Context) {
    private val store = context.secureStore

    private object Keys {
        val JW_PWD = stringPreferencesKey("jw_pwd_enc")
        val JW_COOKIE = stringPreferencesKey("jw_cookie_enc")
        val CX_COOKIE = stringPreferencesKey("cx_cookie_enc")
        val CX_SAVED_PWD = stringPreferencesKey("cx_saved_pwd_enc")
        val XY_TOKEN = stringPreferencesKey("xy_token_enc")
        val QZXY_SESSION = stringPreferencesKey("qzxy_session_enc")
        val QZXY_SAVED_PWD = stringPreferencesKey("qzxy_saved_pwd_enc")
        val LESHUANG_CRED = stringPreferencesKey("ls_cred_enc")
        val PICKUP_CREDS = stringPreferencesKey("pickup_creds_enc")
        val RESERVE_AUTH = stringPreferencesKey("reserve_auth_enc")
        val CHARGER_AUTH = stringPreferencesKey("charger_auth_enc")
        val PASS_CODE_AUTH = stringPreferencesKey("pass_code_auth_enc")
        val AI_API_KEY = stringPreferencesKey("ai_api_key_enc")
    }

    /** 读失败（文件损坏/权限）时给空值，不抛异常打断整个 App */
    private val prefs: Flow<Preferences> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val jwPasswordEnc: Flow<String> = prefs.map { it[Keys.JW_PWD] ?: "" }
    val jwCookieEnc: Flow<String> = prefs.map { it[Keys.JW_COOKIE] ?: "" }
    val cxCookieEnc: Flow<String> = prefs.map { it[Keys.CX_COOKIE] ?: "" }
    val cxSavedPwdEnc: Flow<String> = prefs.map { it[Keys.CX_SAVED_PWD] ?: "" }
    val xyTokenEnc: Flow<String> = prefs.map { it[Keys.XY_TOKEN] ?: "" }
    val qzxySessionEnc: Flow<String> = prefs.map { it[Keys.QZXY_SESSION] ?: "" }
    val qzxySavedPwdEnc: Flow<String> = prefs.map { it[Keys.QZXY_SAVED_PWD] ?: "" }
    val leshuangCredEnc: Flow<String> = prefs.map { it[Keys.LESHUANG_CRED] ?: "" }
    val pickupCredsEnc: Flow<String> = prefs.map { it[Keys.PICKUP_CREDS] ?: "" }
    val reserveAuthEnc: Flow<String> = prefs.map { it[Keys.RESERVE_AUTH] ?: "" }
    val chargerAuthEnc: Flow<String> = prefs.map { it[Keys.CHARGER_AUTH] ?: "" }
    val passCodeAuthEnc: Flow<String> = prefs.map { it[Keys.PASS_CODE_AUTH] ?: "" }
    val aiApiKeyEnc: Flow<String> = prefs.map { it[Keys.AI_API_KEY] ?: "" }

    /** 同一笔本地事务更新账号会话。null 只用于同账号网页登录时保留原选择。 */
    suspend fun setAcademicSession(cookie: String, password: String?) {
        store.edit { p ->
            p[Keys.JW_COOKIE] = cookie
            if (password != null) p[Keys.JW_PWD] = password
        }
    }

    suspend fun saveJwPassword(enc: String) {
        store.edit { it[Keys.JW_PWD] = enc }
    }

    suspend fun saveJwCookie(enc: String) {
        store.edit { it[Keys.JW_COOKIE] = enc }
    }

    suspend fun saveCxCookie(enc: String) {
        store.edit { it[Keys.CX_COOKIE] = enc }
    }

    suspend fun saveCxSavedPwd(enc: String) {
        store.edit { it[Keys.CX_SAVED_PWD] = enc }
    }

    suspend fun saveXyToken(enc: String) {
        store.edit { it[Keys.XY_TOKEN] = enc }
    }

    suspend fun saveQzxySession(enc: String) {
        store.edit { it[Keys.QZXY_SESSION] = enc }
    }

    suspend fun saveQzxySavedPwd(enc: String) {
        store.edit { it[Keys.QZXY_SAVED_PWD] = enc }
    }

    suspend fun saveLeshuangCred(enc: String) {
        store.edit { it[Keys.LESHUANG_CRED] = enc }
    }

    suspend fun savePickupCreds(enc: String) {
        store.edit { it[Keys.PICKUP_CREDS] = enc }
    }

    suspend fun saveReserveAuth(enc: String) {
        store.edit { it[Keys.RESERVE_AUTH] = enc }
    }

    suspend fun saveChargerAuth(enc: String) {
        store.edit { it[Keys.CHARGER_AUTH] = enc }
    }

    suspend fun savePassCodeAuth(enc: String) {
        store.edit { it[Keys.PASS_CODE_AUTH] = enc }
    }

    suspend fun saveAiApiKey(enc: String) {
        store.edit { it[Keys.AI_API_KEY] = enc }
    }

    suspend fun clearAll() {
        store.edit { it.clear() }
    }

    companion object {
        @Volatile
        private var INSTANCE: SecurePrefsStore? = null

        fun get(context: Context): SecurePrefsStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SecurePrefsStore(context.applicationContext).also { INSTANCE = it }
            }
    }
}
