package app.puddlewink;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The list of shows and videos. One JSON file holds it: {shows: [{id, name, videos: [...]}], folders: [...]}. */
final class Library {
    private static final long FRAME_AT_S = 45; // most intros are shorter
    private static final int MAX_TEXT = 1 << 20;
    private static final int THUMB_WIDTH = 480;
    private static Library instance;

    private final Context context;
    private final AtomicFile file;
    private final JSONObject data;

    static synchronized Library get(Context context) {
        if (instance == null) instance = new Library(context.getApplicationContext());
        return instance;
    }

    private Library(Context context) {
        this.context = context;
        file = new AtomicFile(new File(context.getFilesDir(), "library.json"));
        try {
            data = file.getBaseFile().exists()
                    ? new JSONObject(new String(file.readFully(), "UTF-8"))
                    : new JSONObject().put("shows", new JSONArray());
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("The library file is not readable", e);
        }
    }

    synchronized String json() {
        return data.toString();
    }

    private void save() throws IOException {
        FileOutputStream out = file.startWrite();
        out.write(data.toString().getBytes("UTF-8"));
        file.finishWrite(out);
    }

    /** Finds a video by its id. Returns null if it is not in the library. */
    synchronized JSONObject video(String id) throws JSONException {
        JSONArray shows = data.getJSONArray("shows");
        for (int s = 0; s < shows.length(); s++) {
            JSONArray videos = shows.getJSONObject(s).getJSONArray("videos");
            for (int v = 0; v < videos.length(); v++) {
                if (videos.getJSONObject(v).getString("id").equals(id)) return videos.getJSONObject(v);
            }
        }
        return null;
    }

    /** Changes fields of one video, for example position, opened, health or description. */
    synchronized void patchVideo(String id, JSONObject patch) throws JSONException, IOException {
        JSONObject video = video(id);
        if (video == null) return;
        copy(patch, video);
        save();
    }

    synchronized void patchShow(String id, JSONObject patch) throws JSONException, IOException {
        copy(patch, showById(id));
        save();
    }

    private static void copy(JSONObject from, JSONObject to) throws JSONException {
        for (Iterator<String> keys = from.keys(); keys.hasNext();) {
            String key = keys.next();
            to.put(key, from.get(key));
        }
    }

    private JSONObject showById(String id) throws JSONException {
        JSONArray shows = data.getJSONArray("shows");
        for (int i = 0; i < shows.length(); i++) {
            if (shows.getJSONObject(i).getString("id").equals(id)) return shows.getJSONObject(i);
        }
        throw new JSONException("No show has this id");
    }

    private JSONObject show(String name) throws JSONException {
        JSONArray shows = data.getJSONArray("shows");
        for (int i = 0; i < shows.length(); i++) {
            if (shows.getJSONObject(i).getString("name").equals(name)) return shows.getJSONObject(i);
        }
        JSONObject show = new JSONObject().put("id", UUID.randomUUID().toString())
                .put("name", name).put("videos", new JSONArray());
        shows.put(show);
        return show;
    }

    private synchronized boolean hasSource(String uri) throws JSONException {
        JSONArray shows = data.getJSONArray("shows");
        for (int s = 0; s < shows.length(); s++) {
            JSONArray videos = shows.getJSONObject(s).getJSONArray("videos");
            for (int v = 0; v < videos.length(); v++) {
                if (videos.getJSONObject(v).getString("uri").equals(uri)) return true;
            }
        }
        return false;
    }

    /**
     * Adds one video. The details can hold title, description, size, from and captions.
     * This reads the file for a picture, so do not call it on the main thread.
     */
    void add(String showName, JSONObject details, Uri uri) throws JSONException, IOException {
        if (hasSource(uri.toString())) return;
        String id = UUID.randomUUID().toString();
        long frameAt;
        synchronized (this) {
            frameAt = show(showName).optLong("frameAt", FRAME_AT_S);
        }
        JSONObject video = new JSONObject().put("id", id).put("uri", uri.toString()).put("position", 0)
                .put("opened", false).put("added", System.currentTimeMillis()).put("picture", 0).put("slow", 0);
        copy(details, video);
        copy(inspect(id, uri, frameAt), video);
        synchronized (this) {
            show(showName).getJSONArray("videos").put(video);
            save();
        }
    }

    /** Checks that the phone can read the file, and saves a frame from after the intro. */
    private JSONObject inspect(String id, Uri uri, long frameAtSeconds) throws JSONException, IOException {
        JSONObject result = new JSONObject();
        MediaMetadataRetriever media = new MediaMetadataRetriever();
        try {
            media.setDataSource(context, uri);
            String text = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long duration = text == null ? 0 : Long.parseLong(text);
            String width = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String height = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            long at = frameAtSeconds * 1000 < duration ? frameAtSeconds * 1000 : duration / 3;
            Bitmap frame = media.getFrameAtTime(at * 1000);
            result.put("duration", duration).put("quality", width == null ? "" : width + " × " + height);
            if (duration == 0 || frame == null) return result.put("health", "The file has no readable picture");
            int h = Math.max(1, frame.getHeight() * THUMB_WIDTH / frame.getWidth());
            try (FileOutputStream out = new FileOutputStream(thumb(context, id))) {
                Bitmap.createScaledBitmap(frame, THUMB_WIDTH, h, true).compress(Bitmap.CompressFormat.JPEG, 84, out);
            }
            return result.put("health", "ok").put("picture", 1);
        } catch (RuntimeException e) {
            return result.put("duration", 0).put("health", "This device cannot read this file");
        } finally {
            media.release();
        }
    }

    /** Makes new pictures for a show, from a different time in each video. */
    void newPictures(String showId, long frameAtSeconds) throws JSONException, IOException {
        JSONArray videos;
        synchronized (this) {
            JSONObject show = showById(showId).put("frameAt", frameAtSeconds);
            videos = new JSONArray(show.getJSONArray("videos").toString());
        }
        for (int i = 0; i < videos.length(); i++) {
            JSONObject video = videos.getJSONObject(i);
            JSONObject found = inspect(video.getString("id"), Uri.parse(video.getString("uri")), frameAtSeconds);
            // The number changes, so the page does not show the old picture.
            if (found.optInt("picture") == 1) found.put("picture", video.optInt("picture") + 1);
            patchVideo(video.getString("id"), found);
        }
    }

    static File thumb(Context context, String id) {
        return new File(context.getFilesDir(), "thumb-" + id + ".jpg");
    }

    /** Removes a show from the list. It deletes files only if the app downloaded them. */
    synchronized void removeShow(String id) throws JSONException, IOException {
        JSONArray shows = data.getJSONArray("shows"), videos = showById(id).getJSONArray("videos");
        for (int v = 0; v < videos.length(); v++) deleteFiles(videos.getJSONObject(v));
        for (int s = 0; s < shows.length(); s++) {
            if (shows.getJSONObject(s).getString("id").equals(id)) {
                shows.remove(s);
                break;
            }
        }
        save();
    }

    synchronized void removeVideo(String id) throws JSONException, IOException {
        JSONArray shows = data.getJSONArray("shows");
        for (int s = 0; s < shows.length(); s++) {
            JSONArray videos = shows.getJSONObject(s).getJSONArray("videos");
            for (int v = 0; v < videos.length(); v++) {
                if (!videos.getJSONObject(v).getString("id").equals(id)) continue;
                deleteFiles(videos.getJSONObject(v));
                videos.remove(v);
                save();
                return;
            }
        }
    }

    private void deleteFiles(JSONObject video) throws JSONException {
        thumb(context, video.getString("id")).delete();
        Uri uri = Uri.parse(video.getString("uri"));
        if ("file".equals(uri.getScheme())) new File(uri.getPath()).delete();
    }

    /** A folder becomes a show. Each folder inside it becomes a show too. */
    void addFolder(Uri tree) throws JSONException, IOException {
        synchronized (this) {
            JSONArray folders = data.optJSONArray("folders");
            if (folders == null) data.put("folders", folders = new JSONArray());
            boolean known = false;
            for (int i = 0; i < folders.length(); i++) known |= folders.getString(i).equals(tree.toString());
            if (!known) folders.put(tree.toString());
            save();
        }
        scan(tree, DocumentsContract.getTreeDocumentId(tree), folderName(tree));
    }

    /** Looks for new files in all folders that the parent added. */
    void refreshFolders() throws JSONException, IOException {
        JSONArray folders;
        synchronized (this) {
            folders = data.optJSONArray("folders");
        }
        for (int i = 0; folders != null && i < folders.length(); i++) addFolder(Uri.parse(folders.getString(i)));
    }

    private String folderName(Uri tree) {
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor c = context.getContentResolver().query(doc, new String[] {Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c == null || !c.moveToFirst()) throw new IllegalStateException("The folder has no name");
            return c.getString(0);
        }
    }

    private void scan(Uri tree, String folder, String name) throws JSONException, IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder);
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE};
        List<String[]> videos = new ArrayList<>();
        Map<String, String> extras = new HashMap<>(); // file name in lower case -> document id
        try (Cursor c = context.getContentResolver().query(children, columns, null, null, null)) {
            if (c == null) throw new IOException("The folder does not open");
            while (c.moveToNext()) {
                String id = c.getString(0), file = c.getString(1), type = c.getString(2);
                if (Document.MIME_TYPE_DIR.equals(type)) scan(tree, id, file);
                else if (type != null && type.startsWith("video/")) videos.add(new String[] {id, file, String.valueOf(c.getLong(3))});
                else extras.put(file.toLowerCase(Locale.ROOT), id);
            }
        }
        for (String[] v : videos) {
            String base = withoutExtension(v[1]).toLowerCase(Locale.ROOT);
            JSONObject details = new JSONObject().put("title", cleanTitle(v[1])).put("size", Long.parseLong(v[2]));
            if (extras.containsKey(base + ".txt")) {
                details.put("description", read(DocumentsContract.buildDocumentUriUsingTree(tree, extras.get(base + ".txt"))).trim());
            }
            for (String end : new String[] {".srt", ".vtt", ".en.srt", ".en.vtt"}) {
                if (extras.containsKey(base + end)) {
                    details.put("captions", DocumentsContract.buildDocumentUriUsingTree(tree, extras.get(base + end)).toString());
                }
            }
            add(name, details, DocumentsContract.buildDocumentUriUsingTree(tree, v[0]));
        }
    }

    /** Reads a small text file. */
    String read(Uri uri) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0 && out.size() < MAX_TEXT;) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String withoutExtension(String fileName) {
        return fileName.replaceFirst("\\.[A-Za-z0-9]{2,4}$", "");
    }

    static String cleanTitle(String fileName) {
        return withoutExtension(fileName).replace('_', ' ').trim();
    }
}
