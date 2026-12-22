package io.mosip.pixelpass.cbor

import co.nstant.`in`.cbor.CborDecoder
import co.nstant.`in`.cbor.model.Array
import co.nstant.`in`.cbor.model.ByteString
import co.nstant.`in`.cbor.model.DataItem
import co.nstant.`in`.cbor.model.DoublePrecisionFloat
import co.nstant.`in`.cbor.model.MajorType
import co.nstant.`in`.cbor.model.Map
import co.nstant.`in`.cbor.model.NegativeInteger
import co.nstant.`in`.cbor.model.SimpleValue
import co.nstant.`in`.cbor.model.SimpleValueType
import co.nstant.`in`.cbor.model.UnicodeString
import co.nstant.`in`.cbor.model.UnsignedInteger
import io.mosip.pixelpass.shared.CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY
import io.mosip.pixelpass.shared.CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY
import io.mosip.pixelpass.shared.CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER
import io.mosip.pixelpass.shared.CLAIM_169_BIOMETRIC_KEYS
import io.mosip.pixelpass.shared.CLAIM_169_ROOT_REVERSE_VALUE_MAPPER
import io.mosip.pixelpass.shared.CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER
import io.mosip.pixelpass.shared.Claim169BiometricField
import io.mosip.pixelpass.shared.isNegative
import org.apache.commons.codec.binary.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONObject.NULL
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.Locale

class Utils {
    fun toJson(dataItem: DataItem): Any {
        return if (dataItem.majorType == MajorType.MAP)
            mapToJson(JSONObject(), dataItem as Map)
        else
            arrayToJson(JSONArray(), dataItem as Array)
    }

    internal fun toClaim169Json(identity: Map, identityKeys: kotlin.collections.Map<String, String>): JSONObject =
        mapToJson(JSONObject(), identity) { key, value ->
            val fieldName = identityKeys[key] ?: key
            if (fieldName in CLAIM_169_BIOMETRIC_KEYS) {
                when (value) {
                    is Map -> biometricToJson(value)
                    is Array -> JSONArray().apply {
                        for (entry in value.dataItems) {
                            put(if (entry is Map) biometricToJson(entry) else parse(entry))
                        }
                    }
                    else -> parse(value)
                }
            } else {
                parse(value)
            }
        }

    private fun biometricToJson(biometric: Map): JSONObject =
        mapToJson(JSONObject(), biometric) { key, value ->
            val dataField = Claim169BiometricField.DATA
            val isBiometricData = key == dataField.cborKey.toString() || key == dataField.displayName
            if (isBiometricData && value is ByteString) Base64.encodeBase64String(value.bytes) else parse(value)
        }

    internal fun replaceClaim169Keys(
        identity: JSONObject,
        identityKeys: kotlin.collections.Map<String, String>,
        biometricKeys: kotlin.collections.Map<String, String>,
    ): JSONObject = JSONObject().apply {
        for (key in identity.keys()) {
            val inputKey = key.toString()
            val fieldName = identityKeys[inputKey] ?: inputKey
            val inputValue = identity.get(inputKey)
            val value = if (fieldName in CLAIM_169_BIOMETRIC_KEYS) {
                mapBiometricEntries(inputValue) { entry ->
                    JSONObject().apply {
                        for (entryKey in entry.keys()) {
                            val inputEntryKey = entryKey.toString()
                            put(biometricKeys[inputEntryKey] ?: inputEntryKey, entry.get(inputEntryKey))
                        }
                    }
                }
            } else {
                inputValue
            }
            put(fieldName, value)
        }
    }

    private inline fun mapBiometricEntries(value: Any, transform: (JSONObject) -> JSONObject): Any =
        when (value) {
            is JSONObject -> transform(value)
            is JSONArray -> JSONArray().apply {
                for (index in 0 until value.length()) {
                    val entry = value.get(index)
                    put(if (entry is JSONObject) transform(entry) else entry)
                }
            }
            else -> value
        }

    fun toDataItem(data: Any): DataItem {
        return when (data) {
            is JSONObject -> mapToDataItem(Map(), data)
            is JSONArray -> arrayToDataItem(Array(), data)
            is kotlin.collections.Map<*, *> -> kotlinMapToDataItem(Map(), data)
            else -> throw IllegalArgumentException("Unsupported root data type: ${data::class.simpleName}")
        }
    }

    fun replaceKeysAtDepth(
        jsonObject: JSONObject,
        mapper: kotlin.collections.Map<String, String>,
        targetDepth: Int,
        currentDepth: Int = 0
    ): JSONObject {
        val newJsonObject = JSONObject()
        val nextDepth = currentDepth + 1

        jsonObject.keys().forEach { originalKey ->
            val value = jsonObject.get(originalKey.toString())
            val newKey = if (currentDepth == targetDepth) {
                mapper[originalKey] ?: originalKey
            } else {
                originalKey
            }
            val processedValue: Any? = when (value) {
                is JSONObject ->
                    replaceKeysAtDepth(value, mapper, targetDepth, nextDepth)

                is JSONArray ->
                    replaceKeysInArrayAtDepth(value, mapper, targetDepth, nextDepth)

                NULL ->
                    null

                else ->
                    value
            }

            newJsonObject.put(newKey.toString(), processedValue)
        }
        return newJsonObject
    }

    private fun kotlinMapToDataItem(cborMap: Map, fields: kotlin.collections.Map<*, *>): Map {
        for ((fieldKey, value) in fields) {
            val cborKey = if (fieldKey is Int) {
                UnsignedInteger(fieldKey.toLong())
            } else {
                UnicodeString(fieldKey.toString())
            }
            cborMap.put(cborKey, valueToDataItem(value))
        }
        return cborMap
    }

    private fun valueToDataItem(value: Any?): DataItem = when (value) {
        is JSONObject -> mapToDataItem(Map(), value)
        is JSONArray -> arrayToDataItem(Array(), value)
        is kotlin.collections.Map<*, *> -> kotlinMapToDataItem(Map(), value)
        is List<*> -> Array().apply { value.forEach { add(valueToDataItem(it)) } }
        is ByteArray -> ByteString(value)
        is String -> UnicodeString(value)
        is Int -> {
            val integer = value.toLong()
            if (value.isNegative()) NegativeInteger(integer) else UnsignedInteger(integer)
        }
        is BigDecimal -> DoublePrecisionFloat(value.toDouble())
        is Long -> DoublePrecisionFloat(value.toDouble())
        is Double -> DoublePrecisionFloat(value)
        true -> SimpleValue(SimpleValueType.TRUE)
        false -> SimpleValue(SimpleValueType.FALSE)
        null, NULL -> SimpleValue(SimpleValueType.NULL)
        else -> SimpleValue(SimpleValueType.UNDEFINED)
    }

    private fun mapToDataItem(cborMap: Map, jsonObject: JSONObject): Map {
        for (key in jsonObject.keys()) {
            val fieldName = key.toString()
            cborMap.put(UnicodeString(fieldName), valueToDataItem(jsonObject.get(fieldName)))
        }
        return cborMap
    }

    private fun arrayToDataItem(cborArray: Array, jsonArray: JSONArray): Array {
        for (index in 0 until jsonArray.length()) {
            cborArray.add(valueToDataItem(jsonArray.get(index)))
        }
        return cborArray
    }

    private fun mapToJson(
        jsonObject: JSONObject,
        cborMap: Map,
        readField: (String, DataItem) -> Any? = { _, value -> parse(value) },
    ): JSONObject {
        for (cborKey in cborMap.keys) {
            val key = cborKey.toString()
            jsonObject.put(key, readField(key, cborMap.get(cborKey)))
        }
        return jsonObject
    }

    private fun arrayToJson(accumulator: JSONArray, array: Array): JSONArray {
        for (dataItem in array.dataItems) {
            accumulator.put(parse(dataItem))
        }
        return accumulator
    }

    private fun parse(dataItem: DataItem): Any? {
        return when (dataItem.majorType) {
            MajorType.MAP -> (mapToJson(JSONObject(), dataItem as Map))
            MajorType.ARRAY -> (arrayToJson(JSONArray(), dataItem as Array))
            MajorType.UNICODE_STRING -> ((dataItem as UnicodeString).string)
            MajorType.UNSIGNED_INTEGER,
            MajorType.NEGATIVE_INTEGER,
                -> ((dataItem.toString()).toInt())

            MajorType.BYTE_STRING -> {
                try {
                    val decoded =
                        CborDecoder(ByteArrayInputStream((dataItem as ByteString).bytes)).decode()

                    return parse(decoded[0])
                } catch (e: Exception) {
                    return (String((dataItem as ByteString).bytes))
                } catch (e: Error) {
                    return (String((dataItem as ByteString).bytes))
                }
            }

            MajorType.SPECIAL -> (getSpecial(dataItem.toString()))
            MajorType.INVALID -> (NULL)
            else -> (dataItem)
        }
    }

    private fun getSpecial(get: String): Any? {
        return try {
            get.toFloat()
        } catch (_: Exception) {
            try {
                if (get.lowercase(Locale.getDefault())
                        .toBooleanStrictOrNull() == null
                ) NULL else get.lowercase(Locale.getDefault()).toBooleanStrict()
            } catch (_: Exception) {
                return NULL
            }
        }
    }

    private fun replaceKeysInArrayAtDepth(
        jsonArray: JSONArray,
        mapper: kotlin.collections.Map<String, String>,
        targetDepth: Int,
        currentDepth: Int
    ): JSONArray {
        val newJsonArray = JSONArray()

        (0 until jsonArray.length()).forEach { i ->
            val processedItem: Any? = when (val item = jsonArray.get(i)) {
                is JSONObject ->
                    replaceKeysAtDepth(item, mapper, targetDepth, currentDepth)

                is JSONArray ->
                    replaceKeysInArrayAtDepth(item, mapper, targetDepth, currentDepth)

                NULL ->
                    null

                else ->
                    item
            }
            newJsonArray.put(processedItem)
        }
        return newJsonArray
    }

    fun replaceValuesForClaim169(identity: JSONObject): JSONObject {
        for ((fieldName, labelsByCode) in CLAIM_169_ROOT_REVERSE_VALUE_MAPPER) {
            val label = labelsByCode[identity.opt(fieldName)] ?: continue
            identity.put(fieldName, label)
        }

        for (fieldName in CLAIM_169_BIOMETRIC_KEYS) {
            when (val biometrics = identity.opt(fieldName)) {
                is JSONObject -> replaceBiometricFormatCodes(biometrics)
                is JSONArray -> {
                    for (index in 0 until biometrics.length()) {
                        biometrics.optJSONObject(index)?.let(::replaceBiometricFormatCodes)
                    }
                }
            }
        }
        return identity
    }

    private fun replaceBiometricFormatCodes(biometric: JSONObject) {
        val formatValue = biometric.opt(CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY) ?: return
        val formatLabel = CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER[formatValue] ?: formatValue
        biometric.put(CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY, formatLabel)

        val subformatValue = biometric.opt(CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY)
        val subformatLabel = CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER[formatLabel]?.get(subformatValue)
        if (subformatLabel != null) {
            biometric.put(CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY, subformatLabel)
        }
    }
}
