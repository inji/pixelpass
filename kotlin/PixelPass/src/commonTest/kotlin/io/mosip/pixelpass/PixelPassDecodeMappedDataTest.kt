package io.mosip.pixelpass

import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import org.apache.commons.codec.binary.Base64
import io.mosip.pixelpass.utils.toMapWithKeyAndValueMapper

class PixelPassDecodeMappedDataTest {

    private val pixelPass = PixelPass()

    @Test
    fun `decodeMappedData should preserve legacy single biometric objects`() {
        val input = JSONObject(
            """{
              "ID":"102030",
              "Full Name":"John",
              "Gender":"Male",
              "Left Middle Finger":{
                "Data":"9988",
                "Data format":"Template",
                "Data sub format":"Fingerprint Template NIST"
              }
            }"""
        )

        val encoded = "a4016631303230333004644a6f686e09011839a300643939383801010202"
        val decoded = pixelPass.decodeMappedData(encoded)

        assertEquals(
            input.toMapWithKeyAndValueMapper(),
            JSONObject(decoded).toMapWithKeyAndValueMapper()
        )
    }

    @Test
    fun `decodeMappedData preserves biometric bytes and resolves metadata for each entry`() {
        val portraitBytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
        // These bytes are also valid CBOR. They must still be treated as biometric data.
        val templateBytes = byteArrayOf(1)
        val face = JSONArray()
            .put(JSONObject().put("Data", portraitBytes).put("Data format", "Image").put("Data sub format", "JPEG"))
            .put(JSONObject().put("Data", templateBytes).put("Data format", "Template").put("Data sub format", 110))
            .put(JSONObject().put("Data", templateBytes).put("Data format", "Template"))
            .put(JSONObject().put("Data", templateBytes).put("Data sub format", 1))
        val identity = JSONObject().put("Face", face)
        val encoded = pixelPass.getMappedData(identity, cborEnable = true) as String

        val entries = JSONObject(pixelPass.decodeMappedData(encoded)).getJSONArray("Face")
        val image = entries.getJSONObject(0)
        assertContentEquals(portraitBytes, Base64.decodeBase64(image.getString("Data")))
        assertEquals("Image", image.getString("Data format"))
        assertEquals("JPEG", image.getString("Data sub format"))

        val template = entries.getJSONObject(1)
        assertContentEquals(templateBytes, Base64.decodeBase64(template.getString("Data")))
        assertEquals("Template", template.getString("Data format"))
        assertEquals(110, template.getInt("Data sub format"))
        assertEquals("Template", entries.getJSONObject(2).getString("Data format"))
        assertEquals(1, entries.getJSONObject(3).getInt("Data sub format"))
    }

    @Test
    fun `decodeMappedData keeps legacy text and extension keys`() {
        val legacyDataUrl = "data:image/jpeg;base64,/9j/2Q=="
        val legacyJson = """{"62":{"0":"$legacyDataUrl","1":0,"2":1},"Extension":{"0":"custom","1":42}}"""
        val claims = JSONObject(pixelPass.decodeMappedData(legacyJson))

        val face = claims.getJSONObject("Face")
        assertEquals(legacyDataUrl, face.getString("Data"))
        assertEquals("JPEG", face.getString("Data sub format"))
        val extension = claims.getJSONObject("Extension")
        assertEquals("custom", extension.getString("0"))
        assertEquals(42, extension.getInt("1"))
    }

    @Test
    fun `decodeMappedData retains unknown biometric format codes`() {
        val claims = JSONObject(pixelPass.decodeMappedData("""{"62":[{"0":"AQ==","1":99,"2":1}]}"""))
        val biometric = claims.getJSONArray("Face").getJSONObject(0)
        assertEquals("AQ==", biometric.getString("Data"))
        assertEquals(99, biometric.getInt("Data format"))
        assertEquals(1, biometric.getInt("Data sub format"))
    }

    @Test
    fun `decodeMappedData reads the shared biometric CBOR fixture`() {
        val fixture = "a301653030313233183e82a30044ffd8ffd901000201a3004101010102186e69457874656e73696f6ea1613066637573746f6d"
        val identity = JSONObject(pixelPass.decodeMappedData(fixture))
        val face = identity.getJSONArray("Face")
        assertEquals("00123", identity.getString("ID"))
        assertEquals("/9j/2Q==", face.getJSONObject(0).getString("Data"))
        assertEquals("JPEG", face.getJSONObject(0).getString("Data sub format"))
        assertEquals("AQ==", face.getJSONObject(1).getString("Data"))
        assertEquals(110, face.getJSONObject(1).getInt("Data sub format"))
        assertEquals("custom", identity.getJSONObject("Extension").getString("0"))
    }

    @Test
    fun `Claim 169 keeps legacy binary image claims and decodes a data URL face as an image entry`() {
        val input = JSONObject()
            .put("Face", "data:image/jpeg;base64,/9j/2Q==")
            .put("Binary Image", "/9j/2Q==")
            .put("Binary Image Format", "JPEG")
        val encoded = pixelPass.getMappedData(input, cborEnable = true) as String

        val decoded = JSONObject(pixelPass.decodeMappedData(encoded))

        val face = decoded.getJSONArray("Face").getJSONObject(0)
        assertEquals("/9j/2Q==", face.getString("Data"))
        assertEquals("Image", face.getString("Data format"))
        assertEquals("JPEG", face.getString("Data sub format"))
        assertEquals("/9j/2Q==", decoded.getString("Binary Image"))
        assertEquals("JPEG", decoded.getString("Binary Image Format"))
    }

    @Test
    fun `decodeMappedData should handle array input`() {
        val json = JSONObject("""{"ID":"1"}""")
        val encoded = pixelPass.getMappedData(json, cborEnable = true) as String

        val result = pixelPass.decodeMappedData(arrayOf(encoded))
        assertEquals(1, result.size)
    }
}
