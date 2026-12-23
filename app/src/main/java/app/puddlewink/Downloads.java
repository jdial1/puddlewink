package app.puddlewink;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** Downloads video files with the Android download service, then adds them to the library. */
final class Downloads {
    private final Context context;
    private final DownloadManager manager;
    private final SharedPreferences pending; // download id -> {show, title, description, from}

    Downloads(Context context) {
        this.context = context;
        manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        pending = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
    }

    void start(JSONObject episode) throws JSONException {
        String url = episode.getString("from");
        String extension = url.replaceFirst("[?#].*$", "").replaceFirst("^.*\\.", "");
        if (!extension.matches("[A-Za-z0-9]{2,4}")) extension = "mp4";
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                .setTitle(episode.getString("title"))
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES,
                        UUID.randomUUID() + "." + extension);
        pending.edit().putString(String.valueOf(manager.enqueue(request)),
                episode.toString()).apply();
    }

    /** Reports each download and moves finished files to the library. Do not call this on the main thread. */
    synchronized String update() throws JSONException, IOException {
        JSONArray out = new JSONArray();
        for (Map.Entry<String, ?> entry : pending.getAll().entrySet()) {
            long id = Long.parseLong(entry.getKey());
            JSONObject item = new JSONObject((String) entry.getValue()).put("id", entry.getKey());
            try (Cursor c = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (!c.moveToFirst()) {
                    item.put("state", "failed").put("error", "Android removed this download");
                } else {
                    read(c, item);
                }
            }
            if (item.getString("state").equals("done")) {
                JSONObject details = new JSONObject().put("title", item.getString("title"))
                        .put("description", item.optString("description")).put("from", item.getString("from"))
                        .put("size", item.getLong("done"));
                Library.get(context).add(item.getString("show"), details, Uri.parse(item.getString("file")));
                pending.edit().remove(entry.getKey()).apply();
                continue;
            }
            out.put(item);
        }
        return out.toString();
    }

    private static void read(Cursor c, JSONObject item) throws JSONException {
        long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
        long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
        int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
        item.put("done", done).put("total", total);
        if (status == DownloadManager.STATUS_SUCCESSFUL) {
            item.put("state", "done").put("file", c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)));
        } else if (status == DownloadManager.STATUS_FAILED) {
            item.put("state", "failed").put("error",
                    "The download failed, code " + c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));
        } else {
            item.put("state", status == DownloadManager.STATUS_PAUSED ? "paused" : "running");
        }
    }

    void cancel(String id) {
        manager.remove(Long.parseLong(id));
        pending.edit().remove(id).apply();
    }
}
