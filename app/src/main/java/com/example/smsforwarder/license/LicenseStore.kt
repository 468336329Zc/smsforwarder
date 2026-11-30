package com.example.smsforwarder.license

import android.content.Context

/**
 * 本地授权记录：只存 license_text / device_code / expire_day / issue_day / last_day。
 * 启动时用留存的授权码重新走完整校验链，禁止只记 boolean。
 */
object LicenseStore {
    private const val PREF = "license_state"
    private const val KEY_TEXT = "license_text"
    private const val KEY_DEVICE = "device_code"
    private const val KEY_EXPIRE = "expire_day"
    private const val KEY_ISSUE = "issue_day"
    private const val KEY_LAST = "last_day"

    enum class State {
        /** 授权有效，可正常使用 */
        ACTIVE,

        /** 没有授权或授权本身不再有效（到期、串机、被篡改），需要重新激活 */
        NEED_ACTIVATE,

        /** 系统日期不对（早于签发日或早于上次使用日期），记录保留，校准时间后自动恢复 */
        CLOCK_BAD
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun hasLicense(context: Context): Boolean =
        prefs(context).getString(KEY_TEXT, null) != null

    /**
     * 本机授权状态。
     * 每次启动都用留存的授权码重新跑完整校验链，不只记一个布尔值。
     * 跨天属于正常使用，只有系统时间倒退到上次记录的日期之前才判定为时间异常；
     * 时间异常时不清除授权记录，避免用户调好时间后还要重新收码。
     */
    fun state(context: Context): State {
        val prefs = prefs(context)
        val text = prefs.getString(KEY_TEXT, null) ?: return State.NEED_ACTIVATE
        val device = DeviceCode.bytes(context)
        val today = LkyDate.today()

        when (LicenseCodec.verify(text, device, today).err) {
            LicenseCodec.ERR_OK -> {
                val last = prefs.getInt(KEY_LAST, -1)
                if (last > 0 && today < last) return State.CLOCK_BAD
                prefs.edit().putInt(KEY_LAST, today).apply()
                return State.ACTIVE
            }

            // 早于签发日同样是系统日期问题，保留记录等用户校准
            LicenseCodec.ERR_NOT_STARTED -> return State.CLOCK_BAD

            else -> {
                clear(context)
                return State.NEED_ACTIVATE
            }
        }
    }

    fun isActive(context: Context): Boolean = state(context) == State.ACTIVE

    /** 尝试激活；返回内部错误码，0 为成功并落盘。 */
    fun activate(context: Context, raw: String): Int {
        val device = DeviceCode.bytes(context)
        val today = LkyDate.today()
        val result = LicenseCodec.verify(raw, device, today)
        if (result.err != LicenseCodec.ERR_OK) return result.err

        prefs(context).edit()
            .putString(KEY_TEXT, LicenseCodec.clean(raw))
            .putString(KEY_DEVICE, DeviceCode.format(device))
            .putInt(KEY_EXPIRE, result.expireDay)
            .putInt(KEY_ISSUE, result.issueDay)
            .putInt(KEY_LAST, today)
            .apply()
        return LicenseCodec.ERR_OK
    }

    fun expireDay(context: Context): Int = prefs(context).getInt(KEY_EXPIRE, 0)

    /** 成功页展示：永久 / 到期日 */
    fun expireText(context: Context): String {
        val day = expireDay(context)
        return if (day == 0) "永久有效" else LkyDate.text(day)
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
