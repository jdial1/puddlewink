package app.puddlewink;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class Fetcher {
    private Fetcher() {
    }

    interface Listener {
        boolean progress(long done, long total);
    }

    static final class HttpError extends IOException {
        public final int code;

        HttpError(int code) {
            super("The server answered with code " + code);
            this.code = code;
        }
    }

    static boolean fetch(String address, File part, Listener listener) throws IOException {
        boolean retried = false;
        while (true) {
            long existing = part.exists() ? part.length() : 0;
            HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "Puddlewink (Android)");
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (existing > 0) {
                conn.setRequestProperty("Range", "bytes=" + existing + "-");
            }
            try {
                int code = conn.getResponseCode();
                long total = -1;
                long done;
                OutputStream out;
                if (code == HttpURLConnection.HTTP_PARTIAL) {
                    long[] range = parseContentRange(conn.getHeaderField("Content-Range"), existing);
                    if (range != null && range[0] == existing) {
                        total = range[1];
                        done = existing;
                        out = new FileOutputStream(part, true);
                    } else {
                        conn.disconnect();
                        part.delete();
                        if (retried) {
                            throw new HttpError(code);
                        }
                        retried = true;
                        continue;
                    }
                } else if (code == HttpURLConnection.HTTP_OK) {
                    total = conn.getContentLengthLong() < 0 ? -1 : conn.getContentLengthLong();
                    done = 0;
                    out = new FileOutputStream(part, false);
                } else if (code == 416 && existing > 0) {
                    conn.disconnect();
                    part.delete();
                    if (retried) {
                        throw new HttpError(code);
                    }
                    retried = true;
                    continue;
                } else {
                    throw new HttpError(code);
                }

                InputStream in = conn.getInputStream();
                byte[] buffer = new byte[65536];
                try {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        done += read;
                        if (!listener.progress(done, total)) {
                            return false;
                        }
                    }
                } finally {
                    in.close();
                    out.close();
                }
                if (total >= 0 && done < total) {
                    throw new IOException("The connection ended too early");
                }
                return true;
            } finally {
                conn.disconnect();
            }
        }
    }

    private static long[] parseContentRange(String header, long existing) {
        if (header == null) {
            return null;
        }
        int space = header.indexOf(' ');
        if (space < 0) {
            return null;
        }
        String rest = header.substring(space + 1).trim();
        int dash = rest.indexOf('-');
        if (dash < 0) {
            return null;
        }
        long start;
        try {
            start = Long.parseLong(rest.substring(0, dash).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        long total = -1;
        String tail = rest.substring(dash + 1).trim();
        int slash = tail.indexOf('/');
        if (slash >= 0) {
            tail = tail.substring(slash + 1).trim();
            if (!"*".equals(tail)) {
                try {
                    total = Long.parseLong(tail);
                } catch (NumberFormatException e) {
                    total = -1;
                }
            }
        }
        return new long[] { start, total };
    }
}