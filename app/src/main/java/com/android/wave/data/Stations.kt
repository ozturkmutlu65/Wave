package com.android.wave.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A station on the dial.
 */
@Serializable
data class Station(
    val frequency: Int,
    /** Name given by the user, empty to use [rdsName] */
    val name: String = "",
    /** Name the station broadcasts (RDS PS) */
    val rdsName: String = "",
    val favorite: Boolean = false,
    /** Logo URL found on the internet */
    val logo: String? = null,
) {
    val displayName: String
        get() = name.ifBlank { rdsName }
}

/**
 * Scanned and favorite stations, kept in stations.json.
 */
class Stations(context: Context) {
    @Serializable
    private data class Saved(val stations: List<Station> = emptyList())

    private val file = File(context.filesDir, "stations.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveMutex = Mutex()

    private val _stations = MutableStateFlow(load())
    val stations: StateFlow<List<Station>> = _stations.asStateFlow()

    fun get(frequency: Int) = _stations.value.firstOrNull { it.frequency == frequency }

    /**
     * Replace the scanned stations with [found] (frequency to RDS name). Favorites and names
     * the user gave are kept.
     */
    fun replaceScanned(found: Map<Int, String>) = update { stations ->
        val kept = stations.filter { it.favorite || it.name.isNotBlank() }
            .associateBy { it.frequency }
            .toMutableMap()
        found.forEach { (frequency, rdsName) ->
            val old = kept[frequency] ?: stations.firstOrNull { it.frequency == frequency }
            kept[frequency] = when (old) {
                null -> Station(frequency, rdsName = rdsName)
                else -> old.copy(rdsName = rdsName.ifBlank { old.rdsName })
            }
        }
        kept.values.toList()
    }

    /** The station on [frequency] broadcasts [rdsName]; only known stations are updated */
    fun setRdsName(frequency: Int, rdsName: String) {
        val station = get(frequency) ?: return
        if (station.rdsName == rdsName) return
        update { list -> list.map { if (it.frequency == frequency) it.copy(rdsName = rdsName) else it } }
    }

    fun toggleFavorite(frequency: Int, rdsName: String) = update { stations ->
        when (val station = stations.firstOrNull { it.frequency == frequency }) {
            null -> stations + Station(frequency, rdsName = rdsName, favorite = true)
            else -> stations.map {
                if (it == station) it.copy(favorite = !it.favorite) else it
            }
        }
    }

    fun rename(frequency: Int, name: String, rdsName: String) = update { stations ->
        when (stations.any { it.frequency == frequency }) {
            true -> stations.map {
                if (it.frequency == frequency) it.copy(name = name.trim()) else it
            }
            false -> stations + Station(frequency, name = name.trim(), rdsName = rdsName)
        }
    }

    fun remove(frequency: Int) = update { stations -> stations.filter { it.frequency != frequency } }

    fun setLogo(frequency: Int, logo: String?) = update { stations ->
        stations.map { if (it.frequency == frequency) it.copy(logo = logo) else it }
    }

    fun clearScanned() = update { stations -> stations.filter { it.favorite } }

    private fun update(transform: (List<Station>) -> List<Station>) {
        val stations = transform(_stations.value).sortedBy { it.frequency }
        _stations.value = stations
        scope.launch {
            saveMutex.withLock {
                runCatching {
                    val temp = File(file.parentFile, "${file.name}.tmp")
                    temp.writeText(json.encodeToString(Saved.serializer(), Saved(stations)))
                    temp.renameTo(file)
                }
            }
        }
    }

    private fun load(): List<Station> = runCatching {
        json.decodeFromString(Saved.serializer(), file.readText()).stations
    }.getOrDefault(emptyList()).sortedBy { it.frequency }
}
