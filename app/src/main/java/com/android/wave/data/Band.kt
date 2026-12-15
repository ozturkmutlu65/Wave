package com.android.wave.data

import qcom.fmradio.FmConfig
import qcom.fmradio.FmReceiver

/**
 * FM band of a region: limits and steps in kHz.
 */
enum class Band(
    val lowerKHz: Int,
    val upperKHz: Int,
    val stepKHz: Int,
    private val radioBand: Int,
    private val spacing: Int,
    private val emphasis: Int,
    private val rdsStd: Int,
) {
    /** Europe, Türkiye and most of the world */
    EUROPE(
        87_500, 108_000, 100,
        FmReceiver.FM_EU_BAND, FmReceiver.FM_CHSPACE_100_KHZ,
        FmReceiver.FM_DE_EMP50, FmReceiver.FM_RDS_STD_RDS,
    ),

    /** Americas */
    US(
        87_500, 108_000, 200,
        FmReceiver.FM_US_BAND, FmReceiver.FM_CHSPACE_200_KHZ,
        FmReceiver.FM_DE_EMP75, FmReceiver.FM_RDS_STD_RBDS,
    ),

    /** Japan, wide band */
    JAPAN(
        76_000, 108_000, 100,
        FmReceiver.FM_JAPAN_WIDE_BAND, FmReceiver.FM_CHSPACE_100_KHZ,
        FmReceiver.FM_DE_EMP50, FmReceiver.FM_RDS_STD_NONE,
    );

    fun toConfig() = FmConfig().apply {
        setRadioBand(radioBand)
        setChSpacing(spacing)
        setEmphasis(emphasis)
        setRdsStd(rdsStd)
        setLowerLimit(lowerKHz)
        setUpperLimit(upperKHz)
    }

    /** [kHz] moved into the band and onto a step */
    fun snap(kHz: Int): Int {
        val steps = Math.round((kHz - lowerKHz) / stepKHz.toFloat())
        return (lowerKHz + steps * stepKHz).coerceIn(lowerKHz, upperKHz)
    }

    fun contains(kHz: Int) = kHz in lowerKHz..upperKHz

    companion object {
        const val DEFAULT_FREQUENCY = 98_000
    }
}

/** 98400 → "98.4" (two decimals only when needed, e.g. 50 kHz steps) */
fun formatFrequency(kHz: Int): String {
    val mhz = kHz / 1000
    val rest = kHz % 1000
    return when {
        rest % 100 == 0 -> "$mhz.${rest / 100}"
        else -> "$mhz.${(rest / 10).toString().padStart(2, '0')}"
    }
}
