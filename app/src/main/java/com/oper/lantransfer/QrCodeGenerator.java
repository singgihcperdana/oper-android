package com.oper.lantransfer;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Pure Java ISO/IEC 18004 QR Code generator (Byte mode, ECC Level L, Versions 1-5).
 */
public final class QrCodeGenerator {

    private static final int[] DATA_CODEWORDS_L = {0, 19, 34, 55, 80, 108};
    private static final int[] EC_CODEWORDS_L = {0, 7, 10, 15, 20, 26};
    private static final int[] ALIGNMENT_POS = {0, 0, 18, 22, 26, 30};

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11D;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private QrCodeGenerator() {
    }

    public static Bitmap toBitmap(String text, int pixelSize) {
        boolean[][] matrix = encode(text);
        int modules = matrix.length;
        int quiet = 2;
        int total = modules + quiet * 2;
        int scale = Math.max(1, pixelSize / total);
        int bmpSize = total * scale;

        Bitmap bitmap = Bitmap.createBitmap(bmpSize, bmpSize, Bitmap.Config.ARGB_8888);
        int dark = Color.parseColor(OperConstants.QR_DARK_HEX);
        int light = Color.WHITE;

        int[] pixels = new int[bmpSize * bmpSize];
        Arrays.fill(pixels, light);

        for (int r = 0; r < modules; r++) {
            for (int c = 0; c < modules; c++) {
                if (matrix[r][c]) {
                    int startY = (r + quiet) * scale;
                    int startX = (c + quiet) * scale;
                    for (int dy = 0; dy < scale; dy++) {
                        int rowOffset = (startY + dy) * bmpSize + startX;
                        Arrays.fill(pixels, rowOffset, rowOffset + scale, dark);
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, bmpSize, 0, 0, bmpSize, bmpSize);
        return bitmap;
    }

    public static boolean[][] encode(String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version = selectVersion(payload.length);
        int dataCodewords = DATA_CODEWORDS_L[version];
        int ecCodewords = EC_CODEWORDS_L[version];

        int[] data = buildDataCodewords(payload, dataCodewords);
        int[] ec = computeReedSolomon(data, ecCodewords);

        int[] allCodewords = new int[data.length + ec.length];
        System.arraycopy(data, 0, allCodewords, 0, data.length);
        System.arraycopy(ec, 0, allCodewords, data.length, ec.length);

        int size = 17 + version * 4;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFunctionPatterns(version, modules, isFunction);
        drawCodewords(allCodewords, modules, isFunction);

        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestMatrix = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyMatrix(modules);
            applyMask(candidate, isFunction, mask);
            drawFormatBits(candidate, mask);
            int penalty = computePenalty(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMatrix = candidate;
            }
        }
        return bestMatrix != null ? bestMatrix : modules;
    }

    private static int selectVersion(int byteLength) {
        for (int v = 1; v <= 5; v++) {
            int capacityBytes = DATA_CODEWORDS_L[v] - 2;
            if (byteLength <= capacityBytes) {
                return v;
            }
        }
        throw new IllegalArgumentException("Input too long for QR Version 1-5: " + byteLength);
    }

    private static int[] buildDataCodewords(byte[] payload, int dataCodewords) {
        int totalBits = dataCodewords * 8;
        int[] bits = new int[totalBits];
        int bitPos = 0;

        bitPos = appendBits(bits, bitPos, 0b0100, 4);
        bitPos = appendBits(bits, bitPos, payload.length, 8);
        for (byte b : payload) {
            bitPos = appendBits(bits, bitPos, b & 0xFF, 8);
        }
        int terminatorLen = Math.min(4, totalBits - bitPos);
        bitPos += terminatorLen;
        while (bitPos % 8 != 0) {
            bitPos++;
        }

        int[] codewords = new int[dataCodewords];
        for (int i = 0; i < dataCodewords; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | bits[i * 8 + b];
            }
            codewords[i] = val;
        }

        int byteIndex = (bitPos + 7) / 8;
        boolean toggle = true;
        for (int i = byteIndex; i < dataCodewords; i++) {
            codewords[i] = toggle ? 0xEC : 0x11;
            toggle = !toggle;
        }
        return codewords;
    }

    private static int appendBits(int[] bits, int pos, int value, int length) {
        for (int i = length - 1; i >= 0; i--) {
            bits[pos++] = (value >>> i) & 1;
        }
        return pos;
    }

    private static int[] computeReedSolomon(int[] data, int ecCount) {
        int[] gen = new int[ecCount + 1];
        gen[0] = 1;
        for (int i = 0; i < ecCount; i++) {
            int factor = GF_EXP[i];
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j] ^ gfMul(gen[j - 1], factor);
            }
        }

        int[] rem = new int[ecCount];
        for (int d : data) {
            int factor = d ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecCount - 1);
            rem[ecCount - 1] = 0;
            for (int j = 0; j < ecCount; j++) {
                rem[j] ^= gfMul(gen[j + 1], factor);
            }
        }
        return rem;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static void drawFunctionPatterns(int version, boolean[][] modules, boolean[][] isFunction) {
        int size = modules.length;
        for (int i = 0; i < size; i++) {
            boolean dark = (i % 2) == 0;
            setFunctionModule(modules, isFunction, 6, i, dark);
            setFunctionModule(modules, isFunction, i, 6, dark);
        }
        drawFinderPattern(modules, isFunction, 0, 0);
        drawFinderPattern(modules, isFunction, 0, size - 7);
        drawFinderPattern(modules, isFunction, size - 7, 0);
        if (version >= 2) {
            int pos = ALIGNMENT_POS[version];
            drawAlignmentPattern(modules, isFunction, pos, pos);
        }
        for (int i = 0; i < 9; i++) {
            if (i != 6) {
                isFunction[8][i] = true;
                isFunction[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            isFunction[8][i] = true;
            isFunction[i][8] = true;
        }
        setFunctionModule(modules, isFunction, size - 8, 8, true);
    }

    private static void drawFinderPattern(boolean[][] modules, boolean[][] isFunction, int top, int left) {
        int size = modules.length;
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int r = top + dr;
                int c = left + dc;
                if (r < 0 || c < 0 || r >= size || c >= size) {
                    continue;
                }
                int dist = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
                boolean dark = dist != 2 && dist != 4;
                setFunctionModule(modules, isFunction, r, c, dark);
            }
        }
    }

    private static void drawAlignmentPattern(boolean[][] modules, boolean[][] isFunction, int centerRow, int centerCol) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int dist = Math.max(Math.abs(dr), Math.abs(dc));
                setFunctionModule(modules, isFunction, centerRow + dr, centerCol + dc, dist != 1);
            }
        }
    }

    private static void setFunctionModule(boolean[][] modules, boolean[][] isFunction, int r, int c, boolean dark) {
        modules[r][c] = dark;
        isFunction[r][c] = true;
    }

    private static void drawCodewords(int[] codewords, boolean[][] modules, boolean[][] isFunction) {
        int size = modules.length;
        int bitIdx = 0;
        int totalBits = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int col = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int row = upward ? (size - 1 - vert) : vert;
                    if (!isFunction[row][col] && bitIdx < totalBits) {
                        int cw = codewords[bitIdx >>> 3];
                        boolean bit = ((cw >>> (7 - (bitIdx & 7))) & 1) != 0;
                        modules[row][col] = bit;
                        bitIdx++;
                    }
                }
            }
        }
    }

    private static void applyMask(boolean[][] modules, boolean[][] isFunction, int mask) {
        int size = modules.length;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (isFunction[r][c]) {
                    continue;
                }
                boolean invert;
                switch (mask) {
                    case 0: invert = (r + c) % 2 == 0; break;
                    case 1: invert = r % 2 == 0; break;
                    case 2: invert = c % 3 == 0; break;
                    case 3: invert = (r + c) % 3 == 0; break;
                    case 4: invert = (r / 2 + c / 3) % 2 == 0; break;
                    case 5: invert = (r * c) % 2 + (r * c) % 3 == 0; break;
                    case 6: invert = ((r * c) % 2 + (r * c) % 3) % 2 == 0; break;
                    case 7: invert = ((r + c) % 2 + (r * c) % 3) % 2 == 0; break;
                    default: invert = false; break;
                }
                if (invert) {
                    modules[r][c] = !modules[r][c];
                }
            }
        }
    }

    private static void drawFormatBits(boolean[][] modules, int mask) {
        int size = modules.length;
        int data = (0b01 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) {
            modules[8][i] = ((bits >>> (14 - i)) & 1) != 0;
        }
        modules[8][7] = ((bits >>> 8) & 1) != 0;
        modules[8][8] = ((bits >>> 7) & 1) != 0;
        modules[7][8] = ((bits >>> 6) & 1) != 0;
        for (int i = 0; i <= 5; i++) {
            modules[5 - i][8] = ((bits >>> (5 - i)) & 1) != 0;
        }
        for (int i = 0; i <= 6; i++) {
            modules[size - 1 - i][8] = ((bits >>> (14 - i)) & 1) != 0;
        }
        for (int i = 0; i <= 7; i++) {
            modules[8][size - 8 + i] = ((bits >>> (7 - i)) & 1) != 0;
        }
    }

    private static int computePenalty(boolean[][] modules) {
        int size = modules.length;
        int penalty = 0;
        for (int r = 0; r < size; r++) {
            int runLen = 1;
            for (int c = 1; c < size; c++) {
                if (modules[r][c] == modules[r][c - 1]) {
                    runLen++;
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5);
                    runLen = 1;
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5);
        }
        for (int c = 0; c < size; c++) {
            int runLen = 1;
            for (int r = 1; r < size; r++) {
                if (modules[r][c] == modules[r - 1][c]) {
                    runLen++;
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5);
                    runLen = 1;
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5);
        }
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean color = modules[r][c];
                if (color == modules[r][c + 1] && color == modules[r + 1][c] && color == modules[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }
        return penalty;
    }

    private static boolean[][] copyMatrix(boolean[][] src) {
        boolean[][] copy = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            copy[i] = Arrays.copyOf(src[i], src[i].length);
        }
        return copy;
    }
}
