package io.github.focus098xdd.luna.maps;

import java.io.IOException;

/** Reads Protocol Buffers, which OpenStreetMap's files and tiles are made of: {@code while (next()) switch (field) …}. */
final class Proto {
    final byte[] data;
    int at;
    final int end;
    /** The field just reached; one of its readers, or {@link #skip}, must follow. */
    int field;
    private int wire;

    Proto(byte[] data, int at, int end) {
        this.data = data;
        this.at = at;
        this.end = end;
    }

    boolean next() throws IOException {
        if (at >= end) return false;
        int key = (int) varint();
        field = key >>> 3;
        wire = key & 7;
        return true;
    }

    boolean hasMore() {
        return at < end;
    }

    long varint() throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (at >= end) throw new IOException("Cut off");
            byte next = data[at++];
            value |= (long) (next & 0x7F) << shift;
            if (next >= 0) return value;
        }
        throw new IOException("Not a number");
    }

    /** A number that may be negative. */
    long signed() throws IOException {
        long value = varint();
        return value >>> 1 ^ -(value & 1);
    }

    /** A field with a length: a message, packed numbers or bytes. */
    Proto inside() throws IOException {
        long length = varint();
        if (wire != 2 || length < 0 || length > end - at) throw new IOException("Cut off");
        Proto inside = new Proto(data, at, at + (int) length);
        at += (int) length;
        return inside;
    }

    String text() throws IOException {
        Proto bytes = inside();
        return new String(data, bytes.at, bytes.end - bytes.at, java.nio.charset.StandardCharsets.UTF_8);
    }

    void skip() throws IOException {
        if (wire == 0) varint();
        else if (wire == 2) inside();
        else if (wire == 1 || wire == 5) at += wire == 1 ? 8 : 4;
        else throw new IOException("Unknown field");
        if (at > end) throw new IOException("Cut off");
    }
}
