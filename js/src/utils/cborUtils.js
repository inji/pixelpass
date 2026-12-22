const { brotliDecompress } = require("./brotliUtils");
const pako = require("pako");

const {
  COMPRESSION_TYPE,
  MAX_DECOMPRESSED_SIZE,
  DECOMPRESSED_SIZE_EXCEEDED_MESSAGE,
  CLAIM_169_BIOMETRIC_KEYS,
  CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY,
  CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY,
  CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER,
  CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER,
  CLAIM_169_ROOT_REVERSE_VALUE_MAPPER,
} = require("../shared/Constants");

// Check if the payload uses the zlib format.
function isZlibHeader(bytes) {
  if (!bytes || bytes.length < 2) return false;
  const cmf = bytes[0];
  const flg = bytes[1];
  if ((cmf & 0x0f) !== 8) return false;
  if (cmf >> 4 > 7) return false;
  if (flg & 0x20) return false;
  return ((cmf << 8) + flg) % 31 === 0;
}

// Inflate in chunks and bail out as soon as the running total passes the cap,
// so a tiny hostile payload can never balloon into gigabytes of memory.
function zlibDecompress(bytes, maxSize = MAX_DECOMPRESSED_SIZE) {
  const chunks = [];
  let total = 0;
  const inflator = new pako.Inflate();
  inflator.onData = (chunk) => {
    total += chunk.length;
    if (total > maxSize) throw new Error(DECOMPRESSED_SIZE_EXCEEDED_MESSAGE);
    chunks.push(chunk);
  };
  inflator.push(bytes, true);
  if (inflator.err) throw new Error(inflator.msg || "zlib inflate failed");
  if (!inflator.ended) throw new Error("Incomplete zlib stream");

  const output = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    output.set(chunk, offset);
    offset += chunk.length;
  }
  return output;
}

// Support both zlib and Brotli compressed payloads, each capped at the same size.
function decompressData(binaryData, maxSize = MAX_DECOMPRESSED_SIZE) {
  if (isZlibHeader(binaryData)) {
    return zlibDecompress(binaryData, maxSize);
  }
  return brotliDecompress(binaryData, maxSize);
}

// Reject unknown types up front so they never silently fall back to zlib.
function assertSupportedCompressionType(type) {
  if (!Object.values(COMPRESSION_TYPE).includes(type)) {
    throw new TypeError(
        `Unsupported compressionType "${type}". Use one of: ${Object.values(COMPRESSION_TYPE).join(", ")}`
    );
  }
}
function hexToBytes(hex) {
  const bytes = new Uint8Array(hex.length / 2);
  for (let i = 0; i < hex.length; i += 2) {
    bytes[i / 2] = parseInt(hex.substr(i, 2), 16);
  }
  return bytes;
}

function translateToJson(value) {
  if (value instanceof Map) {
    return Object.fromEntries([...value].map(([key, entry]) => [key, translateToJson(entry)]));
  }

  if (Array.isArray(value)) {
    return value.map(translateToJson);
  }

  if (typeof value === "object" && value !== null) {
    return Object.fromEntries(Object.entries(value).map(([key, entry]) => [key, translateToJson(entry)]));
  }

  return value;
}

function replaceKeysAtDepth(obj, mapper, depth, currentDepth = 0) {
  if (Array.isArray(obj)) {
    return replaceKeysInArrayAtDepth(obj, mapper, depth, currentDepth);
  }

  if (typeof obj !== "object" || obj === null) {
    return obj;
  }

  const result = {};
  const nextDepth = currentDepth + 1;

  for (const [originalKey, value] of Object.entries(obj)) {
    const newKey =
      currentDepth === depth
        ? mapper[originalKey] ?? mapper[Number(originalKey)] ?? originalKey
        : originalKey;

    let processedValue;
    if (Array.isArray(value)) {
      processedValue = replaceKeysInArrayAtDepth(
        value,
        mapper,
        depth,
        nextDepth
      );
    } else if (typeof value === "object" && value !== null) {
      processedValue = replaceKeysAtDepth(value, mapper, depth, nextDepth);
    } else if (value === null) {
      processedValue = null;
    } else {
      processedValue = value;
    }

    result[newKey] = processedValue;
  }

  return result;
}

function replaceKeysInArrayAtDepth(arr, mapper, depth, currentDepth = 0) {
  return arr.map((item) => {
    if (Array.isArray(item)) {
      return replaceKeysInArrayAtDepth(item, mapper, depth, currentDepth);
    } else if (typeof item === "object" && item !== null) {
      return replaceKeysAtDepth(item, mapper, depth, currentDepth);
    } else {
      return item;
    }
  });
}

function replaceValuesForClaim169(jsonData) {
  const result = { ...jsonData };

  Object.entries(CLAIM_169_ROOT_REVERSE_VALUE_MAPPER).forEach(
    ([fieldName, reverseMap]) => {
      if (result[fieldName] !== undefined) {
        const originalValue = result[fieldName];
        const mappedValue = reverseMap[originalValue];
        if (mappedValue !== undefined) {
          result[fieldName] = mappedValue;
        }
      }
    }
  );

  for (const claim of CLAIM_169_BIOMETRIC_KEYS) {
    const value = result[claim];
    if (Array.isArray(value)) result[claim] = value.map(replaceBiometricFormatCodes);
    else if (value !== undefined) result[claim] = replaceBiometricFormatCodes(value);
  }

  return result;
}

function replaceBiometricFormatCodes(value) {
  if (value == null || typeof value !== "object" || Array.isArray(value)) return value;
  const biometric = { ...value };
  const formatKey = CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY;
  const subformatKey = CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY;
  const format = biometric[formatKey];
  if (format == null) return biometric;
  const formatLabel = Object.hasOwn(CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER, format)
    ? CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER[format]
    : format;
  biometric[formatKey] = formatLabel;
  const subformats = CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER[formatLabel];
  if (subformats && Object.hasOwn(subformats, biometric[subformatKey])) {
    biometric[subformatKey] = subformats[biometric[subformatKey]];
  }
  return biometric;
}

function decodeFromBase64UrlFormat(content) {
  return Buffer.from(content, "base64url");
}
module.exports = {
  hexToBytes,
  translateToJson,
  replaceKeysAtDepth,
  replaceValuesForClaim169,
  decodeFromBase64UrlFormat,
  isZlibHeader,
  decompressData,
  assertSupportedCompressionType,
};
