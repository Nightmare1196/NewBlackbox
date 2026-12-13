package top.niunaijun.blackboxa.view.setting

import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.util.toast

class SettingFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.setting, rootKey)

        invalidHideState {
            val rootHidePreference: Preference = (findPreference("root_hide")!!)
            val hideRoot = AppManager.mBlackBoxLoader.hideRoot()
            rootHidePreference.setDefaultValue(hideRoot)
            rootHidePreference
        }

        invalidHideState {
            val daemonPreference: Preference = (findPreference("daemon_enable")!!)
            val mDaemonEnable = AppManager.mBlackBoxLoader.daemonEnable()
            daemonPreference.setDefaultValue(mDaemonEnable)
            daemonPreference
        }

        invalidHideState {
            val vpnPreference: Preference = (findPreference("use_vpn_network")!!)
            val mUseVpnNetwork = AppManager.mBlackBoxLoader.useVpnNetwork()
            vpnPreference.setDefaultValue(mUseVpnNetwork)
            vpnPreference
        }

        invalidHideState {
            val disableFlagSecurePreference: Preference = (findPreference("disable_flag_secure")!!)
            val mDisableFlagSecure = AppManager.mBlackBoxLoader.disableFlagSecure()
            disableFlagSecurePreference.setDefaultValue(mDisableFlagSecure)
            disableFlagSecurePreference
        }

        initSpoof()
    }

    private fun initSpoof() {
        val enabled = findPreference<SwitchPreferenceCompat>("spoof_enabled")!!
        val preset = findPreference<ListPreference>("spoof_preset")!!
        val custom = listOf<Preference>(
            findPreference<Preference>("spoof_manufacturer")!!,
            findPreference<Preference>("spoof_brand")!!,
            findPreference<Preference>("spoof_model")!!
        )

        fun refresh(on: Boolean, presetValue: String?) {
            preset.isEnabled = on
            val isCustom = on && presetValue == "custom"
            for (p in custom) {
                p.isEnabled = isCustom
            }
        }

        refresh(enabled.isChecked, preset.value)

        enabled.setOnPreferenceChangeListener { _, newValue ->
            refresh(newValue == true, preset.value)
            toast(R.string.restart_module)
            true
        }

        preset.setOnPreferenceChangeListener { _, newValue ->
            refresh(enabled.isChecked, newValue as? String)
            toast(R.string.restart_module)
            true
        }

        for (p in custom) {
            p.setOnPreferenceChangeListener { _, _ ->
                toast(R.string.restart_module)
                true
            }
        }
    }

    private fun invalidHideState(block: () -> Preference) {
        val pref = block()
        pref.setOnPreferenceChangeListener { preference, newValue ->
            val tmpHide = (newValue == true)
            when (preference.key) {
                "root_hide" -> {
                    AppManager.mBlackBoxLoader.invalidHideRoot(tmpHide)
                }
                "daemon_enable" -> {
                    AppManager.mBlackBoxLoader.invalidDaemonEnable(tmpHide)
                }
                "use_vpn_network" -> {
                    AppManager.mBlackBoxLoader.invalidUseVpnNetwork(tmpHide)
                }
                "disable_flag_secure" -> {
                    AppManager.mBlackBoxLoader.invalidDisableFlagSecure(tmpHide)
                }
            }

            toast(R.string.restart_module)
            return@setOnPreferenceChangeListener true
        }
    }
}
