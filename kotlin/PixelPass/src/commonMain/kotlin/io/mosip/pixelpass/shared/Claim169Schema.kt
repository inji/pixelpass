package io.mosip.pixelpass.shared

import io.mosip.pixelpass.shared.Claim169ValueType.BIOMETRIC_ARRAY
import io.mosip.pixelpass.shared.Claim169ValueType.ENUM_CODE
import io.mosip.pixelpass.shared.Claim169ValueType.FINGER_POSITIONS
import io.mosip.pixelpass.shared.Claim169ValueType.TEXT

internal interface Claim169Field {
    val cborKey: Int
    val displayName: String
}

internal enum class Claim169ValueType {
    TEXT,
    ENUM_CODE,
    FINGER_POSITIONS,
    BIOMETRIC_ARRAY,
}

// Claim 169 v1.2.1, section 3.1. The field key and type describe the CBOR representation.
internal enum class Claim169IdentityField(
    override val cborKey: Int,
    override val displayName: String,
    val valueType: Claim169ValueType,
) : Claim169Field {
    ID(1, "ID", TEXT),
    VERSION(2, "Version", TEXT),
    LANGUAGE(3, "Language", TEXT),
    FULL_NAME(4, "Full Name", TEXT),
    FIRST_NAME(5, "First Name", TEXT),
    MIDDLE_NAME(6, "Middle Name", TEXT),
    LAST_NAME(7, "Last Name", TEXT),
    DATE_OF_BIRTH(8, "Date of Birth", TEXT),
    GENDER(9, "Gender", ENUM_CODE),
    ADDRESS(10, "Address", TEXT),
    EMAIL_ID(11, "Email ID", TEXT),
    PHONE_NUMBER(12, "Phone Number", TEXT),
    NATIONALITY(13, "Nationality", TEXT),
    MARITAL_STATUS(14, "Marital Status", ENUM_CODE),
    GUARDIAN(15, "Guardian", TEXT),
    BINARY_IMAGE(16, "Binary Image", TEXT),
    BINARY_IMAGE_FORMAT(17, "Binary Image Format", ENUM_CODE),
    BEST_QUALITY_FINGERS(18, "Best Quality Fingers", FINGER_POSITIONS),
    SECONDARY_FULL_NAME(19, "Full Name - Secondary Language", TEXT),
    SECONDARY_LANGUAGE(20, "Secondary Language", TEXT),
    LOCATION_CODE(21, "Location Code", TEXT),
    LEGAL_STATUS(22, "Legal Status", TEXT),
    COUNTRY_OF_ISSUANCE(23, "Country of Issuance", TEXT),
    RIGHT_THUMB(50, "Right Thumb", BIOMETRIC_ARRAY),
    RIGHT_POINTER_FINGER(51, "Right Pointer Finger", BIOMETRIC_ARRAY),
    RIGHT_MIDDLE_FINGER(52, "Right Middle Finger", BIOMETRIC_ARRAY),
    RIGHT_RING_FINGER(53, "Right Ring Finger", BIOMETRIC_ARRAY),
    RIGHT_LITTLE_FINGER(54, "Right Little Finger", BIOMETRIC_ARRAY),
    LEFT_THUMB(55, "Left Thumb", BIOMETRIC_ARRAY),
    LEFT_POINTER_FINGER(56, "Left Pointer Finger", BIOMETRIC_ARRAY),
    LEFT_MIDDLE_FINGER(57, "Left Middle Finger", BIOMETRIC_ARRAY),
    LEFT_RING_FINGER(58, "Left Ring Finger", BIOMETRIC_ARRAY),
    LEFT_LITTLE_FINGER(59, "Left Little Finger", BIOMETRIC_ARRAY),
    RIGHT_IRIS(60, "Right Iris", BIOMETRIC_ARRAY),
    LEFT_IRIS(61, "Left Iris", BIOMETRIC_ARRAY),
    FACE(62, "Face", BIOMETRIC_ARRAY),
    RIGHT_PALM_PRINT(63, "Right Palm Print", BIOMETRIC_ARRAY),
    LEFT_PALM_PRINT(64, "Left Palm Print", BIOMETRIC_ARRAY),
    VOICE(65, "Voice", BIOMETRIC_ARRAY),
}

internal enum class Claim169BiometricField(
    override val cborKey: Int,
    override val displayName: String,
) : Claim169Field {
    DATA(0, "Data"),
    FORMAT(1, CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY),
    SUBFORMAT(2, CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY),
    ISSUER(3, "Data issuer"),
}

internal enum class Claim169BiometricFormat(
    val code: Int,
    val label: String,
    val subformatsByCode: Map<Int, String> = emptyMap(),
    val allowsVendorSubformats: Boolean = false,
) {
    IMAGE(
        0, "Image",
        mapOf(
            0 to "PNG",
            1 to "JPEG",
            2 to "JPEG2000",
            3 to "AVIF",
            4 to "WEBP",
            5 to "TIFF",
            6 to "WSQ",
        ),
        allowsVendorSubformats = true,
    ),
    TEMPLATE(
        1, "Template",
        mapOf(
            0 to "Fingerprint Template ANSI 378",
            1 to "Fingerprint Template ISO 19794-2",
            2 to "Fingerprint Template NIST",
        ),
        allowsVendorSubformats = true,
    ),
    SOUND(2, "Sound", mapOf(0 to "WAV", 1 to "MP3")),
    BIO_HASH(3, "Bio Hash"),
}

internal val CLAIM_169_FINGER_POSITION_CODES = 0..10
internal val CLAIM_169_VENDOR_SUBFORMAT_CODES = 100..200
