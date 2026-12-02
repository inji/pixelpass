const cbor = require("cbor-web");
const { decodeMappedData, getMappedData } = require("../src");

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

test("keeps legacy image URLs and legacy binary image fields", () => {
  const face = "data:image/jpeg;base64,/9j/2Q==";
  const legacy = {Face: face, "Binary Image": "/9j/2Q==", "Binary Image Format": "JPEG"};
  const hex = getMappedData(legacy, undefined, undefined, true);
  expect(cbor.decodeFirstSync(hex).get(62)).toBe(face);
  expect(JSON.parse(decodeMappedData(hex))).toEqual(legacy);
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
