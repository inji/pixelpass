const { getMappedData, decodeMappedData } = require("../src");
const {
  CLAIM_169_KEY_MAPPER,
  CLAIM_169_VALUE_MAPPER,
} = require("../src/shared/Constants");

describe("getMappedData", () => {
  test("returns mapped object", () => {
    const data = { name: "Jhon", id: "207", l_name: "Honay" };
    const map = { id: "1", name: "2", l_name: "3" };

    expect(getMappedData(data, map)).toStrictEqual({
      2: "Jhon",
      1: "207",
      3: "Honay",
    });
  });

  test("returns CBOR hex when enabled", () => {
    const data = { name: "Jhon", id: "207", l_name: "Honay" };
    const map = { id: "1", name: "2", l_name: "3" };

    const result = getMappedData(data, map, undefined, true);
    expect(typeof result).toBe("string");
  });

  test("supports array input", () => {
    const data = [{ name: "A" }, { name: "B" }];
    const map = { name: "n" };

    const result = getMappedData(data, map);
    expect(result[0].n).toBe("A");
    expect(result[1].n).toBe("B");
  });

  test("handles nested objects and arrays", () => {
    const data = { users: [{ name: "A" }, { name: "B" }] };
    const map = { name: "n" };

    const result = getMappedData(data, map);
    expect(result.users[1].n).toBe("B");
  });

  test("preserves null values", () => {
    const result = getMappedData({ a: null });
    expect(result.a).toBeNull();
  });

  test("should return CBOR hex string for claim-169 mapped full JSON", () => {
    const jsonData = {
      Address: "New House, Near Metro Line, Bengaluru, KA",
      Version: "10",
      "Email ID": "janardhan@example.com",
      "Full Name": "Janardhan BS",
      "Date of Birth": "04-18-1984",
      ID: "3918592438",
      Gender: "Male",
      hello: "world",
      "Phone Number": "+919876543210",
      Face: { "Data format": "Image", "Data sub format": "PNG", Data: "UklG" },
      Voice: { "Data format": "Sound", "Data sub format": "WAV", Data: "UklG" },
      Nationality: "IN",
    };
    const result = getMappedData(
      jsonData,
      CLAIM_169_KEY_MAPPER,
      CLAIM_169_VALUE_MAPPER,
      true
    );
    const decodedString = decodeMappedData(result);
    const decoded = JSON.parse(decodedString);

    expect(decoded).toMatchObject({
      ID: "3918592438",
      Version: "10",
      "Full Name": "Janardhan BS",
      "Date of Birth": "04-18-1984",
      Gender: "Male",
      Address: "New House, Near Metro Line, Bengaluru, KA",
      "Email ID": "janardhan@example.com",
      "Phone Number": "+919876543210",
      Nationality: "IN",
      Face: [{ Data: "UklG", "Data format": "Image", "Data sub format": "PNG" }],
      Voice: [{ Data: "UklG", "Data format": "Sound", "Data sub format": "WAV" }],
      hello: "world",
    });
  });

  test("round-trips v1.2.1 fields #19-23 (Full Name - Secondary Language, Secondary Language, Location Code, Legal Status, Country of Issuance)", () => {
    const jsonData = {
      ID: "919859243",
      Version: "1.2.1",
      "Full Name": "Jane B",
      "Full Name - Secondary Language": "جين",
      "Secondary Language": "ara",
      "Location Code": "IN-DL-110001",
      "Legal Status": "Refugee",
      "Country of Issuance": "IND",
      Face: { Data: "UklGRtwB", "Data format": "Image", "Data sub format": "JPEG" },
    };

    const result = getMappedData(
      jsonData,
      CLAIM_169_KEY_MAPPER,
      CLAIM_169_VALUE_MAPPER,
      true
    );
    const decoded = JSON.parse(decodeMappedData(result));

    expect(decoded).toMatchObject({ ...jsonData, Face: [jsonData.Face] });
  });

  test("treats copies of the default mappers as the default mappers", () => {
    const keyMapper = { ...CLAIM_169_KEY_MAPPER };
    const valueMapper = JSON.parse(JSON.stringify(CLAIM_169_VALUE_MAPPER));

    expect(() => getMappedData({ Gender: 99 }, keyMapper, valueMapper, true)).toThrow("Gender has an unsupported code: 99");
  });

  test("encodes the same CBOR for copies of the default mappers as for the originals", () => {
    const jsonData = { ID: "3918592438", Gender: "Male", Face: { Data: "UklG", "Data format": "Image", "Data sub format": "PNG" } };
    const keyMapper = { ...CLAIM_169_KEY_MAPPER };
    const valueMapper = JSON.parse(JSON.stringify(CLAIM_169_VALUE_MAPPER));

    const result = getMappedData(jsonData, keyMapper, valueMapper, true);

    expect(result).toBe(getMappedData(jsonData, undefined, undefined, true));
  });
});
