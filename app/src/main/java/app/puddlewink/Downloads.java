package app.puddlewink;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The list of downloads. It saves one file at a time, in order, and adds it to the library.
 * The Android DownloadManager is not used, because it does not start if a VPN is on.
 */
final class Downloads {
    private static final int TRIES = 20; // in a row, without new bytes
    static long waitMs = 5000; // before the next try
    private static Downloads instance;

    private final Context context;
    private final SharedPreferences saved; // id -> {show, title, description, from, id, order, state: waiting | failed, error}
    private boolean working;
    // The download that runs now. These values are not saved.
    private String current;
    private boolean paused;
    private long done, total, speed, markDone, markTime;

    static synchronized Downloads get(Context context) {
        if (instance == null) instance = new Downloads(context.getApplicationContext());
        return instance;
    }

    private Downloads(Context context) {
        this.context = context;
        saved = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        try {
            for (String key : saved.getAll().keySet()) {
                if (!key.matches("\\d+")) continue; // versions up to 1.10 used the ids of the DownloadManager
                JSONObject episode = new JSONObject(saved.getString(key, "{}"));
                ((DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE)).remove(Long.parseLong(key));
                saved.edit().remove(key).apply();
                add(episode);
            }
        } catch (JSONException e) {
            throw new IllegalStateException("The list of downloads is not readable", e);
        }
    }

    /** Adds a video to the end of the list. A video that is already in the list is added only if it failed. */
    synchronized void start(JSONObject episode) throws JSONException {
        for (JSONObject entry : entries()) {
            if (!entry.getString("from").equals(episode.getString("from"))) continue;
            if (!entry.getString("state").equals("failed")) return;
            cancel(entry.getString("id"));
        }
        add(episode);
        resume();
    }

    /** Starts the service if a download waits and none runs. */
    synchronized void resume() throws JSONException {
        if (working || next() == null) return;
        try {
            context.startForegroundService(new Intent(context, DownloadService.class));
            working = true;
        } catch (IllegalStateException e) {
            // Android refuses this while the app is not on the screen. The next start of the app calls resume() again.
        }
    }

    synchronized void cancel(String id) {
        saved.edit().remove(id).apply();
        if (!id.equals(current)) part(id).delete(); // else work() stops and deletes it
    }

    /** Reports all downloads in order. */
    synchronized String update() throws JSONException {
        JSONArray out = new JSONArray();
        for (JSONObject entry : entries()) {
            if (entry.getString("id").equals(current) && entry.getString("state").equals("waiting")) {
                entry.put("state", paused ? "paused" : "running").put("done", done).put("total", total).put("speed", speed);
            }
            out.put(entry);
        }
        return out.toString();
    }

    /** Saves all files that wait. Only DownloadService calls this, on its own thread. */
    void work() {
        try {
            for (JSONObject entry; (entry = take()) != null;) {
                String error = save(entry);
                synchronized (this) {
                    String id = entry.getString("id");
                    if (error == null || !saved.contains(id)) {
                        saved.edit().remove(id).apply();
                        part(id).delete();
                    } else {
                        put(entry.put("state", "failed").put("error", error));
                    }
                }
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private synchronized JSONObject take() throws JSONException {
        JSONObject entry = next();
        working = entry != null;
        current = working ? entry.getString("id") : null;
        paused = false;
        done = total = speed = 0;
        return entry;
    }

    /** Saves one video. Returns the text of the error, or null if it is saved or cancelled. */
    private String save(JSONObject entry) throws JSONException {
        final String id = entry.getString("id");
        String from = entry.getString("from");
        File part = part(id);
        for (int tries = 0;;) {
            long before = part.length();
            mark(before);
            try {
                if (!Fetcher.fetch(from, part, (now, all) -> progress(id, now, all))) return null;
                break;
            } catch (IOException e) {
                if (e instanceof Fetcher.HttpError && ((Fetcher.HttpError) e).code < 500) return e.getMessage();
                tries = part.length() > before ? 0 : tries + 1;
                if (tries == TRIES) return "The connection does not work: " + e.getMessage();
            }
            synchronized (this) {
                paused = true;
                speed = 0;
            }
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                return "The download was interrupted";
            }
            if (!saved.contains(id)) return null;
        }
        String extension = from.replaceFirst("[?#].*$", "").replaceFirst("^.*\\.", "");
        File file = new File(part.getParentFile(), id + "." + (extension.matches("[A-Za-z0-9]{2,4}") ? extension : "mp4"));
        try {
            if (!part.renameTo(file)) throw new IOException("the file has no name");
            Library.get(context).add(entry.getString("show"), new JSONObject().put("title", entry.getString("title"))
                    .put("description", entry.optString("description")).put("from", from).put("size", file.length()), Uri.fromFile(file));
            return null;
        } catch (IOException | RuntimeException e) {
            file.delete();
            return "The video was not saved: " + e.getMessage();
        }
    }

    /** Returns false if the download was cancelled. */
    private synchronized boolean progress(String id, long now, long all) {
        long time = System.nanoTime() / 1000000 - markTime;
        if (time >= 1000 || speed == 0) speed = (now - markDone) * 1000 / Math.max(1, time);
        if (time >= 1000) mark(now);
        done = now;
        total = all;
        return saved.contains(id);
    }

    private synchronized void mark(long bytes) {
        paused = false;
        markDone = bytes;
        markTime = System.nanoTime() / 1000000;
    }

    private void add(JSONObject episode) throws JSONException {
        List<JSONObject> entries = entries();
        long last = entries.isEmpty() ? 0 : entries.get(entries.size() - 1).optLong("order");
        put(new JSONObject().put("show", episode.getString("show")).put("title", episode.getString("title"))
                .put("description", episode.optString("description")).put("from", episode.getString("from"))
                .put("id", UUID.randomUUID().toString()).put("order", last + 1).put("state", "waiting"));
    }

    private void put(JSONObject entry) throws JSONException {
        saved.edit().putString(entry.getString("id"), entry.toString()).apply();
    }

    private List<JSONObject> entries() throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        for (Object text : saved.getAll().values()) out.add(new JSONObject((String) text));
        out.sort((a, b) -> Long.compare(a.optLong("order"), b.optLong("order")));
        return out;
    }

    private JSONObject next() throws JSONException {
        for (JSONObject entry : entries()) if (entry.optString("state").equals("waiting")) return entry;
        return null;
    }

    private File part(String id) {
        return new File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), id + ".part");
    }
}
