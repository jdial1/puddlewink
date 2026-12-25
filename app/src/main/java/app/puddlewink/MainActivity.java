package app.puddlewink;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows the library page. The page asks for work through the Host functions. */
public final class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net"; // Google reserves this name for app files
    private static final String PBS_APP = "org.pbskids.video";
    private static final int PICK_FOLDER = 1;
    private static final int PLAY = 2;
    private static final int NOTIFY = 3;
    private static final int TIMEOUT_MS = 20000;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView web;
    private Downloads downloads;
    private TextToSpeech voice; // only the main thread uses these two
    private String toSay;
    private volatile String insets = "0,0";
    private boolean askedToNotify; // one time for each start of the app

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        downloads = Downloads.get(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(255, 241, 208));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new PageClient());
        web.addJavascriptInterface(new Host(), "Host");
        web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        web.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets w) {
                float density = getResources().getDisplayMetrics().density;
                insets = Math.round(w.getSystemWindowInsetTop() / density) + ","
                        + Math.round(w.getSystemWindowInsetBottom() / density);
                call("setInsets", insets);
                return w;
            }
        });
        setContentView(web);
        web.loadUrl("https://" + HOST + "/");
    }

    /** Calls a page function. Before the page is ready, the function does not exist and nothing occurs. */
    private void call(final String function, final String arguments) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript("window." + function + " && " + function + "(" + arguments + ")", null);
            }
        });
    }

    /** Downloads that wait continue when the app is on the screen. Android can refuse this in the background. */
    @Override
    protected void onResume() {
        super.onResume();
        try {
            downloads.resume();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        say("");
    }

    /** Speaks the text for the games and stops the text before it. The voice of the phone starts with the first text. */
    private void say(String text) {
        toSay = text;
        if (voice != null) {
            speak();
        } else if (!text.isEmpty()) {
            voice = new TextToSpeech(this, status -> runOnUiThread(() -> {
                if (status != TextToSpeech.SUCCESS || isDestroyed()) return;
                voice.setLanguage(Locale.US);
                voice.setSpeechRate(0.9f);
                speak();
            }));
        }
    }

    private void speak() {
        if (toSay.isEmpty()) voice.stop();
        else voice.speak(toSay, TextToSpeech.QUEUE_FLUSH, null, "game");
    }

    @Override
    protected void onDestroy() {
        if (voice != null) voice.shutdown();
        worker.shutdown();
        web.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("onBack()", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String handled) {
                if (!"true".equals(handled)) moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent intent) {
        if (request == PLAY) {
            call("playerClosed", String.valueOf(result == RESULT_FIRST_USER));
        } else if (request == PICK_FOLDER && result == RESULT_OK) {
            final Uri tree = intent.getData();
            getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            work(new Job() {
                @Override
                public void run(Library library) throws JSONException, IOException {
                    library.addFolder(tree);
                }
            });
        }
    }

    private interface Job {
        void run(Library library) throws JSONException, IOException;
    }

    /** Runs slow library work. The page shows a message until workDone(). */
    private void work(final Job job) {
        call("workStarted", "");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String error = "";
                try {
                    job.run(Library.get(MainActivity.this));
                } catch (JSONException | IOException | RuntimeException e) {
                    error = "This did not work: " + e.getMessage();
                }
                call("workDone", JSONObject.quote(error));
            }
        });
    }

    private final class Host {
        @JavascriptInterface
        public String insets() {
            return insets;
        }

        @JavascriptInterface
        public String library() {
            return Library.get(MainActivity.this).json();
        }

        @JavascriptInterface
        public void addFolder() {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_FOLDER);
        }

        @JavascriptInterface
        public void removeShow(String id) throws JSONException, IOException {
            Library.get(MainActivity.this).removeShow(id);
        }

        @JavascriptInterface
        public void removeVideo(String id) throws JSONException, IOException {
            Library.get(MainActivity.this).removeVideo(id);
        }

        @JavascriptInterface
        public void patchVideo(String id, String patch) throws JSONException, IOException {
            Library.get(MainActivity.this).patchVideo(id, new JSONObject(patch));
        }

        @JavascriptInterface
        public void patchShow(String id, String patch) throws JSONException, IOException {
            Library.get(MainActivity.this).patchShow(id, new JSONObject(patch));
        }

        @JavascriptInterface
        public void newPictures(final String showId, final int seconds) {
            work(new Job() {
                @Override
                public void run(Library library) throws JSONException, IOException {
                    library.newPictures(showId, seconds);
                }
            });
        }

        @JavascriptInterface
        public void refreshFolders() {
            work(new Job() {
                @Override
                public void run(Library library) throws JSONException, IOException {
                    library.refreshFolders();
                }
            });
        }

        @JavascriptInterface
        public String freeSpace() {
            return String.valueOf(getExternalFilesDir(null).getUsableSpace());
        }

        @JavascriptInterface
        public void play(String ids, String deadline) throws JSONException {
            JSONArray list = new JSONArray(ids);
            String[] queue = new String[list.length()];
            for (int i = 0; i < queue.length; i++) queue[i] = list.getString(i);
            startActivityForResult(new Intent(MainActivity.this, PlayerActivity.class)
                    .putExtra(PlayerActivity.QUEUE, queue)
                    .putExtra(PlayerActivity.DEADLINE, Long.parseLong(deadline)), PLAY);
        }

        @JavascriptInterface
        public void download(String episode) throws JSONException {
            downloads.start(new JSONObject(episode));
            if (Build.VERSION.SDK_INT >= 33 && !askedToNotify
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                askedToNotify = true;
                runOnUiThread(() -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY));
            }
        }

        @JavascriptInterface
        public void cancelDownload(String id) {
            downloads.cancel(id);
        }

        /** The answer arrives through downloadsChanged(). */
        @JavascriptInterface
        public void updateDownloads() {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        call("downloadsChanged", downloads.update());
                    } catch (JSONException e) {
                        throw new IllegalStateException(e);
                    }
                }
            });
        }

        @JavascriptInterface
        public void say(String text) {
            runOnUiThread(() -> MainActivity.this.say(text));
        }

        /** Android asks the parent to confirm, then keeps the child in this app. */
        @JavascriptInterface
        public void pinScreen() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startLockTask();
                }
            });
        }

        @JavascriptInterface
        public void openPbsKids() {
            Intent app = getPackageManager().getLaunchIntentForPackage(PBS_APP);
            startActivity(app != null ? app : new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=" + PBS_APP)));
        }
    }

    private final class PageClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String path = uri.getPath();
            if (!HOST.equals(uri.getHost())) return reply(403, "text/plain", null);
            try {
                if (path.equals("/feed")) return feed(uri.getQueryParameter("url"));
                if (path.startsWith("/thumb/")) {
                    String id = path.substring("/thumb/".length());
                    if (!id.matches("[0-9a-f-]{36}")) return reply(404, "text/plain", null);
                    return reply(200, "image/jpeg", new FileInputStream(Library.thumb(MainActivity.this, id)));
                }
                String file = path.equals("/") ? "/index.html" : path;
                return reply(200, mime(file), getAssets().open("www" + file));
            } catch (IOException e) {
                return reply(404, "text/plain", null);
            }
        }
    }

    private static WebResourceResponse feed(String address) throws IOException {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol())) return reply(403, "text/plain", null);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("User-Agent", "Puddlewink/1.13 (Android)");
        return c.getResponseCode() == 200 ? reply(200, "text/xml", c.getInputStream()) : reply(502, "text/plain", null);
    }

    private static WebResourceResponse reply(int status, String type, InputStream body) {
        WebResourceResponse r = new WebResourceResponse(type, "utf-8", body != null ? body : new ByteArrayInputStream(new byte[0]));
        r.setStatusCodeAndReasonPhrase(status, status == 200 ? "OK" : "Error");
        return r;
    }

    private static String mime(String file) {
        if (file.endsWith(".html")) return "text/html";
        if (file.endsWith(".js")) return "text/javascript";
        if (file.endsWith(".css")) return "text/css";
        if (file.endsWith(".woff2")) return "font/woff2";
        if (file.endsWith(".webp")) return "image/webp";
        return "text/plain";
    }
}
