const cbor = require("cbor-web");
const { decodeMappedData, getMappedData } = require("../src");
const { CLAIM_169_REVERSE_KEY_MAPPER } = require("../src/shared/Constants");

// The same wire fixture is decoded by the Kotlin and Swift suites.
const biometricCbor = "a301653030313233183e82a30044ffd8ffd901000201a3004101010102186e69457874656e73696f6ea1613066637573746f6d";

test("decodes Claim 169 image and template bytes from the shared CBOR fixture", () => {
  expect(JSON.parse(decodeMappedData(biometricCbor))).toEqual({
    ID: "00123",
    Face: [
      {Data: "/9j/2Q==", "Data format": "Image", "Data sub format": "JPEG"},
      {Data: "AQ==", "Data format": "Template", "Data sub format": 110},
    ],
    Extension: {"0": "custom"},
  });
});

test("decodes Claim 169 fields when the reverse key mapper is passed as a copy", () => {
  const copiedMapper = JSON.parse(JSON.stringify(CLAIM_169_REVERSE_KEY_MAPPER));

  const decoded = JSON.parse(decodeMappedData(biometricCbor, copiedMapper));

  expect(decoded.Face[0].Data).toBe("/9j/2Q==");
});

test("writes integer keys and untagged biometric byte strings", () => {
  const encoded = getMappedData({
    ID: "00123",
    Face: [
      {Data: "/9j/2Q", "Data format": "Image", "Data sub format": "JPEG"},
      {Data: Uint8Array.of(1), "Data format": "Template", "Data sub format": 110},
    ],
    Extension: {"0": "custom"},
  }, undefined, undefined, true);
  expect(encoded).toBe(biometricCbor);
  expect(cbor.decodeFirstSync(encoded).get(62)[0].get(0).toString("hex")).toBe("ffd8ffd9");
});

test("keeps legacy binary image fields and decodes a data URL face as an image entry", () => {
  const legacy = {Face: "data:image/jpeg;base64,/9j/2Q==", "Binary Image": "/9j/2Q==", "Binary Image Format": "JPEG"};

  const hex = getMappedData(legacy, undefined, undefined, true);

  expect(JSON.parse(decodeMappedData(hex))).toEqual({
    Face: [{Data: "/9j/2Q==", "Data format": "Image", "Data sub format": "JPEG"}],
    "Binary Image": "/9j/2Q==",
    "Binary Image Format": "JPEG",
  });
});

test.each([
  [{ID: 123}, "ID"],
  [{Gender: 99}, "Gender"],
  [{"Best Quality Fingers": [11]}, "Best Quality Fingers"],
  [{Face: [{Data: "not base64!"}]}, "Face[0].Data"],
  [{Face: [{Data: "AQID", "Data format": "Image", "Data sub format": "MP3"}]}, "Face[0].Data sub format"],
])("rejects invalid standard values", (claims, path) => {
  expect(() => getMappedData(claims, undefined, undefined, true)).toThrow(path);
});

test("rejects biometric data written in hex instead of Base64", () => {
  const input = {Face: {Data: "52494646dc010000", "Data format": "Image", "Data sub format": "WEBP"}};

  expect(() => getMappedData(input, undefined, undefined, true)).toThrow("Face[0].Data looks like hex; send it as Base64");
});

test("rejects a legacy Face string written in hex instead of Base64", () => {
  const input = {Face: "52494646dc010000"};

  expect(() => getMappedData(input, undefined, undefined, true)).toThrow("Face[0].Data looks like hex; send it as Base64");
});

test("converts a data URL Face into a Claim 169 image entry", () => {
  const input = {Face: "data:image/jpeg;base64,/9j/4AAQ"};

  const face = cbor.decodeFirstSync(getMappedData(input, undefined, undefined, true)).get(62);

  expect(face).toHaveLength(1);
  expect(face[0].get(0).toString("hex")).toBe("ffd8ffe00010");
  expect(face[0].get(1)).toBe(0);
  expect(face[0].get(2)).toBe(1);
});

test("takes the data URL Face sub format from its image type", () => {
  const input = {Face: "data:image/png;base64,iVBORw0K"};

  const face = cbor.decodeFirstSync(getMappedData(input, undefined, undefined, true)).get(62);

  expect(face[0].get(2)).toBe(0);
});

test("rejects a data URL Face with an image type Claim 169 does not define", () => {
  const input = {Face: "data:image/gif;base64,R0lGODlh"};

  expect(() => getMappedData(input, undefined, undefined, true)).toThrow("Face[0].Data has an unsupported image type: image/gif");
});

test("names an unknown sub format label instead of asking for an integer", () => {
  // WAV is a Sound sub format, not an Image one
  const input = {Face: {Data: "UklG", "Data format": "Image", "Data sub format": "WAV"}};

  expect(() => getMappedData(input, undefined, undefined, true)).toThrow("Face[0].Data sub format has an unsupported value: WAV");
});

test("names an unknown enum label instead of asking for an integer", () => {
  const input = {Gender: "Robot"};

  expect(() => getMappedData(input, undefined, undefined, true)).toThrow("Gender has an unsupported value: Robot");
});
