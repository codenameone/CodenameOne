/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.spreadsheet;

import com.codename1.impl.office.CompoundFile;
import com.codename1.impl.office.PackageCrypto;
import com.codename1.impl.office.Rc4Crypto;
import com.codename1.impl.office.XorObfuscation;
import com.codename1.io.EncryptedFileException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads an Excel 97-2003 workbook: the BIFF8 records of the `Workbook` stream of a compound
/// file, as [MS-XLS] describes them. Values, the formulas Excel stored (as text this package
/// parses, keeping the value Excel computed), sheets, number formats, bold, italic, fill,
/// alignment, merged cells, column widths and row heights are read; charts, pictures, comments
/// and macros are not. An encrypted file is refused.
final class XlsReader {
    private static final int BOF = 0x809;
    private static final int EOF = 0x0A;
    private static final int CONTINUE = 0x3C;
    private static final int FILEPASS = 0x2F;
    private static final int[] DEFAULT_PALETTE = {
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080, 0xC0C0C0, 0x808080,
        0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF,
        0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF, 0x800080, 0x800000, 0x008080, 0x0000FF,
        0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99,
        0x3366FF, 0x33CCCC, 0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696,
        0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333
    };

    /// The built-in function table, `name:argument count` by index; -1 is a variable count.
    private static final String[] FUNCTIONS = {
        "0:COUNT:-1", "1:IF:-1", "2:ISNA:1", "3:ISERROR:1", "4:SUM:-1", "5:AVERAGE:-1", "6:MIN:-1",
        "7:MAX:-1", "8:ROW:-1", "9:COLUMN:-1", "10:NA:0", "11:NPV:-1", "12:STDEV:-1", "13:DOLLAR:-1",
        "14:FIXED:-1", "15:SIN:1", "16:COS:1", "17:TAN:1", "18:ATAN:1", "19:PI:0", "20:SQRT:1",
        "21:EXP:1", "22:LN:1", "23:LOG10:1", "24:ABS:1", "25:INT:1", "26:SIGN:1", "27:ROUND:2",
        "28:LOOKUP:-1", "29:INDEX:-1", "30:REPT:2", "31:MID:3", "32:LEN:1", "33:VALUE:1", "34:TRUE:0",
        "35:FALSE:0", "36:AND:-1", "37:OR:-1", "38:NOT:1", "39:MOD:2", "40:DCOUNT:3", "41:DSUM:3",
        "42:DAVERAGE:3", "43:DMIN:3", "44:DMAX:3", "45:DSTDEV:3", "46:VAR:-1", "47:DVAR:3",
        "48:TEXT:2", "49:LINEST:-1", "50:TREND:-1", "51:LOGEST:-1", "52:GROWTH:-1", "56:PV:-1",
        "57:FV:-1", "58:NPER:-1", "59:PMT:-1", "60:RATE:-1", "61:MIRR:3", "62:IRR:-1", "63:RAND:0",
        "64:MATCH:-1", "65:DATE:3", "66:TIME:3", "67:DAY:1", "68:MONTH:1", "69:YEAR:1",
        "70:WEEKDAY:-1", "71:HOUR:1", "72:MINUTE:1", "73:SECOND:1", "74:NOW:0", "75:AREAS:1",
        "76:ROWS:1", "77:COLUMNS:1", "78:OFFSET:-1", "82:SEARCH:-1", "83:TRANSPOSE:1", "86:TYPE:1",
        "97:ATAN2:2", "98:ASIN:1", "99:ACOS:1", "100:CHOOSE:-1", "101:HLOOKUP:-1", "102:VLOOKUP:-1",
        "105:ISREF:1", "109:LOG:-1", "111:CHAR:1", "112:LOWER:1", "113:UPPER:1", "114:PROPER:1",
        "115:LEFT:-1", "116:RIGHT:-1", "117:EXACT:2", "118:TRIM:1", "119:REPLACE:4",
        "120:SUBSTITUTE:-1", "121:CODE:1", "124:FIND:-1", "125:CELL:-1", "126:ISERR:1",
        "127:ISTEXT:1", "128:ISNUMBER:1", "129:ISBLANK:1", "130:T:1", "131:N:1", "140:DATEVALUE:1",
        "141:TIMEVALUE:1", "142:SLN:3", "143:SYD:4", "144:DDB:-1", "148:INDIRECT:-1", "162:CLEAN:1",
        "163:MDETERM:1", "164:MINVERSE:1", "165:MMULT:2", "167:IPMT:-1", "168:PPMT:-1",
        "169:COUNTA:-1", "183:PRODUCT:-1", "184:FACT:1", "189:DPRODUCT:3", "190:ISNONTEXT:1",
        "193:STDEVP:-1", "194:VARP:-1", "195:DSTDEVP:3", "196:DVARP:3", "197:TRUNC:-1",
        "198:ISLOGICAL:1", "199:DCOUNTA:3", "212:ROUNDUP:2", "213:ROUNDDOWN:2", "216:RANK:-1",
        "219:ADDRESS:-1", "220:DAYS360:-1", "221:TODAY:0", "222:VDB:-1", "227:MEDIAN:-1",
        "228:SUMPRODUCT:-1", "229:SINH:1", "230:COSH:1", "231:TANH:1", "232:ASINH:1", "233:ACOSH:1",
        "234:ATANH:1", "235:DGET:3", "247:DB:-1", "252:FREQUENCY:2", "261:ERROR.TYPE:1",
        "269:AVEDEV:-1", "276:COMBIN:2", "279:EVEN:1", "285:FLOOR:2", "288:CEILING:2", "298:ODD:1",
        "318:DEVSQ:-1", "321:SUMSQ:-1", "325:LARGE:2", "326:SMALL:2", "330:MODE:-1",
        "336:CONCATENATE:-1", "337:POWER:2", "342:RADIANS:1", "343:DEGREES:1", "344:SUBTOTAL:-1",
        "345:SUMIF:-1", "346:COUNTIF:2", "347:COUNTBLANK:1", "354:ROMAN:-1", "359:HYPERLINK:-1",
        "361:AVERAGEA:-1", "362:MAXA:-1", "363:MINA:-1"
    };
    private static final String[] BINARY = {"+", "-", "*", "/", "^", "&", "<", "<=", "=", ">=", ">", "<>",
        " ", ",", ":"};
    // how tightly each of them binds, as Excel has it: a sign before a percent, and that before ^
    private static final int[] BINDS = {3, 3, 4, 4, 5, 2, 1, 1, 1, 1, 1, 1, 9, 8, 10};
    private static final int PERCENT = 6;
    private static final int SIGN = 7;
    private static final int UNION = 8;
    private static final int ATOM = 11;

    /// The operands of the tokens read so far. The tokens are in the order they are calculated,
    /// and a file need not hold the parentheses its formula was typed with: an operand that binds
    /// less tightly than what takes it gets them here.
    private static final class Operands {
        private final List<String> texts = new ArrayList<String>();
        private final List<Integer> binds = new ArrayList<Integer>();

        void add(String text) {
            add(text, ATOM);
        }

        void add(String text, int bind) {
            texts.add(text);
            binds.add(Integer.valueOf(bind));
        }

        int size() {
            return texts.size();
        }

        // the last operand, for something that takes one binding at least as tightly as `least`
        String pop(int least) {
            int last = texts.size() - 1;
            String text = texts.remove(last);
            return binds.remove(last).intValue() < least ? "(" + text + ")" : text;
        }

        // a union among arguments would be read as several of them
        String popArgument() {
            return pop(binds.get(binds.size() - 1).intValue() == UNION ? ATOM : 0);
        }
    }

    private static final Map<Integer, String[]> FUNCTION_TABLE = new HashMap<Integer, String[]>();

    static {
        for (String f : FUNCTIONS) {
            int a = f.indexOf(':');
            int b = f.indexOf(':', a + 1);
            FUNCTION_TABLE.put(Integer.valueOf(Integer.parseInt(f.substring(0, a))),
                    new String[]{f.substring(a + 1, b), f.substring(b + 1)});
        }
    }

    private final Workbook book;
    private byte[] data;
    private final List<String> strings = new ArrayList<String>();
    private final List<int[]> fonts = new ArrayList<int[]>();
    private final Map<Integer, String> formats = new HashMap<Integer, String>();
    private final List<int[]> xfs = new ArrayList<int[]>();
    private final List<String> sheetNames = new ArrayList<String>();
    private final List<int[]> sheetInfo = new ArrayList<int[]>();
    private final List<Boolean> ownBooks = new ArrayList<Boolean>();
    private final List<int[]> externSheets = new ArrayList<int[]>();
    private final int[] palette = new int[56];
    private final Map<Integer, CellStyle> styleCache = new HashMap<Integer, CellStyle>();
    private String pendingFormula;
    // one past the last row record, where every row without one is hidden; -1 where not
    private int unnamed = -1;

    XlsReader(Workbook book) {
        this.book = book;
        System.arraycopy(DEFAULT_PALETTE, 0, palette, 0, 56);
        formats.put(Integer.valueOf(1), "0");
        formats.put(Integer.valueOf(2), "0.00");
        formats.put(Integer.valueOf(3), "#,##0");
        formats.put(Integer.valueOf(4), "#,##0.00");
        formats.put(Integer.valueOf(9), "0%");
        formats.put(Integer.valueOf(10), "0.00%");
        formats.put(Integer.valueOf(11), "0.00E+00");
        formats.put(Integer.valueOf(14), "m/d/yyyy");
        formats.put(Integer.valueOf(15), "d-mmm-yy");
        formats.put(Integer.valueOf(16), "d-mmm");
        formats.put(Integer.valueOf(17), "mmm-yy");
        formats.put(Integer.valueOf(18), "h:mm AM/PM");
        formats.put(Integer.valueOf(19), "h:mm:ss AM/PM");
        formats.put(Integer.valueOf(20), "h:mm");
        formats.put(Integer.valueOf(21), "h:mm:ss");
        formats.put(Integer.valueOf(22), "m/d/yyyy h:mm");
        formats.put(Integer.valueOf(49), "@");
    }

    /// Whether a compound file holds an Excel 97-2003 workbook rather than an encrypted package.
    static boolean isXls(byte[] file) {
        if (file == null || !CompoundFile.hasSignature(file)) {
            return false;
        }
        try {
            Map<String, byte[]> streams = CompoundFile.read(file);
            return streams.containsKey("Workbook") || streams.containsKey("Book");
        } catch (IOException e) {
            return false;
        }
    }

    void read(byte[] file) throws IOException {
        read(file, null);
    }

    /// Reads a workbook, decrypting it with `password` when it is RC4 encrypted.
    void read(byte[] file, String password) throws IOException {
        if (file == null || file.length < 512 || !CompoundFile.hasSignature(file)) {
            throw new IOException("Not an Excel 97-2003 workbook");
        }
        Map<String, byte[]> streams = CompoundFile.read(file);
        data = streams.get("Workbook");
        if (data == null) {
            data = streams.get("Book");
            if (data != null) {
                throw new IOException("Excel 5.0/95 workbooks are not supported; save the file as .xlsx");
            }
            throw new IOException("Not an Excel 97-2003 workbook: it has no Workbook stream");
        }
        decrypt(password);
        readGlobals();
        for (int i = 0; i < sheetNames.size(); i++) {
            int[] info = sheetInfo.get(i);
            if (info[1] != 0) {
                // a chart sheet, a macro sheet or a dialog: nothing a grid shows
                continue;
            }
            Sheet sheet = book.detachedSheet();
            readSheet(sheet, info[0]);
            book.attach(sheet, sheetNames.get(i));
            sheet.fileState = info[2] == 1 ? "hidden" : info[2] == 2 ? "veryHidden" : null;
        }
        if (book.getSheetCount() == 0) {
            book.addSheet("Sheet1");
        }
    }

    /// Decrypts the stream in place when it has a FILEPASS record (MS-XLS 2.2.10): after it,
    /// every record body is RC4 encrypted with the key stream positioned at the body's offset in
    /// the stream, in 1024 byte blocks; the record headers, a few records and the stream
    /// position field of each BoundSheet8 stay plain.
    private void decrypt(String typed) throws IOException {
        // a workbook protected against changes only is encrypted with a password every reader
        // knows, and asks for none
        String password = typed == null ? PackageCrypto.DEFAULT_PASSWORD : typed;
        int pos = 0;
        Rc4Crypto rc4 = null;
        XorObfuscation xor = null;
        while (pos + 4 <= data.length) {
            int type = u16(pos);
            int len = u16(pos + 2);
            int body = pos + 4;
            check(body, len);
            if (rc4 == null && xor == null) {
                if (type == FILEPASS) {
                    try {
                        if (len >= 6 && u16(body) == 0) {
                            // XOR obfuscation: the key, then the password verifier
                            xor = XorObfuscation.open(password, u16(body + 4));
                        } else if (len < 6 || u16(body) != 1) {
                            throw new IOException("The workbook's FILEPASS record is damaged");
                        } else {
                            rc4 = Rc4Crypto.open(data, body + 2, len - 2, password);
                        }
                    } catch (EncryptedFileException e) {
                        if (typed == null && e.isWrongPassword()) {
                            throw new EncryptedFileException("This document is password protected", false); //NOPMD PreserveStackTrace - no password was given, so none was wrong
                        }
                        throw e;
                    }
                } else if (type == 0x0A) {
                    // the end of the globals without a FILEPASS: not encrypted
                    return;
                }
            } else if (type != BOF && type != FILEPASS && type != 0x194 && type != 0x195 && type != 0xE1
                    && type != 0x196 && type != 0x138) {
                int skip = type == 0x85 ? Math.min(4, len) : 0;
                if (xor != null) {
                    xor.decryptExcel(data, body + skip, len - skip, len);
                } else {
                    rc4.decrypt(data, body + skip, len - skip, body + skip, 1024);
                }
            }
            pos = body + len;
        }
    }

    private int u8(int o) {
        return data[o] & 0xFF;
    }

    private int u16(int o) {
        return (data[o] & 0xFF) | ((data[o + 1] & 0xFF) << 8);
    }

    private int s32(int o) {
        return u16(o) | (u16(o + 2) << 16);
    }

    private double f64(int o) {
        long lo = s32(o) & 0xFFFFFFFFL;
        long hi = s32(o + 4) & 0xFFFFFFFFL;
        return Double.longBitsToDouble((hi << 32) | lo);
    }

    private void check(int pos, int len) throws IOException {
        if (pos < 0 || len < 0 || pos + len > data.length) {
            throw new IOException("The workbook is damaged: a record runs past the end of the stream");
        }
    }

    private void readGlobals() throws IOException {
        int pos = 0;
        boolean first = true;
        while (pos + 4 <= data.length) {
            int type = u16(pos);
            int len = u16(pos + 2);
            int body = pos + 4;
            check(body, len);
            if (first) {
                if (type != BOF || len < 4 || u16(body) != 0x600) {
                    throw new IOException("Only Excel 97-2003 (BIFF8) workbooks can be read; save the file as .xlsx");
                }
                first = false;
            }
            switch (type) {
                case FILEPASS:
                    // decrypt() has already turned the rest of the stream into plain records
                    break;
                case 0x22:
                    book.setDate1904(len >= 2 && u16(body) == 1);
                    break;
                case 0x31:
                    readFont(body, len);
                    break;
                case 0x41E:
                    formats.put(Integer.valueOf(u16(body)), unicode(body + 2, true, body + len, null));
                    break;
                case 0xE0:
                    readXf(body, len);
                    break;
                case 0x92:
                    readPalette(body, len);
                    break;
                case 0x85:
                    readBoundSheet(body, len);
                    break;
                case 0x1AE:
                    readSupBook(body, len);
                    break;
                case 0x17:
                    readExternSheet(body, len);
                    break;
                case 0xFC:
                    readSst(pos);
                    break;
                default:
                    break;
            }
            pos = body + len;
            if (type == EOF) {
                return;
            }
        }
    }

    private void readFont(int body, int len) throws IOException {
        if (len < 15) {
            return;
        }
        int height = u16(body);
        int grbit = u16(body + 2);
        int icv = u16(body + 4);
        int weight = u16(body + 6);
        int underline = u8(body + 10);
        int flags = (weight >= 700 ? 1 : 0) | ((grbit & 2) != 0 ? 2 : 0) | (underline != 0 ? 4 : 0)
                | ((grbit & 8) != 0 ? 8 : 0);
        fonts.add(new int[]{flags, height / 20, icv});
    }

    private void readXf(int body, int len) {
        if (len < 20) {
            return;
        }
        int font = u16(body);
        int format = u16(body + 2);
        int align = u8(body + 6);
        long fill = s32(body + 14) & 0xFFFFFFFFL;
        int pattern = (int) ((fill >>> 26) & 0x3F);
        int fore = u16(body + 18) & 0x7F;
        xfs.add(new int[]{font, format, align & 7, (align >> 3) & 1, (align >> 4) & 7, pattern, fore});
    }

    private void readPalette(int body, int len) {
        int n = len >= 2 ? u16(body) : 0;
        for (int i = 0; i < n && i < 56 && body + 2 + i * 4 + 3 <= body + len; i++) {
            int o = body + 2 + i * 4;
            palette[i] = (u8(o) << 16) | (u8(o + 1) << 8) | u8(o + 2);
        }
    }

    private void readBoundSheet(int body, int len) throws IOException {
        if (len < 8) {
            return;
        }
        int offset = s32(body);
        int state = u8(body + 4) & 3;
        int kind = u8(body + 5);
        int cch = u8(body + 6);
        int flags = u8(body + 7);
        sheetNames.add(chars(body + 8, cch, (flags & 1) != 0, body + len));
        sheetInfo.add(new int[]{offset, kind, state});
    }

    // a SUPBOOK record: this workbook itself, or a file its formulas read
    private void readSupBook(int body, int len) {
        ownBooks.add(Boolean.valueOf(len >= 4 && u16(body + 2) == 0x0401));
    }

    private void readExternSheet(int body, int len) {
        int n = len >= 2 ? u16(body) : 0;
        for (int i = 0; i < n && 2 + i * 6 + 6 <= len; i++) {
            int o = body + 2 + i * 6;
            externSheets.add(new int[]{u16(o), (short) u16(o + 2), (short) u16(o + 4)});
        }
    }

    private String chars(int o, int cch, boolean wide, int limit) throws IOException {
        int bytes = wide ? cch * 2 : cch;
        if (o + bytes > limit) {
            throw new IOException("The workbook is damaged: a string runs past its record");
        }
        StringBuilder sb = new StringBuilder(cch);
        for (int i = 0; i < cch; i++) {
            sb.append(wide ? (char) u16(o + i * 2) : (char) u8(o + i));
        }
        return sb.toString();
    }

    /// Reads an XLUnicodeString (two-byte count) or a ShortXLUnicodeString; `end`, when
    /// given, receives the offset just past it.
    private String unicode(int o, boolean longCount, int limit, int[] end) throws IOException {
        check(o, longCount ? 3 : 2);
        int cch = longCount ? u16(o) : u8(o);
        int p = o + (longCount ? 2 : 1);
        boolean wide = (u8(p) & 1) != 0;
        String s = chars(p + 1, cch, wide, limit);
        if (end != null) {
            end[0] = p + 1 + (wide ? cch * 2 : cch);
        }
        return s;
    }

    /// The shared string table, whose strings run on across CONTINUE records; a string that
    /// breaks there restarts its characters with a fresh flag byte.
    private void readSst(int recordPos) throws IOException {
        // gather the record and its continuations, remembering where each one starts
        List<int[]> chunks = new ArrayList<int[]>();
        int pos = recordPos;
        do {
            int len = u16(pos + 2);
            check(pos + 4, len);
            chunks.add(new int[]{pos + 4, pos + 4 + len});
            pos += 4 + len;
        } while (pos + 4 <= data.length && u16(pos) == CONTINUE);
        int[] cur = {0, chunks.get(0)[0] + 8};
        int unique = s32(chunks.get(0)[0] + 4);
        for (int i = 0; i < unique; i++) {
            if (!ensure(chunks, cur, 3)) {
                break;
            }
            int cch = u16(cur[1]);
            int flags = u8(cur[1] + 2);
            cur[1] += 3;
            int runs = 0;
            long ext = 0;
            if ((flags & 8) != 0) {
                ensure(chunks, cur, 2);
                runs = u16(cur[1]);
                cur[1] += 2;
            }
            if ((flags & 4) != 0) {
                ensure(chunks, cur, 4);
                ext = s32(cur[1]) & 0xFFFFFFFFL;
                cur[1] += 4;
            }
            boolean wide = (flags & 1) != 0;
            StringBuilder sb = new StringBuilder(cch);
            int left = cch;
            while (left > 0) {
                if (cur[1] >= chunks.get(cur[0])[1]) {
                    if (cur[0] + 1 >= chunks.size()) {
                        throw new IOException("The workbook is damaged: its string table is cut short");
                    }
                    cur[0]++;
                    cur[1] = chunks.get(cur[0])[0];
                    wide = (u8(cur[1]) & 1) != 0;
                    cur[1]++;
                }
                int end = chunks.get(cur[0])[1];
                while (left > 0 && cur[1] + (wide ? 2 : 1) <= end) {
                    sb.append(wide ? (char) u16(cur[1]) : (char) u8(cur[1]));
                    cur[1] += wide ? 2 : 1;
                    left--;
                }
                if (left > 0 && cur[1] < end) {
                    throw new IOException("The workbook is damaged: a string breaks inside a character");
                }
            }
            skip(chunks, cur, runs * 4L + ext);
            strings.add(sb.toString());
        }
    }

    private boolean ensure(List<int[]> chunks, int[] cur, int need) {
        while (cur[1] + need > chunks.get(cur[0])[1]) {
            if (cur[1] < chunks.get(cur[0])[1] || cur[0] + 1 >= chunks.size()) {
                return cur[1] + need <= chunks.get(cur[0])[1];
            }
            cur[0]++;
            cur[1] = chunks.get(cur[0])[0];
        }
        return true;
    }

    private void skip(List<int[]> chunks, int[] cur, long count) {
        long left = count;
        while (left > 0) {
            int end = chunks.get(cur[0])[1];
            int room = end - cur[1];
            if (left <= room) {
                cur[1] += (int) left;
                return;
            }
            left -= room;
            if (cur[0] + 1 >= chunks.size()) {
                cur[1] = end;
                return;
            }
            cur[0]++;
            cur[1] = chunks.get(cur[0])[0];
        }
    }

    private void readSheet(Sheet sheet, int start) throws IOException {
        unnamed = -1;
        check(start, 4);
        if (u16(start) != BOF) {
            throw new IOException("The workbook is damaged: a sheet does not start where it is said to");
        }
        int pos = start;
        int depth = 0;
        int[] pendingString = null;
        while (pos + 4 <= data.length) {
            int type = u16(pos);
            int len = u16(pos + 2);
            int body = pos + 4;
            check(body, len);
            pos = body + len;
            if (type == BOF) {
                depth++;
                continue;
            }
            if (type == EOF) {
                depth--;
                if (depth <= 0) {
                    if (pendingString != null) {
                        // the last cell, its text left out
                        loadPending(sheet, pendingString, "", false);
                    }
                    if (unnamed >= 0) {
                        sheet.loadHidden(true, unnamed, Node.MAX_ROW);
                    }
                    return;
                }
                continue;
            }
            if (depth > 1) {
                // an embedded chart's substream
                continue;
            }
            if (pendingString != null && type != 0x4BC && type != 0x221 && type != 0x236) {
                // (a shared or array formula, or a data table, comes between the two)
                // a formula whose value is text: the STRING record after it holds that text
                // with no STRING record (some writers leave the value out) it is recalculated
                boolean known = type == 0x207;
                String s = known ? unicode(body, true, body + len, null) : "";
                loadPending(sheet, pendingString, s, known);
                pendingString = null;
                if (type == 0x207) {
                    continue;
                }
            }
            switch (type) {
                case 0xFD:
                    if (len >= 10) {
                        int isst = s32(body + 6);
                        put(sheet, body, isst >= 0 && isst < strings.size() ? strings.get(isst) : "");
                    }
                    break;
                case 0x204:
                    if (len >= 8) {
                        put(sheet, body, unicode(body + 6, true, body + len, null));
                    }
                    break;
                case 0x203:
                    if (len >= 14) {
                        put(sheet, body, Double.valueOf(f64(body + 6)));
                    }
                    break;
                case 0x27E:
                    if (len >= 10) {
                        put(sheet, body, Double.valueOf(rk(s32(body + 6))));
                    }
                    break;
                case 0xBD:
                    readMulRk(sheet, body, len);
                    break;
                case 0x205:
                    if (len >= 8) {
                        int v = u8(body + 6);
                        put(sheet, body, u8(body + 7) != 0 ? (Object) error(v) : Boolean.valueOf(v != 0));
                    }
                    break;
                case 0x201:
                    if (len >= 6) {
                        style(sheet, u16(body), u16(body + 2), u16(body + 4));
                    }
                    break;
                case 0xBE:
                    for (int c = 0; 4 + c * 2 + 2 <= len - 2; c++) {
                        style(sheet, u16(body), u16(body + 2) + c, u16(body + 4 + c * 2));
                    }
                    break;
                case 0x06:
                    pendingString = readFormula(sheet, body, len);
                    break;
                case 0xE5:
                    readMerges(sheet, body, len);
                    break;
                case 0x7D:
                    readColInfo(sheet, body, len);
                    break;
                case 0x225:
                    // the default row: hidden, it hides each row with no record of its own
                    unnamed = len >= 4 && (u16(body) & 2) != 0 ? 0 : -1;
                    break;
                case 0x208:
                    readRow(sheet, body, len);
                    break;
                default:
                    break;
            }
        }
    }

    private static double rk(int v) {
        double d;
        if ((v & 2) != 0) {
            d = v >> 2;
        } else {
            d = Double.longBitsToDouble(((long) (v & 0xFFFFFFFC)) << 32);
        }
        return (v & 1) != 0 ? d / 100 : d;
    }

    private static CellError error(int code) {
        switch (code) {
            case 0x00:
                return CellError.NULL;
            case 0x07:
                return CellError.DIV0;
            case 0x17:
                return CellError.REF;
            case 0x1D:
                return CellError.NAME;
            case 0x24:
                return CellError.NUM;
            case 0x2A:
                return CellError.NA;
            default:
                return CellError.VALUE;
        }
    }

    private void put(Sheet sheet, int body, Object value) {
        int row = u16(body);
        int col = u16(body + 2);
        if (!inside(row, col)) {
            return;
        }
        sheet.setCellValue(row, col, value);
        style(sheet, row, col, u16(body + 4));
    }

    private static boolean inside(int row, int col) {
        return row <= Node.MAX_ROW && col <= Node.MAX_COL;
    }

    private void loadPending(Sheet sheet, int[] at, String text, boolean known) {
        if (pendingFormula == null) {
            sheet.setCellValue(at[0], at[1], text);
        } else {
            sheet.loadFormula(at[0], at[1], pendingFormula, false, text, known, false);
        }
    }

    private void readMulRk(Sheet sheet, int body, int len) {
        if (len < 6) {
            return;
        }
        int row = u16(body);
        int first = u16(body + 2);
        int n = (len - 6) / 6;
        for (int i = 0; i < n; i++) {
            int o = body + 4 + i * 6;
            int col = first + i;
            if (inside(row, col)) {
                sheet.setCellValue(row, col, Double.valueOf(rk(s32(o + 2))));
                style(sheet, row, col, u16(o));
            }
        }
    }

    private void style(Sheet sheet, int row, int col, int ixfe) {
        if (ixfe < 0 || ixfe >= xfs.size() || !inside(row, col)) {
            return;
        }
        int[] xf = xfs.get(ixfe);
        String fmt = formats.get(Integer.valueOf(xf[1]));
        if (fmt == null) {
            // a built-in one, which a file need not spell out
            fmt = CellFormat.builtin(xf[1]);
        }
        if (fmt != null && !"General".equalsIgnoreCase(fmt)) {
            sheet.setCellFormat(row, col, fmt);
        }
        CellStyle s = cellStyle(ixfe, xf);
        if (s != null) {
            sheet.setCellStyle(row, col, s);
        }
    }

    private CellStyle cellStyle(int ixfe, int[] xf) {
        Integer key = Integer.valueOf(ixfe);
        if (styleCache.containsKey(key)) {
            return styleCache.get(key);
        }
        CellStyle s = CellStyle.DEFAULT;
        int fi = xf[0] >= 4 ? xf[0] - 1 : xf[0];
        if (fi >= 0 && fi < fonts.size()) {
            int[] f = fonts.get(fi);
            s = s.withBold((f[0] & 1) != 0).withItalic((f[0] & 2) != 0).withUnderline((f[0] & 4) != 0)
                    .withStrikethrough((f[0] & 8) != 0);
            int color = color(f[2]);
            if (color != CellStyle.NO_COLOR && color != 0) {
                s = s.withTextColor(color);
            }
        }
        if (xf[2] >= 1 && xf[2] <= 3) {
            s = s.withAlignment(xf[2]);
        }
        if (xf[3] != 0) {
            s = s.withWrap(true);
        }
        if (xf[4] == 0) {
            s = s.withVerticalAlignment(CellStyle.VALIGN_TOP);
        } else if (xf[4] == 1) {
            s = s.withVerticalAlignment(CellStyle.VALIGN_MIDDLE);
        }
        if (xf[5] == 1) {
            int fill = color(xf[6]);
            if (fill != CellStyle.NO_COLOR) {
                s = s.withFillColor(fill);
            }
        }
        CellStyle out = s.equals(CellStyle.DEFAULT) ? null : s;
        styleCache.put(key, out);
        return out;
    }

    private int color(int icv) {
        if (icv >= 8 && icv < 64) {
            return palette[icv - 8];
        }
        if (icv >= 0 && icv < 8) {
            return DEFAULT_PALETTE[icv];
        }
        return CellStyle.NO_COLOR;
    }

    private void readMerges(Sheet sheet, int body, int len) {
        int n = len >= 2 ? u16(body) : 0;
        for (int i = 0; i < n && 2 + i * 8 + 8 <= len; i++) {
            int o = body + 2 + i * 8;
            int r1 = u16(o);
            int r2 = u16(o + 2);
            int c1 = u16(o + 4);
            int c2 = u16(o + 6);
            if (inside(r2, c2) && r1 <= r2 && c1 <= c2) {
                sheet.loadMergedRegion(r1, c1, r2, c2);
            }
        }
    }

    private void readColInfo(Sheet sheet, int body, int len) {
        if (len < 10) {
            return;
        }
        int first = u16(body);
        int last = Math.min(u16(body + 2), Math.min(first + 1024, Node.MAX_COL));
        double width = u16(body + 4) / 256.0;
        boolean hidden = (u16(body + 8) & 1) != 0;
        for (int c = first; c <= last; c++) {
            if (width > 0) {
                sheet.setColumnWidth(c, width);
            }
            if (hidden) {
                sheet.setColumnHidden(c, true);
            }
        }
    }

    private void readRow(Sheet sheet, int body, int len) {
        if (len < 16) {
            return;
        }
        int row = u16(body);
        if (row > Node.MAX_ROW) {
            return;
        }
        if (unnamed >= 0) {
            sheet.loadHidden(true, unnamed, row - 1);
            unnamed = Math.max(unnamed, row + 1);
        }
        int height = u16(body + 6) & 0x7FFF;
        int flags = u16(body + 12);
        if ((flags & 0x40) != 0 && height > 0) {
            sheet.setRowHeight(row, height / 20.0);
        }
        if ((flags & 0x20) != 0) {
            sheet.setRowHidden(row, true);
        }
    }

    /// Reads a FORMULA record. Returns the cell when its value is a string, which the next
    /// record (STRING) holds.
    private int[] readFormula(Sheet sheet, int body, int len) throws IOException {
        if (len < 22) {
            return null;
        }
        int row = u16(body);
        int col = u16(body + 2);
        if (!inside(row, col)) {
            return null;
        }
        Object cached;
        boolean stringResult = false;
        boolean known = true;
        if (u16(body + 12) == 0xFFFF) {
            int kind = u8(body + 6);
            if (kind == 0) {
                cached = "";
                stringResult = true;
            } else if (kind == 1) {
                cached = Boolean.valueOf(u8(body + 8) != 0);
            } else if (kind == 2) {
                cached = error(u8(body + 8));
            } else {
                // an empty value, as writers that compute nothing leave it: recalculated
                cached = "";
                known = false;
            }
        } else {
            cached = Double.valueOf(f64(body + 6));
        }
        int cce = u16(body + 20);
        String text = cce > 0 && 22 + cce <= len ? formula(body + 22, cce) : null;
        style(sheet, row, col, u16(body + 4));
        if (text == null) {
            // a shared or array formula, or a token outside what is read: the value stays
            if (stringResult) {
                pendingFormula = null;
                return new int[]{row, col};
            }
            sheet.setCellValue(row, col, cached);
            return null;
        }
        if (stringResult) {
            pendingFormula = text;
            return new int[]{row, col};
        }
        sheet.loadFormula(row, col, text, false, cached, known, false);
        return null;
    }

    /// Turns parsed-expression tokens into formula text, or null for a token not read.
    String formula(int start, int cce) {
        Operands stack = new Operands();
        int p = start;
        int end = start + cce;
        try {
            while (p < end) {
                int ptg = u8(p++);
                int base = ptg < 0x20 ? ptg : (ptg & 0x1F) | 0x20;
                if (ptg >= 0x03 && ptg <= 0x11) {
                    int binds = BINDS[ptg - 3];
                    String b = stack.pop(binds + 1);
                    String a = stack.pop(binds);
                    stack.add(a + BINARY[ptg - 3] + b, binds);
                    continue;
                }
                switch (base) {
                    case 0x12:
                        stack.add("+" + stack.pop(SIGN), SIGN);
                        break;
                    case 0x13:
                        stack.add("-" + stack.pop(SIGN), SIGN);
                        break;
                    case 0x14:
                        stack.add(stack.pop(PERCENT) + "%", PERCENT);
                        break;
                    case 0x15:
                        stack.add("(" + stack.pop(0) + ")");
                        break;
                    case 0x16:
                        stack.add("");
                        break;
                    case 0x17: {
                        int cch = u8(p);
                        boolean wide = (u8(p + 1) & 1) != 0;
                        String s = chars(p + 2, cch, wide, end);
                        p += 2 + (wide ? cch * 2 : cch);
                        stack.add(quote(s));
                        break;
                    }
                    case 0x19:
                        p = attr(p, stack);
                        break;
                    case 0x1C:
                        stack.add(error(u8(p++)).toString());
                        break;
                    case 0x1D:
                        stack.add(u8(p++) != 0 ? "TRUE" : "FALSE");
                        break;
                    case 0x1E:
                        stack.add(String.valueOf(u16(p)));
                        p += 2;
                        break;
                    case 0x1F:
                        stack.add(number(f64(p)), f64(p) < 0 ? SIGN : ATOM);
                        p += 8;
                        break;
                    case 0x21: {
                        String[] f = FUNCTION_TABLE.get(Integer.valueOf(u16(p)));
                        p += 2;
                        if (f == null || "-1".equals(f[1])) {
                            return null;
                        }
                        stack.add(call(f[0], Integer.parseInt(f[1]), stack));
                        break;
                    }
                    case 0x22: {
                        int argc = u8(p) & 0x7F;
                        String[] f = FUNCTION_TABLE.get(Integer.valueOf(u16(p + 1) & 0x7FFF));
                        p += 3;
                        if (f == null) {
                            return null;
                        }
                        stack.add(call(f[0], argc, stack));
                        break;
                    }
                    case 0x24:
                        stack.add(cell(u16(p), u16(p + 2)));
                        p += 4;
                        break;
                    case 0x25:
                        stack.add(cell(u16(p), u16(p + 4)) + ":" + cell(u16(p + 2), u16(p + 6)));
                        p += 8;
                        break;
                    case 0x26:
                    case 0x27:
                        p += 6;
                        break;
                    case 0x29:
                        p += 2;
                        break;
                    case 0x2A:
                        stack.add("#REF!");
                        p += 4;
                        break;
                    case 0x2B:
                        stack.add("#REF!");
                        p += 8;
                        break;
                    case 0x3A: {
                        String sh = sheetRef(u16(p));
                        if (sh == null) {
                            return null;
                        }
                        stack.add(sh + cell(u16(p + 2), u16(p + 4)));
                        p += 6;
                        break;
                    }
                    case 0x3B: {
                        String sh = sheetRef(u16(p));
                        if (sh == null) {
                            return null;
                        }
                        stack.add(sh + cell(u16(p + 2), u16(p + 6)) + ":" + cell(u16(p + 4), u16(p + 8)));
                        p += 10;
                        break;
                    }
                    case 0x3C:
                        stack.add("#REF!");
                        p += 6;
                        break;
                    case 0x3D:
                        stack.add("#REF!");
                        p += 10;
                        break;
                    default:
                        // shared formulas, names, array constants: kept as the stored value
                        return null;
                }
            }
        } catch (IOException e) {
            return null;
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
        return stack.size() == 1 ? stack.pop(0) : null;
    }

    private int attr(int p, Operands stack) {
        int kind = u8(p);
        if ((kind & 0x04) != 0) {
            // CHOOSE's jump table
            return p + 3 + 2 * (u16(p + 1) + 1);
        }
        if ((kind & 0x10) != 0) {
            stack.add("SUM(" + stack.popArgument() + ")");
        }
        return p + 3;
    }

    private static String call(String name, int argc, Operands stack) {
        String[] args = new String[argc];
        for (int i = argc - 1; i >= 0; i--) {
            args[i] = stack.popArgument();
        }
        StringBuilder sb = new StringBuilder(name).append('(');
        for (int i = 0; i < argc; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(args[i]);
        }
        return sb.append(')').toString();
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                sb.append('"');
            }
            sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static String number(double d) {
        if (d == Math.floor(d) && Math.abs(d) < 1e15) {
            return String.valueOf((long) d);
        }
        return String.valueOf(d);
    }

    private static String cell(int row, int colField) {
        boolean colRel = (colField & 0x4000) != 0;
        boolean rowRel = (colField & 0x8000) != 0;
        int col = colField & 0xFF;
        String a = Sheet.formatAddress(row, col, false);
        int split = 0;
        while (split < a.length() && a.charAt(split) >= 'A' && a.charAt(split) <= 'Z') {
            split++;
        }
        return (colRel ? "" : "$") + a.substring(0, split) + (rowRel ? "" : "$") + a.substring(split);
    }

    private String sheetRef(int ixti) {
        if (ixti >= externSheets.size()) {
            return null;
        }
        int[] ref = externSheets.get(ixti);
        // a sheet of another file, or a run of sheets, is not the sheet here with that number: the
        // cell keeps the value the file has for it. A file with no such record names its own sheets
        boolean own = ownBooks.isEmpty() || ref[0] < ownBooks.size() && ownBooks.get(ref[0]).booleanValue();
        int tab = ref[1];
        if (!own || ref[2] != tab || tab < 0 || tab >= sheetNames.size()) {
            return null;
        }
        String name = sheetNames.get(tab);
        boolean plain = name.length() > 0;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) {
                plain = false;
            }
        }
        if (plain && name.charAt(0) >= '0' && name.charAt(0) <= '9') {
            plain = false;
        }
        if (plain) {
            return name + "!";
        }
        StringBuilder sb = new StringBuilder("'");
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) == '\'') {
                sb.append('\'');
            }
            sb.append(name.charAt(i));
        }
        return sb.append("'!").toString();
    }
}
