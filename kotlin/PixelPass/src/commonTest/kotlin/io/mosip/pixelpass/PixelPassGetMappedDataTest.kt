package io.mosip.pixelpass

import co.nstant.`in`.cbor.CborDecoder
import co.nstant.`in`.cbor.model.Array as CborArray
import co.nstant.`in`.cbor.model.ByteString
import co.nstant.`in`.cbor.model.Map as CborMap
import co.nstant.`in`.cbor.model.UnicodeString
import co.nstant.`in`.cbor.model.UnsignedInteger
import io.mosip.pixelpass.shared.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.test.*

class PixelPassGetMappedDataTest {

    private val pixelPass = PixelPass()

    @Test
    fun `getMappedData should map JSON object without CBOR`() {
        val json = JSONObject("""{"ID":"123","Gender":"Male"}""")
        val mapped = pixelPass.getMappedData(json) as Map<*, *>

        assertTrue(mapped.isNotEmpty())
    }

    @Test
    fun `getMappedData should return CBOR hex when enabled`() {
        val json = JSONObject("""{"ID":"123"}""")
        val result = pixelPass.getMappedData(json, cborEnable = true)

        assertTrue(result is String)
        assertTrue((result as String).isNotEmpty())
    }

    @Test
    fun `Claim 169 CBOR preserves text formats and encodes integer fields and arrays`() {
        val input = JSONObject(
            """{"ID":"00123","Gender":"male","Marital Status":"2","17":"WEBP",
                "18":[0,"10"],"Extension":{"ID":"extension-only"}}"""
        )
        val identity = decodeClaim169(input)

        assertEquals(UnicodeString("00123"), identity.get(UnsignedInteger(1)))
        assertEquals(UnsignedInteger(1), identity.get(UnsignedInteger(9)))
        assertEquals(UnsignedInteger(2), identity.get(UnsignedInteger(14)))
        assertEquals(UnsignedInteger(4), identity.get(UnsignedInteger(17)))
        val fingers = assertIs<CborArray>(identity.get(UnsignedInteger(18)))
        assertEquals(listOf(UnsignedInteger(0), UnsignedInteger(10)), fingers.dataItems)
        val extension = assertIs<CborMap>(identity.get(UnicodeString("Extension")))
        assertEquals(UnicodeString("extension-only"), extension.get(UnicodeString("ID")))
    }

    @Test
    fun `Claim 169 CBOR writes original biometric bytes with integer keys`() {
        val input = JSONObject(
            """{"Face":[{"Data":"/9j/2Q==","Data format":"Image","Data sub format":"JPEG"},
                {"Data":"AQID","Data format":1,"Data sub format":110,"Data issuer":"test"}],
                "Voice":{"Data":"BAU","Data format":"Sound","Data sub format":"WAV"}}"""
        )
        val identity = decodeClaim169(input)

        val face = assertIs<CborArray>(identity.get(UnsignedInteger(62)))
        assertEquals(2, face.dataItems.size)
        val image = assertIs<CborMap>(face.dataItems[0])
        val imageBytes = assertIs<ByteString>(image.get(UnsignedInteger(0))).bytes
        val jpegMarkers = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
        assertContentEquals(jpegMarkers, imageBytes)
        assertEquals(UnsignedInteger(0), image.get(UnsignedInteger(1)))
        assertEquals(UnsignedInteger(1), image.get(UnsignedInteger(2)))
        val template = assertIs<CborMap>(face.dataItems[1])
        assertEquals(UnsignedInteger(110), template.get(UnsignedInteger(2)))
        assertEquals(UnicodeString("test"), template.get(UnsignedInteger(3)))
        val voice = assertIs<CborArray>(identity.get(UnsignedInteger(65)))
        val sound = assertIs<CborMap>(voice.dataItems.single())
        assertContentEquals(byteArrayOf(4, 5), assertIs<ByteString>(sound.get(UnsignedInteger(0))).bytes)
        assertEquals(UnsignedInteger(2), sound.get(UnsignedInteger(1)))
        assertEquals(UnsignedInteger(0), sound.get(UnsignedInteger(2)))
    }

    @Test
    fun `Claim 169 CBOR accepts both legacy Base64 Face and explicit JVM bytes`() {
        val original = byteArrayOf(0, 1, 2, 3)
        val input = JSONObject("""{"62":"AAECAw=="}""")
            .put("Right Iris", JSONObject().put("Data", original))
        val identity = decodeClaim169(input)

        val faceKey = UnsignedInteger(62)
        val rightIrisKey = UnsignedInteger(60)
        val biometricDataKey = UnsignedInteger(0)
        for (biometricKey in listOf(faceKey, rightIrisKey)) {
            val entries = assertIs<CborArray>(identity.get(biometricKey))
            val biometric = assertIs<CborMap>(entries.dataItems.single())
            assertContentEquals(original, assertIs<ByteString>(biometric.get(biometricDataKey)).bytes)
        }
    }

    @Test
    fun `Claim 169 CBOR rejects values with an invalid field type or code`() {
        val invalidInputs = listOf(
            """{"ID":123}""" to "ID",
            """{"1":"00123","id":"123"}""" to "Duplicate Claim 169 field",
            """{"Gender":99}""" to "Gender",
            """{"Best Quality Fingers":[11]}""" to "Best Quality Fingers[0]",
            """{"Face":[null]}""" to "Face[0]",
            """{"Face":[{"Data format":"Image"}]}""" to "Face[0].Data",
            """{"Face":[{"Data":"not base64!"}]}""" to "Face[0].Data",
            """{"Face":[{"Data":"AQID","Data format":"Image","Data sub format":"MP3"}]}""" to "Face[0].Data sub format",
            """{"Voice":[{"Data":"AQID","Data issuer":42}]}""" to "Voice[0].Data issuer"
        )
        for ((json, expectedField) in invalidInputs) {
            val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(JSONObject(json)) }
            assertContains(error.message.orEmpty(), expectedField)
        }
    }

    @Test
    fun `Claim 169 CBOR rejects biometric data written in hex instead of Base64`() {
        val json = JSONObject("""{"Face":{"Data":"52494646dc010000","Data format":"Image","Data sub format":"WEBP"}}""")

        val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(json) }

        assertEquals("Face[0].Data looks like hex; send it as Base64", error.message)
    }

    @Test
    fun `Claim 169 CBOR rejects a legacy Face string written in hex instead of Base64`() {
        val json = JSONObject("""{"Face":"52494646dc010000"}""")

        val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(json) }

        assertEquals("Face[0].Data looks like hex; send it as Base64", error.message)
    }

    @Test
    fun `Claim 169 CBOR converts a data URL Face into a Claim 169 image entry`() {
        val json = JSONObject("""{"Face":"data:image/jpeg;base64,/9j/4AAQ"}""")

        val face = assertIs<CborArray>(decodeClaim169(json).get(UnsignedInteger(62)))

        val entry = assertIs<CborMap>(face.dataItems.single())
        assertContentEquals("ffd8ffe00010".decodeHex(), assertIs<ByteString>(entry.get(UnsignedInteger(0))).bytes)
        assertEquals(UnsignedInteger(0), entry.get(UnsignedInteger(1)))
        assertEquals(UnsignedInteger(1), entry.get(UnsignedInteger(2)))
    }

    @Test
    fun `Claim 169 CBOR takes the data URL Face sub format from its image type`() {
        val json = JSONObject("""{"Face":"data:image/png;base64,iVBORw0K"}""")

        val face = assertIs<CborArray>(decodeClaim169(json).get(UnsignedInteger(62)))

        assertEquals(UnsignedInteger(0), assertIs<CborMap>(face.dataItems.single()).get(UnsignedInteger(2)))
    }

    @Test
    fun `Claim 169 CBOR rejects a data URL Face with an image type Claim 169 does not define`() {
        val json = JSONObject("""{"Face":"data:image/gif;base64,R0lGODlh"}""")

        val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(json) }

        assertEquals("Face[0].Data has an unsupported image type: image/gif", error.message)
    }

    @Test
    fun `Claim 169 CBOR names an unknown sub format label instead of asking for an integer`() {
        // WAV is a Sound sub format, not an Image one
        val json = JSONObject("""{"Face":{"Data":"UklG","Data format":"Image","Data sub format":"WAV"}}""")

        val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(json) }

        assertEquals("Face[0].Data sub format has an unsupported value: WAV", error.message)
    }

    @Test
    fun `Claim 169 CBOR names an unknown enum label instead of asking for an integer`() {
        val json = JSONObject("""{"Gender":"Robot"}""")

        val error = assertFailsWith<IllegalArgumentException> { decodeClaim169(json) }

        assertEquals("Gender has an unsupported value: Robot", error.message)
    }

    private fun decodeClaim169(json: JSONObject): CborMap {
        val cborHex = pixelPass.getMappedData(json, CLAIM_169_KEY_MAPPER, CLAIM_169_VALUE_MAPPER, true) as String
        val cborItems = CborDecoder(ByteArrayInputStream(cborHex.decodeHex())).decode()
        return assertIs<CborMap>(cborItems.single())
    }

    @Test
    fun `getMappedData should map array of objects`() {
        val array = JSONArray("""[{"ID":"1"},{"ID":"2"}]""")
        val result = pixelPass.getMappedData(array)

        assertEquals(2, result.length())
    }

    @Test
    fun `getMappedData should throw for non object array element`() {
        val array = JSONArray("""[{"ID":"1"},5]""")

        assertFailsWith<IllegalArgumentException> {
            pixelPass.getMappedData(array)
        }
    }

    @Test
    fun `getMappedData should work with custom key mapper`() {
        val json = JSONObject("""{"firstName":"John","lastName":"Doe","age":"30"}""")
        val customKeyMapper = mapOf(
            "firstName" to 1, "lastName" to 2, "age" to 3
        )

        val result = pixelPass.getMappedData(json, customKeyMapper, emptyMap(), false) as Map<*, *>

        assertEquals("John", result[1])
        assertEquals("Doe", result[2])
        assertEquals("30", result[3])
    }

    @Test
    fun `getMappedData should work with custom value mapper`() {
        val json = JSONObject("""{"status":"active","type":"user"}""")
        val customKeyMapper = mapOf(
            "status" to 1,
            "type" to 2
        )
        val customValueMapper = mapOf(
            "status" to mapOf<Any, Int>("active" to 1, "inactive" to 0),
            "type" to mapOf<Any, Int>("user" to 10, "admin" to 20)
        )

        val result = pixelPass.getMappedData(json, customKeyMapper, customValueMapper, false) as Map<*, *>

        assertEquals(1, result[1])
        assertEquals(10, result[2])
    }

    @Test
    fun `getMappedData should handle partial key mapping`() {
        val json = JSONObject("""{"mapped":"value1","unmapped":"value2"}""")
        val partialMapper = mapOf("mapped" to 1)

        val result = pixelPass.getMappedData(json, partialMapper, emptyMap(), false) as Map<*, *>

        assertTrue(result.containsKey(1))
        assertTrue(result.containsKey("unmapped"))
    }

    @Test
    fun `getMappedData with CBOR should return hex string`() {
        val json = JSONObject("""{"id":"123"}""")
        val result = pixelPass.getMappedData(json, emptyMap(), emptyMap(), true)

        assertTrue(result is String)
        // Verify it's a valid hex string
        assertTrue((result as String).matches(Regex("^[0-9a-f]+$")))
    }

    @Test
    fun `decodeMappedData should handle non-CBOR JSON string`() {
        val jsonString = """{"1":"value1","2":"value2"}"""
        val mapper = arrayOf(mapOf("1" to "key1", "2" to "key2"))

        val result = pixelPass.decodeMappedData(jsonString, mapper)

        assertTrue(result.contains("key1"))
        assertTrue(result.contains("key2"))
    }

    @Test
    fun `decodeMappedData should handle empty mapper array`() {
        val cborHex = "a1016131" // Simple CBOR: {1: "1"}

        val result = pixelPass.decodeMappedData(cborHex, emptyArray())

        assertTrue(result.isNotEmpty())
    }

    @Test
    fun `decodeMappedData array should preserve order`() {
        val data = arrayOf(
            "a1016131", // {1: "1"}
            "a1016132", // {1: "2"}
            "a1016133"  // {1: "3"}
        )

        val result = pixelPass.decodeMappedData(data)

        assertEquals(3, result.size)
        // Verify order is preserved
        assertTrue(result[0].contains("\"1\""))
        assertTrue(result[1].contains("\"2\""))
        assertTrue(result[2].contains("\"3\""))
    }

    @Test
    fun `getMappedData treats copies of the default mappers as the default mappers`() {
        val json = JSONObject("""{"Gender":99}""")

        val error = assertFailsWith<IllegalArgumentException> {
            pixelPass.getMappedData(json, HashMap(CLAIM_169_KEY_MAPPER), HashMap(CLAIM_169_VALUE_MAPPER), cborEnable = true)
        }

        assertEquals("Gender has an unsupported code: 99", error.message)
    }
}
