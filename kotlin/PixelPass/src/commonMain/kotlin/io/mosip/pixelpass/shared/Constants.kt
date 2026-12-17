package io.mosip.pixelpass.shared

const val QR_SCALE = 15
const val QR_BORDER = 3
const val QR_QUALITY = 100

const val DEFAULT_COMPRESSION_LEVEL = 9
@Deprecated("Use DEFAULT_COMPRESSION_LEVEL", ReplaceWith("DEFAULT_COMPRESSION_LEVEL"))
const val DEFAULT_ZLIB_COMPRESSION_LEVEL = DEFAULT_COMPRESSION_LEVEL
const val MAX_DECOMPRESSED_SIZE = 1024 * 1024
const val ZIP_HEADER = "PK"
const val DEFAULT_ZIP_FILE_NAME = "certificate.json"

const val CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY = "Data format"
const val CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY = "Data sub format"

val CLAIM_169_KEY_MAPPER: Map<String, Int> =
  (Claim169IdentityField.entries + Claim169BiometricField.entries).associate { it.displayName to it.cborKey }

val CLAIM_169_VALUE_MAPPER: Map<String, Map<Any, Int>> =
  mapOf(
    CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY to Claim169BiometricFormat.entries.associate { it.label to it.code },
    CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY to Claim169BiometricFormat.entries
      .flatMap { it.subformatsByCode.entries }
      .associate { (code, label) -> label to code },
    Claim169IdentityField.GENDER.displayName to mapOf("Male" to 1, "Female" to 2, "Others" to 3),
    Claim169IdentityField.MARITAL_STATUS.displayName to mapOf("Unmarried" to 1, "Married" to 2, "Divorced" to 3),
    Claim169IdentityField.BINARY_IMAGE_FORMAT.displayName to mapOf("JPEG" to 1, "JPEG2" to 2, "AVIF" to 3, "WEBP" to 4),
  )

val CLAIM_169_REVERSE_KEY_MAPPER: Array<Map<String, String>> =
  arrayOf(
    Claim169IdentityField.entries.associate { it.cborKey.toString() to it.displayName },
    Claim169BiometricField.entries.associate { it.cborKey.toString() to it.displayName },
  )

val CLAIM_169_ROOT_REVERSE_VALUE_MAPPER: Map<String, Map<Any, String>> =
  listOf(
    CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY,
    Claim169IdentityField.GENDER.displayName,
    Claim169IdentityField.BINARY_IMAGE_FORMAT.displayName,
    Claim169IdentityField.MARITAL_STATUS.displayName,
  ).associateWith { fieldName ->
    CLAIM_169_VALUE_MAPPER.getValue(fieldName).entries.associate { (label, code) -> code to label.toString() }
  }

val CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER: Map<Any, Any> =
  Claim169BiometricFormat.entries.associate { it.code to it.label }

val CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER: Map<String, Map<Any, Any>> =
  Claim169BiometricFormat.entries
    .filter { it.subformatsByCode.isNotEmpty() }
    .associate { format -> format.label to format.subformatsByCode.entries.associate { it.key to it.value } }

val CLAIM_169_BIOMETRIC_KEYS: List<String> =
  Claim169IdentityField.entries
    .filter { it.valueType == Claim169ValueType.BIOMETRIC_ARRAY }
    .map { it.displayName }
