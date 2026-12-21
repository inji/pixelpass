const zlib = require("zlib");
const base45 = require("base45-web");
const { decode, generateQRData } = require("../src");

describe("decode", () => {
  test("decode simple base45 string", () => {
    expect(decode("NCFKVPV0QSIP600GP5L0")).toBe("hello");
  });

  test("decode CBOR encoded QR data", () => {
    expect(decode("NCF3QBXJA5NJRCOC004 QN4")).toBe('{"temp":15}');
  });

  test("decode CBOR array QR", () => {
    const data = '[{"a":1},{"b":2}]';
    const encoded = generateQRData(data);
    expect(decode(encoded)).toBe(data);
  });

  test("decode handles null values", () => {
    const encoded = generateQRData(JSON.stringify({ key: null }));
    expect(decode(encoded)).toBe('{"key":null}');
  });

  test("decode handles booleans", () => {
    const encoded = generateQRData(JSON.stringify({ a: true, b: false }));
    expect(JSON.parse(decode(encoded))).toStrictEqual({ a: true, b: false });
  });

  test("decode returns text when CBOR fails", () => {
    const encoded = generateQRData("hello");
    expect(decode(encoded)).toBe("hello");
  });

  test("decode throws on invalid base45", () => {
    expect(() => decode("^1")).toThrow();
  });

  test("decode throws when a zlib stream ends before its checksum", () => {
    const compressed = zlib.deflateSync("hello");
    const incomplete = base45.encode(compressed.subarray(0, -1));
    expect(() => decode(incomplete)).toThrow("Incomplete zlib stream");
  });

  test("decode cwt data", () => {
    const cwtData =
      "D28443A10126A1044230315905BFA301781D68747470733A2F2F6170692E72656C65617365642E6D6F7369702E6E65742F2E77656C6C2D6B6E6F776E2F6964612D636F6E74726F6C6C65722E6A736F6E061A676F3D33F518FAA35902F2A36840636F6E7465787483782A68747470733A2F2F7777772E77332E6F72672F323031382F63726564656E7469616C732F7631783F68747470733A2F2F6170692E72656C65617365642E6D6F7369702E6E65742F2E77656C6C2D6B6E6F776E2F6D6F7369702D6964612D636F6E746578742E6A736F6EA163736563781E68747470733A2F2F773369642E6F72672F736563757269747923647479706582784D4D4F53495056657269666961626C6543726564656E7469616C785456657269666961626C6543726564656E7469616C7363726564656E7469616C5375626A656374A86A646174654F6642697274686A313939392F30362F32336A656D61696C6E48756E6465724067616D696C2E636F6D62696478166469643A6A776B3A65794A7264486B694F694A53553045694C434A6C496A6F695156464251694973496E567A5A534936496E4E705A794973496D46735A794936496C4A544D6A55324969776962694936496A4657637A6B3252314E4361336B355345706D64584E6E62474E515745686A656C6C4E3268725A6E5642524769785A545A494E5842444F5739325446686B545563774F5577334C585A6B5A5752555456524454464A4C53565653524F4832324D4452785447684E5158686F567A4E7";
    const qrData =
      "NCFO-MEC8KODJR19H2-MM Q98B0338G6J2O7$PT2PK75T1:BYHR3S4PU4OIQC.LVWU+9HL:T:UJ4-9:WTRWVVB2$VQR 66IPA+3DALB2208G%1U-VFJ1NK08-9Q%UB36N2ZUQ*O/QFSOVENQ60WXQP/9F:W9VGVA6O3BV*YNO-AA*R-ZUL%3UXE++3RXSYI5-72+-Q5RREZ6EFP-6DZNPLZF*:FZ6HVUAAOUATKXGL4J6XUL2232FD1BVPYIQ4MVAM.8I69OYARY/5A+QN%B+-9T:QZWV47W+6K-B4L.M58TEF9 M4UCL8V0XHNBHH%0P+BJ6IBRDV.BTE*IPC5Q2ARR158MT:UP2AIXHSTI6L3V8EI0RQ*2$D9FVB2P7SC7TBBY9LG-Q-%LJ3RHRS91F+536SRU042NB YH4QH-W7JAPN.2DEQ7G0BJ9X.B4CO OD5HI4+054Q%NM%DV50D255PSS2J48KOJ29GCBQ73MPC4*P85D0.PNZ5:/79VPK.EGZP3H7/JU69I%Y719H3R5$4V$4U.JJ1NC*GFIX4T:JQOV0HH6XDF4FC.FOV58DTMP389AAH9*PPV+AJ5NKRNZVNM/LLPFW2JA0IZJJS+7LR5%IH4KH.60F2VZTMD.7WQT 1A9H3MGNF 71RC7DCVW5+$P 7TPK8 L40RLRP7+NG1AOW9AKTSE-QPACBGEWT1-9K-CHU%VU.VDVU";
    const decodedData = decode(qrData);
    expect(decodedData).toStrictEqual(cwtData);
  });

test("decode handles Brotli compressed input", () => {
  const payload = "hello brotli";
  const brotliCompressed = zlib.brotliCompressSync(Buffer.from(payload));
  const base45Encoded = base45.encode(Buffer.from(brotliCompressed));

  expect(decode(base45Encoded)).toBe(payload);
});
});

test("reports corrupted Brotli data as invalid QR data and keeps the decoder error as the cause", () => {
  // Not a zlib header, so it is read as Brotli, and the stream ends early
  const qrText = base45.encode(Uint8Array.of(0x1b, 0x05));

  let error;
  try { decode(qrText); } catch (e) { error = e; }

  expect(error.message).toBe("Invalid or corrupted QR data");
  expect(error.cause.message).toMatch(/^Unexpected end of input/);
});
