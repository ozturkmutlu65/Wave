package com.android.wave.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App settings, kept in SharedPreferences and exposed as a flow.
 */
class Settings(context: Context) {
    enum class ThemeMode { SYSTEM, DARK, LIGHT }

    /** Where FM sound plays */
    enum class Output { HEADPHONES, SPEAKER, BLUETOOTH }

    data class Values(
        val band: Band,
        val frequency: Int,
        val output: Output,
        val stereo: Boolean,
        /** Follow the station to an alternative frequency (RDS AF) */
        val alternativeFrequency: Boolean,
        /** Find station logos on the internet */
        val autoLogos: Boolean,
        val themeMode: ThemeMode,
        val dynamicColor: Boolean,
        val pureBlack: Boolean,
    )

    private val preferences: SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val _values = MutableStateFlow(load())
    val values: StateFlow<Values> = _values.asStateFlow()

    val current get() = _values.value

    fun setBand(band: Band) = update {
        it.copy(band = band, frequency = band.snap(it.frequency))
    }

    fun setFrequency(kHz: Int) = update { it.copy(frequency = it.band.snap(kHz)) }
    fun setOutput(output: Output) = update { it.copy(output = output) }
    fun setStereo(enabled: Boolean) = update { it.copy(stereo = enabled) }
    fun setAlternativeFrequency(enabled: Boolean) = update { it.copy(alternativeFrequency = enabled) }
    fun setAutoLogos(enabled: Boolean) = update { it.copy(autoLogos = enabled) }
    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    fun setDynamicColor(enabled: Boolean) = update { it.copy(dynamicColor = enabled) }
    fun setPureBlack(enabled: Boolean) = update { it.copy(pureBlack = enabled) }

    private fun update(transform: (Values) -> Values) {
        val values = transform(_values.value)
        _values.value = values
        save(values)
    }

    private fun load(): Values {
        val band = enumOf(preferences.getString(KEY_BAND, null), Band.EUROPE)
        return Values(
            band = band,
            frequency = band.snap(preferences.getInt(KEY_FREQUENCY, Band.DEFAULT_FREQUENCY)),
            output = enumOf(preferences.getString(KEY_OUTPUT, null), Output.HEADPHONES),
            stereo = preferences.getBoolean(KEY_STEREO, true),
            alternativeFrequency = preferences.getBoolean(KEY_AF, true),
            autoLogos = preferences.getBoolean(KEY_AUTO_LOGOS, true),
            themeMode = enumOf(preferences.getString(KEY_THEME, null), ThemeMode.DARK),
            dynamicColor = preferences.getBoolean(KEY_DYNAMIC_COLOR, true),
            pureBlack = preferences.getBoolean(KEY_PURE_BLACK, false),
        )
    }

    private fun save(values: Values) {
        preferences.edit()
            .putString(KEY_BAND, values.band.name)
            .putInt(KEY_FREQUENCY, values.frequency)
            .putString(KEY_OUTPUT, values.output.name)
            .putBoolean(KEY_STEREO, values.stereo)
            .putBoolean(KEY_AF, values.alternativeFrequency)
            .putBoolean(KEY_AUTO_LOGOS, values.autoLogos)
            .putString(KEY_THEME, values.themeMode.name)
            .putBoolean(KEY_DYNAMIC_COLOR, values.dynamicColor)
            .putBoolean(KEY_PURE_BLACK, values.pureBlack)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val PREFERENCES_NAME = "settings"
        const val KEY_BAND = "band"
        const val KEY_FREQUENCY = "frequency"
        const val KEY_OUTPUT = "output"
        const val KEY_STEREO = "stereo"
        const val KEY_AF = "alternative_frequency"
        const val KEY_AUTO_LOGOS = "auto_logos"
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_PURE_BLACK = "pure_black"
    }
}
