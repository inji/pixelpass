const { Buffer } = require("buffer/");
const {
  CLAIM_169_BIOMETRIC_KEYS,
  CLAIM_169_BIOMETRIC_DATA_FORMAT_KEY: FORMAT,
  CLAIM_169_BIOMETRIC_DATA_SUB_FORMAT_KEY: SUBFORMAT,
  CLAIM_169_BIOMETRIC_FORMAT_REVERSE_VALUE_MAPPER: FORMAT_LABELS,
  CLAIM_169_BIOMETRIC_SUB_FORMAT_REVERSE_VALUE_MAPPER: SUBFORMAT_LABELS,
  CLAIM_169_KEY_MAPPER,
  CLAIM_169_REVERSE_KEY_MAPPER,
  CLAIM_169_VALUE_MAPPER,
} = require("../shared/Constants");
const { translateToJson } = require("./cborUtils");

const FACE = "Face";
const DATA = "Data";
const ISSUER = "Data issuer";
const FINGER_POSITIONS = "Best Quality Fingers";
const LAST_FINGER_POSITION = 10;
const FIRST_VENDOR_SUBFORMAT = 100;
const LAST_VENDOR_SUBFORMAT = 200;
const [identityKeys, biometricKeys] = CLAIM_169_REVERSE_KEY_MAPPER;
const dataKey = CLAIM_169_KEY_MAPPER[DATA];

function indexFields(keys) {
  return new Map(Object.entries(keys).flatMap(([key, name]) => {
    const field = { key: Number(key), name };
    return [[key, field], [name.toLowerCase(), field]];
  }));
}

const identityFields = indexFields(identityKeys);
const biometricFields = indexFields(biometricKeys);
const biometricNames = new Set(CLAIM_169_BIOMETRIC_KEYS);
const enumFields = new Set(["Gender", "Marital Status", "Binary Image Format"]);

function codesByLabel(labelsByCode) {
  return Object.fromEntries(Object.entries(labelsByCode).map(([code, label]) => [label, Number(code)]));
}

function enumCode(value, codes, path) {
  const knownCode = typeof value === "string"
    ? Object.entries(codes).find(([label]) => label.toLowerCase() === value.toLowerCase())?.[1]
    : undefined;
  if (knownCode !== undefined) return knownCode;
  if (typeof value === "string" && !/^[+-]?\d+$/.test(value)) throw new TypeError(`${path} has an unsupported value: ${value}`);
  return requireInteger(value, path);
}

function requireEnum(value, name, path) {
  const codes = CLAIM_169_VALUE_MAPPER[name];
  const code = enumCode(value, codes, path);
  if (!Object.values(codes).includes(code)) throw new TypeError(`${path} has an unsupported code: ${code}`);
  return code;
}

function requireInteger(value, path) {
  const integer = typeof value === "string" && /^[+-]?\d+$/.test(value) ? Number(value) : value;
  if (!Number.isSafeInteger(integer)) {
    throw new TypeError(`${path} must be an integer`);
  }
  return integer;
}

function requireText(value, path) {
  if (typeof value !== "string") throw new TypeError(`${path} must be a text string`);
  return value;
}

function base64Bytes(value, path) {
  if (value instanceof Uint8Array) return Buffer.from(value);
  if (typeof value === "string") {
    // Hex digits are valid Base64 too, so hex input would silently decode to different bytes
    if (/^[0-9a-fA-F]+$/.test(value)) throw new TypeError(`${path} looks like hex; send it as Base64`);
    const bytes = Buffer.from(value, "base64");
    const canonical = bytes.toString("base64");
    if (value === canonical || value === canonical.replace(/=+$/, "")) return bytes;
  }
  throw new TypeError(`${path} must be bytes or a valid Base64 string`);
}

function isObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value) && !(value instanceof Uint8Array);
}

function mapFields(input, fields, convert, path = "") {
  const mapped = new Map();
  for (const [inputKey, inputValue] of Object.entries(input)) {
    const field = fields.get(inputKey.toLowerCase());
    if (!field) {
      mapped.set(inputKey, inputValue);
      continue;
    }
    if (mapped.has(field.key)) throw new TypeError(`Duplicate Claim 169 field: ${path}${field.name}`);
    mapped.set(field.key, convert(field, inputValue, path + field.name));
  }
  return mapped;
}

function mapBiometric(entry, path) {
  if (!isObject(entry)) throw new TypeError(`${path} must be a biometric object`);
  let formatCode;
  let subformatField;
  const biometric = mapFields(entry, biometricFields, (field, value, fieldPath) => {
    switch (field.name) {
      case DATA: return base64Bytes(value, fieldPath);
      case ISSUER: return requireText(value, fieldPath);
      case FORMAT:
        formatCode = requireEnum(value, FORMAT, fieldPath);
        return formatCode;
      case SUBFORMAT:
        subformatField = field;
        return value;
    }
  }, path + ".");

  if (!biometric.has(dataKey)) throw new TypeError(`${path}.${DATA} must contain biometric bytes`);
  if (subformatField) {
    const format = FORMAT_LABELS[formatCode];
    const codes = format === undefined
      ? CLAIM_169_VALUE_MAPPER[SUBFORMAT]
      : codesByLabel(SUBFORMAT_LABELS[format] ?? {});
    const subformatPath = `${path}.${SUBFORMAT}`;
    const code = enumCode(biometric.get(subformatField.key), codes, subformatPath);
    const allowsVendorCodes = format === undefined || format === "Image" || format === "Template";
    if (!(Object.values(codes).includes(code) || (allowsVendorCodes && code >= FIRST_VENDOR_SUBFORMAT && code <= LAST_VENDOR_SUBFORMAT))) {
      throw new TypeError(`${subformatPath} has an unsupported code for the selected data format`);
    }
    biometric.set(subformatField.key, code);
  }
  return biometric;
}

const DATA_URL_IMAGE_SUBFORMATS = {
  "image/png": "PNG",
  "image/jpeg": "JPEG",
  "image/jp2": "JPEG2000",
  "image/avif": "AVIF",
  "image/webp": "WEBP",
  "image/tiff": "TIFF",
};

function dataUrlBiometric(value, path) {
  const [, mimeType, base64] = /^data:([^;,]+);base64,(.*)$/s.exec(value) ?? [];
  if (mimeType === undefined) throw new TypeError(`${path} must be a Base64 data URL`);
  const subformat = DATA_URL_IMAGE_SUBFORMATS[mimeType.toLowerCase()];
  if (subformat === undefined) throw new TypeError(`${path} has an unsupported image type: ${mimeType}`);
  return {[DATA]: base64, [FORMAT]: "Image", [SUBFORMAT]: subformat};
}

function mapBiometrics(value, name) {
  if (name === FACE && typeof value === "string") {
    // Certify templates supply faces as data URLs
    if (value.startsWith("data:image/")) return [mapBiometric(dataUrlBiometric(value, `${name}[0].${DATA}`), `${name}[0]`)];
    return [new Map([[dataKey, base64Bytes(value, `${name}[0].${DATA}`)]])];
  }
  const entries = isObject(value) ? [value] : value;
  if (!Array.isArray(entries)) throw new TypeError(`${name} must be an array of biometric objects`);
  return entries.map((entry, index) => mapBiometric(entry, `${name}[${index}]`));
}

function encodeClaim169Fields(input) {
  return mapFields(input, identityFields, ({name}, value) => {
    if (biometricNames.has(name)) return mapBiometrics(value, name);
    if (enumFields.has(name)) return requireEnum(value, name, name);
    if (name === FINGER_POSITIONS) {
      if (!Array.isArray(value)) throw new TypeError(`${name} must be an array of integers from 0 to ${LAST_FINGER_POSITION}`);
      return value.map((position, index) => {
        const path = `${name}[${index}]`;
        const code = requireInteger(position, path);
        if (code < 0 || code > LAST_FINGER_POSITION) throw new TypeError(`${path} must be an integer from 0 to ${LAST_FINGER_POSITION}`);
        return code;
      });
    }
    return requireText(value, name);
  });
}

function entries(value) {
  return value instanceof Map ? [...value] : Object.entries(value);
}

function decodeBiometricEntry(entry) {
  if (!isObject(entry)) return translateToJson(entry);
  return Object.fromEntries(entries(entry).map(([key, value]) => {
    const fieldName = Object.hasOwn(biometricKeys, key) ? biometricKeys[key] : key;
    return [fieldName, fieldName === DATA && value instanceof Uint8Array
      ? Buffer.from(value).toString("base64")
      : translateToJson(value)];
  }));
}

function decodeClaim169Fields(input) {
  if (!isObject(input)) return translateToJson(input);
  return Object.fromEntries(entries(input).map(([key, value]) => {
    const fieldName = Object.hasOwn(identityKeys, key) ? identityKeys[key] : key;
    if (!biometricNames.has(fieldName)) return [fieldName, translateToJson(value)];
    const biometric = Array.isArray(value) ? value.map(decodeBiometricEntry) : decodeBiometricEntry(value);
    return [fieldName, biometric];
  }));
}

module.exports = { decodeClaim169Fields, encodeClaim169Fields };
