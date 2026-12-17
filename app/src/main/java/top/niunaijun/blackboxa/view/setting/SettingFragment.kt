package top.niunaijun.blackboxa.view.setting

import android.os.Bundle
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import top.niunaijun.blackbox.vroot.DeviceSpoofer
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
        val manufacturer = findPreference<EditTextPreference>("spoof_manufacturer")!!
        val brand = findPreference<EditTextPreference>("spoof_brand")!!
        val model = findPreference<EditTextPreference>("spoof_model")!!
        val cpu = findPreference<EditTextPreference>("spoof_cpu")!!
        val custom = listOf<Preference>(manufacturer, brand, model, cpu)

        // Shows the values of the chosen preset in the fields (custom keeps what the user typed).
        fun fill(presetValue: String?) {
            val f = DeviceSpoofer.presetFields(presetValue) ?: return
            manufacturer.text = f[0]
            brand.text = f[1]
            model.text = f[2]
            cpu.text = f[3]
        }

        fun refresh(on: Boolean, presetValue: String?) {
            preset.isEnabled = on
            val isCustom = on && presetValue == "custom"
            for (p in custom) {
                p.isEnabled = isCustom
            }
        }

        fill(preset.value)
        refresh(enabled.isChecked, preset.value)

        enabled.setOnPreferenceChangeListener { _, newValue ->
            refresh(newValue == true, preset.value)
            toast(R.string.restart_module)
            true
        }

        preset.setOnPreferenceChangeListener { _, newValue ->
            val value = newValue as? String
            fill(value)
            refresh(enabled.isChecked, value)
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
