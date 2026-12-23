package app.puddlewink;

import android.app.Activity;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.TimedText;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;

/**
 * Plays a queue of videos on the full screen, with large buttons, volume, captions and a health check.
 * It stops at the video time deadline.
 */
public final class PlayerActivity extends Activity {
    static final String QUEUE = "queue";
    static final String DEADLINE = "deadline"; // ms since 1970, or 0 for no limit
    private static final int HIDE_MS = 3500;
    private static final int TICK_MS = 250;
    private static final int SKIP_MS = 10000;
    private static final int[] CAPTION_SIZES = {0, 22, 32}; // sp. 0 is off
    private static final String[] CAPTION_NAMES = {"CC off", "CC on", "CC large"};
    private static final int END_MARGIN_MS = 15000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private VideoView video;
    private View controls;
    private ImageButton play;
    private SeekBar seek;
    private String[] queue;
    private long deadline;
    private int index;
    private int resumeAt;
    private boolean dragging;
    private AudioManager audio;
    private SharedPreferences prefs;
    private SeekBar volume;
    private TextView captionView;
    private TextView captionButton;
    private TextView healthView;
    private TextView title;
    private TextView time;
    private Captions captions;      // from a file next to the video
    private String embedded = "";   // from a track in the video
    private boolean hasEmbedded;
    private int captionMode;
    private int slow;               // how many times the picture stopped or was late
    private boolean waiting;

    private final Runnable hide = new Runnable() {
        @Override
        public void run() {
            if (video.isPlaying() && !dragging) controls.setVisibility(View.GONE);
        }
    };
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (deadline > 0 && System.currentTimeMillis() >= deadline) {
                finish();
                return;
            }
            if (!dragging && video.getDuration() > 0) {
                seek.setMax(video.getDuration());
                seek.setProgress(video.getCurrentPosition());
                time.setText(clock(video.getCurrentPosition()) + " / " + clock(video.getDuration()));
            }
            String text = captionMode == 0 ? "" : captions != null ? captions.at(video.getCurrentPosition()) : embedded;
            captionView.setText(text);
            captionView.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            if (controls.getVisibility() == View.VISIBLE) volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
            play.setImageResource(video.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.player);
        queue = getIntent().getStringArrayExtra(QUEUE);
        deadline = getIntent().getLongExtra(DEADLINE, 0);
        video = (VideoView) findViewById(R.id.video);
        controls = findViewById(R.id.controls);
        play = (ImageButton) findViewById(R.id.play);
        seek = (SeekBar) findViewById(R.id.seek);

        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        prefs = getSharedPreferences("player", MODE_PRIVATE);
        captionMode = prefs.getInt("captions", 0);
        captionView = (TextView) findViewById(R.id.caption);
        captionButton = (TextView) findViewById(R.id.cc);
        healthView = (TextView) findViewById(R.id.health);
        title = (TextView) findViewById(R.id.title);
        time = (TextView) findViewById(R.id.time);
        volume = (SeekBar) findViewById(R.id.volume);
        volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                handler.removeCallbacks(hide);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                showControls();
            }
        });
        captionButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                captionMode = (captionMode + 1) % CAPTION_SIZES.length;
                prefs.edit().putInt("captions", captionMode).apply();
                drawCaptionButton();
                showControls();
            }
        });
        findViewById(R.id.rewind).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                video.seekTo(Math.max(0, video.getCurrentPosition() - SKIP_MS));
                showControls();
            }
        });
        findViewById(R.id.next).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePosition(video.getCurrentPosition());
                if (index + 1 < queue.length) open(index + 1); else finish();
            }
        });
        video.setOnInfoListener(new MediaPlayer.OnInfoListener() {
            @Override
            public boolean onInfo(MediaPlayer player, int what, int extra) {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START || what == MediaPlayer.MEDIA_INFO_VIDEO_TRACK_LAGGING) {
                    slow++;
                    waiting = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                    waiting = false;
                }
                drawHealth();
                return false;
            }
        });

        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (video.isPlaying()) video.pause(); else video.start();
                showControls();
            }
        });
        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.root).setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) showControls();
                return true;
            }
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {}

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                video.seekTo(bar.getProgress());
                showControls();
            }
        });
        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer player) {
                boolean nearEnd = resumeAt > player.getDuration() - END_MARGIN_MS;
                if (resumeAt > 0 && !nearEnd) video.seekTo(resumeAt);
                resumeAt = 0;
                findEmbeddedCaptions(player);
                drawHealth();
                video.start();
                showControls();
            }
        });
        video.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer player) {
                savePosition(video.getDuration());
                if (index + 1 < queue.length) open(index + 1); else finish();
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer player, int what, int extra) {
                patch("health", "The player stopped with error " + what + ", " + extra);
                setResult(RESULT_FIRST_USER);
                finish();
                return true;
            }
        });
        open(state == null ? 0 : state.getInt("index"));
    }

    private void open(int i) {
        index = i;
        slow = 0;
        waiting = false;
        embedded = "";
        hasEmbedded = false;
        captions = null;
        try {
            JSONObject item = Library.get(this).video(queue[i]);
            resumeAt = item.getInt("position");
            title.setText(item.getString("title"));
            String file = item.optString("captions");
            if (!file.isEmpty()) captions = new Captions(Library.get(this).read(Uri.parse(file)));
            patch("opened", true);
            video.setVideoURI(Uri.parse(item.getString("uri")));
        } catch (JSONException | IOException e) {
            throw new IllegalStateException(e);
        }
        drawCaptionButton();
    }

    private void findEmbeddedCaptions(MediaPlayer player) {
        if (captions != null) return;
        MediaPlayer.TrackInfo[] tracks = player.getTrackInfo();
        for (int t = 0; t < tracks.length; t++) {
            if (tracks[t].getTrackType() != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) continue;
            player.setOnTimedTextListener(new MediaPlayer.OnTimedTextListener() {
                @Override
                public void onTimedText(MediaPlayer p, TimedText text) {
                    embedded = text == null || text.getText() == null ? "" : text.getText().trim();
                }
            });
            player.selectTrack(t);
            hasEmbedded = true;
            break;
        }
        drawCaptionButton();
    }

    private void drawCaptionButton() {
        boolean available = captions != null || hasEmbedded;
        captionButton.setEnabled(available);
        captionButton.setAlpha(available ? 1f : 0.55f);
        captionButton.setText(available ? CAPTION_NAMES[captionMode] : "No CC");
        captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, CAPTION_SIZES[captionMode]);
    }

    private void drawHealth() {
        boolean good = !waiting && slow < 3;
        healthView.setText(waiting ? "Wait…" : good ? "Plays well" : "Slow video");
        healthView.setTextColor(good ? 0xFFA9E5B4 : 0xFFFFCB4D);
    }

    private static String clock(int ms) {
        int s = ms / 1000;
        return s < 3600 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private void patch(String key, Object value) {
        try {
            Library.get(this).patchVideo(queue[index], new JSONObject().put(key, value));
        } catch (JSONException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void savePosition(int position) {
        if (video.getDuration() <= 0) return;
        try {
            Library.get(this).patchVideo(queue[index], new JSONObject()
                    .put("position", position).put("duration", video.getDuration()).put("slow", slow).put("health", "ok").put("played", System.currentTimeMillis()));
        } catch (JSONException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void showControls() {
        controls.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, HIDE_MS);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("index", index);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacksAndMessages(null);
        if (video.getCurrentPosition() > 0) {
            savePosition(video.getCurrentPosition());
            resumeAt = video.getCurrentPosition();
        }
        video.pause();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) return;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
}
