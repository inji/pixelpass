package io.mosip.pixelpass

import co.nstant.`in`.cbor.CborDecoder
import co.nstant.`in`.cbor.CborEncoder
import co.nstant.`in`.cbor.model.Map as CborMap
import io.mosip.pixelpass.cbor.Utils
import io.mosip.pixelpass.common.decodeFromBase64UrlFormat
import io.mosip.pixelpass.compressor.Compressor
import io.mosip.pixelpass.exception.UnknownBinaryFileTypeException
import io.mosip.pixelpass.factory.CompressorFactory
import io.mosip.pixelpass.shared.CLAIM_169_KEY_MAPPER
import io.mosip.pixelpass.shared.CLAIM_169_REVERSE_KEY_MAPPER
import io.mosip.pixelpass.shared.CLAIM_169_VALUE_MAPPER
import io.mosip.pixelpass.shared.CompressionType
import io.mosip.pixelpass.shared.DEFAULT_ZIP_FILE_NAME
import io.mosip.pixelpass.shared.ZIP_HEADER
import io.mosip.pixelpass.shared.decodeHex
import io.mosip.pixelpass.types.ECC
import io.mosip.pixelpass.utils.Claim169CborMapper
import io.mosip.pixelpass.utils.toMapWithKeyAndValueMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.logging.Logger
import nl.minvws.encoding.Base45
import org.json.JSONArray
import org.json.JSONObject
import org.zeroturnaround.zip.ZipUtil

class PixelPass {
  private val logger = Logger.getLogger(PixelPass::class.java.name)

  fun toJson(base64UrlEncodedCborEncodedString: String): Any {
    val decodedData: ByteArray = decodeFromBase64UrlFormat(base64UrlEncodedCborEncodedString)
    val cbor =
      CborDecoder(ByteArrayInputStream(decodedData)).decode().firstOrNull()
        ?: throw IllegalArgumentException("Failed to decode CBOR data")
    return Utils().toJson(cbor)
  }

  @JvmOverloads
  fun generateQRCode(
    data: String,
    ecc: ECC = ECC.L,
    header: String = "",
    compressionType: CompressionType = CompressionType.ZLIB,
  ): String {
    val dataWithHeader = generateQRData(data, header, compressionType)
    val qrcodeImage = convertQRDataIntoBase64(dataWithHeader, ecc)
    return qrcodeImage
  }

  internal fun isDataZlibEncoded(data: ByteArray): Boolean {
    if (data.size < 2) return false
    val cmf = data[0].toInt() and 0xFF
    val flg = data[1].toInt() and 0xFF
    val usesPresetDictionary = flg and 0x20 != 0
    return (cmf and 0x0F) == 8 && (cmf shr 4) <= 7 && !usesPresetDictionary && ((cmf shl 8) or flg) % 31 == 0
  }

  fun decode(data: String): String {
    val decodedBase45Data = Base45.getDecoder().decode(data)
    val compressor =
      if (isDataZlibEncoded(decodedBase45Data)) {
        CompressorFactory.getCompressor(CompressionType.ZLIB)
      } else {
        CompressorFactory.getCompressor(CompressionType.BROTLI)
      }

    val decompressedData = compressor.decode(decodedBase45Data)
    return try {
      val cborDecodedData = CborDecoder(ByteArrayInputStream(decompressedData)).decode()[0]

      val json = Utils().toJson(cborDecodedData)
      if (json.toString().startsWith('[') && json.toString().endsWith(']'))
        (json as JSONArray).toString().replace("\\", "")
      else (json as JSONObject).toString().replace("\\", "")
    } catch (_: Exception) {
      String(decompressedData)
    }
  }

  fun decodeBinary(data: ByteArray): String {
    if (String(data).startsWith(ZIP_HEADER)) {
      var tempFile: File? = null
      try {
        tempFile = File.createTempFile("temp", ".zip")
        tempFile.writeBytes(data)
        if (ZipUtil.containsEntry(tempFile, DEFAULT_ZIP_FILE_NAME))
          return String(ZipUtil.unpackEntry(tempFile, DEFAULT_ZIP_FILE_NAME))
      } catch (e: Exception) {
        throw e
      } finally {
        tempFile?.let {
          if (!it.delete()) {
            System.err.println("Warning: Failed to delete temp file: ${it.absolutePath}")
          }
        }
      }
    }
    throw UnknownBinaryFileTypeException()
  }
  @JvmOverloads
  fun generateQRData(data: String, header: String = "", compressionType: CompressionType = CompressionType.ZLIB): String {
    val parsedData: Any?
    var compressedData = byteArrayOf()
    val b45EncodedData: String
    val compressor = CompressorFactory.getCompressor(compressionType)
    try {
      parsedData =
        if (data.startsWith('[') && data.endsWith(']')) {
          JSONArray(data)
        } else {
          JSONObject(data)
        }
      val toDataItem = Utils().toDataItem(parsedData)

      val cborByteArrayOutputStream = ByteArrayOutputStream()
      CborEncoder(cborByteArrayOutputStream).nonCanonical().encode(toDataItem)
      compressedData = compressor.encode(cborByteArrayOutputStream.toByteArray())
    } catch (e: Exception) {
      logger.severe(e.toString())
      compressedData = compressor.encode(data.toByteArray())
    } finally {
      b45EncodedData = String(Base45.getEncoder().encode(compressedData))
    }

    return (header + b45EncodedData)
  }

  @OptIn(ExperimentalStdlibApi::class)
  fun getMappedData(
    jsonData: JSONObject,
    mapper: Map<String, String>,
    cborEnable: Boolean = false,
  ): String {
    val mappedJson = JSONObject()
    val iterator = jsonData.keys().iterator()
    while (iterator.hasNext()) {
      val next = iterator.next()
      val key = mapper[next] ?: next
      val value = jsonData.get(next.toString())
      mappedJson.put(key.toString(), value)
    }

    val payload = Utils().toDataItem(mappedJson)

    if (cborEnable) {
      val cborByteArrayOutputStream = ByteArrayOutputStream()
      CborEncoder(cborByteArrayOutputStream).encode(payload)
      return cborByteArrayOutputStream.toByteArray().toHexString()
    }
    return payload.toString()
  }

  @OptIn(ExperimentalStdlibApi::class)
  fun getMappedData(
    jsonData: JSONObject,
    keyMapper: Map<String, Int> = CLAIM_169_KEY_MAPPER,
    valueMapper: Map<String, Map<Any, Int>> = CLAIM_169_VALUE_MAPPER,
    cborEnable: Boolean = false,
  ): Any {
    val usesDefaultClaim169Mappers =
      keyMapper == CLAIM_169_KEY_MAPPER && valueMapper == CLAIM_169_VALUE_MAPPER
    val mappedFields = if (cborEnable && usesDefaultClaim169Mappers) {
      Claim169CborMapper.map(jsonData)
    } else {
      jsonData.toMapWithKeyAndValueMapper(keyMapper, valueMapper)
    }
    if (!cborEnable) return mappedFields

    val cborMap = Utils().toDataItem(mappedFields)
    val encodedCbor = ByteArrayOutputStream()
    CborEncoder(encodedCbor).encode(cborMap)
    return encodedCbor.toByteArray().toHexString()
  }

  fun getMappedData(
    jsonData: JSONArray,
    keyMapper: Map<String, Int> = CLAIM_169_KEY_MAPPER,
    valueMapper: Map<String, Map<Any, Int>> = CLAIM_169_VALUE_MAPPER,
    cborEnable: Boolean = false,
  ): JSONArray {
    val mappedJsonArray = JSONArray()
    (0 until jsonData.length()).forEach { i ->
      when (val item = jsonData.get(i)) {
        is JSONObject -> {
          val result = getMappedData(item, keyMapper, valueMapper, cborEnable)
          mappedJsonArray.put(result)
        }
        else ->
          throw IllegalArgumentException(
            "Invalid input: Expected JSONObject at index $i, but found ${item::class.simpleName}"
          )
      }
    }
    return mappedJsonArray
  }

  fun decodeMappedData(data: String, mapper: Map<String, String>): String {
    var jsonData: JSONObject =
      try {
        val cborDecodedData = CborDecoder(ByteArrayInputStream(data.decodeHex())).decode()[0]
        (Utils().toJson(cborDecodedData) as JSONObject)
      } catch (e: Exception) {
        logger.fine("Failed to decode as CBOR, treating as plain JSON: ${e.message}")
        JSONObject(data)
      }

    val payload = JSONObject()
    val iterator = jsonData.keys().iterator()
    while (iterator.hasNext()) {
      val next = iterator.next()
      val key = mapper[next] ?: next
      val value = jsonData.get(next.toString())
      payload.put(key.toString(), value)
    }
    return payload.toString()
  }
  @JvmOverloads
  fun decodeMappedData(
    data: String,
    keyMapper: Array<Map<String, String>> = CLAIM_169_REVERSE_KEY_MAPPER,
    valueMapperFunction: (JSONObject) -> JSONObject = Utils()::replaceValuesForClaim169,
  ): String {

    val utils = Utils()
    val usesClaim169Keys = keyMapper.contentEquals(CLAIM_169_REVERSE_KEY_MAPPER)
    val initialJson = try {
      val decoded = CborDecoder(ByteArrayInputStream(data.decodeHex())).decode().first()
      if (usesClaim169Keys) {
        val (identityKeys) = keyMapper
        utils.toClaim169Json(decoded as CborMap, identityKeys)
      } else {
        utils.toJson(decoded) as JSONObject
      }
    } catch (e: Exception) {
      logger.fine("Failed to decode as CBOR, treating as plain JSON: ${e.message}")
      JSONObject(data)
    }

    val mappedClaims = if (usesClaim169Keys) {
      val (identityKeys, biometricKeys) = keyMapper
      utils.replaceClaim169Keys(initialJson, identityKeys, biometricKeys)
    } else {
      keyMapper.foldIndexed(initialJson) { depth, claims, keys ->
        utils.replaceKeysAtDepth(claims, keys, depth)
      }
    }
    return valueMapperFunction(mappedClaims).toString()
  }

  fun decodeMappedData(
    data: Array<String>,
    keyMapper: Array<Map<String, String>> = CLAIM_169_REVERSE_KEY_MAPPER,
    valueMapperFunction: (JSONObject) -> JSONObject = Utils()::replaceValuesForClaim169,
  ): Array<String> {
    val decodedJsonArray = mutableListOf<String>()
    data.forEach { item ->
      decodedJsonArray.add(decodeMappedData(item, keyMapper, valueMapperFunction))
    }
    return decodedJsonArray.toTypedArray()
  }
}
