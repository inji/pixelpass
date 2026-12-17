package io.mosip.pixelpass.utils

import io.mosip.pixelpass.shared.CLAIM_169_FINGER_POSITION_CODES
import io.mosip.pixelpass.shared.CLAIM_169_VALUE_MAPPER
import io.mosip.pixelpass.shared.CLAIM_169_VENDOR_SUBFORMAT_CODES
import io.mosip.pixelpass.shared.Claim169BiometricField
import io.mosip.pixelpass.shared.Claim169BiometricFormat
import io.mosip.pixelpass.shared.Claim169Field
import io.mosip.pixelpass.shared.Claim169IdentityField
import io.mosip.pixelpass.shared.Claim169ValueType
import org.apache.commons.codec.binary.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal object Claim169CborMapper {
    private val identityFieldsByInputKey = indexFields(Claim169IdentityField.entries)
    private val biometricFieldsByInputKey = indexFields(Claim169BiometricField.entries)
    private val biometricFormatsByCode = Claim169BiometricFormat.entries.associateBy { it.code }
    private val subformatCodesByLabel = Claim169BiometricFormat.entries.associateWith { format ->
        format.subformatsByCode.entries.associate { (code, label) -> normalizeLabel(label) to code }
    }
    private val enumCodesByFieldName = CLAIM_169_VALUE_MAPPER.mapValues { (_, codesByLabel) ->
        codesByLabel.entries.associate { (label, code) -> normalizeLabel(label.toString()) to code }
    }

    fun map(identity: JSONObject): Map<Any, Any> =
        mapFields(identity, identityFieldsByInputKey) { field, inputValue ->
            val fieldName = field.displayName
            when (field.valueType) {
                Claim169ValueType.TEXT -> requireText(inputValue, fieldName)
                Claim169ValueType.ENUM_CODE -> requireEnumCode(inputValue, field, fieldName)
                Claim169ValueType.FINGER_POSITIONS -> mapFingerPositions(inputValue, fieldName)
                Claim169ValueType.BIOMETRIC_ARRAY -> mapBiometrics(inputValue, field)
            }
        }

    private fun <Field : Claim169Field> indexFields(fields: List<Field>): Map<String, Field> = buildMap {
        for (field in fields) {
            put(field.cborKey.toString(), field)
            put(normalizeLabel(field.displayName), field)
        }
    }

    private inline fun <Field : Claim169Field> mapFields(
        input: JSONObject,
        fieldsByInputKey: Map<String, Field>,
        convert: (Field, Any) -> Any,
    ): MutableMap<Any, Any> {
        val mappedFields = mutableMapOf<Any, Any>()
        for (key in input.keys()) {
            val inputKey = key.toString()
            val inputValue = input.get(inputKey)
            val field = fieldsByInputKey[normalizeLabel(inputKey)]
            if (field == null) {
                mappedFields[inputKey] = inputValue
                continue
            }
            require(field.cborKey !in mappedFields) { "Duplicate Claim 169 field: ${field.displayName}" }
            mappedFields[field.cborKey] = convert(field, inputValue)
        }
        return mappedFields
    }

    private fun mapFingerPositions(inputValue: Any, fieldName: String): List<Int> {
        val allowedPositions = CLAIM_169_FINGER_POSITION_CODES
        val positionRange = "${allowedPositions.first} to ${allowedPositions.last}"
        require(inputValue is JSONArray) { "$fieldName must be an array of integers from $positionRange" }
        return List(inputValue.length()) { index ->
            val fieldPath = "$fieldName[$index]"
            val positionCode = requireInteger(inputValue.get(index), fieldPath)
            require(positionCode in allowedPositions) { "$fieldPath must be an integer from $positionRange" }
            positionCode
        }
    }

    private fun mapBiometrics(inputValue: Any, field: Claim169IdentityField): Any {
        val fieldName = field.displayName
        if (field == Claim169IdentityField.FACE && inputValue is String) {
            val dataField = Claim169BiometricField.DATA
            // Certify templates supply faces as data URLs
            if (inputValue.startsWith("data:image/")) {
                return listOf(mapBiometric(dataUrlBiometric(inputValue, "$fieldName[0].${dataField.displayName}"), "$fieldName[0]"))
            }
            val biometricBytes = requireBiometricBytes(inputValue, "$fieldName[0].${dataField.displayName}")
            return listOf(mapOf(dataField.cborKey to biometricBytes))
        }
        // Earlier JSON examples and callers supplied one biometric as an object.
        if (inputValue is JSONObject) return listOf(mapBiometric(inputValue, "$fieldName[0]"))

        require(inputValue is JSONArray) { "$fieldName must be an array of biometric objects" }
        return List(inputValue.length()) { index ->
            val entryPath = "$fieldName[$index]"
            val entry = inputValue.get(index)
            require(entry is JSONObject) { "$entryPath must be a biometric object" }
            mapBiometric(entry, entryPath)
        }
    }

    private fun mapBiometric(entry: JSONObject, entryPath: String): Map<Any, Any> {
        val mappedFields = mapFields(entry, biometricFieldsByInputKey) { field, inputValue ->
            val fieldPath = "$entryPath.${field.displayName}"
            when (field) {
                Claim169BiometricField.DATA -> requireBiometricBytes(inputValue, fieldPath)
                Claim169BiometricField.FORMAT -> requireEnumCode(inputValue, field, fieldPath)
                // Interpret the subformat after reading the format, regardless of JSON key order.
                Claim169BiometricField.SUBFORMAT -> inputValue
                Claim169BiometricField.ISSUER -> requireText(inputValue, fieldPath)
            }
        }
        val dataField = Claim169BiometricField.DATA
        require(dataField.cborKey in mappedFields) { "$entryPath.${dataField.displayName} must contain biometric bytes" }

        val subformatField = Claim169BiometricField.SUBFORMAT
        val inputSubformat = mappedFields[subformatField.cborKey] ?: return mappedFields
        val formatCode = mappedFields[Claim169BiometricField.FORMAT.cborKey] as Int?
        val format = formatCode?.let(biometricFormatsByCode::getValue)
        val subformatPath = "$entryPath.${subformatField.displayName}"
        mappedFields[subformatField.cborKey] = requireSubformatCode(inputSubformat, format, subformatPath)
        return mappedFields
    }

    private fun requireSubformatCode(inputValue: Any, format: Claim169BiometricFormat?, fieldPath: String): Int {
        // When the format is omitted, accept a subformat assigned to any defined format.
        val codesByLabel = if (format == null) {
            enumCodesByFieldName.getValue(Claim169BiometricField.SUBFORMAT.displayName)
        } else {
            subformatCodesByLabel.getValue(format)
        }
        val subformatCode = readEnumCode(inputValue, codesByLabel, fieldPath)
        val allowsVendorSubformats = format?.allowsVendorSubformats ?: true
        val isVendorSubformat = allowsVendorSubformats && subformatCode in CLAIM_169_VENDOR_SUBFORMAT_CODES
        require(subformatCode in codesByLabel.values || isVendorSubformat) {
            "$fieldPath has an unsupported code for the selected data format"
        }
        return subformatCode
    }

    private fun requireText(inputValue: Any, fieldPath: String): String {
        require(inputValue is String) { "$fieldPath must be a text string" }
        return inputValue
    }

    private fun requireInteger(inputValue: Any, fieldPath: String): Int {
        val integer = when (inputValue) {
            is Byte, is Short, is Int, is Long -> (inputValue as Number).toLong()
            is String -> inputValue.toLongOrNull()
            else -> null
        }
        require(integer != null && integer in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            "$fieldPath must be an integer"
        }
        return integer.toInt()
    }

    private fun requireEnumCode(inputValue: Any, field: Claim169Field, fieldPath: String): Int {
        val codesByLabel = enumCodesByFieldName.getValue(field.displayName)
        val code = readEnumCode(inputValue, codesByLabel, fieldPath)
        require(code in codesByLabel.values) { "$fieldPath has an unsupported code: $code" }
        return code
    }

    private fun readEnumCode(inputValue: Any, codesByLabel: Map<String, Int>, fieldPath: String): Int {
        if (inputValue is String) {
            codesByLabel[normalizeLabel(inputValue)]?.let { return it }
            require(inputValue.toLongOrNull() != null) { "$fieldPath has an unsupported value: $inputValue" }
        }
        return requireInteger(inputValue, fieldPath)
    }

    private fun dataUrlBiometric(dataUrl: String, fieldPath: String): JSONObject {
        val match = requireNotNull(DATA_URL.matchEntire(dataUrl)) { "$fieldPath must be a Base64 data URL" }
        val (mimeType, base64) = match.destructured
        val subformat = requireNotNull(DATA_URL_IMAGE_SUBFORMATS[normalizeLabel(mimeType)]) {
            "$fieldPath has an unsupported image type: $mimeType"
        }
        return JSONObject()
            .put(Claim169BiometricField.DATA.displayName, base64)
            .put(Claim169BiometricField.FORMAT.displayName, "Image")
            .put(Claim169BiometricField.SUBFORMAT.displayName, subformat)
    }

    private fun requireBiometricBytes(inputValue: Any, fieldPath: String): ByteArray {
        if (inputValue is ByteArray) return inputValue
        require(inputValue is String) { "$fieldPath must be bytes or a Base64 string" }
        // Hex digits are valid Base64 too, so hex input would silently decode to different bytes
        require(!HEX_ONLY.matches(inputValue)) { "$fieldPath looks like hex; send it as Base64" }
        val bytes = Base64.decodeBase64(inputValue)
        // Commons Codec decodes leniently. Compare with the canonical encoding, with or without padding.
        val canonicalBase64 = Base64.encodeBase64String(bytes)
        require(inputValue == canonicalBase64 || inputValue == canonicalBase64.trimEnd('=')) {
            "$fieldPath must be bytes or a valid Base64 string"
        }
        return bytes
    }

    private fun normalizeLabel(label: String): String = label.lowercase(Locale.ROOT)

    private val HEX_ONLY = Regex("[0-9a-fA-F]+")

    private val DATA_URL = Regex("data:([^;,]+);base64,(.*)", RegexOption.DOT_MATCHES_ALL)

    private val DATA_URL_IMAGE_SUBFORMATS = mapOf(
        "image/png" to "PNG",
        "image/jpeg" to "JPEG",
        "image/jp2" to "JPEG2000",
        "image/avif" to "AVIF",
        "image/webp" to "WEBP",
        "image/tiff" to "TIFF",
    )
}
