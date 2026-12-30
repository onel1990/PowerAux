import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Repacks an aapt2 link output plus a classes.dex into a signed-ready APK with
 * resources.arsc stored uncompressed and 4-byte aligned (required by targetSdk 30+).
 *
 * usage: java ApkPack base.apk classes.dex out.apk
 */
public final class ApkPack {

    private static final int SIG_LOCAL = 0x04034b50;
    private static final int SIG_CENTRAL = 0x02014b50;
    private static final int SIG_EOCD = 0x06054b50;
    private static final int DOS_TIME = 0;
    private static final int DOS_DATE = ((2026 - 1980) << 9) | (1 << 5) | 1;

    private static final class Entry {
        String name;
        byte[] raw;
        byte[] data;
        int method;
        long crc;
        int offset;
        byte[] extra;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: ApkPack base.apk classes.dex out.apk");
            System.exit(2);
        }
        List<Entry> entries = new ArrayList<>();

        ZipFile zf = new ZipFile(args[0]);
        try {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.isDirectory()) continue;
                String name = ze.getName();
                if (name.startsWith("META-INF/")) continue;
                Entry e = new Entry();
                e.name = name;
                e.raw = readAll(zf.getInputStream(ze));
                entries.add(e);
            }
        } finally {
            zf.close();
        }

        Entry dex = new Entry();
        dex.name = "classes.dex";
        dex.raw = readAll(new FileInputStream(args[1]));
        entries.add(dex);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CRC32 crc = new CRC32();
        List<Entry> written = new ArrayList<>();

        for (Entry e : entries) {
            byte[] nameBytes = e.name.getBytes("UTF-8");
            boolean store = e.name.equals("resources.arsc");
            e.method = store ? 0 : 8;
            crc.reset();
            crc.update(e.raw);
            e.crc = crc.getValue();
            if (store) {
                e.data = e.raw;
                e.extra = new byte[0];
                int base = out.size() + 30 + nameBytes.length;
                int pad = (4 - (base % 4)) % 4;
                if (pad > 0) {
                    e.extra = new byte[4 + pad];
                    e.extra[0] = (byte) 0x35;
                    e.extra[1] = (byte) 0xD9;
                    e.extra[2] = (byte) (pad & 0xFF);
                    e.extra[3] = (byte) ((pad >> 8) & 0xFF);
                }
            } else {
                e.data = deflate(e.raw);
                e.extra = new byte[0];
            }
            e.offset = out.size();
            writeLE32(out, SIG_LOCAL);
            writeLE16(out, 20);
            writeLE16(out, 0x0800);
            writeLE16(out, e.method);
            writeLE16(out, DOS_TIME);
            writeLE16(out, DOS_DATE);
            writeLE32(out, (int) e.crc);
            writeLE32(out, e.data.length);
            writeLE32(out, e.raw.length);
            writeLE16(out, nameBytes.length);
            writeLE16(out, e.extra.length);
            out.write(nameBytes);
            out.write(e.extra);
            out.write(e.data);
            written.add(e);
        }

        int cdOffset = out.size();
        for (Entry e : written) {
            byte[] nameBytes = e.name.getBytes("UTF-8");
            writeLE32(out, SIG_CENTRAL);
            writeLE16(out, 20);
            writeLE16(out, 20);
            writeLE16(out, 0x0800);
            writeLE16(out, e.method);
            writeLE16(out, DOS_TIME);
            writeLE16(out, DOS_DATE);
            writeLE32(out, (int) e.crc);
            writeLE32(out, e.data.length);
            writeLE32(out, e.raw.length);
            writeLE16(out, nameBytes.length);
            writeLE16(out, e.extra.length);
            writeLE16(out, 0);
            writeLE16(out, 0);
            writeLE16(out, 0);
            writeLE32(out, 0);
            writeLE32(out, e.offset);
            out.write(nameBytes);
            out.write(e.extra);
        }
        int cdSize = out.size() - cdOffset;

        writeLE32(out, SIG_EOCD);
        writeLE16(out, 0);
        writeLE16(out, 0);
        writeLE16(out, written.size());
        writeLE16(out, written.size());
        writeLE32(out, cdSize);
        writeLE32(out, cdOffset);
        writeLE16(out, 0);

        FileOutputStream fos = new FileOutputStream(args[2]);
        try {
            out.writeTo(fos);
        } finally {
            fos.close();
        }
        System.out.println("ApkPack: wrote " + args[2] + " (" + out.size() + " bytes, "
                + written.size() + " entries)");
    }

    private static byte[] deflate(byte[] in) {
        Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        d.setInput(in);
        d.finish();
        ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(64, in.length / 2));
        byte[] buf = new byte[8192];
        while (!d.finished()) {
            int n = d.deflate(buf);
            if (n > 0) bos.write(buf, 0, n);
        }
        d.end();
        return bos.toByteArray();
    }

    private static void writeLE16(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF);
        o.write((v >> 8) & 0xFF);
    }

    private static void writeLE32(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 24) & 0xFF);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }
}
