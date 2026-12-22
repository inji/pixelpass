const { generateQRData, decode } = require("../src");

describe("generateQRData", () => {
  test("encode raw string to QR", () => {
    expect(generateQRData("hello")).toBe("NCFKVPV0QSIP600GP5L0");
  });

  test("encode JSON to CBOR QR", () => {
    expect(generateQRData('{"temp":15}')).toBe("NCF3QBXJA5NJRCOC004 QN4");
  });

  test("encode QR with header", () => {
    expect(generateQRData("hello", "hdr://"))
        .toBe("hdr://NCFKVPV0QSIP600GP5L0");
  });

  test("handles empty string", () => {
    const result = generateQRData("");
    expect(result.length).toBeGreaterThan(0);
  });

  test("handles complex nested JSON", () => {
    const data = JSON.stringify({ a: { b: { c: [1, 2, 3] } } });
    const encoded = generateQRData(data);
    expect(decode(encoded)).toBe(data);
  });

  test("handles non-JSON string with header", () => {
    const result = generateQRData("plain text", "PREFIX:");
    expect(result.startsWith("PREFIX:")).toBe(true);
  });

});

test("generateQRData throws for an unsupported compressionType", () => {
  expect(() => generateQRData("{}", "", "gzip")).toThrow(TypeError);
});

test("generateQRData accepts zlib and brotli compression types", () => {
  expect(() => generateQRData("{}", "", "zlib")).not.toThrow();
  expect(() => generateQRData("{}", "", "brotli")).not.toThrow();
});

test("generateQRData surfaces the real Brotli error in browser builds", () => {
  jest.resetModules();
  jest.doMock("zlib", () => ({ ...jest.requireActual("zlib"), brotliCompressSync: undefined }));
  const { generateQRData: browserGenerateQRData } = require("../src");
  const spy = jest.spyOn(console, "error").mockImplementation(() => {});
  const message = "Brotli compression is only supported in Node.js";

  expect(() => browserGenerateQRData('{"a":1}', "", "brotli")).toThrow(message);
  expect(() => browserGenerateQRData("plain text", "", "brotli")).toThrow(message);

  spy.mockRestore();
  jest.dontMock("zlib");
  jest.resetModules();
});
test("generateQRData reads the compression type in any case", () => {
  const data = '{"hello":"world"}';

  const result = generateQRData(data, "", "BROTLI");

  expect(result).toBe(generateQRData(data, "", "brotli"));
});

test("generateQRData accepts the exported compression type constants", () => {
  const { COMPRESSION_TYPE, DEFAULT_COMPRESSION_TYPE } = require("../src");

  const result = generateQRData('{"hello":"world"}', "", COMPRESSION_TYPE.BROTLI);

  expect(decode(result)).toBe('{"hello":"world"}');
  expect(DEFAULT_COMPRESSION_TYPE).toBe(COMPRESSION_TYPE.ZLIB);
});
