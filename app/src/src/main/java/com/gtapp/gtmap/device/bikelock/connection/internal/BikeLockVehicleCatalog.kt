package com.gtapp.gtmap.device.bikelock.connection.internal

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class BikeLockControlDefinition(
    val id: String,
    val name: String,
    val text: String,
    val command: Int,
    val value: Int,
    val special: Boolean = false
)

data class BikeLockSettingDefinition(
    val id: String,
    val name: String,
    val options: List<String>,
    val command: Int?
)

data class BikeLockVehicleTemplate(
    val brand: String,
    val version: Int,
    val hostsUpVersion: Int,
    val imageAsset: String?,
    val pageKey: String?,
    val voltage: Boolean,
    val generalControls: List<BikeLockControlDefinition>,
    val specialControls: List<BikeLockControlDefinition>,
    val settings: List<BikeLockSettingDefinition>
) {
    val isFullFunction: Boolean get() = pageKey == null
}

object BikeLockVehicleCatalog {
    private const val ASSET_PATH = "bikelock/devBrandsTemp.json"
    private var initialized = false
    private var fullFunctionTemplate = defaultFullFunctionTemplate()
    private val templates = mutableListOf<BikeLockVehicleTemplate>()

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val json = JSONObject(line)
                    if (json.optString("_id") == "devTemp") {
                        fullFunctionTemplate = parseFullFunction(json)
                    } else {
                        parseTemplate(json)?.let(templates::add)
                    }
                }
            }
        }
    }

    fun resolve(brand: String?, version: Int?, hostsUpVersion: Int?): BikeLockVehicleTemplate {
        val match = templates.firstOrNull {
            it.brand.equals(brand.orEmpty(), ignoreCase = true) &&
                it.version == version &&
                it.hostsUpVersion == hostsUpVersion
        }
        return match ?: fullFunctionTemplate
    }

    fun fullFunction(): BikeLockVehicleTemplate = fullFunctionTemplate

    private fun parseFullFunction(json: JSONObject): BikeLockVehicleTemplate {
        return BikeLockVehicleTemplate(
            brand = "full",
            version = 0,
            hostsUpVersion = 0,
            imageAsset = "test_car",
            pageKey = null,
            voltage = true,
            generalControls = parseControls(json.optJSONArray("generalControlList"), special = false),
            specialControls = parseControls(json.optJSONArray("carCtrMessageList"), special = true),
            settings = parseSettings(json.optJSONArray("carSetMessageList"))
        )
    }

    private fun parseTemplate(json: JSONObject): BikeLockVehicleTemplate? {
        val brands = json.optJSONObject("brands") ?: return null
        val brand = brands.optString("name").trim()
        if (brand.isEmpty()) return null
        val pageUrl = json.optString("pageUrl").trim()
        val pageKey = pageUrl.substringAfter("/pages/carInfo_ot/", "")
            .substringBefore('/')
            .takeIf { it.isNotBlank() }
        return BikeLockVehicleTemplate(
            brand = brand,
            version = brands.optDouble("version", 0.0).toInt(),
            hostsUpVersion = brands.optDouble("hostsUpVer", 0.0).toInt(),
            imageAsset = json.optString("local_image").substringAfterLast('/').substringBeforeLast('.')
                .lowercase().takeIf { it.isNotBlank() },
            pageKey = pageKey,
            voltage = json.optBoolean("voltage", false),
            generalControls = parseControls(
                json.optJSONArray("generalCtr"),
                special = false,
                fallback = fullFunctionTemplate.generalControls
            ),
            specialControls = parseControls(
                json.optJSONArray("carCtrMessage"),
                special = true,
                fallback = fullFunctionTemplate.specialControls
            ),
            settings = parseSettings(
                json.optJSONArray("carSetMessage"),
                fallback = fullFunctionTemplate.settings
            )
        )
    }

    private fun parseControls(
        array: JSONArray?,
        special: Boolean,
        fallback: List<BikeLockControlDefinition> = emptyList()
    ): List<BikeLockControlDefinition> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").ifBlank { "command_$index" }
                val name = item.optString("name").ifBlank { id }
                val fallbackControl = fallback.firstOrNull { it.id == id }
                val command = item.numberValue("commVal") ?: fallbackControl?.command ?: continue
                val value = item.numberValue("ctrVal") ?: fallbackControl?.value ?: continue
                add(
                    BikeLockControlDefinition(
                        id = id,
                        name = name,
                        text = item.optString("text").ifBlank { name },
                        command = command,
                        value = value,
                        special = special
                    )
                )
            }
        }
    }

    private fun parseSettings(
        array: JSONArray?,
        fallback: List<BikeLockSettingDefinition> = emptyList()
    ): List<BikeLockSettingDefinition> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val options = item.optJSONArray("array")?.let { values ->
                    List(values.length()) { values.optString(it) }
                }.orEmpty()
                val id = item.optString("id").ifBlank { "setting_$index" }
                val fallbackSetting = fallback.firstOrNull { it.id == id }
                add(
                    BikeLockSettingDefinition(
                        id = id,
                        name = item.optString("name").ifBlank { "车辆设置" },
                        options = options,
                        command = item.numberValue("commVal") ?: fallbackSetting?.command
                    )
                )
            }
        }
    }

    private fun JSONObject.numberValue(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }

    private fun defaultFullFunctionTemplate() = BikeLockVehicleTemplate(
        brand = "full",
        version = 0,
        hostsUpVersion = 0,
        imageAsset = "test_car",
        pageKey = null,
        voltage = true,
        generalControls = listOf(
            BikeLockControlDefinition("blackoutOn", "开锁", "开锁", 0x21, 1),
            BikeLockControlDefinition("blackoutOff", "关锁", "关锁", 0x21, 0),
            BikeLockControlDefinition("powerOn", "上电", "上电", 0x24, 1),
            BikeLockControlDefinition("powerOff", "下电", "下电", 0x23, 1)
        ),
        specialControls = emptyList(),
        settings = emptyList()
    )
}
